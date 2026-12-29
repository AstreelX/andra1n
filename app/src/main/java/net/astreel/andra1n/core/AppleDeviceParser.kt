package net.astreel.andra1n.core

import java.util.Locale

enum class DeviceMode(val title: String) {
    DISCONNECTED("Disconnected"),
    DFU("DFU Mode"),
    PWNDFU("pwnDFU Mode"),
    RECOVERY("Recovery Mode"),
    NORMAL("Normal Mode (iOS)"),
    PONGO("PongoOS / Checkra1n"),
    WTF("WTF Mode")
}

enum class DfuChipProfile(val label: String) {
    UP_TO_A9("до A9"),
    A10("A10"),
    A11("A11")
}

data class DetectedDevice(
    val mode: DeviceMode,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val productName: String? = null,
    val devicePath: String? = null,
    val interfaceCount: Int = 0,
    val source: String = "",
    val serialNumber: String? = null
) {
    val isConnected: Boolean get() = mode != DeviceMode.DISCONNECTED
    val isAnyDfu: Boolean get() = mode == DeviceMode.DFU || mode == DeviceMode.PWNDFU
    val hexPid: String get() = String.format(Locale.US, "0x%04X", productId)
    val pwndTag: String? get() = AppleDeviceParser.parsePwndTag(serialNumber)
    val cpidHex: String? get() = AppleDeviceParser.parseCpidHex(serialNumber)
    val chipName: String? get() = AppleDeviceParser.chipName(cpidHex)

    /**
     * true - A10/A11 (кнопки VolDown + Power), false - S5L8720-A9 (Home + Power), null - чип неизвестен.
     */
    val isA10A11Chip: Boolean? get() = AppleDeviceParser.isA10A11Chip(cpidHex)

    val dfuProfile: DfuChipProfile? get() = AppleDeviceParser.dfuProfileForChip(cpidHex)
}

/**
 * Чистый парсер USB-идентификаторов и iSerialNumber устройств Apple (PID, CPID, PWND, модель чипа).
 * Не зависит от Android SDK — полностью тестируется на JVM.
 */
object AppleDeviceParser {

    const val APPLE_VID = 0x05AC
    const val PID_DFU = 0x1227
    const val PID_RECOVERY = 0x1281
    const val PID_WTF = 0x1222
    const val PID_PONGO = 0x1338
    const val PID_PONGO_PALERA1N = 0x4141

    private val PWND_REGEX = Regex("PWND:\\[[^\\]]+\\]", RegexOption.IGNORE_CASE)
    private val CPID_REGEX = Regex("CPID:([0-9A-Fa-f]{4})", RegexOption.IGNORE_CASE)

    fun hasPwndSerial(serial: String?): Boolean {
        return !serial.isNullOrBlank() && serial.contains("PWND:[", ignoreCase = true)
    }

    fun parsePwndTag(serial: String?): String? {
        return serial?.let { PWND_REGEX.find(it)?.value }
    }

    fun parseCpidHex(serial: String?): String? {
        return serial?.let {
            CPID_REGEX.find(it)?.groupValues?.get(1)?.uppercase(Locale.US)
        }
    }

    fun chipName(cpidHex: String?): String? = when (cpidHex?.uppercase(Locale.US)) {
        "8720" -> "S5L8720"
        "8920" -> "S5L8920"
        "8922" -> "S5L8922"
        "8930" -> "A4"
        "8940", "8942" -> "A5"
        "8945" -> "A5X"
        "8950" -> "A6"
        "8955" -> "A6X"
        "8960", "8965" -> "A7"
        "7000" -> "A8"
        "7001" -> "A8X"
        "8000", "8003" -> "A9"
        "8001" -> "A9X"
        "8010" -> "A10"
        "8011" -> "A10X"
        "8015" -> "A11"
        else -> null
    }

    fun isA10A11Chip(cpidHex: String?): Boolean? = when (cpidHex?.uppercase(Locale.US)) {
        "8010", "8011", "8015" -> true
        "8720", "8920", "8922", "8930", "8940", "8942", "8945",
        "8950", "8955", "8960", "8965", "7000", "7001", "8000", "8001", "8003" -> false
        else -> null
    }

    fun isA7Cpid(cpidHex: String?): Boolean {
        val norm = cpidHex?.uppercase(Locale.US) ?: return false
        return norm == "8960" || norm == "8965"
    }

    fun dfuProfileForChip(cpidHex: String?): DfuChipProfile? {
        val norm = cpidHex?.uppercase(Locale.US) ?: return null
        return when (norm) {
            "8010", "8011" -> DfuChipProfile.A10
            "8015" -> DfuChipProfile.A11
            "8720", "8920", "8922", "8930", "8940", "8942", "8945",
            "8950", "8955", "8960", "8965", "7000", "7001", "7002",
            "8000", "8001", "8002", "8003", "8004" -> DfuChipProfile.UP_TO_A9
            else -> null
        }
    }

    fun mapPidToMode(pid: Int, serialNumber: String? = null): DeviceMode = when (pid) {
        PID_DFU -> if (hasPwndSerial(serialNumber)) DeviceMode.PWNDFU else DeviceMode.DFU
        PID_RECOVERY -> DeviceMode.RECOVERY
        PID_PONGO, PID_PONGO_PALERA1N -> DeviceMode.PONGO
        PID_WTF -> DeviceMode.WTF
        else -> DeviceMode.NORMAL
    }
}
