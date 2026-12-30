package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipCompatibilityTest {

    @Test fun a4OnlyPrimepwn() {
        val tools = ChipCompatibility.supportedTools("8930")
        assertEquals(setOf(ToolType.PRIMEPWN), tools)
        assertTrue(ChipCompatibility.isSupported(ToolType.PRIMEPWN, "8930") == true)
        assertFalse(ChipCompatibility.isSupported(ToolType.A6BARKING, "8930") == true)
    }

    @Test fun a6SupportsA6Barking() {
        assertEquals(setOf(ToolType.A6BARKING, ToolType.A6MEOWING), ChipCompatibility.supportedTools("8950"))
        assertTrue(ChipCompatibility.isSupported(ToolType.A6BARKING, "8955") == true)
        assertFalse(ChipCompatibility.isSupported(ToolType.GASTER, "8950") == true)
    }

    @Test fun a7SupportsGasterAndCheckra1nButNotPalera1n() {
        val tools = ChipCompatibility.supportedTools("8960")
        assertEquals(setOf(ToolType.GASTER, ToolType.CHECKRA1N), tools)
    }

    @Test fun a9ToA11SupportsAllCheckm8Tools() {
        val tools = ChipCompatibility.supportedTools("8015")
        assertEquals(setOf(ToolType.GASTER, ToolType.CHECKRA1N, ToolType.PALERA1N), tools)
        assertEquals(listOf("gaster", "checkra1n", "palera1n v2.4"), ChipCompatibility.supportedPresetNames("8015"))
    }

    @Test fun a5UnsupportedButUnknownIsNotRestricted() {
        assertTrue(ChipCompatibility.supportedTools("8940")!!.isEmpty())
        assertNull(ChipCompatibility.supportedTools(null))
        assertNull(ChipCompatibility.isSupported(ToolType.GASTER, null))
        assertNull(ChipCompatibility.supportedTools("FFFF"))
    }

    @Test fun dfuProfiles() {
        assertEquals(DfuChipProfile.UP_TO_A9, AppleDeviceParser.dfuProfileForChip("8960"))
        assertEquals(DfuChipProfile.A10, AppleDeviceParser.dfuProfileForChip("8010"))
        assertEquals(DfuChipProfile.A10, AppleDeviceParser.dfuProfileForChip("8011"))
        assertEquals(DfuChipProfile.A11, AppleDeviceParser.dfuProfileForChip("8015"))
        assertNull(AppleDeviceParser.dfuProfileForChip(null))
    }
}
