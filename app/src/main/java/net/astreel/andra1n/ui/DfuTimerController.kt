package net.astreel.andra1n.ui

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.astreel.andra1n.R
import net.astreel.andra1n.core.DfuChipProfile
import net.astreel.andra1n.core.LogStore.LogType

/**
 * Контроллер пошагового таймера DFU:
 *  - UP_TO_A9: Home + Power -> Home
 *  - A10: VolDown + Power -> VolDown
 *  - A11: VolUp, VolDown -> Power -> Power+VolDown -> VolDown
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

    fun resetHint(profile: DfuChipProfile) {
        val textRes = when (profile) {
            DfuChipProfile.UP_TO_A9 -> R.string.dfu_hint_a7_a9
            DfuChipProfile.A10 -> R.string.dfu_hint_a10_a11
            DfuChipProfile.A11 -> R.string.dfu_hint_a11_plus
        }
        onHintUpdate(context.getString(textRes), R.color.text_secondary)
    }

    fun start(
        profile: DfuChipProfile,
        fromNormalMode: Boolean = false,
        autoTriggered: Boolean = false
    ) {
        timerJob?.cancel()
        val holdBoth = if (profile == DfuChipProfile.UP_TO_A9) "HOME + POWER" else "VOL DOWN + POWER"
        val holdSingle = if (profile == DfuChipProfile.UP_TO_A9) "HOME" else "VOL DOWN"
        val step1Seconds = if (fromNormalMode) 10 else 8
        val chipLabel = when (profile) {
            DfuChipProfile.UP_TO_A9 -> context.getString(R.string.dfu_chip_up_to_a9)
            DfuChipProfile.A10 -> context.getString(R.string.dfu_chip_a10)
            DfuChipProfile.A11 -> context.getString(R.string.dfu_chip_a11_plus)
        }

        onButtonTextUpdate(context.getString(R.string.btn_cancel))
        timerJob = scope.launch {
            if (!autoTriggered) {
                log(R.string.log_dfu_timer_manual, LogType.INFO, chipLabel, step1Seconds)
            }

            if (profile == DfuChipProfile.A11) {
                onHintUpdate(context.getString(R.string.dfu_a11_prep_vol_up), R.color.text_primary)
                log(R.string.log_dfu_a11_vol_up, LogType.INFO)
                delay(1200)
                onHintUpdate(context.getString(R.string.dfu_a11_prep_vol_down), R.color.text_primary)
                log(R.string.log_dfu_a11_vol_down, LogType.INFO)
                delay(1200)

                // A11 (iPhone 8/X): без паузы. Сначала только Power до чёрного экрана (~10с),
                // затем Power + VolDown вместе (~5с), затем Power отпустить, держать VolDown (~10с).
                log(R.string.log_dfu_a11_step1_start, LogType.WARN, 10)
                for (sec in 10 downTo 1) {
                    onHintUpdate(context.getString(R.string.dfu_a11_step1_hint, sec), R.color.accent_amber)
                    log(R.string.log_dfu_a11_step1_tick, LogType.WARN, sec)
                    delay(1000)
                }

                log(R.string.log_dfu_a11_step2_start, LogType.INFO, 5)
                for (sec in 5 downTo 1) {
                    onHintUpdate(context.getString(R.string.dfu_a11_step2_hint, sec), R.color.accent_amber)
                    log(R.string.log_dfu_a11_step2_tick, LogType.INFO, sec)
                    delay(1000)
                }

                log(R.string.log_dfu_a11_step3_start, LogType.INFO, 10)
                for (sec in 10 downTo 1) {
                    onHintUpdate(context.getString(R.string.dfu_a11_step3_hint, sec), R.color.accent_blue)
                    log(R.string.log_dfu_a11_step3_tick, LogType.INFO, sec)
                    delay(1000)
                }

                onHintUpdate(context.getString(R.string.dfu_done_hint, "VOL DOWN"), R.color.accent_green)
                log(R.string.log_dfu_finish, LogType.SUCCESS, "VOL DOWN")
                onButtonTextUpdate(context.getString(R.string.btn_timer))
                onCompleted()
                return@launch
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

    fun stop(profile: DfuChipProfile, logCancel: Boolean) {
        timerJob?.cancel()
        onButtonTextUpdate(context.getString(R.string.btn_timer))
        resetHint(profile)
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
