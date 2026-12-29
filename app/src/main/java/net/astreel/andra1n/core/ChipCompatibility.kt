package net.astreel.andra1n.core

import java.util.Locale

/**
 * Соответствие CPID -> поддерживаемые инструменты.
 * Используется только для UI-фильтрации (какие бинарники доступны при подключённом чипе).
 */
object ChipCompatibility {

    private val LEGACY_CPIDS = setOf(
        "8720", "8920", "8922", "8930"
    )
    private val A6_CPIDS = setOf("8950", "8955")
    private val A5_CPIDS = setOf("8940", "8942", "8945")
    private val A7_CPIDS = setOf("8960", "8965")

    fun normalize(cpidHex: String?): String? {
        val raw = cpidHex?.trim()?.removePrefix("0x")?.removePrefix("0X") ?: return null
        if (raw.length != 4) return null
        return raw.uppercase(Locale.US)
    }

    private fun cpidValue(cpidHex: String): Int? = cpidHex.toIntOrNull(16)

    fun isCheckm8Chip(cpidHex: String): Boolean {
        if (cpidHex in A7_CPIDS) return true
        val v = cpidValue(cpidHex) ?: return false
        return v in 0x7000..0x7002 || v in 0x8000..0x8004 || v in 0x8010..0x8015
    }

    /**
     * null — чип неизвестен (ограничения не применяем).
     * Пустое множество — чип известен, но не поддерживается ни одним инструментом (A5/A5X).
     */
    fun supportedTools(cpidHex: String?): Set<ToolType>? {
        val c = normalize(cpidHex) ?: return null
        return when {
            c in LEGACY_CPIDS -> setOf(ToolType.PRIMEPWN)
            c in A6_CPIDS -> setOf(ToolType.A6BARKING, ToolType.A6MEOWING)
            c in A5_CPIDS -> emptySet()
            isCheckm8Chip(c) -> buildSet {
                add(ToolType.GASTER)
                add(ToolType.CHECKRA1N)
                // palera1n не поддерживает A7 (8960/8965)
                if (c !in A7_CPIDS) add(ToolType.PALERA1N)
            }
            else -> null
        }
    }

    fun isSupported(toolType: ToolType, cpidHex: String?): Boolean? {
        val tools = supportedTools(cpidHex) ?: return null
        return toolType in tools
    }

    fun supportedPresetNames(cpidHex: String?): List<String> {
        val tools = supportedTools(cpidHex) ?: return emptyList()
        return PresetBinary.entries
            .filter { it.toolType in tools }
            .map { it.displayTitle }
    }

    fun supportedPresets(cpidHex: String?): List<PresetBinary>? {
        val tools = supportedTools(cpidHex) ?: return null
        return PresetBinary.entries.filter { it.toolType in tools }
    }
}
