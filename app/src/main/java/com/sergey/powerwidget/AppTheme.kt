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

    fun getTheme(context: Context): String = THEME_LAMP

    fun paletteFor(themeId: String): ThemePalette = lampPalette

    fun getPalette(context: Context): ThemePalette = lampPalette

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
