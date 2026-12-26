package com.sergey.powerwidget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews

/**
 * Категория размера виджета на рабочем столе.
 */
enum class WidgetTier {
    STRIP,
    SMALL,
    MEDIUM,
    LARGE,
    FULLSCREEN
}

/**
 * Рассчитанный адаптивный план отрисовки виджета с гарантией,
 * что весь выбранный контент поместится в текущие габариты без обрезки.
 */
data class WidgetLayoutPlan(
    val widthDp: Int,
    val heightDp: Int,
    val tier: WidgetTier,
    val scale: Float,
    val paddingDp: Float,
    val hideHeroIcon: Boolean,
    val shortQueueTitle: Boolean,
    val ultraCompactTimer: Boolean,
    val useLargeTimeline: Boolean,
    val showBalance: Boolean,
    val showTomorrow: Boolean
)

/**
 * Единый калькулятор размеров и типографики для виджетов:
 * - при тесном размере (4x2, 2x4, 2x2) аккуратно сжимает отступы/шрифт и упрощает длинные подписи,
 *   чтобы все основные блоки гарантированно влезли;
 * - при растяжении вверх или на весь экран увеличивает шрифты пропорционально свободному месту
 *   и включает баланс суток + график на завтра.
 */
object WidgetLayoutHelper {

    private const val TAG = "PowerWidgetLayout"

    fun buildPlan(
        context: Context,
        options: Bundle,
        status: PowerStatusData?,
        showSensor: Boolean,
        showTimer: Boolean,
        showTimeline: Boolean,
        isColor: Boolean,
        preferStripWhenShort: Boolean = false,
        defaultW: Int = 260,
        defaultH: Int = 120
    ): WidgetLayoutPlan {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

        val widthDp = if (isLandscape) {
            (if (maxW > 0) maxW else minW).takeIf { it > 0 } ?: defaultW
        } else {
            minW.takeIf { it > 0 } ?: defaultW
        }
        val heightDp = if (isLandscape) {
            minH.takeIf { it > 0 } ?: defaultH
        } else {
            (if (maxH > 0) maxH else minH).takeIf { it > 0 } ?: defaultH
        }

        // Выбор базовой категории макета
        val stripMaxH = if (preferStripWhenShort) 94 else 86
        val tier = when {
            heightDp < stripMaxH && widthDp >= 180 -> WidgetTier.STRIP
            heightDp < 105 || (widthDp < 160 && heightDp < 155) -> WidgetTier.SMALL
            heightDp < 205 -> WidgetTier.MEDIUM
            heightDp < 290 -> WidgetTier.LARGE
            else -> WidgetTier.FULLSCREEN
        }

        val narrowWidth = widthDp < 215
        val veryNarrowWidth = widthDp < 180
        val hideHeroIcon = narrowWidth && isColor
        val shortQueueTitle = widthDp < 235
        val ultraCompactTimer = widthDp < 310 || tier == WidgetTier.STRIP || tier == WidgetTier.SMALL
        val sysFontScale = context.resources.configuration.fontScale.coerceIn(0.85f, 1.35f)

        val hasSensorRow = status != null && showSensor && status.hasSensor && status.widgetSensorText.isNotEmpty()
        val hasTimerRow = status != null && (status.isEmergency || (showTimer && status.nextEventText.isNotEmpty()))
        val todayList = status?.scheduleToday ?: emptyList()
        val tomorrowList = status?.scheduleTomorrow ?: emptyList()
        val hasToday = showTimeline && todayList.isNotEmpty()
        val hasTomorrow = showTimeline && tomorrowList.isNotEmpty()
        val hasBalance = status != null && status.totalOffToday.isNotBlank()

        if (tier == WidgetTier.STRIP) {
            val wScale = widthDp / 310f
            val hScale = heightDp / 56f
            val scale = minOf(wScale.coerceIn(0.80f, 1.15f), hScale.coerceIn(0.78f, 1.12f))
            val plan = WidgetLayoutPlan(
                widthDp = widthDp,
                heightDp = heightDp,
                tier = tier,
                scale = scale,
                paddingDp = (9f * scale).coerceIn(5f, 14f),
                hideHeroIcon = veryNarrowWidth,
                shortQueueTitle = true,
                ultraCompactTimer = true,
                useLargeTimeline = false,
                showBalance = false,
                showTomorrow = false
            )
            logPlan(minW, maxW, minH, maxH, plan)
            return plan
        }

        if (tier == WidgetTier.SMALL) {
            val wScale = widthDp / 150f
            val hScale = heightDp / 95f
            val scale = minOf(wScale, hScale).coerceIn(0.74f, 1.08f)
            val plan = WidgetLayoutPlan(
                widthDp = widthDp,
                heightDp = heightDp,
                tier = tier,
                scale = scale,
                paddingDp = (8f * scale).coerceIn(5f, 12f),
                hideHeroIcon = true,
                shortQueueTitle = true,
                ultraCompactTimer = true,
                useLargeTimeline = false,
                showBalance = false,
                showTomorrow = false
            )
            logPlan(minW, maxW, minH, maxH, plan)
            return plan
        }

        if (tier == WidgetTier.MEDIUM) {
            // Оценка требуемой высоты при scale = 1.0 для макета Medium (widget_power_color / widget_power)
            var baseHeight = if (isColor) 106f else 102f // padding + шапка + статус + прогресс
            if (hasTimerRow) baseHeight += if (ultraCompactTimer) 16f else 22f
            if (hasSensorRow) baseHeight += 20f
            if (hasToday) {
                // В строчку интервалы занимают 1–2 строки; на узком виджете до 3
                val chars = todayList.joinToString(", ").length + 4
                val estCharsPerLine = ((widthDp - 24).coerceAtLeast(100) / 6.2f).coerceAtLeast(18f)
                val lines = ((chars / estCharsPerLine).toInt() + 1).coerceIn(1, 3)
                baseHeight += 6f + lines * 15f
            }

            // Масштаб не превышает 1.04 в Medium и автоматически ужимается с учётом системного fontScale
            val maxByHeight = (heightDp * 0.92f) / (baseHeight * sysFontScale).coerceAtLeast(1f)
            val maxByWidth = if (widthDp < 245) (widthDp / 235f) else (widthDp / 275f)
            val scale = minOf(maxByHeight, maxByWidth.coerceAtMost(1.04f)).coerceIn(0.72f, 1.04f)
            val padDp = (9f * scale).coerceIn(5f, 11f)

            val plan = WidgetLayoutPlan(
                widthDp = widthDp,
                heightDp = heightDp,
                tier = tier,
                scale = scale,
                paddingDp = padDp,
                hideHeroIcon = hideHeroIcon,
                shortQueueTitle = shortQueueTitle,
                ultraCompactTimer = ultraCompactTimer || widthDp < 275,
                useLargeTimeline = false,
                showBalance = false,
                showTomorrow = false
            )
            logPlan(minW, maxW, minH, maxH, plan)
            return plan
        }

        // LARGE или FULLSCREEN: считаем точный вертикальный бюджет с учётом системного fontScale
        val useLargeTimeline = !narrowWidth
        val todayLines = if (hasToday) estimateTimelineLines(todayList, useLargeTimeline, widthDp, heightDp) else 0
        val tomorrowLines = if (hasTomorrow) estimateTimelineLines(tomorrowList, useLargeTimeline, widthDp, heightDp) else 0

        var baseHeight = if (isColor) 104f else 98f
        if (hasTimerRow) baseHeight += (if (ultraCompactTimer) 17f else 22f) * sysFontScale
        if (hasSensorRow) baseHeight += 21f * sysFontScale
        if (hasToday) baseHeight += 22f * sysFontScale + todayLines * 15.5f * sysFontScale

        val balanceCost = 22f * sysFontScale
        val showBalance = hasBalance && heightDp >= (baseHeight + balanceCost + 18f)
        if (showBalance) baseHeight += balanceCost

        val tomorrowCost = 25f * sysFontScale + tomorrowLines * 15.5f * sysFontScale
        val showTomorrow = hasTomorrow && heightDp >= (baseHeight + tomorrowCost + 20f)
        if (showTomorrow) baseHeight += tomorrowCost

        val maxByHeight = (heightDp * 0.92f) / baseHeight.coerceAtLeast(1f)
        val maxByWidth = when {
            widthDp < 240 -> widthDp / 225f
            tier == WidgetTier.FULLSCREEN -> (widthDp / 255f).coerceAtMost(1.70f)
            else -> (widthDp / 270f).coerceAtMost(1.40f)
        }
        val cap = if (tier == WidgetTier.FULLSCREEN) 1.65f else 1.25f
        val scale = minOf(maxByHeight, maxByWidth).coerceIn(0.76f, cap)
        val basePad = if (tier == WidgetTier.FULLSCREEN) 14f else 10f
        val padDp = (basePad * scale).coerceIn(6f, 22f)

        val plan = WidgetLayoutPlan(
            widthDp = widthDp,
            heightDp = heightDp,
            tier = tier,
            scale = scale,
            paddingDp = padDp,
            hideHeroIcon = hideHeroIcon,
            shortQueueTitle = shortQueueTitle,
            ultraCompactTimer = ultraCompactTimer,
            useLargeTimeline = useLargeTimeline,
            showBalance = showBalance,
            showTomorrow = showTomorrow
        )
        logPlan(minW, maxW, minH, maxH, plan)
        return plan
    }

    private fun estimateTimelineLines(intervals: List<String>, isLarge: Boolean, widthDp: Int, heightDp: Int): Int {
        if (intervals.isEmpty()) return 0
        if (!isLarge) {
            val chars = intervals.joinToString(", ").length + 4
            val charsPerLine = ((widthDp - 24).coerceAtLeast(100) / 6.2f).coerceAtLeast(18f)
            return ((chars / charsPerLine).toInt() + 1).coerceIn(1, 3)
        }
        val twoPerRow = (intervals.size >= 3 && heightDp < 245 && widthDp >= 230) || (intervals.size > 3 && widthDp >= 230)
        return if (twoPerRow) (intervals.size + 1) / 2 else intervals.size
    }

    fun formatTimelineForPlan(intervals: List<String>, plan: WidgetLayoutPlan): String {
        if (intervals.isEmpty()) return ""
        if (!plan.useLargeTimeline) {
            return "📅 " + intervals.joinToString(", ")
        }
        val twoPerRow = (intervals.size >= 3 && plan.heightDp < 245 && plan.widthDp >= 230) ||
            (intervals.size > 3 && plan.widthDp >= 230)
        return if (twoPerRow) {
            intervals.chunked(2).joinToString("\n") { row ->
                row.joinToString("   ") { "• $it" }
            }
        } else {
            "• " + intervals.joinToString("\n• ")
        }
    }

    private fun logPlan(minW: Int, maxW: Int, minH: Int, maxH: Int, plan: WidgetLayoutPlan) {
        Log.d(
            TAG,
            "raw min=${minW}x${minH} max=${maxW}x${maxH} -> ${plan.widthDp}x${plan.heightDp}dp " +
                "tier=${plan.tier} scale=${"%.2f".format(plan.scale)} pad=${"%.1f".format(plan.paddingDp)} " +
                "bal=${plan.showBalance} tmr=${plan.showTomorrow}"
        )
    }

    fun dpToPx(context: Context, dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        ).toInt().coerceAtLeast(1)
    }

    fun setScaledSp(
        views: RemoteViews,
        viewId: Int,
        baseSp: Float,
        scale: Float,
        minSp: Float,
        maxSp: Float
    ) {
        val targetSp = (baseSp * scale).coerceIn(minSp, maxSp)
        views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, targetSp)
    }

    fun formatCompactNextEvent(
        ctx: Context,
        status: PowerStatusData,
        ultraCompact: Boolean
    ): String {
        if (status.isEmergency) {
            return ctx.getString(R.string.widget_emergency_text)
        }
        if (ultraCompact && status.nextEventTime.isNotEmpty()) {
            val remMin = PowerRepository.remainingMinutes(
                status.nowTime,
                status.nextEventTime,
                status.isNextEventTomorrow
            )
            val remaining = formatCompactRemaining(
                remMin = remMin,
                hUnit = ctx.getString(R.string.unit_h_short),
                mUnit = ctx.getString(R.string.unit_m_short)
            )
            val prefix = if (status.isNextEventTomorrow) {
                ctx.getString(R.string.widget_tomorrow_short_prefix)
            } else {
                ""
            }
            return if (remaining.isNotEmpty()) {
                "⏳ $prefix${status.nextEventTime} ($remaining)"
            } else {
                "⏳ $prefix${status.nextEventTime}"
            }
        }
        if (status.nextEventText.isNotEmpty()) {
            return "⏳ ${status.nextEventText}"
        }
        return ""
    }

    fun formatCompactRemaining(remMin: Int?, hUnit: String, mUnit: String): String {
        if (remMin == null) return ""
        val safe = remMin.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "${h}${hUnit} ${m}${mUnit}"
            h > 0 -> "${h}${hUnit}"
            else -> "${m}${mUnit}"
        }
    }

    fun formatDayBalanceLine(ctx: Context, status: PowerStatusData): String {
        return if (status.totalOffToday.isNotBlank()) {
            "⚖️ ${ctx.getString(R.string.without_power_fmt, status.totalOffToday)}"
        } else {
            ""
        }
    }
}
