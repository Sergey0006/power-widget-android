package com.sergey.powerwidget

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Экран экспериментальных функций (Лаборатория):
 * - выключено по умолчанию для всех пользователей;
 * - содержит бета-прогнозиста отключений, калиброванного только по 3 точкам с датчиками.
 */
class ExperimentsActivity : AppCompatActivity() {

    private lateinit var cardToggle: View
    private lateinit var tvBetaBadge: TextView
    private lateinit var switchForecaster: SwitchMaterial
    private lateinit var contentContainer: View
    private lateinit var tvOffHint: TextView

    private lateinit var tabsCapsule: View
    private lateinit var tabViews: List<TextView>

    private lateinit var tvSourcePill: TextView
    private lateinit var verdictBox: View
    private lateinit var tvVerdictTitle: TextView
    private lateinit var tvVerdictSub: TextView
    private lateinit var tvTodayRange: TextView
    private lateinit var tvTodayPlan: TextView
    private lateinit var barPlanFill: View
    private lateinit var barPlanRest: View
    private lateinit var barExpFill: View
    private lateinit var barExpRest: View
    private lateinit var tvReason: TextView
    private lateinit var tvPointAddr: TextView

    private lateinit var llWindows: LinearLayout
    private lateinit var tvTomorrowMain: TextView
    private lateinit var tvTomorrowSub: TextView

    private var selectedPointIdx = 0

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_experiments)

        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        window.statusBarColor = palette.baseBgColor
        window.navigationBarColor = palette.baseBgColor
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        findViewById<View>(R.id.exp_btn_back).setOnClickListener { finish() }
        cardToggle = findViewById(R.id.exp_card_toggle)
        tvBetaBadge = findViewById(R.id.exp_tv_beta_badge)
        switchForecaster = findViewById(R.id.exp_switch_forecaster)
        contentContainer = findViewById(R.id.exp_content_container)
        tvOffHint = findViewById(R.id.exp_tv_off_hint)

        tabsCapsule = findViewById(R.id.exp_tabs_capsule)
        tabViews = listOf(
            findViewById(R.id.exp_tab_12),
            findViewById(R.id.exp_tab_21),
            findViewById(R.id.exp_tab_41)
        )

        tvSourcePill = findViewById(R.id.exp_tv_source_pill)
        verdictBox = findViewById(R.id.exp_verdict_box)
        tvVerdictTitle = findViewById(R.id.exp_tv_verdict_title)
        tvVerdictSub = findViewById(R.id.exp_tv_verdict_sub)
        tvTodayRange = findViewById(R.id.exp_tv_today_range)
        tvTodayPlan = findViewById(R.id.exp_tv_today_plan)
        barPlanFill = findViewById(R.id.exp_bar_plan_fill)
        barPlanRest = findViewById(R.id.exp_bar_plan_rest)
        barExpFill = findViewById(R.id.exp_bar_exp_fill)
        barExpRest = findViewById(R.id.exp_bar_exp_rest)
        tvReason = findViewById(R.id.exp_tv_reason)
        tvPointAddr = findViewById(R.id.exp_tv_point_addr)

        llWindows = findViewById(R.id.exp_ll_windows)
        tvTomorrowMain = findViewById(R.id.exp_tv_tomorrow_main)
        tvTomorrowSub = findViewById(R.id.exp_tv_tomorrow_sub)

        cardToggle.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.heroCardBgColor,
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x66),
            cornerDp = 16f,
            strokeDp = 1.2f,
            density = density
        )
        tvBetaBadge.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x26),
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x66),
            cornerDp = 8f,
            strokeDp = 1f,
            density = density
        )
        tabsCapsule.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = palette.cardStrokeColor,
            cornerDp = 14f,
            strokeDp = 1f,
            density = density
        )

        // По умолчанию открываем точку, совпадающую с текущей очередью пользователя (если в ней есть датчик)
        val userQ = QueuePrefs.getSelectedViewQueue(this)
        val matchIdx = ForecastEngine.POINTS.indexOfFirst { it.queue == userQ }
        if (matchIdx >= 0) selectedPointIdx = matchIdx

        val enabled = ForecastEngine.isForecasterEnabled(this)
        switchForecaster.isChecked = enabled
        applyEnabledState(enabled)

        switchForecaster.setOnCheckedChangeListener { _, isChecked ->
            ForecastEngine.setForecasterEnabled(this, isChecked)
            applyEnabledState(isChecked)
        }

        tabViews.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                if (selectedPointIdx != idx) {
                    selectedPointIdx = idx
                    renderTabs()
                    loadAndRenderSelectedPoint()
                }
            }
        }
        renderTabs()
    }

    private fun applyEnabledState(enabled: Boolean) {
        contentContainer.visibility = if (enabled) View.VISIBLE else View.GONE
        tvOffHint.visibility = if (enabled) View.GONE else View.VISIBLE
        if (enabled) {
            loadAndRenderSelectedPoint()
        }
    }

    private fun renderTabs() {
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        tabViews.forEachIndexed { idx, tv ->
            if (idx == selectedPointIdx) {
                tv.background = AppTheme.makeRoundedDrawable(
                    fillColor = palette.powerOnPrimaryFill,
                    strokeColor = Color.TRANSPARENT,
                    cornerDp = 10f,
                    strokeDp = 0f,
                    density = density
                )
                tv.setTextColor(palette.powerOnPrimaryText)
            } else {
                tv.background = null
                tv.setTextColor(Color.parseColor("#B3FFFFFF"))
            }
        }
    }

    private fun loadAndRenderSelectedPoint() {
        val point = ForecastEngine.POINTS[selectedPointIdx]
        tvPointAddr.text = getString(R.string.exp_point_fmt, getString(point.addrRes))
        tvSourcePill.text = getString(R.string.exp_status_updating)

        // Сначала мгновенно показываем кэшированный снимок
        val cached = ForecastEngine.loadForecast(this, point, allowNetwork = false)
        renderSnapshot(cached)

        // Параллельно обновляем историю из Neon DB
        thread {
            val fresh = ForecastEngine.loadForecast(this, point, allowNetwork = true)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && ForecastEngine.POINTS[selectedPointIdx].sensorId == point.sensorId) {
                    renderSnapshot(fresh)
                }
            }
        }
    }

    private fun renderSnapshot(snap: ForecastSnapshot) {
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density

        tvSourcePill.text = if (snap.isFromCache) {
            getString(R.string.exp_status_cached)
        } else {
            getString(R.string.exp_status_live_days_fmt, snap.samplesCount.coerceAtLeast(1))
        }

        val steelNeutral = Color.parseColor("#CBD5E1")
        val ivLabel = snap.nextWindowInterval ?: ""
        val (verdictTitle, verdictSub, verdictAccent) = when (snap.verdictType) {
            VerdictType.ACTIVE_OFF -> Triple(
                getString(R.string.exp_verdict_active_off_fmt, ivLabel),
                getString(R.string.exp_verdict_active_off_sub),
                palette.powerOffAccent
            )
            VerdictType.ACTIVE_ON_LOW -> Triple(
                getString(R.string.exp_verdict_active_on_low_fmt, ivLabel),
                getString(R.string.exp_verdict_active_on_low_sub),
                steelNeutral
            )
            VerdictType.ACTIVE_ON_MEDIUM -> Triple(
                getString(R.string.exp_verdict_active_on_med_fmt, ivLabel),
                getString(R.string.exp_verdict_active_on_med_sub),
                palette.powerOnAccent
            )
            VerdictType.ACTIVE_ON_HIGH -> Triple(
                getString(R.string.exp_verdict_active_on_high_fmt, ivLabel),
                getString(R.string.exp_verdict_active_on_high_sub),
                palette.powerOffAccent
            )
            VerdictType.ACTIVE_UNKNOWN -> Triple(
                getString(R.string.exp_verdict_active_unknown_fmt, ivLabel),
                getString(R.string.exp_verdict_active_unknown_sub),
                palette.powerOffAccent
            )
            VerdictType.LIKELY_OFF -> Triple(
                getString(R.string.exp_verdict_likely_off_fmt, ivLabel),
                getString(R.string.exp_verdict_likely_off_sub),
                palette.powerOffAccent
            )
            VerdictType.MAYBE_OFF -> Triple(
                getString(R.string.exp_verdict_maybe_off_fmt, ivLabel),
                getString(R.string.exp_verdict_maybe_off_sub),
                palette.powerOnAccent
            )
            VerdictType.UNLIKELY_OFF -> Triple(
                getString(R.string.exp_verdict_unlikely_off_fmt, ivLabel),
                getString(R.string.exp_verdict_unlikely_off_sub),
                steelNeutral
            )
            VerdictType.NO_MORE_TODAY -> Triple(
                getString(R.string.exp_verdict_none_today),
                getString(R.string.exp_verdict_none_today_sub),
                steelNeutral
            )
        }
        tvVerdictTitle.text = verdictTitle
        tvVerdictTitle.setTextColor(verdictAccent)
        tvVerdictSub.text = verdictSub
        verdictBox.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(verdictAccent, 0x1A),
            strokeColor = AppTheme.withAlpha(verdictAccent, 0x55),
            cornerDp = 12f,
            strokeDp = 1f,
            density = density
        )

        val rangeStr = formatHourRange(snap.todayLowHours, snap.todayHighHours)
        tvTodayRange.text = rangeStr

        val planStr = formatHoursShort(snap.todayPlannedMin)
        tvTodayPlan.text = if (snap.todayPassedOffMin >= 10) {
            getString(R.string.exp_plan_and_passed_fmt, planStr, formatHoursShort(snap.todayPassedOffMin))
        } else {
            getString(R.string.exp_plan_only_fmt, planStr)
        }

        // Обновляем полосы сравнения План vs Ожидание (относительно 24 ч)
        val planFrac = (snap.todayPlannedMin / 1440f).coerceIn(0f, 1f)
        val expAvgMin = ((snap.todayLowHours + snap.todayHighHours) / 2f) * 60f
        val expFrac = (expAvgMin / 1440f).coerceIn(0f, 1f)
        setBarWeight(barPlanFill, barPlanRest, planFrac)
        setBarWeight(barExpFill, barExpRest, expFrac)

        tvReason.text = when (snap.reasonKey) {
            "low_recent" -> getString(R.string.exp_reason_low)
            "moderate_recent" -> getString(R.string.exp_reason_moderate)
            "high_recent" -> getString(R.string.exp_reason_high)
            else -> getString(R.string.exp_reason_few_samples)
        }

        // Оставшиеся окна ЦЕК на сегодня (без вчерашних и уже прошедших!)
        llWindows.removeAllViews()
        if (snap.todayWindows.isEmpty()) {
            val tvNone = TextView(this).apply {
                text = getString(R.string.exp_windows_none_left)
                textSize = 13f
                setTextColor(Color.parseColor("#99FFFFFF"))
                setPadding(0, (6 * density).toInt(), 0, (4 * density).toInt())
            }
            llWindows.addView(tvNone)
        } else {
            snap.todayWindows.forEachIndexed { idx, w ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val padH = (12 * density).toInt()
                    val padV = (9 * density).toInt()
                    setPadding(padH, padV, padH, padV)
                    background = AppTheme.makeRoundedDrawable(
                        fillColor = Color.parseColor("#0E121B"),
                        strokeColor = Color.parseColor("#222938"),
                        cornerDp = 10f,
                        strokeDp = 1f,
                        density = density
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) topMargin = (6 * density).toInt()
                    }
                }

                val tvTime = TextView(this).apply {
                    text = w.interval
                    textSize = 13.5f
                    setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val (badgeText, badgeColor, badgeHintRes) = when {
                    w.isActiveNow && snap.sensorPowerNow == false -> Triple(
                        getString(R.string.exp_win_active_off),
                        palette.powerOffAccent,
                        R.string.exp_risk_hint_active_off
                    )
                    w.isActiveNow && snap.sensorPowerNow == true && w.risk == RiskLevel.LOW -> Triple(
                        getString(R.string.exp_win_active_on_low),
                        Color.parseColor("#94A3B8"),
                        R.string.exp_risk_hint_active_on_low
                    )
                    w.isActiveNow && snap.sensorPowerNow == true && w.risk == RiskLevel.HIGH -> Triple(
                        getString(R.string.exp_win_active_on_high),
                        palette.powerOffAccent,
                        R.string.exp_risk_hint_active_on_high
                    )
                    w.isActiveNow && snap.sensorPowerNow == true -> Triple(
                        getString(R.string.exp_win_active_on_med),
                        palette.powerOnAccent,
                        R.string.exp_risk_hint_active_on
                    )
                    w.isActiveNow -> Triple(
                        getString(R.string.exp_win_active_now),
                        palette.powerOffAccent,
                        R.string.exp_risk_hint_active
                    )
                    w.risk == RiskLevel.HIGH -> Triple(
                        getString(R.string.exp_risk_high),
                        palette.powerOffAccent,
                        R.string.exp_risk_hint_high
                    )
                    w.risk == RiskLevel.MEDIUM -> Triple(
                        getString(R.string.exp_risk_medium),
                        palette.powerOnAccent,
                        R.string.exp_risk_hint_medium
                    )
                    else -> Triple(
                        getString(if (w.isNight) R.string.exp_risk_low_night else R.string.exp_risk_low),
                        // Спокойный стальной цвет вместо зелёного, чтобы не путать с гарантированным «Свет есть»
                        Color.parseColor("#94A3B8"),
                        R.string.exp_risk_hint_low
                    )
                }

                val tvBadge = TextView(this).apply {
                    text = badgeText
                    textSize = 11f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(badgeColor)
                    setPadding((9 * density).toInt(), (4 * density).toInt(), (9 * density).toInt(), (4 * density).toInt())
                    background = AppTheme.makeRoundedDrawable(
                        fillColor = AppTheme.withAlpha(badgeColor, 0x22),
                        strokeColor = AppTheme.withAlpha(badgeColor, 0x55),
                        cornerDp = 8f,
                        strokeDp = 1f,
                        density = density
                    )
                    setOnClickListener {
                        android.widget.Toast.makeText(
                            this@ExperimentsActivity,
                            getString(badgeHintRes),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                row.addView(tvTime)
                row.addView(tvBadge)
                llWindows.addView(row)
            }
        }

        // Завтра (предварительно)
        if (snap.hasTomorrow) {
            val tRange = formatHourRange(snap.tomorrowLowHours, snap.tomorrowHighHours)
            tvTomorrowMain.text = getString(R.string.exp_tomorrow_range_fmt, tRange)
            val winCsv = snap.tomorrowWindows.joinToString(" • ") { it.interval }
            tvTomorrowSub.text = getString(
                R.string.exp_tomorrow_sub_fmt,
                formatHoursShort(snap.tomorrowPlannedMin),
                winCsv
            )
        } else {
            tvTomorrowMain.text = getString(R.string.exp_tomorrow_not_ready)
            tvTomorrowSub.text = getString(R.string.exp_tomorrow_not_ready_sub)
        }
    }

    private fun setBarWeight(fill: View, rest: View, fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        fill.layoutParams = (fill.layoutParams as LinearLayout.LayoutParams).apply { weight = f }
        rest.layoutParams = (rest.layoutParams as LinearLayout.LayoutParams).apply { weight = (1f - f).coerceAtLeast(0.001f) }
        fill.requestLayout()
        rest.requestLayout()
    }

    private fun formatHourRange(lowH: Int, highH: Int): String =
        if (lowH == highH) {
            getString(R.string.exp_hours_single_fmt, lowH)
        } else {
            getString(R.string.exp_hours_range_fmt, lowH, highH)
        }

    private fun formatHoursShort(minutes: Int): String {
        val h = minutes / 60.0
        return String.format(Locale.US, "%.1f", h)
    }
}
