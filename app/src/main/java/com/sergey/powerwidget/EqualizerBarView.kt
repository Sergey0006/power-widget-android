package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Почасовой светодиодный эквалайзер (24 столбика) для стиля «Кольцо EcoFlow».
 */
class EqualizerBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // Доля отсутствия света в каждом часе (0..1)
    private val hourOffRatio = FloatArray(24) { 0f }
    private var currentHour = -1

    private val onPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
    private val partialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
    private val offPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
    private val currentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val barRect = RectF()

    /** Принимает интервалы вида "HH:MM-HH:MM" и текущее время "HH:MM". */
    fun setData(intervals: List<String>, now: String?) {
        currentHour = now?.trim()?.split(":")?.firstOrNull()?.toIntOrNull()?.coerceIn(0, 23) ?: -1
        val parsed = intervals.mapNotNull { parseInterval(it) }
        for (h in 0 until 24) {
            val hs = h * 60
            val he = (h + 1) * 60
            var offMins = 0
            for ((s, e) in parsed) {
                val ov = minOf(e, he) - maxOf(s, hs)
                if (ov > 0) offMins += ov
            }
            hourOffRatio[h] = (offMins / 60f).coerceIn(0f, 1f)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (42 * resources.displayMetrics.density).toInt()
        val height = resolveSize(desired, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val d = resources.displayMetrics.density
        val gap = 2.5f * d
        val barW = ((width - gap * 23f) / 24f).coerceAtLeast(2f)
        val radius = 3f * d
        val topPad = 2f * d
        val bottomY = height - 2f * d
        val maxH = (bottomY - topPad).coerceAtLeast(6f)

        for (h in 0 until 24) {
            val ratio = hourOffRatio[h]
            val paint = when {
                ratio >= 0.75f -> offPaint
                ratio >= 0.15f -> partialPaint
                else -> onPaint
            }
            val heightFrac = when {
                ratio >= 0.75f -> 1.0f
                ratio >= 0.15f -> 0.72f
                else -> 0.42f
            }
            val left = h * (barW + gap)
            val right = left + barW
            val top = bottomY - maxH * heightFrac
            barRect.set(left, top, right, bottomY)
            canvas.drawRoundRect(barRect, radius, radius, paint)

            if (h == currentHour) {
                canvas.drawRoundRect(barRect, radius, radius, currentStrokePaint)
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
