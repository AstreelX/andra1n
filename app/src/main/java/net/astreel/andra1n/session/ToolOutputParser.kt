package net.astreel.andra1n.session

import net.astreel.andra1n.core.LogStore.LogType
import net.astreel.andra1n.core.ToolRunner
import net.astreel.andra1n.core.ToolType
import java.util.Locale

/**
 * Чистый парсер строк stdout/stderr инструментов и политик запуска.
 * Не зависит от Android SDK — полностью тестируется на JVM.
 */
object ToolOutputParser {

    fun isLegacyHomeButtonPwnTool(type: ToolType): Boolean =
        type == ToolType.PRIMEPWN ||
            type == ToolType.A6BARKING ||
            type == ToolType.A6MEOWING

    fun isPwnOnlyMode(config: ToolRunner.RunConfig): Boolean = when (config.toolType) {
        ToolType.GASTER -> !config.gasterReset
        ToolType.PRIMEPWN,
        ToolType.A6BARKING,
        ToolType.A6MEOWING -> true
        ToolType.CHECKRA1N,
        ToolType.PALERA1N -> false
    }

    fun needsDfuBeforeLaunch(type: ToolType): Boolean =
        type == ToolType.GASTER || isLegacyHomeButtonPwnTool(type)

    fun needsPrecreatedUsbNodes(type: ToolType): Boolean =
        type == ToolType.PRIMEPWN ||
            type == ToolType.CHECKRA1N ||
            type == ToolType.PALERA1N ||
            type == ToolType.GASTER

    /**
     * Отличает отладочный вывод LIBUSB_DEBUG (пишется только в txt-лог) от обычных строк утилиты.
     */
    fun isLibusbDebugLine(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.startsWith("[timestamp]") ||
            trimmed.contains("] libusb: ") ||
            trimmed.startsWith("libusb: debug") ||
            trimmed.startsWith("libusb: info") ||
            trimmed.startsWith("libusb: warning") ||
            trimmed.startsWith("libusb: error") ||
            (trimmed.length >= 60 && trimmed.all { it == '-' })
    }

    fun detectA7CpidInLine(line: String): String? {
        val lower = line.lowercase(Locale.US)
        return when {
            lower.contains("8960") -> "8960"
            lower.contains("8965") -> "8965"
            else -> null
        }
    }

    fun isRealBootStage(toolType: ToolType, line: String): Boolean {
        val lower = line.lowercase(Locale.US)
        return if (toolType == ToolType.PALERA1N) {
            lower.contains("booting kernel") ||
                lower.contains("executing pongoos command: 'bootx'") ||
                lower.contains("all done") ||
                lower.contains("booted")
        } else {
            lower.contains("booting") ||
                lower.contains("download mode") ||
                lower.contains("all done") ||
                lower.contains("booted")
        }
    }

    fun isAutoStopLine(toolType: ToolType, line: String): Boolean {
        val lower = line.lowercase(Locale.US)
        return lower.contains("all done") ||
            lower.contains("ra1nmux: disconnected") ||
            (toolType == ToolType.PALERA1N && (lower.contains("booted") || lower.contains("finished")))
    }

    fun isErrorSnapshotTrigger(line: String): Boolean {
        val lower = line.lowercase(Locale.US)
        return lower.contains("error code:") ||
            lower.contains("timed out") ||
            lower.contains("status_exploit_timeout") ||
            lower.contains("libusb_error_") ||
            lower.contains("failed to re-connect") ||
            lower.contains("failed to enter pwned dfu")
    }

    fun hasUsbControlTimeout110(snapshot: String): Boolean =
        snapshot.contains("USBDEVFS_CONTROL failed", ignoreCase = true) &&
            snapshot.contains("ret -110")

    fun classifyLogType(line: String): LogType {
        val lower = line.lowercase(Locale.US)
        return when {
            lower.contains("<!>") || lower.contains("error") || lower.contains("err:") ||
                lower.contains("failed") || lower.contains("fatal") || lower.contains("code: -") ||
                lower.contains("cannot open") || lower.contains("cannot read") ||
                lower.contains("cannot link") || lower.contains("no such file") ||
                lower.contains("text file busy") || lower.contains("permission denied") ||
                lower.contains("ret: false") || lower.contains("not supported") ||
                lower.contains("not a compatible") -> LogType.ERROR
            lower.contains("all done") || lower.contains("booting") || lower.contains("booted") ||
                lower.contains("pongo") || lower.contains("done") ||
                lower.contains("now you can boot") || lower.contains("pwnd:[") ||
                lower.contains("demote: success") ||
                lower.contains("found the usb handle") || lower.contains("ret: true") -> LogType.SUCCESS
            lower.contains("waiting") || lower.contains("trigger") ||
                lower.contains("warning") || lower.contains("warn") ||
                lower.contains("replug") -> LogType.WARN
            else -> LogType.NORMAL
        }
    }
}
