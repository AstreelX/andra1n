package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Test

class Checkra1nRunnerTest {

    @Test
    fun `buildArgs for checkra1n default uses cli flag`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(toolType = BinaryManager.ToolType.CHECKRA1N)
        )
        assertEquals(listOf("-c"), args)
    }

    @Test
    fun `buildArgs for checkra1n includes all enabled flags in order`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(
                toolType = BinaryManager.ToolType.CHECKRA1N,
                verboseLogging = true,
                verboseBoot = true,
                safeMode = true,
                forceRevert = true
            )
        )
        assertEquals(listOf("-c", "-v", "-V", "-s", "--force-revert"), args)
    }

    @Test
    fun `buildArgs for palera1n rootless by default`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(toolType = BinaryManager.ToolType.PALERA1N)
        )
        assertEquals(listOf("-l"), args)
    }

    @Test
    fun `buildArgs for palera1n rootful with create fakefs`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(
                toolType = BinaryManager.ToolType.PALERA1N,
                palera1nRootful = true,
                palera1nCreateFakefs = true
            )
        )
        assertEquals(listOf("-f", "-c"), args)
    }

    @Test
    fun `buildArgs for palera1n rootful partial fakefs takes precedence over create fakefs`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(
                toolType = BinaryManager.ToolType.PALERA1N,
                palera1nRootful = true,
                palera1nCreateFakefs = true,
                palera1nPartialFakefs = true,
                verboseBoot = true
            )
        )
        assertEquals(listOf("-f", "-B", "-V"), args)
    }

    @Test
    fun `buildArgs for palera1n rootless ignores fakefs flags`() {
        val args = Checkra1nRunner.buildArgs(
            Checkra1nRunner.RunConfig(
                toolType = BinaryManager.ToolType.PALERA1N,
                palera1nRootful = false,
                palera1nCreateFakefs = true,
                palera1nPartialFakefs = true
            )
        )
        assertEquals(listOf("-l"), args)
    }

    @Test
    fun `buildArgs for gaster pwn and reset`() {
        assertEquals(
            listOf("pwn"),
            Checkra1nRunner.buildArgs(
                Checkra1nRunner.RunConfig(toolType = BinaryManager.ToolType.GASTER, gasterReset = false)
            )
        )
        assertEquals(
            listOf("reset"),
            Checkra1nRunner.buildArgs(
                Checkra1nRunner.RunConfig(toolType = BinaryManager.ToolType.GASTER, gasterReset = true)
            )
        )
    }

    @Test
    fun `buildArgs for argumentless pwn tools returns empty list`() {
        val tools = listOf(
            BinaryManager.ToolType.PRIMEPWN,
            BinaryManager.ToolType.A6BARKING,
            BinaryManager.ToolType.A6MEOWING
        )
        for (tool in tools) {
            assertEquals(
                emptyList<String>(),
                Checkra1nRunner.buildArgs(
                    Checkra1nRunner.RunConfig(
                        toolType = tool,
                        verboseLogging = true,
                        safeMode = true
                    )
                )
            )
        }
    }

    @Test
    fun `stripAnsi removes color escapes and carriage returns`() {
        val input = "\u001B[1;32m[INFO]\u001B[0m Booting PongoOS...\r"
        assertEquals("[INFO] Booting PongoOS...", Checkra1nRunner.stripAnsi(input))
    }
}
