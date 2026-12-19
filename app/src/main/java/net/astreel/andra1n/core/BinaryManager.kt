package net.astreel.andra1n.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.astreel.andra1n.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Управляет ARM64-бинарником джейлбрейка (checkra1n или palera1n):
 * - либо встроенным из jniLibs/arm64-v8a/libcheckra1n.so,
 * - либо подгруженным пользователем из памяти устройства.
 *
 * Автоматически определяет тип бинарника (checkra1n / palera1n) по имени файла и сигнатурам внутри ELF.
 * Перед запуском копирует активный бинарник в /data/local/tmp/andra1n_jb_bin с правами 0755.
 */
class BinaryManager(private val context: Context) {

    companion object {
        const val BUNDLED_LIB_NAME = "libcheckra1n.so"
        const val CUSTOM_BIN_NAME = "custom_jb_bin"
        const val LEGACY_CUSTOM_BIN_NAME = "custom_checkra1n"
        const val RUNTIME_PATH = "/data/local/tmp/andra1n_jb_bin"

        private const val PREFS_NAME = "checkra1n_prefs"
        private const val KEY_USE_CUSTOM = "use_custom_binary"
        private const val KEY_CUSTOM_DISPLAY_NAME = "custom_display_name"
        private const val KEY_CUSTOM_TOOL_TYPE = "custom_tool_type"
        private const val KEY_ACTIVE_PRESET = "active_preset_name"

        // ELF64 (2) + EM_AARCH64 (183 / 0xB7)
        private const val ELF_CLASS_64 = 2
        private const val EM_AARCH64 = 183

        // Failsafe: максимум попыток скачивания при несовпадении SHA-256
        const val MAX_HASH_ATTEMPTS = 3
        private const val HASH_RETRY_DELAY_MS = 800L
    }

    enum class ToolType(val displayName: String) {
        PRIMEPWN("primepwn"),
        A6BARKING("a6barking"),
        A6MEOWING("a6meowing"),
        GASTER("gaster"),
        CHECKRA1N("checkra1n"),
        PALERA1N("palera1n")
    }

    enum class PresetBinary(
        val toolType: ToolType,
        val fileName: String,
        val displayTitle: String,
        val downloadUrl: String,
        val sha256: String,
        val isZipArchive: Boolean = false
    ) {
        PRIMEPWN(
            toolType = ToolType.PRIMEPWN,
            fileName = "preset_primepwn",
            displayTitle = "primepwn",
            downloadUrl = "https://github.com/deeptypeflow/primepwn/releases/download/0.5/primepwn",
            sha256 = "096f21f4bd931f986898f7e083e4ceba5db2da29ec0f6943ea1c1fca28aecf17",
            isZipArchive = false
        ),
        A6BARKING(
            toolType = ToolType.A6BARKING,
            fileName = "preset_a6barking",
            displayTitle = "a6barking",
            downloadUrl = "https://github.com/deeptypeflow/a6barking/releases/download/1/a6barking",
            sha256 = "1230316e49d65542895d84698564bc397a1d76379ff7b8a232c1e2689c9285bc",
            isZipArchive = false
        ),
        GASTER(
            toolType = ToolType.GASTER,
            fileName = "preset_gaster",
            displayTitle = "gaster",
            downloadUrl = "https://github.com/deeptypeflow/gaster/releases/download/0.1/gaster",
            sha256 = "2627fe85d7340cefb0f41feb64cb7d5e26f706f331bb7219359f695293496ed7"
        ),
        CHECKRA1N(
            toolType = ToolType.CHECKRA1N,
            fileName = "preset_checkra1n",
            displayTitle = "checkra1n",
            downloadUrl = "https://assets.checkra.in/downloads/linux/cli/arm64/43019a573ab1c866fe88edb1f2dd5bb38b0caf135533ee0d6e3ed720256b89d0/checkra1n",
            sha256 = "43019a573ab1c866fe88edb1f2dd5bb38b0caf135533ee0d6e3ed720256b89d0"
        ),
        PALERA1N(
            toolType = ToolType.PALERA1N,
            fileName = "preset_palera1n",
            displayTitle = "palera1n v2.4",
            downloadUrl = "https://github.com/palera1n/palera1n/releases/download/v2.4/palera1n-linux-arm64",
            sha256 = "0ddcc3e703709f9cf9a85eb7c598f7500e2028fc4c60f3085eecb0b2bcbb138b"
        )
    }

    enum class BinarySource {
        BUNDLED,
        CUSTOM,
        NONE
    }

    data class BinaryStatus(
        val source: BinarySource,
        val toolType: ToolType,
        val shortLabel: String,
        val sourcePath: String?,
        val sizeBytes: Long,
        val hasBundled: Boolean,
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

    private fun bundledFile(): File = File(context.applicationInfo.nativeLibraryDir, BUNDLED_LIB_NAME)

    private fun presetFile(preset: PresetBinary): File = File(context.filesDir, preset.fileName)

    fun isPresetDownloaded(preset: PresetBinary): Boolean {
        val f = presetFile(preset)
        return f.exists() && f.length() > 64L
    }

    fun selectPreset(preset: PresetBinary): Boolean {
        if (!isPresetDownloaded(preset)) return false
        prefs.edit()
            .putBoolean(KEY_USE_CUSTOM, true)
            .putString(KEY_ACTIVE_PRESET, preset.name)
            .putString(KEY_CUSTOM_DISPLAY_NAME, preset.displayTitle)
            .putString(KEY_CUSTOM_TOOL_TYPE, preset.toolType.name)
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
        val bundled = bundledFile()
        val hasBundled = bundled.exists() && bundled.length() > 0L
        val preferCustom = prefs.getBoolean(KEY_USE_CUSTOM, false)

        val activePresetName = prefs.getString(KEY_ACTIVE_PRESET, null)
        val activePreset = activePresetName?.let { name ->
            PresetBinary.entries.firstOrNull { it.name == name }
        }
        if (preferCustom && activePreset != null && isPresetDownloaded(activePreset)) {
            val f = presetFile(activePreset)
            return BinaryStatus(
                source = BinarySource.CUSTOM,
                toolType = activePreset.toolType,
                shortLabel = activePreset.displayTitle,
                sourcePath = f.absolutePath,
                sizeBytes = f.length(),
                hasBundled = hasBundled,
                hasCustom = true,
                activePreset = activePreset
            )
        }

        val custom = customFile()
        val hasCustom = custom.exists() && custom.length() > 0L

        return when {
            (preferCustom && hasCustom) || (!hasBundled && hasCustom) -> {
                val savedType = prefs.getString(KEY_CUSTOM_TOOL_TYPE, null)
                val toolType = when (savedType) {
                    ToolType.PRIMEPWN.name -> ToolType.PRIMEPWN
                    ToolType.A6BARKING.name -> ToolType.A6BARKING
                    ToolType.A6MEOWING.name -> ToolType.A6MEOWING
                    ToolType.GASTER.name -> ToolType.GASTER
                    ToolType.CHECKRA1N.name -> ToolType.CHECKRA1N
                    ToolType.PALERA1N.name -> ToolType.PALERA1N
                    else -> {
                        detectToolType(custom)?.also {
                            prefs.edit().putString(KEY_CUSTOM_TOOL_TYPE, it.name).apply()
                        }
                    }
                }
                if (toolType != null) {
                    BinaryStatus(
                        source = BinarySource.CUSTOM,
                        toolType = toolType,
                        shortLabel = "Загружено (${toolType.displayName})",
                        sourcePath = custom.absolutePath,
                        sizeBytes = custom.length(),
                        hasBundled = hasBundled,
                        hasCustom = true,
                        activePreset = null
                    )
                } else if (hasBundled) {
                    BinaryStatus(
                        source = BinarySource.BUNDLED,
                        toolType = ToolType.CHECKRA1N,
                        shortLabel = "Встроенный (checkra1n)",
                        sourcePath = bundled.absolutePath,
                        sizeBytes = bundled.length(),
                        hasBundled = true,
                        hasCustom = false
                    )
                } else {
                    BinaryStatus(
                        source = BinarySource.NONE,
                        toolType = ToolType.CHECKRA1N,
                        shortLabel = "Не загружен",
                        sourcePath = null,
                        sizeBytes = 0L,
                        hasBundled = false,
                        hasCustom = false
                    )
                }
            }
            hasBundled -> BinaryStatus(
                source = BinarySource.BUNDLED,
                toolType = ToolType.CHECKRA1N,
                shortLabel = "Встроенный (checkra1n)",
                sourcePath = bundled.absolutePath,
                sizeBytes = bundled.length(),
                hasBundled = true,
                hasCustom = hasCustom
            )
            else -> BinaryStatus(
                source = BinarySource.NONE,
                toolType = ToolType.CHECKRA1N,
                shortLabel = "Не загружен",
                sourcePath = null,
                sizeBytes = 0L,
                hasBundled = false,
                hasCustom = false
            )
        }
    }

    fun switchToBundled(): Boolean {
        if (!bundledFile().exists()) return false
        prefs.edit()
            .putBoolean(KEY_USE_CUSTOM, false)
            .remove(KEY_ACTIVE_PRESET)
            .apply()
        return true
    }

    /**
     * Скачивает ARM64-бинарник из официального/заданного URL с поддержкой HTTP-редиректов
     * и проверкой SHA-256. При несовпадении хеша перекачивает до MAX_HASH_ATTEMPTS раз.
     */
    suspend fun downloadPreset(
        preset: PresetBinary,
        onProgress: (percent: Int) -> Unit,
        onHashRetry: ((attempt: Int, maxAttempts: Int, actualSha256: String) -> Unit)? = null
    ): ImportResult = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "download_${preset.fileName}.tmp")
        val extracted = File(context.cacheDir, "extracted_${preset.fileName}.tmp")
        try {
            for (attempt in 1..MAX_HASH_ATTEMPTS) {
                if (tmp.exists()) tmp.delete()
                if (extracted.exists()) extracted.delete()

                var currentUrl = preset.downloadUrl
                var conn: HttpURLConnection? = null
                var redirects = 0
                while (redirects < 6) {
                    val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15_000
                        readTimeout = 60_000
                        setRequestProperty("User-Agent", "andra1n/1.3")
                        setRequestProperty("Accept", "application/octet-stream, */*")
                    }
                    val code = c.responseCode
                    if (code in 301..308 && code != 304) {
                        val location = c.getHeaderField("Location")
                        c.disconnect()
                        if (location.isNullOrBlank()) {
                            return@withContext ImportResult(
                                false,
                                message = context.getString(R.string.bin_err_download_http, code)
                            )
                        }
                        currentUrl = URL(URL(currentUrl), location).toString()
                        redirects++
                    } else {
                        conn = c
                        break
                    }
                }

                val activeConn = conn
                    ?: return@withContext ImportResult(
                        false,
                        message = context.getString(R.string.bin_err_download_generic, "Too many redirects")
                    )

                try {
                    val code = activeConn.responseCode
                    if (code != HttpURLConnection.HTTP_OK) {
                        return@withContext ImportResult(
                            false,
                            message = context.getString(R.string.bin_err_download_http, code)
                        )
                    }

                    val totalBytes = activeConn.contentLengthLong
                    var downloaded = 0L
                    var lastPct = -1

                    activeConn.inputStream.use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    activeConn.disconnect()
                }

                val binaryTmp = if (preset.isZipArchive || isZipFile(tmp)) {
                    val ok = extractFirstElfFromZip(tmp, extracted)
                    tmp.delete()
                    if (!ok) {
                        extracted.delete()
                        return@withContext ImportResult(false, message = context.getString(R.string.bin_err_zip_no_elf))
                    }
                    extracted
                } else {
                    tmp
                }

                val actualSha256 = computeSha256(binaryTmp)
                if (!actualSha256.equals(preset.sha256, ignoreCase = true)) {
                    binaryTmp.delete()
                    if (attempt < MAX_HASH_ATTEMPTS) {
                        onHashRetry?.invoke(attempt, MAX_HASH_ATTEMPTS, actualSha256)
                        onProgress(0)
                        delay(HASH_RETRY_DELAY_MS)
                        continue
                    }
                    return@withContext ImportResult(
                        false,
                        message = context.getString(
                            R.string.bin_err_hash_mismatch,
                            preset.displayTitle,
                            MAX_HASH_ATTEMPTS
                        )
                    )
                }

                val validationError = validateElfArm64(binaryTmp, preset.displayTitle)
                if (validationError != null) {
                    binaryTmp.delete()
                    return@withContext ImportResult(false, message = validationError)
                }

                val dest = presetFile(preset)
                if (dest.exists()) dest.delete()
                if (!binaryTmp.renameTo(dest)) {
                    binaryTmp.copyTo(dest, overwrite = true)
                    binaryTmp.delete()
                }
                dest.setExecutable(true, false)

                prefs.edit()
                    .putBoolean(KEY_USE_CUSTOM, true)
                    .putString(KEY_ACTIVE_PRESET, preset.name)
                    .putString(KEY_CUSTOM_DISPLAY_NAME, preset.displayTitle)
                    .putString(KEY_CUSTOM_TOOL_TYPE, preset.toolType.name)
                    .apply()

                return@withContext ImportResult(
                    success = true,
                    toolType = preset.toolType,
                    message = context.getString(
                        R.string.bin_import_ok,
                        preset.displayTitle,
                        (dest.length() / 1024).toInt()
                    )
                )
            }

            ImportResult(
                false,
                message = context.getString(
                    R.string.bin_err_hash_mismatch,
                    preset.displayTitle,
                    MAX_HASH_ATTEMPTS
                )
            )
        } catch (e: Exception) {
            tmp.delete()
            extracted.delete()
            ImportResult(
                false,
                message = context.getString(R.string.bin_err_download_generic, e.message ?: "network error")
            )
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun validateElfArm64(file: File, displayName: String?): String? {
        if (file.length() < 64) {
            return context.getString(R.string.bin_err_small)
        }

        val header = ByteArray(20)
        file.inputStream().use { it.read(header) }

        val isElf = header[0] == 0x7F.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte()

        if (!isElf) {
            return context.getString(R.string.bin_err_not_elf)
        }

        // AppImage имеет валидный ELF-заголовок + магические байты "AI\x01" / "AI\x02" на смещении 8
        val hasAppImageMagic = header[8] == 'A'.code.toByte() &&
            header[9] == 'I'.code.toByte() &&
            (header[10] == 0x01.toByte() || header[10] == 0x02.toByte())
        val isAppImageName = displayName?.lowercase(Locale.US)?.endsWith(".appimage") == true
        if (hasAppImageMagic || isAppImageName) {
            return context.getString(R.string.bin_err_appimage)
        }

        val elfClass = header[4].toInt() and 0xFF
        val eMachine = (header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)
        if (elfClass != ELF_CLASS_64 || eMachine != EM_AARCH64) {
            return context.getString(R.string.bin_err_wrong_arch, elfClass, eMachine)
        }

        // Проверяем PT_INTERP: бинарники с desktop glibc (/lib/ld-linux-aarch64.so.1) не запустятся на Android
        val interp = readElfInterpreter(file)
        if (interp != null && interp.contains("ld-linux", ignoreCase = true)) {
            return context.getString(R.string.bin_err_glibc, interp)
        }

        return null
    }

    private fun isZipFile(file: File): Boolean {
        if (file.length() < 4) return false
        val magic = ByteArray(4)
        file.inputStream().use { it.read(magic) }
        return magic[0] == 'P'.code.toByte() &&
            magic[1] == 'K'.code.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
    }

    private fun extractFirstElfFromZip(zipFile: File, outFile: File): Boolean {
        if (outFile.exists()) outFile.delete()
        val candidate = File(context.cacheDir, "zip_entry_probe.tmp")
        try {
            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    FileOutputStream(candidate).use { fos ->
                        zis.copyTo(fos)
                    }
                    if (candidate.length() >= 64) {
                        val hdr = ByteArray(4)
                        candidate.inputStream().use { it.read(hdr) }
                        val isElf = hdr[0] == 0x7F.toByte() &&
                            hdr[1] == 'E'.code.toByte() &&
                            hdr[2] == 'L'.code.toByte() &&
                            hdr[3] == 'F'.code.toByte()
                        if (isElf) {
                            if (!candidate.renameTo(outFile)) {
                                candidate.copyTo(outFile, overwrite = true)
                                candidate.delete()
                            }
                            return true
                        }
                    }
                    candidate.delete()
                }
            }
            return false
        } catch (_: Exception) {
            candidate.delete()
            return false
        }
    }

    private fun readElfInterpreter(file: File): String? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 64) return null
                val hdr = ByteArray(64)
                raf.readFully(hdr)
                fun u16(off: Int): Int = (hdr[off].toInt() and 0xFF) or ((hdr[off + 1].toInt() and 0xFF) shl 8)
                fun u64(off: Int): Long {
                    var v = 0L
                    for (i in 0..7) {
                        v = v or ((hdr[off + i].toLong() and 0xFFL) shl (i * 8))
                    }
                    return v
                }
                val phoff = u64(32)
                val phentsize = u16(54)
                val phnum = u16(56)
                if (phentsize < 56 || phnum <= 0 || phnum > 64) return null

                val ph = ByteArray(56)
                for (i in 0 until phnum) {
                    val pos = phoff + i.toLong() * phentsize.toLong()
                    if (pos + 56 > raf.length()) break
                    raf.seek(pos)
                    raf.readFully(ph)
                    val pType = (ph[0].toInt() and 0xFF) or
                        ((ph[1].toInt() and 0xFF) shl 8) or
                        ((ph[2].toInt() and 0xFF) shl 16) or
                        ((ph[3].toInt() and 0xFF) shl 24)
                    if (pType == 3) { // PT_INTERP
                        var pOffset = 0L
                        var pFilesz = 0L
                        for (b in 0..7) {
                            pOffset = pOffset or ((ph[8 + b].toLong() and 0xFFL) shl (b * 8))
                            pFilesz = pFilesz or ((ph[32 + b].toLong() and 0xFFL) shl (b * 8))
                        }
                        if (pFilesz in 1..256 && pOffset + pFilesz <= raf.length()) {
                            val buf = ByteArray(pFilesz.toInt())
                            raf.seek(pOffset)
                            raf.readFully(buf)
                            return String(buf, Charsets.US_ASCII).trimEnd('\u0000').trim()
                        }
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Импортирует бинарник из памяти устройства, валидирует ELF64 AArch64 и определяет checkra1n / palera1n.
     */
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

            val binaryTmp = if (isZipFile(tmp)) {
                val extracted = File(context.cacheDir, "import_jb_extracted.tmp")
                val ok = extractFirstElfFromZip(tmp, extracted)
                tmp.delete()
                if (!ok) {
                    extracted.delete()
                    return@withContext ImportResult(false, message = context.getString(R.string.bin_err_zip_no_elf))
                }
                extracted
            } else {
                tmp
            }

            val validationError = validateElfArm64(binaryTmp, displayName)
            if (validationError != null) {
                binaryTmp.delete()
                return@withContext ImportResult(false, message = validationError)
            }

            val detectedType = detectToolType(binaryTmp)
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

            // Удаляем старый legacy-файл, чтобы не занимал место
            val legacy = File(context.filesDir, LEGACY_CUSTOM_BIN_NAME)
            if (legacy.exists() && legacy.absolutePath != dest.absolutePath) {
                legacy.delete()
            }

            prefs.edit()
                .putBoolean(KEY_USE_CUSTOM, true)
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

    /**
     * Строгий белый список поддерживаемых бинарников: определяет тип инструмента исключительно
     * по характерным ASCII-сигнатурам внутри ELF. Неизвестные бинарники отклоняются (возвращается null),
     * чтобы не запускать неподдерживаемую утилиту под видом другого инструмента.
     */
    private fun detectToolType(file: File): ToolType? {
        return try {
            val bytes = file.readBytes()
            val text = String(bytes, Charsets.ISO_8859_1)
            when {
                text.contains("primepwn", ignoreCase = true) ||
                    text.contains("steaks4uce", ignoreCase = true) ||
                    (text.contains("limera1n", ignoreCase = true) && text.contains("s5l8930", ignoreCase = true)) -> {
                    ToolType.PRIMEPWN
                }
                // a6barking содержит упоминание a6meowing в копирайте, поэтому проверяем его раньше оригинала
                text.contains("a6barking", ignoreCase = true) ||
                    text.contains("checkm8_a6bark", ignoreCase = true) ||
                    text.contains("DFU bark", ignoreCase = true) -> {
                    ToolType.A6BARKING
                }
                text.contains("a6meowing", ignoreCase = true) ||
                    (text.contains("s5l8950", ignoreCase = true) && text.contains("checkm8", ignoreCase = true)) -> {
                    ToolType.A6MEOWING
                }
                text.contains("gaster_checkm8", ignoreCase = true) ||
                    text.contains("Now you can boot untrusted images.", ignoreCase = true) ||
                    text.contains("PWND:[checkm8]", ignoreCase = true) -> {
                    ToolType.GASTER
                }
                text.contains("palera1n", ignoreCase = true) ||
                    text.contains("create-fakefs", ignoreCase = true) ||
                    (text.contains("force-revert", ignoreCase = true) && text.contains("rootless", ignoreCase = true)) -> {
                    ToolType.PALERA1N
                }
                text.contains("checkra1n", ignoreCase = true) ||
                    text.contains("ra1nmux", ignoreCase = true) ||
                    (text.contains("PongoOS", ignoreCase = true) && text.contains("checkm8", ignoreCase = true)) -> {
                    ToolType.CHECKRA1N
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Подготавливает бинарник в /data/local/tmp с правами на исполнение под root.
     */
    suspend fun prepareForExecution(): Pair<String?, String> = withContext(Dispatchers.IO) {
        val status = getStatus()
        val src = status.sourcePath
            ?: return@withContext Pair(null, "Бинарник не найден. Загрузите ARM64 бинарник checkra1n или palera1n.")

        val escapedSrc = src.replace("'", "'\\''")
        val tmpRuntime = "${RUNTIME_PATH}.new"
        // Атомарная замена через mv предотвращает ETXTBSY (Text file busy) при перезапуске
        val cmd = "rm -f '$tmpRuntime' && cp -f '$escapedSrc' '$tmpRuntime' && chmod 755 '$tmpRuntime' && mv -f '$tmpRuntime' '$RUNTIME_PATH'"
        val res = RootShell.exec(cmd)
        if (!res.isSuccess) {
            if (status.source == BinarySource.BUNDLED) {
                return@withContext Pair(src, "Предупреждение: cp в /data/local/tmp не удался (${res.output}), запуск напрямую")
            }
            return@withContext Pair(null, "Не удалось подготовить бинарник в $RUNTIME_PATH: ${res.output}")
        }

        Pair(RUNTIME_PATH, "Бинарник готов: ${status.shortLabel}")
    }
}
