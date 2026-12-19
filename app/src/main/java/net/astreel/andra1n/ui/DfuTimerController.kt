package net.astreel.andra1n.ui

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.astreel.andra1n.R
import net.astreel.andra1n.core.LogStore.LogType

/**
 * Управляет пошаговым интерактивным DFU-таймером (S5L8720–A9 и A10–A11).
 */
class DfuTimerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onHintUpdate: (text: String, colorRes: Int) -> Unit,
    private val onButtonTextUpdate: (text: String) -> Unit,
    private val onLogRes: (resId: Int, type: LogType, args: Array<out Any>) -> Unit,
    private val onCompleted: () -> Unit
) {
    private var timerJob: Job? = null

    val isActive: Boolean
        get() = timerJob?.isActive == true

    fun resetHint(isA10A11: Boolean) {
        val text = if (isA10A11) {
            context.getString(R.string.dfu_hint_a10_a11)
        } else {
            context.getString(R.string.dfu_hint_a7_a9)
        }
        onHintUpdate(text, R.color.text_secondary)
    }

    fun start(
        isA10A11: Boolean,
        fromNormalMode: Boolean = false,
        autoTriggered: Boolean = false
    ) {
        timerJob?.cancel()
        val holdBoth = if (isA10A11) "VOL DOWN + POWER" else "HOME + POWER"
        val holdSingle = if (isA10A11) "VOL DOWN" else "HOME"
        val step1Seconds = if (fromNormalMode) 10 else 8
        val chipLabel = if (isA10A11) "A10–A11" else "A7–A9"

        onButtonTextUpdate(context.getString(R.string.btn_cancel))
        timerJob = scope.launch {
            if (!autoTriggered) {
                log(R.string.log_dfu_timer_manual, LogType.INFO, chipLabel, step1Seconds)
            }

            log(R.string.log_dfu_prep_start, LogType.INFO, holdBoth)
            for (sec in 3 downTo 1) {
                onHintUpdate(context.getString(R.string.dfu_prep_hint, holdBoth, sec), R.color.text_primary)
                log(R.string.log_dfu_prep_tick, LogType.INFO, sec)
                delay(1000)
            }

            log(R.string.log_dfu_step1_start, LogType.WARN, holdBoth, step1Seconds)
            for (sec in step1Seconds downTo 1) {
                onHintUpdate(context.getString(R.string.dfu_step1_hint, holdBoth, sec), R.color.accent_amber)
                log(R.string.log_dfu_step1_tick, LogType.WARN, holdBoth, sec)
                delay(1000)
            }

            log(R.string.log_dfu_step2_start, LogType.INFO, holdSingle)
            for (sec in 10 downTo 1) {
                onHintUpdate(context.getString(R.string.dfu_step2_hint, holdSingle, sec), R.color.accent_blue)
                log(R.string.log_dfu_step2_tick, LogType.INFO, holdSingle, sec)
                delay(1000)
            }

            onHintUpdate(context.getString(R.string.dfu_done_hint, holdSingle), R.color.accent_green)
            log(R.string.log_dfu_finish, LogType.SUCCESS, holdSingle)
            onButtonTextUpdate(context.getString(R.string.btn_timer))
            onCompleted()
        }
    }

    fun stop(isA10A11: Boolean, logCancel: Boolean) {
        timerJob?.cancel()
        onButtonTextUpdate(context.getString(R.string.btn_timer))
        resetHint(isA10A11)
        if (logCancel) {
            log(R.string.log_dfu_cancelled, LogType.NORMAL)
        }
    }

    fun cancelSilent() {
        timerJob?.cancel()
    }

    private fun log(@StringRes resId: Int, type: LogType, vararg args: Any) {
        onLogRes(resId, type, args)
    }
}
