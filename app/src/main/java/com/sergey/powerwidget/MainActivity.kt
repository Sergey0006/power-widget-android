package com.sergey.powerwidget

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var tvDate: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusSource: TextView
    private lateinit var tvNextEvent: TextView
    private lateinit var tvSensor: TextView
    private lateinit var tvTotalOff: TextView
    private lateinit var tvTodaySchedule: TextView
    private lateinit var cardTomorrow: LinearLayout
    private lateinit var tvTomorrowSchedule: TextView
    private lateinit var tvVersion: TextView

    private lateinit var btnQ12: MaterialButton
    private lateinit var btnQ21: MaterialButton
    private lateinit var btnQ41: MaterialButton
    private lateinit var btnRefresh: MaterialButton
    private lateinit var btnStyleSwitch: MaterialButton
    private lateinit var btnOpenSettings: MaterialButton

    // Элементы классического стиля
    private var cardStatus: LinearLayout? = null
    private var tvStatusIcon: TextView? = null
    private var progressSegment: LinearProgressIndicator? = null
    private var timelineBar: TimelineBarView? = null

    // Элементы стилей «Аврора Glass» и «Кольцо EcoFlow»
    private var auroraRoot: AuroraBackgroundLayout? = null
    private var auroraWave: AuroraWaveView? = null
    private var energyRing: EnergyRingView? = null
    private var equalizerBar: EqualizerBarView? = null
    private var tvLivePill: TextView? = null
    private var tvBigTimer: TextView? = null
    private var tvDayBalance: TextView? = null

    private var currentQueue = "2.1"
    private var currentStyle = STYLE_AURORA
    private var lastStatus: PowerStatusData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        currentStyle = prefs.getString(KEY_APP_STYLE, STYLE_AURORA) ?: STYLE_AURORA
        applyStyleLayout(currentStyle)

        // Проверяем наличие обновлений в фоне при запуске
        AppUpdater.checkForUpdate(this, showToastIfLatest = false)
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val savedStyle = prefs.getString(KEY_APP_STYLE, STYLE_AURORA) ?: STYLE_AURORA
        if (savedStyle != currentStyle) {
            applyStyleLayout(savedStyle)
        } else {
            loadSavedQueue()
        }
        loadStatusData()
    }

    /** Применяет выбранный макет, цвета статус-бара и привязывает view. */
    private fun applyStyleLayout(style: String) {
        currentStyle = style
        val layoutRes = when (style) {
            STYLE_ECOFLOW -> R.layout.activity_main_ecoflow
            STYLE_CLASSIC -> R.layout.activity_main
            else -> R.layout.activity_main_aurora
        }
        setContentView(layoutRes)
        updateStatusBarForStyle(style)
        initViews()
        loadSavedQueue()
        setupListeners()
        lastStatus?.let { renderStatus(it) }
    }

    private fun updateStatusBarForStyle(style: String) {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        when (style) {
            STYLE_AURORA -> {
                window.statusBarColor = Color.parseColor("#090D16")
                insetsController.isAppearanceLightStatusBars = false
            }
            STYLE_ECOFLOW -> {
                window.statusBarColor = Color.parseColor("#0D121B")
                insetsController.isAppearanceLightStatusBars = false
            }
            else -> {
                window.statusBarColor = getColor(R.color.widget_bg)
                val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                insetsController.isAppearanceLightStatusBars = !isNight
            }
        }
    }

    private fun initViews() {
        tvDate = findViewById(R.id.tv_date)
        tvStatusBadge = findViewById(R.id.tv_status_badge)
        tvStatusSource = findViewById(R.id.tv_status_source)
        tvNextEvent = findViewById(R.id.tv_next_event)
        tvSensor = findViewById(R.id.tv_sensor)
        tvTotalOff = findViewById(R.id.tv_total_off)
        tvTodaySchedule = findViewById(R.id.tv_today_schedule)
        cardTomorrow = findViewById(R.id.card_tomorrow)
        tvTomorrowSchedule = findViewById(R.id.tv_tomorrow_schedule)
        tvVersion = findViewById(R.id.tv_version)

        btnQ12 = findViewById(R.id.btn_q_1_2)
        btnQ21 = findViewById(R.id.btn_q_2_1)
        btnQ41 = findViewById(R.id.btn_q_4_1)
        btnRefresh = findViewById(R.id.btn_refresh)
        btnStyleSwitch = findViewById(R.id.btn_style_switch)
        btnOpenSettings = findViewById(R.id.btn_open_settings)

        // Опциональные элементы каждого макета
        cardStatus = findViewById(R.id.card_status)
        tvStatusIcon = findViewById(R.id.tv_status_icon)
        progressSegment = findViewById(R.id.progress_segment)
        timelineBar = findViewById(R.id.timeline_bar)

        auroraRoot = findViewById(R.id.aurora_root)
        auroraWave = findViewById(R.id.aurora_wave)
        energyRing = findViewById(R.id.energy_ring)
        equalizerBar = findViewById(R.id.equalizer_bar)
        tvLivePill = findViewById(R.id.tv_live_pill)
        tvBigTimer = findViewById(R.id.tv_big_timer)
        tvDayBalance = findViewById(R.id.tv_day_balance)

        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        tvVersion.text = "Версия $versionName"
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

    /** Подсвечиваем выбранную очередь в соответствии с активным стилем экрана. */
    private fun updateQueueButtonsUi() {
        val activeBg = when (currentStyle) {
            STYLE_AURORA -> Color.parseColor("#33FFFFFF")
            STYLE_ECOFLOW -> Color.parseColor("#2563EB")
            else -> getColor(R.color.accent_blue)
        }
        val inactiveText = when (currentStyle) {
            STYLE_AURORA -> Color.parseColor("#B8FFFFFF")
            STYLE_ECOFLOW -> Color.parseColor("#94A3B8")
            else -> getColor(R.color.text_secondary)
        }
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        listOf(btnQ12 to "1.2", btnQ21 to "2.1", btnQ41 to "4.1").forEach { (btn, q) ->
            if (q == currentQueue) {
                btn.backgroundTintList = ColorStateList.valueOf(activeBg)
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

        btnStyleSwitch.setOnClickListener {
            showStylePickerDialog()
        }

        btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun showStylePickerDialog() {
        val labels = arrayOf(
            "🌌 Аврора Glass (сияние и волна)",
            "⚡ Кольцо EcoFlow (приборная панель)",
            "📋 Классический (светлая / тёмная тема)"
        )
        val keys = arrayOf(STYLE_AURORA, STYLE_ECOFLOW, STYLE_CLASSIC)
        val currentIdx = keys.indexOf(currentStyle).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Стиль главного экрана")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = keys[which]
                if (chosen != currentStyle) {
                    getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_APP_STYLE, chosen)
                        .apply()
                    applyStyleLayout(chosen)
                }
                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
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
        btnRefresh.text = "⏳ Обновление..."
        if (tvStatusBadge.text.isNullOrBlank() || tvStatusBadge.text.toString().contains("Загрузка", ignoreCase = true)) {
            cardStatus?.setBackgroundResource(R.drawable.bg_hero_loading)
            auroraRoot?.setPowerState(null)
            energyRing?.setState(0.25f, null)
        }
    }

    private fun hideLoadingState() {
        btnRefresh.isEnabled = true
        btnRefresh.text = "🔄 Обновить статус"
    }

    private fun loadStatusData(userInitiated: Boolean = false) {
        val queue = currentQueue
        // Сначала мгновенно показываем пересчитанный офлайн-кэш (если есть), чтобы в блекаут не мигал пустой экран
        PowerRepository.getCachedStatus(this, queue)?.let { cached ->
            if (queue == currentQueue) {
                lastStatus = cached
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
                    lastStatus = online
                    renderStatus(online)
                } else {
                    val fallback = PowerRepository.getCachedStatus(this, queue)
                    if (fallback != null) {
                        lastStatus = fallback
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

        tvDate.text = if (isOffline) {
            if (dayRu.isNotEmpty()) "$dayRu • офлайн-кэш ($nowTime)" else "Офлайн-кэш ($nowTime)"
        } else {
            if (dayRu.isNotEmpty()) "$dayRu • обновлено в $nowTime" else "Обновлено в $nowTime"
        }

        val todayList = status.scheduleToday
        val tomorrowList = status.scheduleTomorrow
        val progress = PowerRepository.segmentProgress(todayList, nowTime)

        // Статусные блоки в зависимости от активного стиля
        when (currentStyle) {
            STYLE_AURORA -> {
                auroraRoot?.setPowerState(isPower)
                tvStatusBadge.text = if (isPower) "СВЕТ ЕСТЬ" else "СВЕТА НЕТ"
                tvStatusBadge.setTextColor(Color.parseColor(if (isPower) "#34D399" else "#F87171"))
                tvStatusSource.text = when {
                    isOffline -> "офлайн-кэш (график ЦЕК) • оч. $currentQueue"
                    hasSensor -> "LIVE • по датчику • оч. $currentQueue"
                    else -> "по графику ЦЕК • оч. $currentQueue"
                }
                tvBigTimer?.text = PowerRepository.formatRemainingTimer(nowTime, nextEventTime)
                auroraWave?.setData(todayList, nowTime, isPower)
            }
            STYLE_ECOFLOW -> {
                energyRing?.setState(progress ?: if (isPower) 0.7f else 0.35f, isPower)
                tvStatusBadge.text = if (isPower) "Свет есть" else "Света нет"
                tvStatusBadge.setTextColor(Color.parseColor(if (isPower) "#10B981" else "#EF4444"))
                tvStatusSource.text = when {
                    isOffline -> "офлайн-кэш • оч. $currentQueue"
                    hasSensor -> "по данным датчика • оч. $currentQueue"
                    else -> "по графику ЦЕК • оч. $currentQueue"
                }
                tvBigTimer?.text = PowerRepository.formatRemainingTimer(nowTime, nextEventTime)
                tvLivePill?.apply {
                    text = when {
                        isOffline -> "● ОФЛАЙН"
                        hasSensor -> if (isPower) "● LIVE 220V" else "● LIVE 0V"
                        else -> "● ЦЕК $currentQueue"
                    }
                    setTextColor(Color.parseColor(if (isOffline) "#F59E0B" else if (isPower) "#10B981" else "#EF4444"))
                }
                equalizerBar?.setData(todayList, nowTime)
            }
            else -> {
                if (isPower) {
                    cardStatus?.setBackgroundResource(R.drawable.bg_hero_on)
                    tvStatusIcon?.text = "💡"
                    tvStatusBadge.text = "Свет есть"
                } else {
                    cardStatus?.setBackgroundResource(R.drawable.bg_hero_off)
                    tvStatusIcon?.text = "🕯️"
                    tvStatusBadge.text = "Света нет"
                }
                tvStatusSource.text = when {
                    isOffline -> "офлайн-кэш • очередь $currentQueue"
                    hasSensor -> "по данным датчика • очередь $currentQueue"
                    else -> "по графику ЦЕК • очередь $currentQueue"
                }
                if (progress != null) {
                    progressSegment?.visibility = View.VISIBLE
                    progressSegment?.setProgressCompat((progress * 1000).toInt(), true)
                } else {
                    progressSegment?.visibility = View.GONE
                }
                timelineBar?.setData(todayList, nowTime)
            }
        }

        tvNextEvent.text = if (nextEvent.isNotEmpty()) "⏳ $nextEvent" else "Изменений не ожидается"

        // Датчик
        tvSensor.text = status.sensorText

        // Баланс суток (для Авроры и EcoFlow)
        val offMins = PowerRepository.totalOffMinutes(todayList)
        val onHours = (1440 - offMins) / 60.0
        val offHours = offMins / 60.0
        tvDayBalance?.text = String.format(Locale.US, "🟢 %.1f ч  •  🔴 %.1f ч", onHours, offHours)

        // График на сегодня и завтра
        tvTotalOff.text = if (todayList.isNotEmpty()) "без света: $totalOff" else ""
        tvTodaySchedule.text = if (todayList.isNotEmpty()) {
            todayList.joinToString("\n") { "🔴  ${it.replace("-", " – ")}" }
        } else {
            "🎉 Отключений на сегодня не запланировано"
        }

        if (tomorrowList.isNotEmpty()) {
            cardTomorrow.visibility = View.VISIBLE
            tvTomorrowSchedule.text = tomorrowList.joinToString("\n") { "🔴  ${it.replace("-", " – ")}" }
        } else {
            cardTomorrow.visibility = View.GONE
        }
    }

    companion object {
        const val KEY_APP_STYLE = "app_main_style"
        const val STYLE_AURORA = "aurora"
        const val STYLE_ECOFLOW = "ecoflow"
        const val STYLE_CLASSIC = "classic"
    }
}
