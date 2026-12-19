package net.astreel.andra1n.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Управляет запуском бинарника джейлбрейка (checkra1n / palera1n) через su и стримит stdout/stderr в UI.
 */
class Checkra1nRunner {

    data class RunConfig(
        val toolType: BinaryManager.ToolType = BinaryManager.ToolType.CHECKRA1N,
        // Общие флаги
        val verboseLogging: Boolean = false,
        val verboseBoot: Boolean = false,
        val safeMode: Boolean = false,
        val forceRevert: Boolean = false,
        // Специфичные для palera1n
        val palera1nRootful: Boolean = false,
        val palera1nCreateFakefs: Boolean = false,
        val palera1nPartialFakefs: Boolean = false,
        // Специфичные для gaster
        val gasterReset: Boolean = false
    )

    companion object {
        private val ANSI_REGEX = Regex("\\u001B\\[[;?\\d]*[ -/]*[@-~]")
        private const val PID_MARKER = "__ANDRA1N_PID__:"

        /**
         * Формирует аргументы запуска для checkra1n или palera1n.
         */
        fun buildArgs(config: RunConfig): List<String> {
            return when (config.toolType) {
                BinaryManager.ToolType.CHECKRA1N -> {
                    val args = mutableListOf("-c")
                    if (config.verboseLogging) args.add("-v")
                    if (config.verboseBoot) args.add("-V")
                    if (config.safeMode) args.add("-s")
                    if (config.forceRevert) args.add("--force-revert")
                    args
                }
                BinaryManager.ToolType.PALERA1N -> {
                    val args = mutableListOf<String>()
                    if (config.palera1nRootful) {
                        args.add("-f")
                        if (config.palera1nPartialFakefs) {
                            args.add("-B")
                        } else if (config.palera1nCreateFakefs) {
                            args.add("-c")
                        }
                    } else {
                        args.add("-l")
                    }
                    if (config.verboseLogging) args.add("-v")
                    if (config.verboseBoot) args.add("-V")
                    if (config.safeMode) args.add("-s")
                    if (config.forceRevert) args.add("--force-revert")
                    args
                }
                BinaryManager.ToolType.GASTER -> {
                    listOf(if (config.gasterReset) "reset" else "pwn")
                }
                BinaryManager.ToolType.A6BARKING,
                BinaryManager.ToolType.A6MEOWING,
                BinaryManager.ToolType.PRIMEPWN -> {
                    emptyList()
                }
            }
        }

        fun stripAnsi(line: String): String = line.replace(ANSI_REGEX, "").replace("\r", "")
    }

    private val currentProcess = AtomicReference<Process?>(null)
    private val currentPid = AtomicInteger(-1)

    val isRunning: Boolean
        get() = currentProcess.get()?.isAlive == true

    suspend fun run(
        binaryPath: String,
        args: List<String>,
        onLine: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        stop()

        val escapedBin = binaryPath.replace("'", "'\\''")
        val argsStr = args.joinToString(" ")
        val shellCmd = "export TMPDIR=/data/local/tmp LIBUSB_DEBUG=2; echo ${PID_MARKER}\$\$; exec '$escapedBin' $argsStr 2>&1"

        val process = try {
            ProcessBuilder("su", "-c", shellCmd)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            onLine("[ERR] Не удалось запустить su: ${e.message}")
            return@withContext -1
        }

        currentProcess.set(process)

        try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (isActive) {
                    val rawLine = reader.readLine() ?: break
                    if (rawLine.startsWith(PID_MARKER)) {
                        val pid = rawLine.removePrefix(PID_MARKER).trim().toIntOrNull()
                        if (pid != null) currentPid.set(pid)
                        continue
                    }
                    val clean = stripAnsi(rawLine)
                    if (clean.isNotEmpty()) {
                        onLine(clean)
                    }
                }
            }
            process.waitFor()
        } catch (e: Exception) {
            if (isActive) {
                onLine("[ERR] Поток чтения прерван: ${e.message}")
            }
            -1
        } finally {
            currentProcess.compareAndSet(process, null)
            currentPid.set(-1)
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        val pid = currentPid.getAndSet(-1)
        val proc = currentProcess.getAndSet(null)
        if (pid > 0 || proc != null) {
            RootShell.killCheckra1n(if (pid > 0) pid else null)
        }
        try {
            proc?.destroyForcibly()
        } catch (_: Exception) {
        }
    }
}
