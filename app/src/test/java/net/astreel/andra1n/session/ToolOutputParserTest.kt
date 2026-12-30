package net.astreel.andra1n.session

import net.astreel.andra1n.core.LogStore.LogType
import net.astreel.andra1n.core.ToolRunner
import net.astreel.andra1n.core.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolOutputParserTest {

    @Test
    fun `recognizes libusb debug lines and keeps normal tool output`() {
        assertTrue(ToolOutputParser.isLibusbDebugLine("[timestamp] [threadID] facility level [function call] <message>"))
        assertTrue(ToolOutputParser.isLibusbDebugLine("[ 0.001234] [00001234] libusb: warning [init] foo"))
        assertTrue(ToolOutputParser.isLibusbDebugLine("libusb: error [op_open] permission denied"))
        assertTrue(ToolOutputParser.isLibusbDebugLine("-".repeat(64)))

        assertFalse(ToolOutputParser.isLibusbDebugLine("[*] Booting PongoOS..."))
        assertFalse(ToolOutputParser.isLibusbDebugLine("Stage: PATCH"))
    }

    @Test
    fun `classifies log severity accurately`() {
        assertEquals(LogType.ERROR, ToolOutputParser.classifyLogType("<!> Exploit failed (error code: -76)"))
        assertEquals(LogType.SUCCESS, ToolOutputParser.classifyLogType("Now you can boot untrusted images."))
        assertEquals(LogType.SUCCESS, ToolOutputParser.classifyLogType("All Done"))
        assertEquals(LogType.WARN, ToolOutputParser.classifyLogType("Waiting for the USB handle"))
        assertEquals(LogType.NORMAL, ToolOutputParser.classifyLogType("Stage: RESET"))
    }

    @Test
    fun `detects real boot stage per tool`() {
        assertFalse(ToolOutputParser.isRealBootStage(ToolType.PALERA1N, "Booting PongoOS..."))
        assertTrue(ToolOutputParser.isRealBootStage(ToolType.PALERA1N, "Booting Kernel..."))
        assertTrue(ToolOutputParser.isRealBootStage(ToolType.PALERA1N, "Executing PongoOS command: 'bootx'"))

        assertTrue(ToolOutputParser.isRealBootStage(ToolType.CHECKRA1N, "Booting..."))
        assertTrue(ToolOutputParser.isRealBootStage(ToolType.CHECKRA1N, "All Done"))
    }

    @Test
    fun `tool policies match expected behavior`() {
        assertTrue(ToolOutputParser.isPwnOnlyMode(ToolRunner.RunConfig(ToolType.GASTER, gasterReset = false)))
        assertFalse(ToolOutputParser.isPwnOnlyMode(ToolRunner.RunConfig(ToolType.GASTER, gasterReset = true)))
        assertTrue(ToolOutputParser.isPwnOnlyMode(ToolRunner.RunConfig(ToolType.PRIMEPWN)))
        assertFalse(ToolOutputParser.isPwnOnlyMode(ToolRunner.RunConfig(ToolType.PALERA1N)))

        assertTrue(ToolOutputParser.needsDfuBeforeLaunch(ToolType.GASTER))
        assertTrue(ToolOutputParser.needsDfuBeforeLaunch(ToolType.A6BARKING))
        assertFalse(ToolOutputParser.needsDfuBeforeLaunch(ToolType.PALERA1N))

        assertTrue(ToolOutputParser.needsPrecreatedUsbNodes(ToolType.PRIMEPWN))
        assertTrue(ToolOutputParser.needsPrecreatedUsbNodes(ToolType.GASTER))
        assertTrue(ToolOutputParser.needsPrecreatedUsbNodes(ToolType.CHECKRA1N))
        assertTrue(ToolOutputParser.needsPrecreatedUsbNodes(ToolType.PALERA1N))
        assertFalse(ToolOutputParser.needsPrecreatedUsbNodes(ToolType.A6BARKING))

        assertEquals("8960", ToolOutputParser.detectA7CpidInLine("Found CPID:8960"))
        assertNull(ToolOutputParser.detectA7CpidInLine("Found CPID:8015"))
    }
}
