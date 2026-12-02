package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Светящееся неоновое кольцо прогресса для стиля «Кольцо EcoFlow».
 */
class EnergyRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var progress = 0.65f
    private var powerState: Boolean? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tipDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val arcRect = RectF()

    /** Задаёт долю прогресса (0..1) и состояние питания (true / false / null). */
    fun setState(progressFraction: Float, isPowerOn: Boolean?) {
        progress = progressFraction.coerceIn(0.03f, 1f)
        powerState = isPowerOn
        updateColors()
        invalidate()
    }

    private fun updateColors() {
        val mainColor = when (powerState) {
            true -> Color.parseColor("#10B981")
            false -> Color.parseColor("#EF4444")
            null -> Color.parseColor("#3B82F6")
        }
        val midGlow = when (powerState) {
            true -> Color.parseColor("#5510B981")
            false -> Color.parseColor("#55EF4444")
            null -> Color.parseColor("#553B82F6")
        }
        val wideGlow = when (powerState) {
            true -> Color.parseColor("#2410B981")
            false -> Color.parseColor("#24EF4444")
            null -> Color.parseColor("#243B82F6")
        }
        arcPaint.color = mainColor
        innerGlowPaint.color = midGlow
        outerGlowPaint.color = wideGlow
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val d = resources.displayMetrics.density
        val stroke = 9f * d
        val pad = stroke + 6f * d

        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        innerGlowPaint.strokeWidth = stroke + 6f * d
        outerGlowPaint.strokeWidth = stroke + 13f * d

        val size = minOf(width, height).toFloat()
        val left = (width - size) / 2f + pad
        val top = (height - size) / 2f + pad
        val right = left + size - 2f * pad
        val bottom = top + size - 2f * pad
        arcRect.set(left, top, right, bottom)

        canvas.drawOval(arcRect, trackPaint)

        val sweep = 360f * progress
        canvas.drawArc(arcRect, -90f, sweep, false, outerGlowPaint)
        canvas.drawArc(arcRect, -90f, sweep, false, innerGlowPaint)
        canvas.drawArc(arcRect, -90f, sweep, false, arcPaint)

        // Яркая точка на кончике дуги прогресса
        val radius = arcRect.width() / 2f
        val angleRad = Math.toRadians((-90f + sweep).toDouble())
        val dotX = arcRect.centerX() + radius * cos(angleRad).toFloat()
        val dotY = arcRect.centerY() + radius * sin(angleRad).toFloat()
        canvas.drawCircle(dotX, dotY, 4.5f * d, tipDotPaint)
    }
}
