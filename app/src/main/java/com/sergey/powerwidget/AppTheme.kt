package com.sergey.powerwidget

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * Палитра визуальной темы экрана «Монитора Света».
 */
data class ThemePalette(
    val id: String,
    val baseBgColor: Int,
    val glowOnColor: Int,
    val midOnColor: Int,
    val glowOffColor: Int,
    val midOffColor: Int,
    val glowLoadColor: Int,
    val midLoadColor: Int,
    val hasRadialGlow: Boolean,
    val cardBgColor: Int,
    val cardStrokeColor: Int,
    val heroCardBgColor: Int,
    val heroStrokeOnColor: Int,
    val heroStrokeOffColor: Int,
    val powerOnAccent: Int,
    val powerOnPrimaryFill: Int,
    val powerOnPrimaryText: Int,
    val powerOffAccent: Int,
    val waveMidColor: Int
)

/**
 * Хранилище тем оформления («Ночная лампа» — новый Cockpit и «Аврора» — классический стиль)
 * и генератор скруглённых подложек под активную палитру.
 */
object AppTheme {

    const val THEME_LAMP = "lamp"
    const val THEME_AURORA = "aurora"

    private const val KEY_APP_THEME = "app_visual_theme"

    private val lampPalette = ThemePalette(
        id = THEME_LAMP,
        baseBgColor = Color.parseColor("#07090E"),
        glowOnColor = Color.parseColor("#47F59E0B"),
        midOnColor = Color.parseColor("#1C78350F"),
        glowOffColor = Color.parseColor("#42E11D48"),
        midOffColor = Color.parseColor("#1A4C0519"),
        glowLoadColor = Color.parseColor("#33D97706"),
        midLoadColor = Color.parseColor("#14451A03"),
        hasRadialGlow = true,
        cardBgColor = Color.parseColor("#121620"),
        cardStrokeColor = Color.parseColor("#22FFFFFF"),
        heroCardBgColor = Color.parseColor("#151A26"),
        heroStrokeOnColor = Color.parseColor("#59FBBF24"),
        heroStrokeOffColor = Color.parseColor("#59FB7185"),
        powerOnAccent = Color.parseColor("#FBBF24"),
        powerOnPrimaryFill = Color.parseColor("#D97706"),
        powerOnPrimaryText = Color.WHITE,
        powerOffAccent = Color.parseColor("#FB7185"),
        waveMidColor = Color.parseColor("#F97316")
    )

    private val auroraPalette = ThemePalette(
        id = THEME_AURORA,
        baseBgColor = Color.parseColor("#090D16"),
        glowOnColor = Color.parseColor("#6614B8A6"),
        midOnColor = Color.parseColor("#28064E3B"),
        glowOffColor = Color.parseColor("#70EF4444"),
        midOffColor = Color.parseColor("#2A7F1D1D"),
        glowLoadColor = Color.parseColor("#4D0EA5E9"),
        midLoadColor = Color.parseColor("#1F1E3A8A"),
        hasRadialGlow = true,
        cardBgColor = Color.parseColor("#14FFFFFF"),
        cardStrokeColor = Color.parseColor("#24FFFFFF"),
        heroCardBgColor = Color.parseColor("#18FFFFFF"),
        heroStrokeOnColor = Color.parseColor("#552DD4BF"),
        heroStrokeOffColor = Color.parseColor("#55F87171"),
        powerOnAccent = Color.parseColor("#2DD4BF"),
        powerOnPrimaryFill = Color.parseColor("#14B8A6"),
        powerOnPrimaryText = Color.WHITE,
        powerOffAccent = Color.parseColor("#F87171"),
        waveMidColor = Color.parseColor("#F59E0B")
    )

    fun getTheme(context: Context): String {
        val raw = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_APP_THEME, THEME_LAMP)
        return if (raw == THEME_AURORA) THEME_AURORA else THEME_LAMP
    }

    fun setTheme(context: Context, themeId: String) {
        val safe = if (themeId == THEME_AURORA) THEME_AURORA else THEME_LAMP
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_THEME, safe)
            .apply()
    }

    fun paletteFor(themeId: String): ThemePalette =
        if (themeId == THEME_AURORA) auroraPalette else lampPalette

    fun getPalette(context: Context): ThemePalette = paletteFor(getTheme(context))

    /** Создаёт скруглённую подложку с заданной заливкой и контуром под текущую тему. */
    fun makeRoundedDrawable(
        fillColor: Int,
        strokeColor: Int,
        cornerDp: Float,
        strokeDp: Float = 1f,
        density: Float
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = cornerDp * density
            val strokePx = (strokeDp * density).toInt()
            if (strokePx > 0 && strokeColor != 0) {
                setStroke(strokePx, strokeColor)
            }
        }
    }

    /** Возвращает цвет с изменённой альфой (0..255). */
    fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
    }
}
