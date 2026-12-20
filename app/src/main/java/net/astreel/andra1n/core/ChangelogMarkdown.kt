package net.astreel.andra1n.core

/**
 * Лёгкий парсер базового Markdown из описаний GitHub Releases (без Android-зависимостей).
 * Поддерживает заголовки (# / ## / ###), списки (- / *), **жирный** и `код`.
 */
object ChangelogMarkdown {

    enum class Style {
        PLAIN,
        BOLD,
        CODE,
        HEADING
    }

    data class Segment(
        val text: String,
        val style: Style
    )

    private val HEADING_REGEX = Regex("^#{1,6}\\s+(.+)$")
    private val BULLET_REGEX = Regex("^(\\s*)[-*]\\s+(.*)$")
    private val INLINE_REGEX = Regex("(\\*\\*([^*\\n]+)\\*\\*|`([^`\\n]+)`)")

    fun parse(raw: String): List<Segment> {
        val result = mutableListOf<Segment>()
        val lines = raw.replace("\r\n", "\n").split("\n")

        lines.forEachIndexed { index, line ->
            val trimmed = line.trim()
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val headingText = headingMatch.groupValues[1]
                    .replace("**", "")
                    .replace("`", "")
                    .trim()
                if (headingText.isNotEmpty()) {
                    result.add(Segment(headingText, Style.HEADING))
                }
            } else {
                val bulletMatch = BULLET_REGEX.matchEntire(line)
                val content = if (bulletMatch != null) {
                    val indent = bulletMatch.groupValues[1]
                    "$indent• ${bulletMatch.groupValues[2]}"
                } else {
                    line
                }
                parseInline(content, result)
            }

            if (index < lines.lastIndex) {
                result.add(Segment("\n", Style.PLAIN))
            }
        }
        return result
    }

    private fun parseInline(line: String, out: MutableList<Segment>) {
        if (line.isEmpty()) return
        var cursor = 0
        for (match in INLINE_REGEX.findAll(line)) {
            if (match.range.first > cursor) {
                out.add(Segment(line.substring(cursor, match.range.first), Style.PLAIN))
            }
            val bold = match.groups[2]?.value
            val code = match.groups[3]?.value
            when {
                bold != null -> out.add(Segment(bold, Style.BOLD))
                code != null -> out.add(Segment(code, Style.CODE))
            }
            cursor = match.range.last + 1
        }
        if (cursor < line.length) {
            out.add(Segment(line.substring(cursor), Style.PLAIN))
        }
    }
}
