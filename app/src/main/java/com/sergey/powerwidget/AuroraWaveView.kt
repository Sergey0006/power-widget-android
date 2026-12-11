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
import java.util.Locale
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
 * Интерактивная волна суток с выбором масштаба (6 ч / 12 ч / 24 ч).
 * В режимах 6 ч и 12 ч центрирует окно вокруг текущего времени (с переходом в завтра при наличии графика),
 * а кривая, маркер текущего времени, курсор скраббинга и подписи оси вычисляются в единой сетке.
 */
class AuroraWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val TOTAL_DAY_MINUTES = 1440
        private const val MAX_MINUTES = 2880 // сегодня [0..1440) + завтра [1440..2880)
        private const val STEPS = 288        // 289 точек кривой для плавного графика на любом масштабе

        /**
         * Вычисляет видимое окно [startMin, endMin] (в минутах от начала сегодняшних суток):
         * - 24ч: всегда [0..1440];
         * - 6ч / 12ч: центрирует [nowMin], ограничивая левую границу 00:00 и правую 24:00 (если завтра не опубликовано).
         */
        internal fun computeWindowRange(
            nowMin: Int?,
            windowHours: Int,
            hasTomorrow: Boolean
        ): Pair<Int, Int> {
            val safeHours = when (windowHours) {
                6 -> 6
                12 -> 12
                else -> 24
            }
            if (safeHours == 24 || nowMin == null) return 0 to TOTAL_DAY_MINUTES
            val span = safeHours * 60
            val half = span / 2
            var start = nowMin - half
            var end = nowMin + half
            if (start < 0) {
                start = 0
                end = span
            } else if (end > TOTAL_DAY_MINUTES && !hasTomorrow) {
                end = TOTAL_DAY_MINUTES
                start = TOTAL_DAY_MINUTES - span
            }
            if (end > MAX_MINUTES) {
                end = MAX_MINUTES
                start = MAX_MINUTES - span
            }
            return start to end
        }
    }

    private data class ParsedInterval(
        val startMin: Int,
        val endMin: Int,
        val rawText: String
    )

    var onScrubListener: ((WaveScrubInfo?) -> Unit)? = null

    // Значения от 0f (свет есть, внизу) до 1f (света нет, вверху)
    private val sampleValues = FloatArray(STEPS + 1) { 0f }
    private var parsedIntervals: List<ParsedInterval> = emptyList()
    private var nowMinutes: Int? = null
    private var scrubMinutes: Int? = null
    private var activeWindowHours: Int = 24
    private var windowStartMin: Int = 0
    private var windowEndMin: Int = TOTAL_DAY_MINUTES
    private var hasTomorrowData: Boolean = false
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

    fun setData(
        intervals: List<String>,
        now: String?,
        powerOn: Boolean,
        tomorrowIntervals: List<String> = emptyList(),
        windowHours: Int = 24
    ) {
        currentPowerOn = powerOn
        nowMinutes = now?.let { parseHm(it) }
        hasTomorrowData = tomorrowIntervals.isNotEmpty()
        activeWindowHours = when (windowHours) {
            6, 12 -> windowHours
            else -> 24
        }

        val (winStart, winEnd) = computeWindowRange(nowMinutes, activeWindowHours, hasTomorrowData)
        windowStartMin = winStart
        windowEndMin = winEnd
        scrubMinutes = null

        val parsed = ArrayList<ParsedInterval>(intervals.size + tomorrowIntervals.size)
        fun addList(src: List<String>, dayOffset: Int) {
            for (raw in src) {
                val parts = raw.split(Regex("\\s*[–—-]\\s*"))
                if (parts.size != 2) continue
                val s = parseHm(parts[0].trim()) ?: continue
                var e = parseHm(parts[1].trim()) ?: continue
                if (e == 0 && s > 0) e = TOTAL_DAY_MINUTES
                if (e > s) {
                    parsed.add(ParsedInterval(dayOffset + s, dayOffset + e, raw.trim()))
                } else if (e < s) {
                    parsed.add(ParsedInterval(dayOffset + s, dayOffset + TOTAL_DAY_MINUTES, raw.trim()))
                    if (e > 0) parsed.add(ParsedInterval(dayOffset, dayOffset + e, raw.trim()))
                }
            }
        }
        addList(intervals, 0)
        addList(tomorrowIntervals, TOTAL_DAY_MINUTES)
        parsedIntervals = parsed

        val minuteOff = BooleanArray(MAX_MINUTES)
        for (iv in parsed) {
            val s = iv.startMin.coerceIn(0, MAX_MINUTES)
            val e = iv.endMin.coerceIn(0, MAX_MINUTES)
            for (m in s until e) {
                minuteOff[m] = true
            }
        }

        val radiusMin = when (activeWindowHours) {
            6 -> 9
            12 -> 16
            else -> 26
        }
        val hannWeights = FloatArray(radiusMin * 2 - 1) { idx ->
            val k = idx - (radiusMin - 1)
            0.5f * (1f + cos(PI * k / radiusMin).toFloat())
        }
        val hannWeightSum = hannWeights.sum().coerceAtLeast(1f)
        val halfRadius = radiusMin - 1
        val maxIdx = if (hasTomorrowData) MAX_MINUTES - 1 else TOTAL_DAY_MINUTES - 1
        val span = (windowEndMin - windowStartMin).coerceAtLeast(60)

        for (i in 0..STEPS) {
            val center = windowStartMin + (i * span.toFloat() / STEPS.toFloat()).roundToInt()
            var offSum = 0f
            for (idx in hannWeights.indices) {
                val sampleMin = (center + idx - halfRadius).coerceIn(0, maxIdx)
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

        val stepX = w / STEPS.toFloat()
        for (i in 0..STEPS) {
            ptsX[i] = i * stepX
            ptsY[i] = waveBottom - sampleValues[i] * waveHeight
        }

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

        // Ось времени окна (5 отметок по 0%, 25%, 50%, 75%, 100%)
        val axisY = waveBottom + 5f * d
        canvas.drawLine(0f, axisY, w, axisY, axisLinePaint)

        val labelY = h - 3.5f * d
        val span = (windowEndMin - windowStartMin).coerceAtLeast(60)
        val fullDay = (windowStartMin == 0 && windowEndMin == TOTAL_DAY_MINUTES)
        val fracs = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f)
        val aligns = arrayOf(Paint.Align.LEFT, Paint.Align.CENTER, Paint.Align.CENTER, Paint.Align.CENTER, Paint.Align.RIGHT)
        for (idx in fracs.indices) {
            val f = fracs[idx]
            val labelText = if (fullDay) {
                arrayOf("00", "06", "12", "18", "24")[idx]
            } else {
                val absMin = windowStartMin + (span * f).roundToInt()
                formatAxisMinute(absMin, isWindowEnd = (idx == 4))
            }
            drawAxisTick(canvas, w * f, axisY, labelY, labelText, aligns[idx])
        }

        // Маркер активного скраббинга или текущего времени
        val activeMin = scrubMinutes ?: nowMinutes ?: return
        val isScrubbing = scrubMinutes != null
        val rawX = (w * (activeMin - windowStartMin).toFloat() / span.toFloat()).coerceIn(0f, w)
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
                val span = (windowEndMin - windowStartMin).coerceAtLeast(60)
                val rawMin = windowStartMin + ((event.x / w) * span.toFloat()).roundToInt()
                val step = when (activeWindowHours) {
                    6 -> 1
                    12 -> 2
                    else -> 5
                }
                val snapped = ((rawMin / step.toFloat()).roundToInt() * step)
                    .coerceIn(windowStartMin, windowEndMin)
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
        val m = minute.coerceIn(0, MAX_MINUTES - 1)
        return parsedIntervals.firstOrNull { m in it.startMin until it.endMin }
    }

    private fun parseHm(hm: String): Int? {
        val parts = hm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h == 24 && m == 0) return TOTAL_DAY_MINUTES
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun formatAxisMinute(absMin: Int, isWindowEnd: Boolean): String {
        if (absMin == TOTAL_DAY_MINUTES && isWindowEnd && !hasTomorrowData) return "24:00"
        val m = ((absMin % TOTAL_DAY_MINUTES) + TOTAL_DAY_MINUTES) % TOTAL_DAY_MINUTES
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    private fun formatMinutes(absMin: Int): String {
        if (absMin == TOTAL_DAY_MINUTES && !hasTomorrowData) return "24:00"
        val m = ((absMin % TOTAL_DAY_MINUTES) + TOTAL_DAY_MINUTES) % TOTAL_DAY_MINUTES
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }
}
