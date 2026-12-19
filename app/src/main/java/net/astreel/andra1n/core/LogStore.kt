package net.astreel.andra1n.core

import android.content.Context
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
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

    sealed class Entry {
        abstract val timestamp: String
        abstract val type: LogType

        data class Raw(
            override val timestamp: String,
            val text: String,
            override val type: LogType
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

    fun addRaw(text: String, type: LogType): Pair<Entry, Boolean> {
        val entry = Entry.Raw(timeFormat.format(Date()), text, type)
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

    fun renderEntry(context: Context, entry: Entry): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        appendFormatted(context, sb, entry)
        return sb
    }

    fun render(context: Context): SpannableStringBuilder {
        val snapshot = synchronized(lock) { entries.toList() }
        val sb = SpannableStringBuilder()
        for (entry in snapshot) {
            appendFormatted(context, sb, entry)
        }
        return sb
    }

    private fun appendFormatted(context: Context, sb: SpannableStringBuilder, entry: Entry) {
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
        val line = "[${entry.timestamp}] $msg\n"
        val start = sb.length
        sb.append(line)
        val colorRes = when (entry.type) {
            LogType.NORMAL -> R.color.text_primary
            LogType.INFO -> R.color.accent_blue
            LogType.SUCCESS -> R.color.accent_green
            LogType.WARN -> R.color.accent_amber
            LogType.ERROR -> R.color.accent_red
        }
        sb.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(context, colorRes)),
            start,
            sb.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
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
