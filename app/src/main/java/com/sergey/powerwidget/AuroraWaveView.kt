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
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Данные о точке графика при интерактивном просмотре пальцем.
 */
data class WaveScrubInfo(
    val timeHm: String,
    val isPowerOn: Boolean,
    val intervalText: String?
)

/**
 * Интерактивная светящаяся волна суток для стиля «Аврора Glass»:
 * - чётко разделяет периоды со светом (бирюзовый) и отключений (кораллово-красный);
 * - при касании или проведении пальцем показывает точное время и статус этого часа.
 */
class AuroraWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onScrubListener: ((WaveScrubInfo?) -> Unit)? = null

    private val hourlyValues = FloatArray(24) { 0.12f }
    private var parsedIntervals: List<Pair<Int, Int>> = emptyList()
    private var nowMinutes = -1
    private var nowText: String? = null
    private var scrubMinutes = -1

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
        color = Color.parseColor("#B3FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
    }
    private val scrubLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCFFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /** Обновляет почасовые значения волны по списку интервалов "HH:MM-HH:MM" и текущему времени. */
    fun setData(intervals: List<String>, now: String?, @Suppress("UNUSED_PARAMETER") powerOn: Boolean) {
        nowText = now
        nowMinutes = now?.let { PowerRepository.hmToMinutes(it) } ?: -1

        val parsed = intervals.mapNotNull { parseInterval(it) }.sortedBy { it.first }
        parsedIntervals = parsed

        for (h in 0 until 24) {
            val hs = h * 60
            val he = (h + 1) * 60
            var offMins = 0
            for ((s, e) in parsed) {
                val ov = minOf(e, he) - maxOf(s, hs)
                if (ov > 0) offMins += ov
            }
            // Плавный уровень от 0.12 (свет есть) до 0.94 (отключение)
            val ratio = (offMins / 60f).coerceIn(0f, 1f)
            hourlyValues[h] = 0.12f + ratio * 0.82f
        }
        updatePaints()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (86 * resources.displayMetrics.density).toInt()
        val height = resolveSize(desired, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePaints()
    }

    private fun updatePaints() {
        val d = resources.displayMetrics.density
        mainStrokePaint.strokeWidth = 2.5f * d
        glowStrokePaint.strokeWidth = 7.5f * d

        if (height <= 0) return

        val topPad = 20f * d
        val bottomPad = 8f * d
        val waveBottom = (height - bottomPad).coerceAtLeast(topPad + 10f)

        val lineColors = intArrayOf(
            Color.parseColor("#F87171"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#2DD4BF")
        )
        val linePositions = floatArrayOf(0.15f, 0.50f, 0.82f)
        mainStrokePaint.shader = LinearGradient(
            0f, topPad, 0f, waveBottom,
            lineColors, linePositions, Shader.TileMode.CLAMP
        )

        val glowColors = intArrayOf(
            Color.parseColor("#44F87171"),
            Color.parseColor("#33F59E0B"),
            Color.parseColor("#442DD4BF")
        )
        glowStrokePaint.shader = LinearGradient(
            0f, topPad, 0f, waveBottom,
            glowColors, linePositions, Shader.TileMode.CLAMP
        )

        fillPaint.shader = LinearGradient(
            0f, topPad, 0f, waveBottom,
            intArrayOf(
                Color.parseColor("#48EF4444"),
                Color.parseColor("#182DD4BF"),
                Color.parseColor("#00090D16")
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val rawMin = ((event.x / width.toFloat()) * 1440f).roundToInt().coerceIn(0, 1435)
                val steppedMin = (rawMin / 5) * 5
                if (scrubMinutes != steppedMin) {
                    scrubMinutes = steppedMin
                    val info = buildScrubInfo(steppedMin)
                    onScrubListener?.invoke(info)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (scrubMinutes != -1) {
                    scrubMinutes = -1
                    onScrubListener?.invoke(null)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun buildScrubInfo(minute: Int): WaveScrubInfo {
        val hm = formatHm(minute)
        val activeOff = parsedIntervals.firstOrNull { (s, e) -> minute in s until e }
        val isPowerOn = activeOff == null
        val intervalText = activeOff?.let { (s, e) ->
            val endStr = if (e == 1440) "24:00" else formatHm(e)
            "${formatHm(s)}–$endStr"
        }
        return WaveScrubInfo(timeHm = hm, isPowerOn = isPowerOn, intervalText = intervalText)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val d = resources.displayMetrics.density
        val topPad = 20f * d
        val bottomPad = 8f * d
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

        if (scrubMinutes >= 0) {
            // Интерактивный курсор с временем и точкой на кривой
            val rawX = (width * scrubMinutes / 1440f).coerceIn(0f, width.toFloat())
            val lineX = rawX.coerceIn(2f * d, width - 2f * d)
            val labelX = rawX.coerceIn(22f * d, width - 22f * d)
            val curveY = sampleWaveY(rawX, ptsX, ptsY)
            val isOff = parsedIntervals.any { (s, e) -> scrubMinutes in s until e }
            val pointColor = if (isOff) Color.parseColor("#F87171") else Color.parseColor("#2DD4BF")

            canvas.drawLine(lineX, topPad - 2f * d, lineX, height - bottomPad, scrubLinePaint)

            dotHaloPaint.color = if (isOff) Color.parseColor("#55F87171") else Color.parseColor("#552DD4BF")
            dotPaint.color = pointColor
            canvas.drawCircle(lineX, curveY, 8f * d, dotHaloPaint)
            canvas.drawCircle(lineX, curveY, 4.2f * d, dotPaint)

            labelTextPaint.color = Color.WHITE
            canvas.drawText(formatHm(scrubMinutes), labelX, 13f * d, labelTextPaint)
        } else if (nowMinutes in 0..1440) {
            // Метка текущего времени
            val rawX = (width * nowMinutes / 1440f).coerceIn(0f, width.toFloat())
            val lineX = rawX.coerceIn(2f * d, width - 2f * d)
            val labelX = rawX.coerceIn(20f * d, width - 20f * d)
            val curveY = sampleWaveY(rawX, ptsX, ptsY)

            canvas.drawLine(lineX, topPad - 2f * d, lineX, height - bottomPad, nowLinePaint)

            dotPaint.color = Color.WHITE
            canvas.drawCircle(lineX, curveY, 3.2f * d, dotPaint)

            nowText?.let {
                labelTextPaint.color = Color.WHITE
                canvas.drawText(it, labelX, 13f * d, labelTextPaint)
            }
        }
    }

    /** Находит Y на кубической кривой Безье по координате X. */
    private fun sampleWaveY(x: Float, ptsX: FloatArray, ptsY: FloatArray): Float {
        val seg = ((x / width.toFloat()) * 23f).toInt().coerceIn(0, 22)
        val x0 = ptsX[seg]
        val x1 = ptsX[seg + 1]
        val midX = (x0 + x1) / 2f
        val y0 = ptsY[seg]
        val y1 = ptsY[seg + 1]

        var lo = 0f
        var hi = 1f
        for (step in 0 until 8) {
            val mid = (lo + hi) * 0.5f
            val inv = 1f - mid
            val bx = inv * inv * inv * x0 +
                3f * inv * inv * mid * midX +
                3f * inv * mid * mid * midX +
                mid * mid * mid * x1
            if (bx < x) lo = mid else hi = mid
        }
        val t = (lo + hi) * 0.5f
        val inv = 1f - t
        return inv * inv * inv * y0 +
            3f * inv * inv * t * y0 +
            3f * inv * t * t * y1 +
            t * t * t * y1
    }

    private fun parseInterval(raw: String): Pair<Int, Int>? {
        val parts = raw.split("-")
        if (parts.size != 2) return null
        val s = PowerRepository.hmToMinutes(parts[0]) ?: return null
        var e = PowerRepository.hmToMinutes(parts[1]) ?: return null
        if (e == 0) e = 1440
        return if (e > s) s to e else null
    }

    private fun formatHm(minute: Int): String {
        val safe = minute.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }
}
