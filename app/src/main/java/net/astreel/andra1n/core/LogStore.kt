package net.astreel.andra1n.core

import android.content.Context
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import net.astreel.andra1n.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Хранит экранные логи и экземпляр DiagnosticLogger на уровне процесса,
 * чтобы пересоздание Activity (например, при смене языка RU <-> EN)
 * не сбрасывало логи, не пересоздавало .txt файл и мгновенно переводило
 * все системные строки лога на новый язык.
 */
object LogStore {

    enum class LogType {
        NORMAL, INFO, SUCCESS, WARN, ERROR
    }

    enum class LogSource {
        APP, USB, TOOL
    }

    sealed class Entry {
        abstract val timestamp: String
        abstract val type: LogType

        data class Raw(
            override val timestamp: String,
            val text: String,
            override val type: LogType,
            val source: LogSource = LogSource.APP,
            val isBlockArt: Boolean = false
        ) : Entry()

        data class Res(
            override val timestamp: String,
            @StringRes val resId: Int,
            val formatArgs: List<Any>,
            override val type: LogType
        ) : Entry()
    }

    private const val MAX_ENTRIES = 1200
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val entries = mutableListOf<Entry>()
    private val lock = Any()
    private val tagRegex = Regex("^(\\[[A-Za-z0-9_]{1,16}\\])\\s*")

    @Volatile
    var isInitialized: Boolean = false
        private set

    private var diagLogger: DiagnosticLogger? = null

    fun ensureLogger(context: Context): DiagnosticLogger {
        synchronized(lock) {
            val existing = diagLogger
            if (existing != null) return existing
            val created = DiagnosticLogger(context.applicationContext)
            created.init()
            diagLogger = created
            return created
        }
    }

    fun markInitialized() {
        isInitialized = true
    }

    fun addRaw(text: String, type: LogType): Pair<Entry, Boolean> =
        addRaw(text, type, null)

    fun addRaw(text: String, type: LogType, source: LogSource?): Pair<Entry, Boolean> {
        val src = source ?: if (text.startsWith("[USB")) LogSource.USB else LogSource.APP
        val art = src == LogSource.TOOL && isBlockArtLine(text)
        val entry = Entry.Raw(timeFormat.format(Date()), text, type, src, isBlockArt = art)
        val trimmed = synchronized(lock) {
            entries.add(entry)
            trimLocked()
        }
        return Pair(entry, trimmed)
    }

    fun addRes(@StringRes resId: Int, type: LogType, vararg args: Any): Pair<Entry, Boolean> {
        val entry = Entry.Res(timeFormat.format(Date()), resId, args.toList(), type)
        val trimmed = synchronized(lock) {
            entries.add(entry)
            trimLocked()
        }
        return Pair(entry, trimmed)
    }

    fun clearScreen() {
        synchronized(lock) {
            entries.clear()
        }
    }

    fun renderEntry(
        context: Context,
        entry: Entry,
        showArtTimestamp: Boolean = true
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        appendFormatted(context, sb, entry, showArtTimestamp)
        return sb
    }

    fun render(context: Context, showArtTimestamp: Boolean = true): SpannableStringBuilder {
        val snapshot = synchronized(lock) { entries.toList() }
        val sb = SpannableStringBuilder()
        for (entry in snapshot) {
            appendFormatted(context, sb, entry, showArtTimestamp)
        }
        return sb
    }

    private fun appendColored(sb: SpannableStringBuilder, text: String, color: Int, background: Int? = null) {
        val start = sb.length
        sb.append(text)
        sb.setSpan(
            ForegroundColorSpan(color),
            start,
            sb.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        if (background != null) {
            sb.setSpan(
                BackgroundColorSpan(background),
                start,
                sb.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    internal fun isBlockArtLine(text: String): Boolean {
        val stripped = Ansi.strip(text)
        if (stripped.isEmpty()) return false
        if (stripped.length >= 40 && stripped.all { it == '=' }) return true
        var hasBlock = false
        for (ch in stripped) {
            when (ch) {
                '▄', '▀', '█' -> hasBlock = true
                ' ', '\t' -> Unit
                else -> return false
            }
        }
        return hasBlock
    }

    private fun appendFormatted(
        context: Context,
        sb: SpannableStringBuilder,
        entry: Entry,
        showArtTimestamp: Boolean = true
    ) {
        if (entry is Entry.Raw && entry.isBlockArt && !showArtTimestamp) {
            appendRawToolSegments(context, sb, entry, when (entry.type) {
                LogType.ERROR -> R.color.accent_red
                LogType.WARN -> R.color.accent_amber
                LogType.SUCCESS -> R.color.accent_green
                else -> null
            })
            sb.append("\n")
            return
        }
        val ts = "[${entry.timestamp}] "
        val tsStart = sb.length
        sb.append(ts)
        val tsEnd = sb.length
        sb.setSpan(RelativeSizeSpan(0.78f), tsStart, tsEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(context, R.color.text_muted)),
            tsStart,
            tsEnd,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        val typeColor = when (entry.type) {
            LogType.ERROR -> R.color.accent_red
            LogType.WARN -> R.color.accent_amber
            LogType.SUCCESS -> R.color.accent_green
            else -> null
        }

        if (entry is Entry.Raw && entry.source == LogSource.TOOL) {
            appendRawToolSegments(context, sb, entry, typeColor)
            sb.append("\n")
            return
        }

        val msg = when (entry) {
            is Entry.Raw -> entry.text
            is Entry.Res -> {
                if (entry.formatArgs.isEmpty()) {
                    context.getString(entry.resId)
                } else {
                    context.getString(entry.resId, *entry.formatArgs.toTypedArray())
                }
            }
        }

        val isUsb = msg.startsWith("[USB") || (entry is Entry.Raw && entry.source == LogSource.USB)
        val baseColor = ContextCompat.getColor(
            context,
            typeColor ?: if (isUsb) R.color.accent_green else R.color.accent_blue
        )

        val tag = tagRegex.find(msg)
        if (tag != null) {
            val tagText = tag.groupValues[1]
            val rest = msg.substring(tag.range.last + 1)
            val tagStart = sb.length
            sb.append(tagText)
            val tagEnd = sb.length
            if (rest.isNotEmpty()) sb.append(" ")
            sb.setSpan(RelativeSizeSpan(0.78f), tagStart, tagEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(
                ForegroundColorSpan(ContextCompat.getColor(context, R.color.text_muted)),
                tagStart,
                tagEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (rest.isNotEmpty()) appendColored(sb, rest, baseColor)
        } else {
            appendColored(sb, msg, baseColor)
        }
        sb.append("\n")
    }

    private fun appendRawToolSegments(
        context: Context,
        sb: SpannableStringBuilder,
        entry: Entry.Raw,
        typeColor: Int?
    ) {
        // Вывод бинарника: цвета из ANSI. Если ANSI нет — белый,
        // но классифицированные WARN/ERROR/SUCCESS подсвечиваем по типу.
        val segments = Ansi.parse(entry.text)
        if (segments.isEmpty()) return
        val hasAnsiColor = segments.any { it.color != null || it.background != null }
        val fallbackColor = if (!hasAnsiColor && typeColor != null) {
            ContextCompat.getColor(context, typeColor)
        } else {
            ContextCompat.getColor(context, R.color.text_primary)
        }
        for (segment in segments) {
            val color = segment.color ?: fallbackColor
            appendColored(sb, segment.text, color, segment.background)
        }
    }

    fun plainText(context: Context): String = render(context).toString()

    private fun trimLocked(): Boolean {
        if (entries.size > MAX_ENTRIES) {
            entries.subList(0, entries.size - MAX_ENTRIES + 200).clear()
            return true
        }
        return false
    }
}
