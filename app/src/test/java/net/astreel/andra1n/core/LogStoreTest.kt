package net.astreel.andra1n.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogStoreTest {

    @Test fun blockArtDetectsBlockGlyphsAndAnsi() {
        assertTrue(LogStore.isBlockArtLine("▄▀█"))
        assertTrue(LogStore.isBlockArtLine("  ▄▄  █  "))
        assertTrue(LogStore.isBlockArtLine("\u001B[38;2;1;2;3m▄▄\u001B[0m"))
        assertFalse(LogStore.isBlockArtLine("▄text"))
        assertFalse(LogStore.isBlockArtLine("   "))
        assertFalse(LogStore.isBlockArtLine(""))
    }

    @Test fun blockArtDetectsLongEqualsSeparator() {
        assertTrue(LogStore.isBlockArtLine("=".repeat(40)))
        assertTrue(LogStore.isBlockArtLine("=".repeat(64)))
        assertFalse(LogStore.isBlockArtLine("=".repeat(39)))
        assertFalse(LogStore.isBlockArtLine(" " + "=".repeat(40)))
        assertTrue(LogStore.isBlockArtLine("\u001B[32m" + "=".repeat(40) + "\u001B[0m"))
    }
}
