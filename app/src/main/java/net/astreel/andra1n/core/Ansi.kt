package net.astreel.andra1n.core

/**
 * Разбор ANSI SGR-цветов из вывода бинарников (a6barking/checkra1n/palera1n и т.п.).
 */
object Ansi {

    data class Segment(val text: String, val color: Int?)

    private val ANSI_REGEX = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")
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

    fun strip(input: String): String = ANSI_REGEX.replace(input, "").replace("\r", "")

    fun parse(input: String): List<Segment> {
        val result = mutableListOf<Segment>()
        val current = StringBuilder()
        var currentColor: Int? = null
        var i = 0
        fun flush() {
            if (current.isNotEmpty()) {
                result.add(Segment(current.toString(), currentColor))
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
                        } else {
                            var k = 0
                            while (k < codes.size) {
                                val code = codes[k]
                                when {
                                    code == 0 || code == 39 -> currentColor = null
                                    code in 30..37 || code in 90..97 -> currentColor = palette[code]
                                    code == 38 || code == 48 -> {
                                        // 256-color / truecolor: skip parameters so they don't
                                        // accidentally match basic color codes 30..37 / 90..97
                                        if (k + 1 < codes.size) {
                                            val mode = codes[k + 1]
                                            k += if (mode == 5) 2 else if (mode == 2) 4 else 1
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
