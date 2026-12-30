package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiTest {

    @Test fun stripRemovesAllCsiSequences() {
        assertEquals("hello", Ansi.strip("\u001B[2K\u001B[32mhello\u001B[0m"))
        assertEquals("abc", Ansi.strip("\u001B[?25labc"))
    }

    @Test fun resetAndColorInSameSgrSequence() {
        val segments = Ansi.parse("\u001B[0;31mred\u001B[0mnormal")
        assertEquals(listOf(
            Ansi.Segment("red", 0xFFFF5252.toInt()),
            Ansi.Segment("normal", null)
        ), segments)
    }

    @Test fun nonSgrCodesAreRemoved() {
        val segments = Ansi.parse("\u001B[2K\u001B[1A\u001B[?25ltext\u001B[?25h")
        assertEquals(listOf(Ansi.Segment("text", null)), segments)
    }

    @Test fun extendedColorsDoNotTriggerBasicPalette() {
        val segments = Ansi.parse("\u001B[32mgreen\u001B[38;5;31mx\u001B[38;2;1;2;31my")
        assertTrue(segments.isNotEmpty())
        val joined = segments.joinToString("") { it.text }
        assertEquals("greenxy", joined)
        // 31 inside 38;5;31 / 38;2;... must not switch to red
        assertTrue(segments.none { it.color == 0xFFFF5252.toInt() })
    }
}
