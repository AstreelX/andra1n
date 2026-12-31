package net.astreel.andra1n.core

/**
 * Разбор ANSI SGR-цветов из вывода бинарников (a6barking/checkra1n/palera1n и т.п.).
 * Поддерживает базовые 16 цветов, 256-цветную палитру и truecolor (foreground/background).
 */
object Ansi {

    data class Segment(val text: String, val color: Int?, val background: Int? = null)

    private val CSI_REGEX = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")

    private val palette = mapOf(
        30 to 0xFF6B7280.toInt(),
        31 to 0xFFFF5252.toInt(),
        32 to 0xFF00E676.toInt(),
        33 to 0xFFFFB300.toInt(),
        34 to 0xFF58A6FF.toInt(),
        35 to 0xFFE040FB.toInt(),
        36 to 0xFF22D3EE.toInt(),
        37 to 0xFFE6EDF3.toInt(),
        90 to 0xFF8B949E.toInt(),
        91 to 0xFFFF7B7B.toInt(),
        92 to 0xFF69F0AE.toInt(),
        93 to 0xFFFFD54F.toInt(),
        94 to 0xFF79C0FF.toInt(),
        95 to 0xFFEA80FC.toInt(),
        96 to 0xFF67E8F9.toInt(),
        97 to 0xFFFFFFFF.toInt()
    )

    private val bgPalette = mapOf(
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

    private fun xterm256(n: Int): Int {
        val v = n.coerceIn(0, 255)
        return when {
            v < 16 -> {
                val base = intArrayOf(
                    0x000000, 0x800000, 0x008000, 0x808000,
                    0x000080, 0x800080, 0x008080, 0xC0C0C0,
                    0x808080, 0xFF0000, 0x00FF00, 0xFFFF00,
                    0x0000FF, 0xFF00FF, 0x00FFFF, 0xFFFFFF
                )
                (0xFF000000L or base[v].toLong()).toInt()
            }
            v < 232 -> {
                val c = v - 16
                val r = c / 36
                val g = (c / 6) % 6
                val b = c % 6
                val comp = intArrayOf(0, 95, 135, 175, 215, 255)
                (0xFF000000L or (comp[r].toLong() shl 16) or (comp[g].toLong() shl 8) or comp[b].toLong()).toInt()
            }
            else -> {
                val gray = 8 + (v - 232) * 10
                (0xFF000000L or (gray.toLong() shl 16) or (gray.toLong() shl 8) or gray.toLong()).toInt()
            }
        }
    }

    fun strip(input: String): String = CSI_REGEX.replace(input, "").replace("\r", "")

    fun parse(input: String): List<Segment> {
        val result = mutableListOf<Segment>()
        val current = StringBuilder()
        var currentColor: Int? = null
        var currentBackground: Int? = null
        var i = 0
        fun flush() {
            if (current.isNotEmpty()) {
                result.add(Segment(current.toString(), currentColor, currentBackground))
                current.setLength(0)
            }
        }
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\u001B' && i + 1 < input.length && input[i + 1] == '[') {
                val m = CSI_REGEX.matchAt(input, i)
                if (m != null) {
                    val seq = m.value
                    val isSgr = seq.endsWith("m")
                    if (isSgr) {
                        flush()
                        val body = seq.substring(2, seq.length - 1)
                        val codes = if (body.isEmpty()) emptyList()
                        else body.split(';').mapNotNull { it.toIntOrNull() }
                        if (codes.isEmpty()) {
                            currentColor = null
                            currentBackground = null
                        } else {
                            var k = 0
                            while (k < codes.size) {
                                val code = codes[k]
                                when {
                                    code == 0 -> {
                                        currentColor = null
                                        currentBackground = null
                                    }
                                    code == 39 -> currentColor = null
                                    code == 49 -> currentBackground = null
                                    code in 30..37 || code in 90..97 -> currentColor = palette[code]
                                    code in bgPalette -> currentBackground = bgPalette[code]
                                    code == 38 || code == 48 -> {
                                        val isFg = code == 38
                                        if (k + 1 < codes.size) {
                                            when (codes[k + 1]) {
                                                5 -> {
                                                    if (k + 2 < codes.size) {
                                                        val c = xterm256(codes[k + 2])
                                                        if (isFg) currentColor = c else currentBackground = c
                                                    }
                                                    k += 2
                                                }
                                                2 -> {
                                                    if (k + 4 < codes.size) {
                                                        val r = codes[k + 2].coerceIn(0, 255)
                                                        val g = codes[k + 3].coerceIn(0, 255)
                                                        val b = codes[k + 4].coerceIn(0, 255)
                                                        val c = (0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()).toInt()
                                                        if (isFg) currentColor = c else currentBackground = c
                                                    }
                                                    k += 4
                                                }
                                                else -> k += 1
                                            }
                                        }
                                    }
                                }
                                k++
                            }
                        }
                    }
                    i = m.range.last + 1
                    continue
                }
            }
            if (ch != '\r') current.append(ch)
            i++
        }
        flush()
        return result
    }
}
