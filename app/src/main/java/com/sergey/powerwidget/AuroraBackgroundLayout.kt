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
 * Контейнер с атмосферным фоном «Аврора»: мягкое радиальное свечение сверху
 * меняется в зависимости от состояния питания (зелёное / красное / синее при загрузке).
 */
class AuroraBackgroundLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    private var powerState: Boolean? = null
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
    }
    private val baseBgColor = Color.parseColor("#090D16")

    init {
        setWillNotDraw(false)
    }

    /** Устанавливает состояние питания: true — свет есть, false — света нет, null — загрузка. */
    fun setPowerState(isPowerOn: Boolean?) {
        if (powerState == isPowerOn && bgPaint.shader != null) return
        powerState = isPowerOn
        updateShader()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShader()
    }

    private fun updateShader() {
        if (width <= 0 || height <= 0) return
        val glowColor = when (powerState) {
            true -> Color.parseColor("#7310B981")
            false -> Color.parseColor("#78EF4444")
            null -> Color.parseColor("#593B82F6")
        }
        val midColor = when (powerState) {
            true -> Color.parseColor("#2A064E3B")
            false -> Color.parseColor("#2E7F1D1D")
            null -> Color.parseColor("#241E3A8A")
        }
        val radius = width * 0.95f
        bgPaint.shader = RadialGradient(
            width * 0.5f,
            height * 0.04f,
            radius,
            intArrayOf(glowColor, midColor, baseBgColor),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(baseBgColor)
        if (bgPaint.shader != null) {
            canvas.drawRect(0f, scrollY.toFloat(), width.toFloat(), (scrollY + height).toFloat(), bgPaint)
        }
        super.onDraw(canvas)
    }
}
