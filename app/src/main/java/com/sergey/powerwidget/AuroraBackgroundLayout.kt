package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.widget.ScrollView

/**
 * Контейнер с атмосферным фоном экрана: поддержка палитр «Ночная лампа», «Строгий Графит» и «Аврора».
 */
class AuroraBackgroundLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    private var powerState: Boolean? = null
    private var palette: ThemePalette = AppTheme.paletteFor(AppTheme.THEME_LAMP)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
    }

    init {
        setWillNotDraw(false)
    }

    /** Применяет палитру визуальной темы и перерисовывает градиент. */
    fun setThemePalette(newPalette: ThemePalette) {
        if (palette.id == newPalette.id) return
        palette = newPalette
        updateShader()
        invalidate()
    }

    /** Устанавливает состояние питания: true — свет есть, false — света нет, null — загрузка. */
    fun setPowerState(isPowerOn: Boolean?) {
        if (powerState == isPowerOn && (!palette.hasRadialGlow || bgPaint.shader != null)) return
        powerState = isPowerOn
        updateShader()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShader()
    }

    private fun updateShader() {
        if (!palette.hasRadialGlow) {
            bgPaint.shader = null
            return
        }
        if (width <= 0 || height <= 0) return
        val glowColor = when (powerState) {
            true -> palette.glowOnColor
            false -> palette.glowOffColor
            null -> palette.glowLoadColor
        }
        val midColor = when (powerState) {
            true -> palette.midOnColor
            false -> palette.midOffColor
            null -> palette.midLoadColor
        }
        val radius = width * 0.95f
        bgPaint.shader = RadialGradient(
            width * 0.5f,
            height * 0.04f,
            radius,
            intArrayOf(glowColor, midColor, palette.baseBgColor),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(palette.baseBgColor)
        if (palette.hasRadialGlow && bgPaint.shader != null) {
            canvas.drawRect(0f, scrollY.toFloat(), width.toFloat(), (scrollY + height).toFloat(), bgPaint)
        }
        super.onDraw(canvas)
    }
}
