package net.astreel.andra1n.core

import net.astreel.andra1n.core.ChangelogMarkdown.Segment
import net.astreel.andra1n.core.ChangelogMarkdown.Style
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogMarkdownTest {

    @Test
    fun `parses headings, bullets, bold, and inline code`() {
        val raw = """
            First release of **andra1n** (`arm64`).

            ### Highlights
            - **Preset manager:** uses `SHA-256`
        """.trimIndent()

        val segments = ChangelogMarkdown.parse(raw)
        val plainText = segments.joinToString("") { it.text }

        assertEquals(
            "First release of andra1n (arm64).\n\nHighlights\n• Preset manager: uses SHA-256",
            plainText
        )

        assertEquals(
            listOf(
                Segment("First release of ", Style.PLAIN),
                Segment("andra1n", Style.BOLD),
                Segment(" (", Style.PLAIN),
                Segment("arm64", Style.CODE),
                Segment(").", Style.PLAIN),
                Segment("\n", Style.PLAIN),
                Segment("\n", Style.PLAIN),
                Segment("Highlights", Style.HEADING),
                Segment("\n", Style.PLAIN),
                Segment("• ", Style.PLAIN),
                Segment("Preset manager:", Style.BOLD),
                Segment(" uses ", Style.PLAIN),
                Segment("SHA-256", Style.CODE)
            ),
            segments
        )
    }

    @Test
    fun `keeps unclosed markdown tokens as plain text`() {
        val segments = ChangelogMarkdown.parse("Unclosed **bold and `code")
        assertEquals(listOf(Segment("Unclosed **bold and `code", Style.PLAIN)), segments)
    }
}
