package com.sergey.powerwidget

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** Информация о точке времени при проведении пальцем по графику волны суток. */
data class WaveScrubInfo(
    val timeHm: String,
    val isPowerOn: Boolean,
    val intervalText: String?
)

/**
 * Интерактивная волна суток (00:00 — 24:00) с единой координатной сеткой.
 * Кривая, маркер текущего времени, курсор скраббинга и подписи 00/06/12/18/24
 * рассчитываются в одних и тех же координатах [0..1440] минут.
 */
class AuroraWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val TOTAL_MINUTES = 1440
        private const val STEPS = 288 // Шаг 5 минут -> 289 точек для идеально гладкой кривой
        private const val SMOOTH_RADIUS_MIN = 26 // Половина ширины окна Ханна (~52 мин перехода)
    }

    private data class ParsedInterval(
        val startMin: Int,
        val endMin: Int,
        val rawText: String
    )

    var onScrubListener: ((WaveScrubInfo?) -> Unit)? = null

    // Предвычисленные веса окна Ханна для гладкого S-перехода без ступенек
    private val hannWeights = FloatArray(SMOOTH_RADIUS_MIN * 2 - 1) { idx ->
        val k = idx - (SMOOTH_RADIUS_MIN - 1)
        0.5f * (1f + cos(PI * k / SMOOTH_RADIUS_MIN).toFloat())
    }
    private val hannWeightSum = hannWeights.sum().coerceAtLeast(1f)

    // Значения от 0f (свет есть, внизу) до 1f (света нет, вверху)
    private val sampleValues = FloatArray(STEPS + 1) { 0f }
    private var parsedIntervals: List<ParsedInterval> = emptyList()
    private var nowMinutes: Int? = null
    private var scrubMinutes: Int? = null
    private var currentPowerOn: Boolean = true
    private var colorOn: Int = 0xFFFBBF24.toInt()
    private var colorMid: Int = 0xFFF97316.toInt()
    private var colorOff: Int = 0xFFFB7185.toInt()

    /** Применяет цвета активной темы к кривой, заливке и маркеру скраббинга. */
    fun setThemeColors(onColor: Int, midColor: Int, offColor: Int) {
        if (colorOn == onColor && colorMid == midColor && colorOff == offColor) return
        colorOn = onColor
        colorMid = midColor
        colorOff = offColor
        updateShaders(height)
        invalidate()
    }

    private val d = resources.displayMetrics.density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val nowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFFFFFF.toInt()
        strokeWidth = 1.5f * d
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(3.5f * d, 3.5f * d), 0f)
    }

    private val scrubLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEEFFFFFF.toInt()
        strokeWidth = 1.5f * d
        style = Paint.Style.STROKE
    }

    private val dotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val timeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = sp(11.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val axisLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF
        strokeWidth = 1f * d
        style = Paint.Style.STROKE
    }

    private val axisTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        strokeWidth = 1f * d
        style = Paint.Style.STROKE
    }

    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x88FFFFFF.toInt()
        textSize = sp(10f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private val wavePath = Path()
    private val fillPath = Path()
    private val linePath = Path()
    private val ptsX = FloatArray(STEPS + 1)
    private val ptsY = FloatArray(STEPS + 1)

    fun setData(intervals: List<String>, now: String?, powerOn: Boolean) {
        currentPowerOn = powerOn
        nowMinutes = now?.let { parseHm(it) }

        val parsed = ArrayList<ParsedInterval>(intervals.size)
        for (raw in intervals) {
            val parts = raw.split(Regex("\\s*[–—-]\\s*"))
            if (parts.size != 2) continue
            val s = parseHm(parts[0].trim()) ?: continue
            val e = parseHm(parts[1].trim()) ?: continue
            if (e > s) {
                parsed.add(ParsedInterval(s, e, raw.trim()))
            } else if (e < s) {
                // Поддержка интервала через полночь на всякий случай
                parsed.add(ParsedInterval(s, TOTAL_MINUTES, raw.trim()))
                if (e > 0) parsed.add(ParsedInterval(0, e, raw.trim()))
            }
        }
        parsedIntervals = parsed

        // Поминутная карта отключений и сглаживание окном Ханна в 289 точках (шаг 5 мин)
        val minuteOff = BooleanArray(TOTAL_MINUTES)
        for (iv in parsed) {
            val s = iv.startMin.coerceIn(0, TOTAL_MINUTES)
            val e = iv.endMin.coerceIn(0, TOTAL_MINUTES)
            for (m in s until e) {
                minuteOff[m] = true
            }
        }

        val halfRadius = SMOOTH_RADIUS_MIN - 1
        for (i in 0..STEPS) {
            val center = i * 5
            var offSum = 0f
            for (idx in hannWeights.indices) {
                val sampleMin = (center + idx - halfRadius).coerceIn(0, TOTAL_MINUTES - 1)
                if (minuteOff[sampleMin]) {
                    offSum += hannWeights[idx]
                }
            }
            sampleValues[i] = (offSum / hannWeightSum).coerceIn(0f, 1f)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (90f * d).roundToInt()
        val w = resolveSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShaders(h)
    }

    private fun updateShaders(h: Int) {
        if (h <= 0) return
        val topPad = 20f * d
        val bottomPad = 22f * d
        val waveBottom = (h - bottomPad).coerceAtLeast(topPad + 8f * d)

        strokePaint.shader = LinearGradient(
            0f, topPad, 0f, waveBottom,
            intArrayOf(colorOff, colorMid, colorOn),
            floatArrayOf(0.05f, 0.50f, 0.95f),
            Shader.TileMode.CLAMP
        )

        fillPaint.shader = LinearGradient(
            0f, topPad, 0f, waveBottom,
            intArrayOf(
                AppTheme.withAlpha(colorOff, 0x42),
                AppTheme.withAlpha(colorOn, 0x22),
                AppTheme.withAlpha(colorOn, 0x04)
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val topPad = 20f * d
        val bottomPad = 22f * d
        val waveBottom = (h - bottomPad).coerceAtLeast(topPad + 8f * d)
        val waveHeight = (waveBottom - topPad).coerceAtLeast(4f * d)

        // Точки кривой строго привязаны к X = width * i / STEPS
        val stepX = w / STEPS.toFloat()
        for (i in 0..STEPS) {
            ptsX[i] = i * stepX
            ptsY[i] = waveBottom - sampleValues[i] * waveHeight
        }

        // Формируем гладкую кривую и заливку по 289 точкам окна Ханна без ступенек
        wavePath.reset()
        fillPath.reset()
        wavePath.moveTo(ptsX[0], ptsY[0])
        fillPath.moveTo(ptsX[0], waveBottom)
        fillPath.lineTo(ptsX[0], ptsY[0])

        for (i in 1..STEPS) {
            wavePath.lineTo(ptsX[i], ptsY[i])
            fillPath.lineTo(ptsX[i], ptsY[i])
        }
        fillPath.lineTo(ptsX[STEPS], waveBottom)
        fillPath.close()

        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(wavePath, strokePaint)

        // Внутренняя ось времени (00 / 06 / 12 / 18 / 24) в тех же координатах 0..1440
        val axisY = waveBottom + 5f * d
        canvas.drawLine(0f, axisY, w, axisY, axisLinePaint)

        val labelY = h - 3.5f * d
        drawAxisTick(canvas, 0f, axisY, labelY, "00", Paint.Align.LEFT)
        drawAxisTick(canvas, w * 0.25f, axisY, labelY, "06", Paint.Align.CENTER)
        drawAxisTick(canvas, w * 0.50f, axisY, labelY, "12", Paint.Align.CENTER)
        drawAxisTick(canvas, w * 0.75f, axisY, labelY, "18", Paint.Align.CENTER)
        drawAxisTick(canvas, w, axisY, labelY, "24", Paint.Align.RIGHT)

        // Маркер активного скраббинга или текущего времени
        val activeMin = scrubMinutes ?: nowMinutes ?: return
        val isScrubbing = scrubMinutes != null
        val rawX = (w * activeMin.toFloat() / TOTAL_MINUTES.toFloat()).coerceIn(0f, w)
        val lineX = rawX.coerceIn(1.5f * d, (w - 1.5f * d).coerceAtLeast(1.5f * d))
        val dotY = sampleWaveY(rawX, w)

        linePath.reset()
        linePath.moveTo(lineX, topPad - 4f * d)
        linePath.lineTo(lineX, waveBottom + 3f * d)
        canvas.drawPath(linePath, if (isScrubbing) scrubLinePaint else nowLinePaint)

        val powerOnAtMin = findIntervalAt(activeMin) == null
        val markerColor = if (isScrubbing) {
            if (powerOnAtMin) colorOn else colorOff
        } else {
            0xFFFFFFFF.toInt()
        }

        dotGlowPaint.color = (markerColor and 0x00FFFFFF) or 0x4D000000
        canvas.drawCircle(lineX, dotY, 7f * d, dotGlowPaint)
        dotPaint.color = markerColor
        canvas.drawCircle(lineX, dotY, 3.8f * d, dotPaint)

        val timeStr = formatMinutes(activeMin)
        val halfText = timeTextPaint.measureText(timeStr) * 0.5f + 2f * d
        val textX = rawX.coerceIn(halfText, (w - halfText).coerceAtLeast(halfText))
        canvas.drawText(timeStr, textX, topPad - 7f * d, timeTextPaint)
    }

    private fun drawAxisTick(
        canvas: Canvas,
        x: Float,
        axisY: Float,
        labelY: Float,
        text: String,
        align: Paint.Align
    ) {
        val tickX = x.coerceIn(0.5f * d, (width.toFloat() - 0.5f * d).coerceAtLeast(0.5f * d))
        canvas.drawLine(tickX, axisY - 2f * d, tickX, axisY + 2.5f * d, axisTickPaint)
        axisLabelPaint.textAlign = align
        canvas.drawText(text, x, labelY, axisLabelPaint)
    }

    private fun sampleWaveY(x: Float, widthPx: Float): Float {
        if (widthPx <= 0f) return ptsY[0]
        val t = (x / widthPx).coerceIn(0f, 1f) * STEPS.toFloat()
        val idx = t.toInt().coerceIn(0, STEPS - 1)
        val frac = t - idx
        return ptsY[idx] + (ptsY[idx + 1] - ptsY[idx]) * frac
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        if (w <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val rawMin = ((event.x / w) * TOTAL_MINUTES.toFloat()).roundToInt().coerceIn(0, TOTAL_MINUTES)
                // Шаг привязки 5 минут, чтобы легко попадать в ровные часы (например, 18:00)
                val snapped = ((rawMin / 5f).roundToInt() * 5).coerceIn(0, TOTAL_MINUTES)
                if (scrubMinutes != snapped) {
                    scrubMinutes = snapped
                    val interval = findIntervalAt(snapped)
                    onScrubListener?.invoke(
                        WaveScrubInfo(
                            timeHm = formatMinutes(snapped),
                            isPowerOn = interval == null,
                            intervalText = interval?.rawText
                        )
                    )
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                scrubMinutes = null
                onScrubListener?.invoke(null)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findIntervalAt(minute: Int): ParsedInterval? {
        val m = if (minute >= TOTAL_MINUTES) TOTAL_MINUTES - 1 else minute
        return parsedIntervals.firstOrNull { m in it.startMin until it.endMin }
    }

    private fun parseHm(hm: String): Int? {
        val parts = hm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h == 24 && m == 0) return TOTAL_MINUTES
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun formatMinutes(totalMin: Int): String {
        if (totalMin >= TOTAL_MINUTES) return "24:00"
        val m = totalMin.coerceIn(0, TOTAL_MINUTES - 1)
        return String.format("%02d:%02d", m / 60, m % 60)
    }
}
