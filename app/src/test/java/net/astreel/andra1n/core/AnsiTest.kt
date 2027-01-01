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

    @Test fun xterm256BaseSixteenColorsAreParsed() {
        val segments = Ansi.parse(
            "\u001B[38;5;0mA\u001B[38;5;1mB\u001B[38;5;9mC\u001B[38;5;15mD"
        )
        assertEquals(4, segments.size)
        assertEquals(Ansi.Segment("A", 0xFF000000.toInt(), null), segments[0])
        assertEquals(Ansi.Segment("B", 0xFF800000.toInt(), null), segments[1])
        assertEquals(Ansi.Segment("C", 0xFFFF0000.toInt(), null), segments[2])
        assertEquals(Ansi.Segment("D", 0xFFFFFFFF.toInt(), null), segments[3])
    }

    @Test fun xterm256CubeAndGrayscaleAreParsed() {
        val segments = Ansi.parse(
            "\u001B[38;5;196mR\u001B[0m" +
                "\u001B[48;5;21mB\u001B[49m" +
                "\u001B[38;5;16mC\u001B[0m" +
                "\u001B[38;5;231mW\u001B[0m" +
                "\u001B[38;5;232mg\u001B[0m" +
                "\u001B[38;5;255mh"
        )
        assertEquals(6, segments.size)
        assertEquals(Ansi.Segment("R", 0xFFFF0000.toInt(), null), segments[0])
        assertEquals(Ansi.Segment("B", null, 0xFF0000FF.toInt()), segments[1])
        assertEquals(Ansi.Segment("C", 0xFF000000.toInt(), null), segments[2])
        assertEquals(Ansi.Segment("W", 0xFFFFFFFF.toInt(), null), segments[3])
        assertEquals(Ansi.Segment("g", 0xFF080808.toInt(), null), segments[4])
        assertEquals(Ansi.Segment("h", 0xFFEEEEEE.toInt(), null), segments[5])
    }

    @Test fun basicBackgroundsAreParsed() {
        val expected = linkedMapOf(
            40 to 0xFF0B0D10.toInt(),
            41 to 0xFF7F1D1D.toInt(),
            42 to 0xFF14532D.toInt(),
            43 to 0xFF78350F.toInt(),
            44 to 0xFF1E3A8A.toInt(),
            45 to 0xFF581C87.toInt(),
            46 to 0xFF164E63.toInt(),
            47 to 0xFFE6EDF3.toInt(),
            100 to 0xFF374151.toInt(),
            101 to 0xFFEF4444.toInt(),
            102 to 0xFF22C55E.toInt(),
            103 to 0xFFF59E0B.toInt(),
            104 to 0xFF3B82F6.toInt(),
            105 to 0xFFA855F7.toInt(),
            106 to 0xFF06B6D4.toInt(),
            107 to 0xFFFFFFFF.toInt()
        )
        val input = buildString {
            for (code in expected.keys) {
                append("\u001B[").append(code).append("m").append(code).append("\u001B[0m")
            }
        }
        val segments = Ansi.parse(input)
        assertEquals(expected.size, segments.size)
        expected.entries.forEachIndexed { index, (code, color) ->
            assertEquals(Ansi.Segment(code.toString(), null, color), segments[index])
        }
    }

    @Test fun resetCodesRestoreDefaultColors() {
        val segments = Ansi.parse("\u001B[31;41mA\u001B[32mB\u001B[39mC\u001B[49mD")
        assertEquals(
            listOf(
                Ansi.Segment("A", 0xFFFF5252.toInt(), 0xFF7F1D1D.toInt()),
                Ansi.Segment("B", 0xFF00E676.toInt(), 0xFF7F1D1D.toInt()),
                Ansi.Segment("C", null, 0xFF7F1D1D.toInt()),
                Ansi.Segment("D", null, null)
            ),
            segments
        )
    }

    @Test fun truncatedExtendedSequencesDoNotCrashOrLeakColor() {
        val segments = Ansi.parse(
            "\u001B[38;5mX\u001B[38;2;1;2mY\u001B[38mZ\u001B[48;5mW"
        )
        assertEquals("XYZW", segments.joinToString("") { it.text })
        assertTrue(segments.all { it.color == null && it.background == null })
    }
}
