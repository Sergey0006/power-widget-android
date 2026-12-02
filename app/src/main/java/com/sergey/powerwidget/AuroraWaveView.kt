package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Плавная светящаяся волна суток для стиля «Аврора Glass»:
 * показывает профиль отключений по 24 часам и отметку текущего времени.
 */
class AuroraWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val hourlyValues = FloatArray(24) { 0.15f }
    private var nowMinutes = -1
    private var nowText: String? = null
    private var isPowerOn = true

    private val wavePath = Path()
    private val areaPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val mainStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val nowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
    }
    private val nowTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    /** Обновляет почасовые значения волны по списку интервалов "HH:MM-HH:MM" и текущему времени. */
    fun setData(intervals: List<String>, now: String?, powerOn: Boolean) {
        isPowerOn = powerOn
        nowText = now
        nowMinutes = now?.let { parseMinutes(it) } ?: -1

        val parsed = intervals.mapNotNull { parseInterval(it) }
        for (h in 0 until 24) {
            val hs = h * 60
            val he = (h + 1) * 60
            var offMins = 0
            for ((s, e) in parsed) {
                val ov = minOf(e, he) - maxOf(s, hs)
                if (ov > 0) offMins += ov
            }
            // Сглаженное значение от 0.12 (свет есть) до 0.94 (отключение)
            val ratio = (offMins / 60f).coerceIn(0f, 1f)
            hourlyValues[h] = 0.12f + ratio * 0.82f
        }
        updatePaints()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (76 * resources.displayMetrics.density).toInt()
        val height = resolveSize(desired, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePaints()
    }

    private fun updatePaints() {
        val d = resources.displayMetrics.density
        val strokeColor = if (isPowerOn) Color.parseColor("#34D399") else Color.parseColor("#F87171")
        val glowColor = if (isPowerOn) Color.parseColor("#4434D399") else Color.parseColor("#44F87171")
        val fillTop = if (isPowerOn) Color.parseColor("#5510B981") else Color.parseColor("#55EF4444")

        mainStrokePaint.color = strokeColor
        mainStrokePaint.strokeWidth = 2.4f * d
        glowStrokePaint.color = glowColor
        glowStrokePaint.strokeWidth = 7f * d

        if (height > 0) {
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                fillTop, Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val d = resources.displayMetrics.density
        val topPad = 18f * d
        val bottomPad = 6f * d
        val drawH = (height - topPad - bottomPad).coerceAtLeast(10f)
        val stepX = width.toFloat() / 23f

        val ptsX = FloatArray(24) { i -> i * stepX }
        val ptsY = FloatArray(24) { i -> topPad + drawH * (1f - hourlyValues[i]) }

        wavePath.reset()
        wavePath.moveTo(ptsX[0], ptsY[0])
        for (i in 0 until 23) {
            val midX = (ptsX[i] + ptsX[i + 1]) / 2f
            wavePath.cubicTo(midX, ptsY[i], midX, ptsY[i + 1], ptsX[i + 1], ptsY[i + 1])
        }

        areaPath.reset()
        areaPath.addPath(wavePath)
        areaPath.lineTo(width.toFloat(), height - bottomPad)
        areaPath.lineTo(0f, height - bottomPad)
        areaPath.close()

        canvas.drawPath(areaPath, fillPaint)
        canvas.drawPath(wavePath, glowStrokePaint)
        canvas.drawPath(wavePath, mainStrokePaint)

        if (nowMinutes in 0..1440) {
            val x = (width * nowMinutes / 1440f).coerceIn(18f * d, width - 18f * d)
            canvas.drawLine(x, topPad - 2f * d, x, height - bottomPad, nowLinePaint)
            nowText?.let {
                canvas.drawText(it, x, 12f * d, nowTextPaint)
            }
        }
    }

    private fun parseInterval(raw: String): Pair<Int, Int>? {
        val parts = raw.split("-")
        if (parts.size != 2) return null
        val s = parseMinutes(parts[0]) ?: return null
        val e = parseMinutes(parts[1]) ?: return null
        return if (e > s) s to e else null
    }

    private fun parseMinutes(hm: String): Int? {
        val p = hm.trim().split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return (h * 60 + m).coerceIn(0, 1440)
    }
}
