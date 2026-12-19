package net.astreel.andra1n.core

/**
 * Поддерживаемые ARM64-инструменты (упорядочены по поколениям процессоров Apple).
 */
enum class ToolType(val displayName: String) {
    PRIMEPWN("primepwn"),
    A6BARKING("a6barking"),
    A6MEOWING("a6meowing"),
    GASTER("gaster"),
    CHECKRA1N("checkra1n"),
    PALERA1N("palera1n v2.4")
}

/**
 * Каталог встроенных ARM64-пресетов.
 *
 * SHA-256 намеренно зашиты в подписанный APK (hash pinning для root-бинарников):
 * не выносить хеши в неподписанный удалённый файл.
 */
enum class PresetBinary(
    val toolType: ToolType,
    val fileName: String,
    val displayTitle: String,
    val downloadUrl: String,
    val sha256: String,
    val isZipArchive: Boolean = false
) {
    PRIMEPWN(
        toolType = ToolType.PRIMEPWN,
        fileName = "preset_primepwn",
        displayTitle = "primepwn",
        downloadUrl = "https://github.com/deeptypeflow/primepwn/releases/download/0.5/primepwn",
        sha256 = "096f21f4bd931f986898f7e083e4ceba5db2da29ec0f6943ea1c1fca28aecf17",
        isZipArchive = false
    ),
    A6BARKING(
        toolType = ToolType.A6BARKING,
        fileName = "preset_a6barking",
        displayTitle = "a6barking",
        downloadUrl = "https://github.com/deeptypeflow/a6barking/releases/download/1/a6barking",
        sha256 = "1230316e49d65542895d84698564bc397a1d76379ff7b8a232c1e2689c9285bc",
        isZipArchive = false
    ),
    GASTER(
        toolType = ToolType.GASTER,
        fileName = "preset_gaster",
        displayTitle = "gaster",
        downloadUrl = "https://github.com/deeptypeflow/gaster/releases/download/0.1/gaster",
        sha256 = "2627fe85d7340cefb0f41feb64cb7d5e26f706f331bb7219359f695293496ed7"
    ),
    CHECKRA1N(
        toolType = ToolType.CHECKRA1N,
        fileName = "preset_checkra1n",
        displayTitle = "checkra1n",
        downloadUrl = "https://assets.checkra.in/downloads/linux/cli/arm64/43019a573ab1c866fe88edb1f2dd5bb38b0caf135533ee0d6e3ed720256b89d0/checkra1n",
        sha256 = "43019a573ab1c866fe88edb1f2dd5bb38b0caf135533ee0d6e3ed720256b89d0"
    ),
    PALERA1N(
        toolType = ToolType.PALERA1N,
        fileName = "preset_palera1n",
        displayTitle = "palera1n v2.4",
        downloadUrl = "https://github.com/palera1n/palera1n/releases/download/v2.4/palera1n-linux-arm64",
        sha256 = "0ddcc3e703709f9cf9a85eb7c598f7500e2028fc4c60f3085eecb0b2bcbb138b"
    )
}
