package net.astreel.andra1n.ui

import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance

/**
 * Позволяет плавно проявлять только что добавленную строку лога,
 * меняя прозрачность цвета текста без перерисовки всего лога.
 * Добавляется в конец spannable-строки, чтобы применяться после ForegroundColorSpan.
 */
class FadeInSpan(startAlpha: Int = 0) : CharacterStyle(), UpdateAppearance {

    var alpha: Int = startAlpha.coerceIn(0, 255)

    override fun updateDrawState(tp: TextPaint) {
        val a = alpha
        tp.color = (tp.color and 0x00FFFFFF) or (a shl 24)
        if (tp.bgColor != 0) {
            tp.bgColor = (tp.bgColor and 0x00FFFFFF) or (a shl 24)
        }
    }
}
