package net.astreel.andra1n.core

import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.Locale

/**
 * Обёртка для выполнения команд от имени root (Magisk / KernelSU / APatch).
 * Использует одну постоянную (persistent) сессию `su`, чтобы не спамить
 * запросами и уведомлениями root-менеджера на каждую служебную команду.
 */
object RootShell {

    private const val DEFAULT_TIMEOUT_MS = 15_000L
    private const val ROOT_LOSS_FAILURE_THRESHOLD = 3

    data class CommandResult(
        val exitCode: Int,
        val output: String
    ) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    private class ShellSession(
        val process: Process,
        val writer: BufferedWriter,
        val reader: BufferedReader
    ) {
        fun isAlive(): Boolean {
            return try {
                process.exitValue()
                false
            } catch (_: IllegalThreadStateException) {
                true
            }
        }

        fun destroy() {
            try {
                writer.close()
            } catch (_: Exception) {
            }
            try {
                reader.close()
            } catch (_: Exception) {
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    process.destroyForcibly()
                } else {
                    process.destroy()
                }
            } catch (_: Exception) {
            }
        }
    }

    private val mutex = Mutex()
    private val cmdCounter = AtomicLong(0L)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val consecutiveLaunchFailures = AtomicInteger(0)

    /**
     * true, если подряд было несколько реальных ошибок запуска/связи с su.
     * Пустой вывод или ненулевой код обычной команды сюда не относятся
     * (они возвращаются с настоящим exitCode, а не с sentinel -1).
     */
    val isRootLikelyLost: Boolean
        get() = consecutiveLaunchFailures.get() >= ROOT_LOSS_FAILURE_THRESHOLD

    @Volatile
    var lastLaunchFailureReason: String? = null
        private set

    @Volatile
    private var session: ShellSession? = null

    private fun openSession(): ShellSession {
        val process = ProcessBuilder("su")
            .redirectErrorStream(true)
            .start()
        val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))
        return ShellSession(process, writer, reader)
    }

    private fun getOrCreateSessionLocked(): ShellSession {
        val current = session
        if (current != null && current.isAlive()) {
            return current
        }
        current?.destroy()
        val created = openSession()
        session = created
        return created
    }

    private fun resetSessionLocked() {
        session?.destroy()
        session = null
    }

    /**
     * Закрывает постоянную root-сессию (например, при завершении приложения).
     */
    fun closeSessionAsync() {
        cleanupScope.launch {
            mutex.withLock {
                val current = session ?: return@withLock
                session = null
                try {
                    current.writer.write("exit\n")
                    current.writer.flush()
                } catch (_: Exception) {
                }
                current.destroy()
            }
        }
    }

    suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        val res = exec("id")
        res.isSuccess && res.output.contains("uid=0")
    }

    suspend fun exec(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): CommandResult {
        val result = execRaw(command, timeoutMs)
        if (result.exitCode == -1) {
            lastLaunchFailureReason = result.output.ifBlank { "unknown su error" }
            consecutiveLaunchFailures.incrementAndGet()
        } else {
            lastLaunchFailureReason = null
            consecutiveLaunchFailures.set(0)
        }
        return result
    }

    private suspend fun execRaw(command: String, timeoutMs: Long): CommandResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                // Одна повторная попытка только если переиспользованная сессия успела умереть
                var lastError: String? = null
                for (attempt in 0..1) {
                    val wasReused = session?.isAlive() == true
                    val current = try {
                        getOrCreateSessionLocked()
                    } catch (e: Exception) {
                        return@withLock CommandResult(-1, e.message ?: "Failed to start su")
                    }

                    val marker = "__ANDRA1N_END_${System.nanoTime()}_${cmdCounter.incrementAndGet()}__"
                    val markerPrefix = "$marker:"
                    val timedOut = AtomicBoolean(false)

                    // Блокирующий readLine() не прерывается отменой корутины, поэтому при таймауте
                    // принудительно завершаем процесс, чтобы гарантированно освободить Mutex.
                    val watchdog = cleanupScope.launch {
                        delay(timeoutMs)
                        timedOut.set(true)
                        current.destroy()
                    }

                    try {
                        current.writer.write(command)
                        current.writer.newLine()
                        current.writer.write("__rc=\$?; echo \"\"; echo \"${markerPrefix}\$__rc\"")
                        current.writer.newLine()
                        current.writer.flush()

                        val sb = StringBuilder()
                        var exitCode: Int? = null
                        while (true) {
                            val line = current.reader.readLine() ?: break
                            if (line.startsWith(markerPrefix)) {
                                exitCode = line.removePrefix(markerPrefix).trim().toIntOrNull() ?: 0
                                break
                            }
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(line)
                        }

                        watchdog.cancel()

                        if (timedOut.get()) {
                            resetSessionLocked()
                            return@withLock CommandResult(-1, "Root command timed out")
                        }

                        if (exitCode != null) {
                            return@withLock CommandResult(exitCode, sb.toString().trim())
                        }

                        // EOF до маркера: сессия оборвалась (например, su отказал в доступе или процесс упал)
                        lastError = sb.toString().trim().ifEmpty { "Root session closed unexpectedly" }
                        resetSessionLocked()
                        if (!wasReused) {
                            return@withLock CommandResult(-1, lastError)
                        }
                    } catch (e: Exception) {
                        watchdog.cancel()
                        resetSessionLocked()
                        if (timedOut.get()) {
                            return@withLock CommandResult(-1, "Root command timed out")
                        }
                        lastError = e.message ?: "Failed to execute su command"
                        if (!wasReused) {
                            return@withLock CommandResult(-1, lastError)
                        }
                    }
                }
                CommandResult(-1, lastError ?: "Failed to start su")
            }
        }

    /**
     * Гарантирует существование доступного для записи /tmp (требуется palera1n для /tmp/Pongo.bin.*).
     * На Android /tmp обычно отсутствует; создаём симлинк на /data/local/tmp или директорию в rootfs.
     */
    suspend fun ensureTmpDir(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val script = """
            if [ -d /tmp ] && [ -w /tmp ]; then
                echo "TMP_OK:exists"
            else
                mount -o rw,remount / 2>/dev/null || mount -o rw,remount / / 2>/dev/null
                if [ ! -e /tmp ]; then
                    ln -s /data/local/tmp /tmp 2>/dev/null || mkdir -p /tmp 2>/dev/null
                fi
                if [ -d /tmp ]; then
                    chmod 1777 /tmp 2>/dev/null
                    if [ ! -w /tmp ]; then
                        mount -t tmpfs tmpfs /tmp 2>/dev/null || mount --bind /data/local/tmp /tmp 2>/dev/null
                        chmod 1777 /tmp 2>/dev/null
                    fi
                fi
                if [ -d /tmp ] && [ -w /tmp ]; then
                    echo "TMP_OK:created:$(ls -ld /tmp 2>&1)"
                else
                    echo "TMP_FAIL:$(ls -ld /tmp 2>&1)"
                fi
            fi
        """.trimIndent()
        val res = exec(script)
        val ok = res.output.contains("TMP_OK:")
        Pair(ok, res.output.ifEmpty { "exit=${res.exitCode}" })
    }

    /**
     * Определяет тип root-менеджера (Magisk / KernelSU / APatch).
     */
    suspend fun detectRootType(): String? = withContext(Dispatchers.IO) {
        val script = """
            v=${'$'}(su -v 2>/dev/null)
            case "${'$'}v" in
              *Magisk*|*MAGISK*) echo "MAGISK" ;;
              *KernelSU*|*KSU*) echo "KSU" ;;
              *APatch*|*APATCH*) echo "AP" ;;
              *)
                if [ -d /data/adb/ksu ] || [ -f /data/adb/ksu/bin/ksud ] || command -v ksud >/dev/null 2>&1; then
                  echo "KSU"
                elif [ -d /data/adb/ap ] || [ -f /data/adb/ap/bin/apd ] || command -v apd >/dev/null 2>&1; then
                  echo "AP"
                elif [ -d /data/adb/magisk ] || [ -f /data/adb/magisk/magisk64 ] || command -v magisk >/dev/null 2>&1; then
                  echo "MAGISK"
                else
                  echo "UNKNOWN"
                fi
                ;;
            esac
        """.trimIndent()
        val res = exec(script, timeoutMs = 8000L)
        if (!res.isSuccess) return@withContext null
        val out = res.output.uppercase(Locale.US)
        when {
            out.contains("KSU") -> "KernelSU"
            out.contains("MAGISK") -> "Magisk"
            out.contains("\nAP") || out.startsWith("AP") || out.contains("APATCH") -> "APatch"
            else -> null
        }
    }

    /**
     * Принудительно завершает любые зависшие экземпляры запущенного инструмента.
     */
    suspend fun killToolProcess(pid: Int? = null) = withContext(Dispatchers.IO) {
        val parts = mutableListOf<String>()
        if (pid != null && pid > 0) {
            parts.add("kill -9 $pid 2>/dev/null")
        }
        parts.add("pkill -9 -f andra1n_jb_bin 2>/dev/null")
        parts.add("killall -9 andra1n_jb_bin 2>/dev/null")
        exec(parts.joinToString("; ") + "; true")
    }
}
