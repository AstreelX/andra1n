package net.astreel.andra1n.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.astreel.andra1n.R
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Управляет хранилищем ARM64-бинарников (пресеты и локальный импорт),
 * сохраняет активный выбор в SharedPreferences и атомарно готовит исполняемый файл
 * в /data/local/tmp/andra1n_jb_bin (0755).
 */
class BinaryManager(private val context: Context) {

    companion object {
        const val CUSTOM_BIN_NAME = "custom_jb_bin"
        const val LEGACY_CUSTOM_BIN_NAME = "custom_checkra1n"
        const val RUNTIME_PATH = "/data/local/tmp/andra1n_jb_bin"
        const val MAX_HASH_ATTEMPTS = PresetDownloader.MAX_HASH_ATTEMPTS

        private const val PREFS_NAME = "checkra1n_prefs"
        private const val KEY_CUSTOM_DISPLAY_NAME = "custom_display_name"
        private const val KEY_CUSTOM_TOOL_TYPE = "custom_tool_type"
        private const val KEY_ACTIVE_PRESET = "active_preset_name"

        private data class CachedHash(val size: Long, val lastModified: Long, val sha256: String)

        private val presetHashCache = ConcurrentHashMap<String, CachedHash>()
    }

    enum class BinarySource {
        CUSTOM,
        NONE
    }

    data class BinaryStatus(
        val source: BinarySource,
        val toolType: ToolType,
        val shortLabel: String,
        val sourcePath: String?,
        val sizeBytes: Long,
        val hasCustom: Boolean,
        val activePreset: PresetBinary? = null
    ) {
        val isReady: Boolean get() = source != BinarySource.NONE && sourcePath != null
    }

    data class ImportResult(
        val success: Boolean,
        val toolType: ToolType = ToolType.CHECKRA1N,
        val message: String
    )

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val downloader = PresetDownloader(context.cacheDir)

    private fun presetFile(preset: PresetBinary): File = File(context.filesDir, preset.fileName)

    private fun actualSha256(file: File): String? {
        val key = file.absolutePath
        val size = file.length()
        val lastModified = file.lastModified()
        val cached = presetHashCache[key]
        if (cached != null && cached.size == size && cached.lastModified == lastModified) {
            return cached.sha256
        }
        val sha = runCatching { ElfValidator.computeSha256(file) }.getOrNull()
        if (sha == null) {
            presetHashCache.remove(key)
            return null
        }
        if (file.length() == size && file.lastModified() == lastModified) {
            presetHashCache[key] = CachedHash(size, lastModified, sha)
        } else {
            presetHashCache.remove(key)
        }
        return sha
    }

    fun isPresetDownloaded(preset: PresetBinary): Boolean {
        val f = presetFile(preset)
        if (!f.exists() || f.length() <= 64L) return false
        return actualSha256(f)?.equals(preset.sha256, ignoreCase = true) == true
    }

    fun selectPreset(preset: PresetBinary): Boolean {
        if (!isPresetDownloaded(preset)) return false
        prefs.edit()
            .putString(KEY_ACTIVE_PRESET, preset.name)
            .putString(KEY_CUSTOM_DISPLAY_NAME, preset.displayTitle)
            .apply()
        return true
    }

    private fun customFile(): File {
        val primary = File(context.filesDir, CUSTOM_BIN_NAME)
        if (primary.exists() && primary.length() > 0L) return primary
        // Поддержка уже загруженного файла из предыдущих версий приложения
        val legacy = File(context.filesDir, LEGACY_CUSTOM_BIN_NAME)
        if (legacy.exists() && legacy.length() > 0L) return legacy
        return primary
    }

    fun getStatus(): BinaryStatus {
        val activePresetName = prefs.getString(KEY_ACTIVE_PRESET, null)
        val activePreset = activePresetName?.let { name ->
            PresetBinary.entries.firstOrNull { it.name == name }
        }
        if (activePreset != null) {
            if (isPresetDownloaded(activePreset)) {
                val f = presetFile(activePreset)
                return BinaryStatus(
                    source = BinarySource.CUSTOM,
                    toolType = activePreset.toolType,
                    shortLabel = activePreset.displayTitle,
                    sourcePath = f.absolutePath,
                    sizeBytes = f.length(),
                    hasCustom = true,
                    activePreset = activePreset
                )
            }
            return BinaryStatus(
                source = BinarySource.NONE,
                toolType = activePreset.toolType,
                shortLabel = "none",
                sourcePath = null,
                sizeBytes = 0L,
                hasCustom = false
            )
        }

        val custom = customFile()
        val hasCustom = custom.exists() && custom.length() > 0L

        if (hasCustom) {
            val savedType = prefs.getString(KEY_CUSTOM_TOOL_TYPE, null)
            val toolType = ToolType.entries.firstOrNull { it.name == savedType }
                ?: ElfValidator.detectToolType(custom)?.also {
                    prefs.edit().putString(KEY_CUSTOM_TOOL_TYPE, it.name).apply()
                }
            if (toolType != null) {
                return BinaryStatus(
                    source = BinarySource.CUSTOM,
                    toolType = toolType,
                    shortLabel = toolType.displayName,
                    sourcePath = custom.absolutePath,
                    sizeBytes = custom.length(),
                    hasCustom = true,
                    activePreset = null
                )
            }
        }

        return BinaryStatus(
            source = BinarySource.NONE,
            toolType = ToolType.CHECKRA1N,
            shortLabel = "none",
            sourcePath = null,
            sizeBytes = 0L,
            hasCustom = false
        )
    }

    suspend fun downloadPreset(
        preset: PresetBinary,
        onProgress: (percent: Int) -> Unit,
        onHashRetry: ((attempt: Int, maxAttempts: Int, actualSha256: String) -> Unit)? = null
    ): ImportResult {
        val dest = presetFile(preset)
        return when (val result = downloader.download(preset, dest, onProgress, onHashRetry)) {
            is PresetDownloader.DownloadResult.Success -> {
                val downloaded = result.file
                presetHashCache[downloaded.absolutePath] = CachedHash(
                    downloaded.length(),
                    downloaded.lastModified(),
                    preset.sha256
                )
                prefs.edit()
                    .putString(KEY_ACTIVE_PRESET, preset.name)
                    .putString(KEY_CUSTOM_DISPLAY_NAME, preset.displayTitle)
                    .apply()
                ImportResult(
                    success = true,
                    toolType = preset.toolType,
                    message = context.getString(
                        R.string.bin_import_ok,
                        preset.displayTitle,
                        (result.file.length() / 1024).toInt()
                    )
                )
            }
            is PresetDownloader.DownloadResult.HttpError ->
                ImportResult(false, message = context.getString(R.string.bin_err_download_http, result.code))
            PresetDownloader.DownloadResult.ZipNoElf ->
                ImportResult(false, message = context.getString(R.string.bin_err_zip_no_elf))
            is PresetDownloader.DownloadResult.HashMismatch ->
                ImportResult(
                    false,
                    message = context.getString(R.string.bin_err_hash_mismatch, preset.displayTitle, result.attempts)
                )
            is PresetDownloader.DownloadResult.ValidationFailed ->
                ImportResult(false, message = formatValidationError(result.result))
            is PresetDownloader.DownloadResult.NetworkError ->
                ImportResult(false, message = context.getString(R.string.bin_err_download_generic, result.reason))
        }
    }

    suspend fun importFromUri(uri: Uri, displayName: String?): ImportResult = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "import_jb_bin.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult(false, message = context.getString(R.string.bin_err_open))

            input.use { src ->
                FileOutputStream(tmp).use { dst ->
                    src.copyTo(dst)
                }
            }

            val binaryTmp = if (ElfValidator.isZipFile(tmp)) {
                val extracted = File(context.cacheDir, "import_jb_extracted.tmp")
                val ok = ElfValidator.extractFirstElfFromZip(tmp, extracted, context.cacheDir)
                tmp.delete()
                if (!ok) {
                    extracted.delete()
                    return@withContext ImportResult(false, message = context.getString(R.string.bin_err_zip_no_elf))
                }
                extracted
            } else {
                tmp
            }

            val validation = ElfValidator.validateElfArm64(binaryTmp, displayName)
            if (validation != ElfValidator.ValidationResult.Valid) {
                binaryTmp.delete()
                return@withContext ImportResult(false, message = formatValidationError(validation))
            }

            val detectedType = ElfValidator.detectToolType(binaryTmp)
            if (detectedType == null) {
                binaryTmp.delete()
                return@withContext ImportResult(false, message = context.getString(R.string.bin_err_unsupported))
            }

            val dest = File(context.filesDir, CUSTOM_BIN_NAME)
            if (dest.exists()) dest.delete()
            if (!binaryTmp.renameTo(dest)) {
                binaryTmp.copyTo(dest, overwrite = true)
                binaryTmp.delete()
            }
            dest.setExecutable(true, false)

            val legacy = File(context.filesDir, LEGACY_CUSTOM_BIN_NAME)
            if (legacy.exists() && legacy.absolutePath != dest.absolutePath) {
                legacy.delete()
            }

            prefs.edit()
                .remove(KEY_ACTIVE_PRESET)
                .putString(KEY_CUSTOM_DISPLAY_NAME, displayName ?: detectedType.displayName)
                .putString(KEY_CUSTOM_TOOL_TYPE, detectedType.name)
                .apply()

            ImportResult(
                success = true,
                toolType = detectedType,
                message = context.getString(R.string.bin_import_ok, detectedType.displayName, (dest.length() / 1024).toInt())
            )
        } catch (e: Exception) {
            tmp.delete()
            ImportResult(false, message = context.getString(R.string.bin_err_import, e.message ?: "unknown"))
        }
    }

    suspend fun prepareForExecution(): Pair<String?, String> = withContext(Dispatchers.IO) {
        val status = getStatus()
        val src = status.sourcePath
            ?: return@withContext Pair(null, "Binary not found. Select or download an ARM64 binary first.")

        val escapedSrc = src.replace("'", "'\\''")
        val tmpRuntime = "${RUNTIME_PATH}.new"
        // Атомарная замена через mv предотвращает ETXTBSY (Text file busy) при перезапуске
        val cmd = "rm -f '$tmpRuntime' && cp -f '$escapedSrc' '$tmpRuntime' && chmod 755 '$tmpRuntime' && mv -f '$tmpRuntime' '$RUNTIME_PATH'"
        val res = RootShell.exec(cmd)
        if (!res.isSuccess) {
            return@withContext Pair(null, "Failed to stage binary at $RUNTIME_PATH: ${res.output}")
        }

        Pair(RUNTIME_PATH, "Binary ready: ${status.shortLabel}")
    }

    private fun formatValidationError(result: ElfValidator.ValidationResult): String = when (result) {
        ElfValidator.ValidationResult.Valid -> ""
        ElfValidator.ValidationResult.TooSmall -> context.getString(R.string.bin_err_small)
        ElfValidator.ValidationResult.NotElf -> context.getString(R.string.bin_err_not_elf)
        ElfValidator.ValidationResult.AppImage -> context.getString(R.string.bin_err_appimage)
        is ElfValidator.ValidationResult.WrongArch ->
            context.getString(R.string.bin_err_wrong_arch, result.elfClass, result.eMachine)
        is ElfValidator.ValidationResult.GlibcNotSupported ->
            context.getString(R.string.bin_err_glibc, result.interpreter)
    }
}
