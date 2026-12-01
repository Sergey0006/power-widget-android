package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Горизонтальная шкала суток (00:00–24:00).
 * Зелёным закрашено время со светом, красным — интервалы отключений,
 * вертикальная метка показывает текущее время.
 */
class TimelineBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var offIntervals: List<Pair<Int, Int>> = emptyList()
    private var nowMinutes: Int = -1

    private val onPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.timeline_power_on)
    }
    private val offPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.timeline_power_off)
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_primary)
        strokeWidth = 3f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    private val barRect = RectF()
    private val clipPath = Path()

    /** Принимает интервалы вида "HH:MM-HH:MM" и текущее время "HH:MM". */
    fun setData(intervals: List<String>, now: String?) {
        offIntervals = intervals.mapNotNull { parseInterval(it) }
        nowMinutes = now?.let { parseMinutes(it) } ?: -1
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (22 * resources.displayMetrics.density).toInt()
        val height = resolveSize(desired, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val markerPad = 4f * density
        val radius = 7f * density

        barRect.set(0f, markerPad, width.toFloat(), height - markerPad)

        // Скругляем всю шкалу, интервалы рисуем внутри маски
        clipPath.reset()
        clipPath.addRoundRect(barRect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(barRect, onPaint)
        for ((start, end) in offIntervals) {
            val left = barRect.left + barRect.width() * start / DAY_MINUTES
            val right = barRect.left + barRect.width() * end / DAY_MINUTES
            canvas.drawRect(left, barRect.top, right, barRect.bottom, offPaint)
        }
        canvas.restore()

        // Метка «сейчас»
        if (nowMinutes in 0..DAY_MINUTES) {
            val x = (barRect.width() * nowMinutes / DAY_MINUTES).coerceIn(markerPad, width - markerPad)
            canvas.drawLine(x, markerPaint.strokeWidth / 2, x, height - markerPaint.strokeWidth / 2, markerPaint)
        }
    }

    private fun parseInterval(raw: String): Pair<Int, Int>? {
        val parts = raw.split("-")
        if (parts.size != 2) return null
        val start = parseMinutes(parts[0]) ?: return null
        val end = parseMinutes(parts[1]) ?: return null
        return if (end > start) start to end else null
    }

    private fun parseMinutes(hm: String): Int? {
        val p = hm.trim().split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return (h * 60 + m).coerceIn(0, DAY_MINUTES)
    }

    companion object {
        private const val DAY_MINUTES = 24 * 60
    }
}
