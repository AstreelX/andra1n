package net.astreel.andra1n.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Резервная копия текущего лога и обнаружение аварийного завершения прошлого запуска.
 * Копия пишется в filesDir/logs/current_session.log и переживает падение.
 */
object CrashRecovery {

    private const val PREFS_NAME = "andra1n_crash_prefs"
    private const val KEY_CRASH = "crash_pending"
    private const val KEY_PENDING_FILE = "pending_crash_file"
    private const val CURRENT_LOG_NAME = "current_session.log"
    private const val MAX_KEPT_CRASH_FILES = 5

    fun currentSessionLogFile(context: Context): File =
        File(File(context.filesDir, "logs"), CURRENT_LOG_NAME)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun markCrashPendingSync(context: Context) {
        try {
            prefs(context).edit()
                .putBoolean(KEY_CRASH, true)
                .commit()
        } catch (_: Exception) {
        }
    }

    /**
     * Вызывать ДО DiagnosticLogger.init(), пока current_session.log ещё содержит прошлый лог.
     * Возвращает сохранённую копию аварийного лога или null, если прошлый запуск был чистым.
     */
    fun consumePendingCrash(context: Context): File? {
        val p = prefs(context)
        val wasCrash = p.getBoolean(KEY_CRASH, false)
        p.edit().putBoolean(KEY_CRASH, false).apply()
        if (!wasCrash) return null

        val current = currentSessionLogFile(context)
        if (!current.exists() || current.length() == 0L) return null

        val dir = File(context.filesDir, "logs")
        if (!dir.exists()) dir.mkdirs()
        cleanupOldCrashFiles(dir)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dest = File(dir, "andra1n_crash_$stamp.txt")
        return try {
            current.copyTo(dest, overwrite = true)
            p.edit().putString(KEY_PENDING_FILE, dest.absolutePath).apply()
            dest
        } catch (_: Exception) {
            null
        }
    }

    fun getPendingCrashFile(context: Context): File? {
        val path = prefs(context).getString(KEY_PENDING_FILE, null) ?: return null
        val file = File(path)
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun clearPendingFile(context: Context) {
        prefs(context).edit().remove(KEY_PENDING_FILE).apply()
    }

    private fun cleanupOldCrashFiles(dir: File) {
        try {
            val files = dir.listFiles { f -> f.isFile && f.name.startsWith("andra1n_crash_") && f.name.endsWith(".txt") }
                ?.sortedBy { it.name } ?: return
            if (files.size >= MAX_KEPT_CRASH_FILES) {
                files.take(files.size - MAX_KEPT_CRASH_FILES + 1).forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Сохраняет файл в Download/andra1n (Android 10+) или в Android/data/.../files/logs.
     * Возвращает человекочитаемый путь или null при ошибке.
     */
    fun saveToUserStorage(context: Context, file: File): String? {
        if (!file.exists()) return null
        val name = file.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var uri: Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/andra1n")
                }
                uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    val os = context.contentResolver.openOutputStream(uri, "wa")
                    if (os != null) {
                        os.use { out -> file.inputStream().use { it.copyTo(out) } }
                        return "Download/andra1n/$name"
                    }
                }
            } catch (_: Exception) {
                // fallback ниже, не оставляем пустой файл в MediaStore
            }
            if (uri != null) {
                try {
                    context.contentResolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
            }
        }
        return try {
            val dir = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, name)
            file.copyTo(dest, overwrite = true)
            dest.absolutePath
        } catch (_: Exception) {
            null
        }
    }
}
