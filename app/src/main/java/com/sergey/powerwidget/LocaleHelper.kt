package com.sergey.powerwidget

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Помощник переключения языка приложения (Русский / Українська / English).
 */
object LocaleHelper {

    const val KEY_APP_LANGUAGE = "app_language"
    const val LANG_RU = "ru"
    const val LANG_UK = "uk"
    const val LANG_EN = "en"

    fun getLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_APP_LANGUAGE, LANG_RU) ?: LANG_RU
        return when (saved) {
            LANG_UK, LANG_EN, LANG_RU -> saved
            else -> LANG_RU
        }
    }

    fun setLanguage(context: Context, langCode: String) {
        val safe = when (langCode) {
            LANG_UK, LANG_EN, LANG_RU -> langCode
            else -> LANG_RU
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
            LANG_UK -> Locale("uk", "UA")
            LANG_EN -> Locale.ENGLISH
            else -> Locale("ru", "RU")
        }
    }

    fun getLanguageDisplayName(langCode: String): String {
        return when (langCode) {
            LANG_UK -> "Українська"
            LANG_EN -> "English"
            else -> "Русский"
        }
    }
}
