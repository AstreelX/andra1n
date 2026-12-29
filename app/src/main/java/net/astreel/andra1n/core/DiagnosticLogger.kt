package net.astreel.andra1n.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Пишет полный диагностический лог сессии в .txt файл в пользовательской памяти
 * (Download/andra1n/andra1n_YYYYMMDD_HHmmss.txt), доступный без root-прав.
 */
class DiagnosticLogger(private val context: Context) {

    private val fileTimeFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    private val lineTimeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    private var writer: BufferedWriter? = null
    private var backupWriter: BufferedWriter? = null
    private var logUri: Uri? = null
    private var logFile: File? = null
    private var backupFile: File? = null

    var displayPath: String = ""
        private set

    fun init(): String {
        synchronized(lock) {
            if (writer != null) return displayPath

            val fileName = "andra1n_${fileTimeFormat.format(Date())}.txt"

            // 0. Резервная копия во внутренней памяти (переживает падение/зависание)
            try {
                val backupDir = File(context.filesDir, "logs")
                if (!backupDir.exists()) backupDir.mkdirs()
                val bf = CrashRecovery.currentSessionLogFile(context)
                backupFile = bf
                backupWriter = BufferedWriter(OutputStreamWriter(FileOutputStream(bf, false), Charsets.UTF_8))
            } catch (_: Exception) {
                backupWriter = null
                backupFile = null
            }

            // 1. Android 10+ (API 29+): пишем напрямую в Download/andra1n/ через MediaStore без разрешений
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/andra1n")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        val os = context.contentResolver.openOutputStream(uri, "wa")
                        if (os != null) {
                            logUri = uri
                            writer = BufferedWriter(OutputStreamWriter(os, Charsets.UTF_8))
                            displayPath = "Download/andra1n/$fileName"
                            writeHeaderLocked()
                            return displayPath
                        }
                    }
                } catch (_: Exception) {
                    // Переходим к fallback
                }
            }

            // 2. Fallback: Android/data/<pkg>/files/logs/ (доступен без root по USB и в файловых менеджерах)
            val fallbackDir = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
            if (!fallbackDir.exists()) fallbackDir.mkdirs()
            val file = File(fallbackDir, fileName)
            try {
                logFile = file
                writer = BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
                displayPath = file.absolutePath
                writeHeaderLocked()
            } catch (e: Exception) {
                displayPath = "ошибка создания файла: ${e.message}"
            }
            return displayPath
        }
    }

    private fun writeHeaderLocked() {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val fingerprint = readSystemProperty("ro.build.fingerprint", Build.FINGERPRINT)
        val displayId = readSystemProperty("ro.build.display.id", Build.DISPLAY)
        val securityPatch = readSystemProperty("ro.build.version.security_patch", Build.VERSION.SECURITY_PATCH)
        writeRawLocked("========================================")
        writeRawLocked("andra1n diagnostic log")
        writeRawLocked("Started: $now")
        writeRawLocked("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE} / ${Build.HARDWARE})")
        writeRawLocked("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        writeRawLocked("Build fingerprint: $fingerprint")
        writeRawLocked("Build display: $displayId")
        writeRawLocked("Security patch: $securityPatch")
        writeRawLocked("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
        writeRawLocked("Log path: $displayPath")
        writeRawLocked("========================================")
    }

    private fun readSystemProperty(key: String, fallback: String?): String {
        val fromProp = try {
            val clazz = Class.forName("android.os.SystemProperties")
            val getter = clazz.getMethod("get", String::class.java, String::class.java)
            (getter.invoke(null, key, "") as? String)?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return when {
            fromProp.isNotEmpty() -> fromProp
            !fallback.isNullOrBlank() -> fallback
            else -> "unknown"
        }
    }

    fun log(tag: String, message: String) {
        synchronized(lock) {
            val ts = lineTimeFormat.format(Date())
            writeRawLocked("[$ts] [$tag] $message")
        }
    }

    fun logBlock(tag: String, title: String, content: String) {
        synchronized(lock) {
            val ts = lineTimeFormat.format(Date())
            writeRawLocked("[$ts] [$tag] --- $title ---")
            content.lines().forEach { line ->
                if (line.isNotBlank()) {
                    writeRawLocked("  $line")
                }
            }
            writeRawLocked("[$ts] [$tag] --- end $title ---")
        }
    }

    private fun writeRawLocked(line: String) {
        try {
            writer?.apply {
                write(line)
                newLine()
                flush()
            }
        } catch (_: Exception) {
        }
        try {
            backupWriter?.apply {
                write(line)
                newLine()
                flush()
            }
        } catch (_: Exception) {
        }
    }

    fun flush() {
        synchronized(lock) {
            try {
                writer?.flush()
            } catch (_: Exception) {
            }
            try {
                backupWriter?.flush()
            } catch (_: Exception) {
            }
        }
    }

    fun createShareIntent(): Intent? {
        val uri = logUri ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "andra1n diagnostic log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun close() {
        synchronized(lock) {
            try {
                writer?.flush()
                writer?.close()
            } catch (_: Exception) {
            }
            try {
                backupWriter?.flush()
                backupWriter?.close()
            } catch (_: Exception) {
            }
            writer = null
            backupWriter = null
        }
    }
}
