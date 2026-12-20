package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleDeviceParserTest {

    @Test
    fun `parses CPID chipName and button group for S5L8720`() {
        val dev = DetectedDevice(
            mode = DeviceMode.DFU,
            productId = AppleDeviceParser.PID_DFU,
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
        val a7 = DetectedDevice(
            mode = DeviceMode.PWNDFU,
            productId = AppleDeviceParser.PID_DFU,
            serialNumber = "CPID:8960 CPRV:11 CPFM:03 SCEP:01 BDID:00 ECID:00001234 PWND:[checkm8]"
        )
        assertEquals("8960", a7.cpidHex)
        assertEquals("A7", a7.chipName)
        assertEquals(false, a7.isA10A11Chip)
        assertTrue(AppleDeviceParser.isA7Cpid(a7.cpidHex))
        assertEquals("PWND:[checkm8]", a7.pwndTag)
        assertTrue(a7.isAnyDfu)

        val a11 = DetectedDevice(
            mode = DeviceMode.DFU,
            productId = AppleDeviceParser.PID_DFU,
            serialNumber = "cpid:8015 cprv:11 pwnd:[gaster]"
        )
        assertEquals("8015", a11.cpidHex)
        assertEquals("A11", a11.chipName)
        assertEquals(true, a11.isA10A11Chip)
        assertFalse(AppleDeviceParser.isA7Cpid(a11.cpidHex))
        assertEquals("pwnd:[gaster]", a11.pwndTag)
    }

    @Test
    fun `mapPidToMode handles DFU, pwnDFU, Recovery, Pongo, WTF, and Normal`() {
        assertEquals(DeviceMode.DFU, AppleDeviceParser.mapPidToMode(0x1227, "CPID:8960"))
        assertEquals(DeviceMode.PWNDFU, AppleDeviceParser.mapPidToMode(0x1227, "CPID:8960 PWND:[checkm8]"))
        assertEquals(DeviceMode.RECOVERY, AppleDeviceParser.mapPidToMode(0x1281))
        assertEquals(DeviceMode.PONGO, AppleDeviceParser.mapPidToMode(0x1338))
        assertEquals(DeviceMode.PONGO, AppleDeviceParser.mapPidToMode(0x4141))
        assertEquals(DeviceMode.WTF, AppleDeviceParser.mapPidToMode(0x1222))
        assertEquals(DeviceMode.NORMAL, AppleDeviceParser.mapPidToMode(0x12A8))
    }

    @Test
    fun `unknown or missing serial returns null chip info`() {
        val disconnected = DetectedDevice(mode = DeviceMode.DISCONNECTED)
        assertFalse(disconnected.isConnected)
        assertFalse(disconnected.isAnyDfu)
        assertNull(disconnected.cpidHex)
        assertNull(disconnected.chipName)
        assertNull(disconnected.isA10A11Chip)
        assertNull(disconnected.pwndTag)

        val unknownCpid = DetectedDevice(
            mode = DeviceMode.RECOVERY,
            productId = AppleDeviceParser.PID_RECOVERY,
            serialNumber = "CPID:9999"
        )
        assertEquals("9999", unknownCpid.cpidHex)
        assertNull(unknownCpid.chipName)
        assertNull(unknownCpid.isA10A11Chip)
        assertFalse(unknownCpid.isAnyDfu)
    }
}
