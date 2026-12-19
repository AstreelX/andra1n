package net.astreel.andra1n.core

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Управляет языком приложения (EN / RU) через AppCompatDelegate + SharedPreferences.
 */
object LocaleHelper {

    private const val PREFS_NAME = "andra1n_settings"
    private const val KEY_LANG = "app_lang"

    fun applySavedLocale(context: Context) {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANG, null)
        if (!saved.isNullOrBlank()) {
            val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            if (current != saved) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(saved))
            }
        }
    }

    fun isRussian(context: Context): Boolean {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val lang = if (!appLocales.isEmpty) {
            appLocales[0]?.language
        } else {
            context.resources.configuration.locales[0]?.language ?: Locale.getDefault().language
        }
        return lang.equals("ru", ignoreCase = true)
    }

    fun setLanguage(context: Context, langTag: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, langTag)
            .apply()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(langTag))
    }

    fun toggleLanguage(context: Context) {
        val nextLang = if (isRussian(context)) "en" else "ru"
        setLanguage(context, nextLang)
    }
}
