package com.sergey.powerwidget

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var auroraRoot: AuroraBackgroundLayout
    private lateinit var auroraWave: AuroraWaveView
    private lateinit var tvDate: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvBigTimer: TextView
    private lateinit var tvNextEvent: TextView
    private lateinit var tvStatusSource: TextView
    private lateinit var tvSensor: TextView
    private lateinit var tvDayBalance: TextView
    private lateinit var tvTotalOff: TextView
    private lateinit var tvWaveInspect: TextView
    private lateinit var tvTodaySchedule: TextView
    private lateinit var cardTomorrow: LinearLayout
    private lateinit var tvTomorrowSchedule: TextView
    private lateinit var bannerOffline: View

    private lateinit var btnQ12: MaterialButton
    private lateinit var btnQ21: MaterialButton
    private lateinit var btnQ41: MaterialButton
    private lateinit var btnRefresh: View
    private lateinit var ivRefreshIcon: ImageView
    private lateinit var btnOpenSettings: View

    private var currentQueue = "2.1"
    private var refreshAnimator: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main_aurora)
        configureStatusBar()

        initViews()
        loadSavedQueue()
        setupListeners()

        // Проверяем наличие обновлений в фоне при запуске
        AppUpdater.checkForUpdate(this, showToastIfLatest = false)
    }

    override fun onResume() {
        super.onResume()
        loadSavedQueue()
        loadStatusData()
    }

    override fun onDestroy() {
        refreshAnimator?.cancel()
        refreshAnimator = null
        super.onDestroy()
    }

    private fun configureStatusBar() {
        window.statusBarColor = Color.parseColor("#090D16")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
    }

    private fun initViews() {
        auroraRoot = findViewById(R.id.aurora_root)
        auroraWave = findViewById(R.id.aurora_wave)
        tvDate = findViewById(R.id.tv_date)
        tvStatusBadge = findViewById(R.id.tv_status_badge)
        tvBigTimer = findViewById(R.id.tv_big_timer)
        tvNextEvent = findViewById(R.id.tv_next_event)
        tvStatusSource = findViewById(R.id.tv_status_source)
        tvSensor = findViewById(R.id.tv_sensor)
        tvDayBalance = findViewById(R.id.tv_day_balance)
        tvTotalOff = findViewById(R.id.tv_total_off)
        tvWaveInspect = findViewById(R.id.tv_wave_inspect)
        tvTodaySchedule = findViewById(R.id.tv_today_schedule)
        cardTomorrow = findViewById(R.id.card_tomorrow)
        tvTomorrowSchedule = findViewById(R.id.tv_tomorrow_schedule)
        bannerOffline = findViewById(R.id.banner_offline)

        btnQ12 = findViewById(R.id.btn_q_1_2)
        btnQ21 = findViewById(R.id.btn_q_2_1)
        btnQ41 = findViewById(R.id.btn_q_4_1)
        btnRefresh = findViewById(R.id.btn_refresh)
        ivRefreshIcon = findViewById(R.id.iv_refresh_icon)
        btnOpenSettings = findViewById(R.id.btn_open_settings)
    }

    private fun loadSavedQueue() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        currentQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        updateQueueButtonsUi()
    }

    private fun selectQueue(q: String) {
        if (q == currentQueue) return
        currentQueue = q
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(PowerWidgetProvider.KEY_QUEUE, q).apply()
        updateQueueButtonsUi()
        loadStatusData()
        refreshWidgets()
    }

    /** Подсвечивает выбранную очередь фирменным бирюзовым цветом. */
    private fun updateQueueButtonsUi() {
        val activeBg = ColorStateList.valueOf(Color.parseColor("#14B8A6"))
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        val inactiveText = Color.parseColor("#B8FFFFFF")

        listOf(btnQ12 to "1.2", btnQ21 to "2.1", btnQ41 to "4.1").forEach { (btn, q) ->
            if (q == currentQueue) {
                btn.backgroundTintList = activeBg
                btn.setTextColor(Color.WHITE)
            } else {
                btn.backgroundTintList = transparent
                btn.setTextColor(inactiveText)
            }
        }
    }

    private fun setupListeners() {
        btnQ12.setOnClickListener { selectQueue("1.2") }
        btnQ21.setOnClickListener { selectQueue("2.1") }
        btnQ41.setOnClickListener { selectQueue("4.1") }

        btnRefresh.setOnClickListener {
            loadStatusData(userInitiated = true)
            refreshWidgets()
        }

        btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        auroraWave.onScrubListener = { info ->
            if (info != null) {
                val statusText = if (info.isPowerOn) "Свет есть" else "Света нет"
                val suffix = info.intervalText?.let { " ($it)" } ?: ""
                tvWaveInspect.text = "${info.timeHm}  •  $statusText$suffix"
                tvWaveInspect.setTextColor(Color.parseColor(if (info.isPowerOn) "#2DD4BF" else "#F87171"))
            } else {
                tvWaveInspect.text = "Проведите по графику, чтобы проверить час"
                tvWaveInspect.setTextColor(Color.parseColor("#80FFFFFF"))
            }
        }
    }

    private fun refreshWidgets() {
        listOf(PowerWidgetProvider::class.java, ColorPowerWidgetProvider::class.java).forEach { cls ->
            val intent = Intent(this, cls).apply {
                action = PowerWidgetProvider.ACTION_REFRESH
            }
            sendBroadcast(intent)
        }
    }

    private fun showLoadingState() {
        btnRefresh.isEnabled = false
        if (refreshAnimator == null) {
            refreshAnimator = ObjectAnimator.ofFloat(ivRefreshIcon, View.ROTATION, 0f, 360f).apply {
                duration = 750
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
            }
        }
        if (refreshAnimator?.isRunning != true) {
            refreshAnimator?.start()
        }
        if (tvStatusBadge.text.isNullOrBlank() || tvStatusBadge.text.toString().contains("Загрузка", ignoreCase = true)) {
            auroraRoot.setPowerState(null)
        }
    }

    private fun hideLoadingState() {
        btnRefresh.isEnabled = true
        refreshAnimator?.cancel()
        ivRefreshIcon.rotation = 0f
    }

    private fun loadStatusData(userInitiated: Boolean = false) {
        val queue = currentQueue
        // Сначала мгновенно показываем пересчитанный офлайн-кэш, чтобы не мигал пустой экран
        PowerRepository.getCachedStatus(this, queue)?.let { cached ->
            if (queue == currentQueue) {
                renderStatus(cached)
            }
        }

        showLoadingState()
        thread {
            val outcome = PowerRepository.fetchStatus(this, queue)
            runOnUiThread {
                hideLoadingState()
                if (queue != currentQueue) return@runOnUiThread

                val online = outcome.status
                if (online != null) {
                    renderStatus(online)
                } else {
                    val fallback = PowerRepository.getCachedStatus(this, queue)
                    if (fallback != null) {
                        renderStatus(fallback)
                        if (userInitiated) {
                            Toast.makeText(this, "Нет сети — показан офлайн-кэш", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(this, outcome.errorMessage ?: "Ошибка соединения", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun renderStatus(status: PowerStatusData) {
        val isPower = status.isPowerOn
        val nextEvent = status.nextEventText
        val nextEventTime = status.nextEventTime
        val totalOff = status.totalOffToday
        val dayRu = status.dayRu
        val nowTime = status.nowTime
        val hasSensor = status.hasSensor
        val isOffline = status.isFromCache

        bannerOffline.visibility = if (isOffline) View.VISIBLE else View.GONE

        tvDate.text = if (isOffline) {
            if (dayRu.isNotEmpty()) "$dayRu • офлайн-кэш ($nowTime)" else "Офлайн-кэш ($nowTime)"
        } else {
            if (dayRu.isNotEmpty()) "$dayRu • обновлено в $nowTime" else "Обновлено в $nowTime"
        }

        val todayList = status.scheduleToday
        val tomorrowList = status.scheduleTomorrow

        auroraRoot.setPowerState(isPower)
        tvStatusBadge.text = if (isPower) "СВЕТ ЕСТЬ" else "СВЕТА НЕТ"
        tvStatusBadge.setTextColor(Color.parseColor(if (isPower) "#2DD4BF" else "#F87171"))
        tvBigTimer.text = PowerRepository.formatRemainingTimer(nowTime, nextEventTime)
        auroraWave.setData(todayList, nowTime, isPower)

        tvNextEvent.text = if (nextEvent.isNotEmpty()) nextEvent else "Изменений не ожидается"

        if (isOffline) {
            tvStatusSource.setBackgroundResource(R.drawable.bg_offline_pill)
            tvStatusSource.setTextColor(Color.parseColor("#FDE68A"))
            tvStatusSource.text = "Офлайн-кэш • график ЦЕК • оч. $currentQueue"
        } else {
            tvStatusSource.setBackgroundResource(R.drawable.bg_glass_pill)
            tvStatusSource.setTextColor(Color.parseColor("#E6FFFFFF"))
            tvStatusSource.text = if (hasSensor) {
                "LIVE • по датчику • оч. $currentQueue"
            } else {
                "По графику ЦЕК • оч. $currentQueue"
            }
        }

        tvSensor.text = status.sensorText
        tvDayBalance.text = buildBalanceText(todayList)

        tvTotalOff.text = if (todayList.isNotEmpty()) "без света: $totalOff" else ""
        tvTodaySchedule.text = if (todayList.isNotEmpty()) {
            buildScheduleText(todayList)
        } else {
            "Отключений на сегодня не запланировано"
        }

        if (tomorrowList.isNotEmpty()) {
            cardTomorrow.visibility = View.VISIBLE
            tvTomorrowSchedule.text = buildScheduleText(tomorrowList)
        } else {
            cardTomorrow.visibility = View.GONE
        }
    }

    /** Форматирует баланс суток с цветными точками вместо эмодзи. */
    private fun buildBalanceText(todayList: List<String>): CharSequence {
        val offMins = PowerRepository.totalOffMinutes(todayList)
        val onHours = (1440 - offMins) / 60.0
        val offHours = offMins / 60.0

        val onText = String.format(Locale.US, "● %.1f ч", onHours)
        val offText = String.format(Locale.US, "● %.1f ч", offHours)
        val sep = "   "

        return SpannableStringBuilder().apply {
            append(onText)
            setSpan(ForegroundColorSpan(Color.parseColor("#2DD4BF")), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(sep)
            val offDotStart = length
            append(offText)
            setSpan(
                ForegroundColorSpan(Color.parseColor("#F87171")),
                offDotStart,
                offDotStart + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    /** Форматирует список интервалов отключений с аккуратными точками #F87171 вместо эмодзи. */
    private fun buildScheduleText(intervals: List<String>): CharSequence {
        val builder = SpannableStringBuilder()
        val dotColor = Color.parseColor("#F87171")
        intervals.forEachIndexed { index, interval ->
            if (index > 0) builder.append("\n")
            val dotStart = builder.length
            builder.append("●  ")
            builder.setSpan(ForegroundColorSpan(dotColor), dotStart, dotStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.append(interval.replace("-", " – "))
        }
        return builder
    }
}
