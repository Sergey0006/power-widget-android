package com.sergey.powerwidget

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Помощник переключения языка приложения (Українська / English).
 * Если у пользователя ранее был сохранён другой код языка, автоматически переходит на украинский.
 */
object LocaleHelper {

    const val KEY_APP_LANGUAGE = "app_language"
    const val LANG_UK = "uk"
    const val LANG_EN = "en"

    fun getLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_APP_LANGUAGE, LANG_UK) ?: LANG_UK
        return when (saved) {
            LANG_UK, LANG_EN -> saved
            else -> LANG_UK
        }
    }

    fun setLanguage(context: Context, langCode: String) {
        val safe = when (langCode) {
            LANG_UK, LANG_EN -> langCode
            else -> LANG_UK
        }
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_LANGUAGE, safe)
            .apply()
    }

    fun wrap(context: Context): Context {
        val lang = getLanguage(context)
        val locale = getLocaleForCode(lang)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    fun getLocaleForCode(langCode: String): Locale {
        return when (langCode) {
            LANG_EN -> Locale.ENGLISH
            else -> Locale("uk", "UA")
        }
    }

    fun getLanguageDisplayName(langCode: String): String {
        return when (langCode) {
            LANG_EN -> "English"
            else -> "Українська"
        }
    }
}
