package net.astreel.andra1n.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.text.Spannable
import android.text.Spanned
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ScrollView
import android.widget.TextView
import net.astreel.andra1n.core.LogStore
import kotlin.math.abs

/**
 * Контроллер терминала логов: размер шрифта, отрисовка строк,
 * плавный автоскролл и fade-in новых записей.
 */
class LogViewController(
    private val context: Context,
    private val tvLogs: TextView,
    private val scrollLogs: ScrollView,
    private val isActivityAlive: () -> Boolean
) {
    companion object {
        private const val LOG_VIEW_PREFS = "andra1n_log_view_prefs"
        private const val KEY_LOG_FONT_SP = "log_font_sp_v2"
        private const val DEFAULT_LOG_FONT_SP = 9.5f
        private const val ART_TIMESTAMP_MAX_FONT_SP = 10.5f
        private val LOG_FONT_SIZES = floatArrayOf(9.5f, 10.5f, 11.5f, 12.5f)
        private const val SCROLL_BOTTOM_THRESHOLD_PX = 48
    }

    private val prefs = context.getSharedPreferences(LOG_VIEW_PREFS, Context.MODE_PRIVATE)

    var logFontSp = DEFAULT_LOG_FONT_SP
        private set

    private var logScrollAnimator: ValueAnimator? = null
    private val logFadeAnimators = mutableSetOf<ValueAnimator>()
    private var logAutoScroll = true
    private var logUserTouching = false
    private var suppressLogScrollTracking = false
    private var logScrollFollowPending = false

    val showArtTimestamps: Boolean
        get() = logFontSp <= ART_TIMESTAMP_MAX_FONT_SP + 0.01f

    private val layoutChangeListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (logAutoScroll && !logUserTouching) {
            scrollLogsToBottom(true)
        }
    }

    init {
        loadPrefs()
    }

    fun attach() {
        scrollLogs.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    logUserTouching = true
                    cancelLogScrollAnimation()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    logUserTouching = false
                    logAutoScroll = isLogScrolledToBottom()
                }
            }
            false
        }
        scrollLogs.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!suppressLogScrollTracking) {
                logAutoScroll = isLogScrolledToBottom()
            }
        }
        tvLogs.addOnLayoutChangeListener(layoutChangeListener)
    }

    fun detach() {
        cancelLogAnimations()
        tvLogs.removeOnLayoutChangeListener(layoutChangeListener)
        scrollLogs.setOnTouchListener(null)
        scrollLogs.setOnScrollChangeListener(null)
    }

    fun renderInitial() {
        tvLogs.setTextSize(TypedValue.COMPLEX_UNIT_SP, logFontSp)
        tvLogs.text = LogStore.render(context, showArtTimestamps)
        scrollLogs.post { scrollLogsToBottom(false) }
    }

    fun appendEntry(entry: LogStore.Entry, trimmed: Boolean) {
        val shouldFollow = logAutoScroll && !logUserTouching
        if (trimmed) {
            cancelLogAnimations()
            tvLogs.text = LogStore.render(context, showArtTimestamps)
        } else {
            val rendered = LogStore.renderEntry(context, entry, showArtTimestamps)
            val fade = FadeInSpan(0)
            rendered.setSpan(fade, 0, rendered.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            tvLogs.append(rendered)
            animateLogLineFade(fade)
        }
        if (shouldFollow) {
            // После переразметки TextView сработает layout-listener и докрутит до нового низа.
            scrollLogs.post { scrollLogsToBottom(!trimmed) }
        }
    }

    fun clear() {
        cancelLogAnimations()
        logAutoScroll = true
        tvLogs.text = ""
    }

    fun zoomIn(): Float? = changeFontSize { current ->
        LOG_FONT_SIZES.firstOrNull { it > current + 0.05f } ?: LOG_FONT_SIZES.last()
    }

    fun zoomOut(): Float? = changeFontSize { current ->
        LOG_FONT_SIZES.lastOrNull { it < current - 0.05f } ?: LOG_FONT_SIZES.first()
    }

    private fun changeFontSize(nextSize: (Float) -> Float): Float? {
        val current = logFontSp
        val target = nextSize(current)
        if (target == current) return null
        val previousShowArtTimestamps = showArtTimestamps
        logFontSp = target
        savePrefs()
        applyDisplayOptions(previousShowArtTimestamps)
        return target
    }

    private fun loadPrefs() {
        logFontSp = prefs.getFloat(KEY_LOG_FONT_SP, DEFAULT_LOG_FONT_SP)
            .coerceIn(LOG_FONT_SIZES.first(), LOG_FONT_SIZES.last())
    }

    private fun savePrefs() {
        prefs.edit().putFloat(KEY_LOG_FONT_SP, logFontSp).apply()
    }

    private fun applyDisplayOptions(previousShowArtTimestamps: Boolean) {
        val wasAtBottom = isLogScrolledToBottom()
        val oldScrollY = scrollLogs.scrollY
        cancelLogScrollAnimation()
        tvLogs.setTextSize(TypedValue.COMPLEX_UNIT_SP, logFontSp)
        if (showArtTimestamps != previousShowArtTimestamps) {
            cancelLogAnimations()
            tvLogs.text = LogStore.render(context, showArtTimestamps)
        }
        scrollLogs.post {
            cancelLogScrollAnimation()
            if (wasAtBottom) {
                scrollLogsToBottom(false)
            } else {
                scrollLogsTo(oldScrollY.coerceAtLeast(0))
            }
        }
    }

    private fun isLogScrolledToBottom(): Boolean {
        val child = scrollLogs.getChildAt(0) ?: return true
        val contentBottom = child.bottom + scrollLogs.paddingBottom
        return contentBottom - (scrollLogs.height + scrollLogs.scrollY) <= SCROLL_BOTTOM_THRESHOLD_PX
    }

    private fun scrollLogsTo(y: Int) {
        suppressLogScrollTracking = true
        scrollLogs.scrollTo(0, y)
        suppressLogScrollTracking = false
    }

    private fun cancelLogScrollAnimation() {
        logScrollFollowPending = false
        logScrollAnimator?.cancel()
        logScrollAnimator = null
    }

    private fun scrollLogsToBottom(smooth: Boolean = true) {
        if (!isActivityAlive()) return
        val sv = scrollLogs
        val child = sv.getChildAt(0) ?: return
        val targetY = (child.bottom + sv.paddingBottom - sv.height).coerceAtLeast(0)

        if (!smooth || !sv.isAttachedToWindow) {
            cancelLogScrollAnimation()
            if (sv.scrollY != targetY) scrollLogsTo(targetY)
            return
        }

        val startY = sv.scrollY
        if (startY == targetY) return

        if (logScrollAnimator?.isRunning == true) {
            logScrollFollowPending = true
            return
        }

        logScrollFollowPending = false
        val duration = (110L + abs(targetY - startY) / 10L).coerceIn(110L, 210L)
        val animator = ValueAnimator.ofInt(startY, targetY)
        animator.duration = duration
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { scrollLogsTo(it.animatedValue as Int) }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (logScrollAnimator === animation) {
                    logScrollAnimator = null
                }
                if (logScrollFollowPending && logAutoScroll && !logUserTouching) {
                    logScrollFollowPending = false
                    scrollLogsToBottom(true)
                }
            }
        })
        logScrollAnimator = animator
        animator.start()
    }

    private fun animateLogLineFade(fade: FadeInSpan) {
        if (!isActivityAlive()) return
        val animator = ValueAnimator.ofInt(0, 255).apply {
            duration = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                fade.alpha = it.animatedValue as Int
                tvLogs.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    fade.alpha = 255
                    val text = tvLogs.text
                    if (text is Spannable && text.getSpanStart(fade) >= 0) {
                        text.removeSpan(fade)
                    }
                    tvLogs.invalidate()
                    logFadeAnimators.remove(animation)
                }
            })
        }
        logFadeAnimators.add(animator)
        animator.start()
    }

    private fun cancelLogAnimations() {
        cancelLogScrollAnimation()
        logFadeAnimators.toList().forEach { it.cancel() }
        logFadeAnimators.clear()
    }
}
