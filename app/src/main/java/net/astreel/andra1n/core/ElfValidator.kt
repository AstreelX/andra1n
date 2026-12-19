package net.astreel.andra1n.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Чистый валидатор ARM64 ELF-бинарников, ZIP-архивов, SHA-256 и белого списка сигнатур.
 * Не зависит от Android Context — полностью тестируется на JVM.
 */
object ElfValidator {

    // ELF64 (2) + EM_AARCH64 (183 / 0xB7)
    private const val ELF_CLASS_64 = 2
    private const val EM_AARCH64 = 183

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data object TooSmall : ValidationResult
        data object NotElf : ValidationResult
        data object AppImage : ValidationResult
        data class WrongArch(val elfClass: Int, val eMachine: Int) : ValidationResult
        data class GlibcNotSupported(val interpreter: String) : ValidationResult
    }

    fun computeSha256(file: File): String {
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

    fun validateElfArm64(file: File, displayName: String? = null): ValidationResult {
        if (file.length() < 64) {
            return ValidationResult.TooSmall
        }

        val header = ByteArray(20)
        file.inputStream().use { it.read(header) }

        val isElf = header[0] == 0x7F.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte()

        if (!isElf) {
            return ValidationResult.NotElf
        }

        // AppImage имеет валидный ELF-заголовок + магические байты "AI\x01" / "AI\x02" на смещении 8
        val hasAppImageMagic = header[8] == 'A'.code.toByte() &&
            header[9] == 'I'.code.toByte() &&
            (header[10] == 0x01.toByte() || header[10] == 0x02.toByte())
        val isAppImageName = displayName?.lowercase(Locale.US)?.endsWith(".appimage") == true
        if (hasAppImageMagic || isAppImageName) {
            return ValidationResult.AppImage
        }

        val elfClass = header[4].toInt() and 0xFF
        val eMachine = (header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)
        if (elfClass != ELF_CLASS_64 || eMachine != EM_AARCH64) {
            return ValidationResult.WrongArch(elfClass, eMachine)
        }

        // Проверяем PT_INTERP: бинарники с desktop glibc (/lib/ld-linux-aarch64.so.1) не запустятся на Android
        val interp = readElfInterpreter(file)
        if (interp != null && interp.contains("ld-linux", ignoreCase = true)) {
            return ValidationResult.GlibcNotSupported(interp)
        }

        return ValidationResult.Valid
    }

    fun isZipFile(file: File): Boolean {
        if (file.length() < 4) return false
        val magic = ByteArray(4)
        file.inputStream().use { it.read(magic) }
        return magic[0] == 'P'.code.toByte() &&
            magic[1] == 'K'.code.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
    }

    fun extractFirstElfFromZip(zipFile: File, outFile: File, tempDir: File): Boolean {
        if (outFile.exists()) outFile.delete()
        val candidate = File(tempDir, "zip_entry_probe.tmp")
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

    fun readElfInterpreter(file: File): String? {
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
     * Строгий белый список поддерживаемых бинарников: определяет тип инструмента исключительно
     * по характерным ASCII-сигнатурам внутри ELF. Неизвестные бинарники отклоняются (возвращается null).
     */
    fun detectToolType(file: File): ToolType? {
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
}
