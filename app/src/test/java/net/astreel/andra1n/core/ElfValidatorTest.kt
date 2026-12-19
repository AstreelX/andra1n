package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ElfValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildSyntheticElf64(
        elfClass: Int = 2,
        eMachine: Int = 183,
        appImageMagic: Boolean = false,
        interpreter: String? = null,
        payloadAscii: String = ""
    ): ByteArray {
        val phOffset = 64
        val phSize = 56
        val hasInterp = interpreter != null
        val interpBytes = interpreter?.toByteArray(Charsets.US_ASCII)?.plus(0.toByte()) ?: ByteArray(0)
        val interpOffset = phOffset + if (hasInterp) phSize else 0
        val payloadBytes = payloadAscii.toByteArray(Charsets.ISO_8859_1)
        val totalSize = maxOf(64, interpOffset + interpBytes.size + payloadBytes.size)
        val buf = ByteArray(totalSize)

        // ELF magic
        buf[0] = 0x7F
        buf[1] = 'E'.code.toByte()
        buf[2] = 'L'.code.toByte()
        buf[3] = 'F'.code.toByte()
        buf[4] = elfClass.toByte()
        buf[5] = 1 // little endian
        if (appImageMagic) {
            buf[8] = 'A'.code.toByte()
            buf[9] = 'I'.code.toByte()
            buf[10] = 0x02
        }
        // e_machine at offset 18 (uint16 LE)
        buf[18] = (eMachine and 0xFF).toByte()
        buf[19] = ((eMachine shr 8) and 0xFF).toByte()

        if (hasInterp) {
            // e_phoff at 32 (uint64 LE)
            writeU64LE(buf, 32, phOffset.toLong())
            // e_phentsize at 54, e_phnum at 56
            writeU16LE(buf, 54, phSize)
            writeU16LE(buf, 56, 1)

            // PT_INTERP (p_type = 3)
            buf[phOffset] = 3
            writeU64LE(buf, phOffset + 8, interpOffset.toLong())
            writeU64LE(buf, phOffset + 32, interpBytes.size.toLong())
            System.arraycopy(interpBytes, 0, buf, interpOffset, interpBytes.size)
        }

        if (payloadBytes.isNotEmpty()) {
            System.arraycopy(payloadBytes, 0, buf, interpOffset + interpBytes.size, payloadBytes.size)
        }
        return buf
    }

    private fun writeU16LE(buf: ByteArray, off: Int, value: Int) {
        buf[off] = (value and 0xFF).toByte()
        buf[off + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun writeU64LE(buf: ByteArray, off: Int, value: Long) {
        for (i in 0..7) {
            buf[off + i] = ((value shr (i * 8)) and 0xFFL).toByte()
        }
    }

    @Test
    fun `accepts static ARM64 ELF and Bionic ARM64 ELF`() {
        val staticElf = tempFolder.newFile("palera1n").apply {
            writeBytes(buildSyntheticElf64(payloadAscii = "palera1n --create-fakefs"))
        }
        assertEquals(ElfValidator.ValidationResult.Valid, ElfValidator.validateElfArm64(staticElf))
        assertEquals(ToolType.PALERA1N, ElfValidator.detectToolType(staticElf))

        val bionicElf = tempFolder.newFile("gaster").apply {
            writeBytes(
                buildSyntheticElf64(
                    interpreter = "/system/bin/linker64",
                    payloadAscii = "Now you can boot untrusted images."
                )
            )
        }
        assertEquals(ElfValidator.ValidationResult.Valid, ElfValidator.validateElfArm64(bionicElf))
        assertEquals("/system/bin/linker64", ElfValidator.readElfInterpreter(bionicElf))
        assertEquals(ToolType.GASTER, ElfValidator.detectToolType(bionicElf))
    }

    @Test
    fun `rejects desktop glibc ARM64 ELF`() {
        val glibcElf = tempFolder.newFile("glibc_bin").apply {
            writeBytes(buildSyntheticElf64(interpreter = "/lib/ld-linux-aarch64.so.1"))
        }
        val res = ElfValidator.validateElfArm64(glibcElf)
        assertEquals(
            ElfValidator.ValidationResult.GlibcNotSupported("/lib/ld-linux-aarch64.so.1"),
            res
        )
    }

    @Test
    fun `rejects AppImage by magic or filename`() {
        val byMagic = tempFolder.newFile("tool_bin").apply {
            writeBytes(buildSyntheticElf64(appImageMagic = true))
        }
        assertEquals(ElfValidator.ValidationResult.AppImage, ElfValidator.validateElfArm64(byMagic))

        val byName = tempFolder.newFile("tool_plain").apply {
            writeBytes(buildSyntheticElf64())
        }
        assertEquals(
            ElfValidator.ValidationResult.AppImage,
            ElfValidator.validateElfArm64(byName, "something.AppImage")
        )
    }

    @Test
    fun `rejects wrong architecture, non-ELF, and tiny files`() {
        val tiny = tempFolder.newFile("tiny").apply { writeBytes(ByteArray(16)) }
        assertEquals(ElfValidator.ValidationResult.TooSmall, ElfValidator.validateElfArm64(tiny))

        val text = tempFolder.newFile("readme.txt").apply { writeText("hello world ".repeat(10)) }
        assertEquals(ElfValidator.ValidationResult.NotElf, ElfValidator.validateElfArm64(text))

        val x86 = tempFolder.newFile("x86_64_bin").apply {
            writeBytes(buildSyntheticElf64(elfClass = 2, eMachine = 62))
        }
        assertEquals(ElfValidator.ValidationResult.WrongArch(2, 62), ElfValidator.validateElfArm64(x86))
    }

    @Test
    fun `detectToolType distinguishes a6barking from a6meowing and rejects unknown binaries`() {
        val a6bark = tempFolder.newFile("a6barking").apply {
            writeBytes(buildSyntheticElf64(payloadAscii = "a6barking based on a6meowing"))
        }
        assertEquals(ToolType.A6BARKING, ElfValidator.detectToolType(a6bark))

        val a6meow = tempFolder.newFile("a6meowing").apply {
            writeBytes(buildSyntheticElf64(payloadAscii = "a6meowing checkm8 s5l8950"))
        }
        assertEquals(ToolType.A6MEOWING, ElfValidator.detectToolType(a6meow))

        val unknown = tempFolder.newFile("busybox").apply {
            writeBytes(buildSyntheticElf64(payloadAscii = "random utility without signature"))
        }
        assertNull(ElfValidator.detectToolType(unknown))
    }

    @Test
    fun `extracts first ELF from ZIP archive and computes SHA-256`() {
        val elfBytes = buildSyntheticElf64(payloadAscii = "primepwn")
        val zipFile = tempFolder.newFile("primepwn.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("README.txt"))
            zos.write("docs".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("bin/primepwn"))
            zos.write(elfBytes)
            zos.closeEntry()
        }
        assertTrue(ElfValidator.isZipFile(zipFile))
        val outFile = File(tempFolder.root, "extracted_bin")
        assertTrue(ElfValidator.extractFirstElfFromZip(zipFile, outFile, tempFolder.root))
        assertFalse(ElfValidator.isZipFile(outFile))
        assertEquals(ToolType.PRIMEPWN, ElfValidator.detectToolType(outFile))
        assertEquals(64, ElfValidator.computeSha256(outFile).length)
    }
}
