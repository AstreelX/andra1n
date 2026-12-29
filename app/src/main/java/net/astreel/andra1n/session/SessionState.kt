package net.astreel.andra1n.session

import androidx.annotation.StringRes
import net.astreel.andra1n.core.DetectedDevice
import net.astreel.andra1n.core.DeviceMode
import net.astreel.andra1n.core.LogStore.LogSource
import net.astreel.andra1n.core.LogStore.LogType
import net.astreel.andra1n.core.ToolRunner

/**
 * Явный конечный автомат (FSM) сессии запуска инструмента.
 */
sealed interface SessionState {
    data object Idle : SessionState
    data class WaitingForDfu(val config: ToolRunner.RunConfig) : SessionState
    data class Running(val config: ToolRunner.RunConfig, val attempt: Int) : SessionState
    data object AutoExitingRecovery : SessionState

    val isBusy: Boolean get() = this !is Idle
    val isWaitingDfu: Boolean get() = this is WaitingForDfu
}

/**
 * Одноразовые UI-события, которые контроллер сессии отправляет в Activity.
 */
sealed interface SessionEvent {
    data class LogRes(
        @StringRes val resId: Int,
        val type: LogType,
        val args: List<Any> = emptyList(),
        val writeToFile: Boolean = true
    ) : SessionEvent

    data class LogRaw(
        val message: String,
        val type: LogType,
        val writeToFile: Boolean = true,
        val source: LogSource? = null
    ) : SessionEvent

    data class StartAutoDfuTimer(
        val fromNormalMode: Boolean,
        val modeForLog: DeviceMode
    ) : SessionEvent

    data class CancelDfuTimer(val logCancel: Boolean) : SessionEvent
    data class ShowA7MediaTekWarning(val config: ToolRunner.RunConfig) : SessionEvent
    data class RootAvailabilityChanged(val hasRoot: Boolean) : SessionEvent
}
