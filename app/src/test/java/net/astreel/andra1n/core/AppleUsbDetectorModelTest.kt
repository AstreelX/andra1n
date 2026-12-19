package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleUsbDetectorModelTest {

    @Test
    fun `parses CPID chipName and button group for S5L8720`() {
        val dev = AppleUsbDetector.DetectedDevice(
            mode = AppleUsbDetector.DeviceMode.DFU,
            productId = AppleUsbDetector.PID_DFU,
            serialNumber = "CPID:8720 CPRV:10 CPFM:03 SCEP:01 BDID:00 ECID:00001234"
        )
        assertEquals("8720", dev.cpidHex)
        assertEquals("S5L8720", dev.chipName)
        assertEquals(false, dev.isA10A11Chip)
        assertTrue(dev.isConnected)
        assertTrue(dev.isAnyDfu)
        assertEquals("0x1227", dev.hexPid)
    }

    @Test
    fun `parses CPID and PWND tag for A7 and A11`() {
        val a7 = AppleUsbDetector.DetectedDevice(
            mode = AppleUsbDetector.DeviceMode.PWNDFU,
            productId = AppleUsbDetector.PID_DFU,
            serialNumber = "CPID:8960 CPRV:11 CPFM:03 SCEP:01 BDID:00 ECID:00001234 PWND:[checkm8]"
        )
        assertEquals("8960", a7.cpidHex)
        assertEquals("A7", a7.chipName)
        assertEquals(false, a7.isA10A11Chip)
        assertEquals("PWND:[checkm8]", a7.pwndTag)
        assertTrue(a7.isAnyDfu)

        val a11 = AppleUsbDetector.DetectedDevice(
            mode = AppleUsbDetector.DeviceMode.DFU,
            productId = AppleUsbDetector.PID_DFU,
            serialNumber = "cpid:8015 cprv:11 pwnd:[gaster]"
        )
        assertEquals("8015", a11.cpidHex)
        assertEquals("A11", a11.chipName)
        assertEquals(true, a11.isA10A11Chip)
        assertEquals("pwnd:[gaster]", a11.pwndTag)
    }

    @Test
    fun `unknown or missing serial returns null chip info`() {
        val disconnected = AppleUsbDetector.DetectedDevice(mode = AppleUsbDetector.DeviceMode.DISCONNECTED)
        assertFalse(disconnected.isConnected)
        assertFalse(disconnected.isAnyDfu)
        assertNull(disconnected.cpidHex)
        assertNull(disconnected.chipName)
        assertNull(disconnected.isA10A11Chip)
        assertNull(disconnected.pwndTag)

        val unknownCpid = AppleUsbDetector.DetectedDevice(
            mode = AppleUsbDetector.DeviceMode.RECOVERY,
            productId = AppleUsbDetector.PID_RECOVERY,
            serialNumber = "CPID:9999"
        )
        assertEquals("9999", unknownCpid.cpidHex)
        assertNull(unknownCpid.chipName)
        assertNull(unknownCpid.isA10A11Chip)
        assertFalse(unknownCpid.isAnyDfu)
    }
}
