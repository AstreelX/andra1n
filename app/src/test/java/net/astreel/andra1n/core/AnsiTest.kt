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

    @Test fun truecolorAndBackgroundAreParsed() {
        val segments = Ansi.parse("\u001B[38;2;10;20;30m\u001B[48;2;40;50;60mX\u001B[0mY")
        assertEquals(2, segments.size)
        assertEquals(Ansi.Segment("X", 0xFF0A141E.toInt(), 0xFF28323C.toInt()), segments[0])
        assertEquals(Ansi.Segment("Y", null, null), segments[1])
    }

    @Test fun xterm256ColorsAreParsed() {
        val segments = Ansi.parse("\u001B[38;5;196mR\u001B[0m\u001B[48;5;21mB\u001B[49mC")
        assertEquals(3, segments.size)
        assertEquals(Ansi.Segment("R", xterm256ForTest(196), null), segments[0])
        assertEquals(Ansi.Segment("B", null, xterm256ForTest(21)), segments[1])
        assertEquals(Ansi.Segment("C", null, null), segments[2])
    }

    private fun xterm256ForTest(n: Int): Int = Ansi.parse("\u001B[38;5;${n}mX").first().color!!
}
