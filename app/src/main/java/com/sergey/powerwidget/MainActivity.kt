package com.sergey.powerwidget

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var tvDate: TextView
    private lateinit var cardStatus: LinearLayout
    private lateinit var tvStatusIcon: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusSource: TextView
    private lateinit var tvNextEvent: TextView
    private lateinit var progressSegment: LinearProgressIndicator
    private lateinit var tvSensor: TextView
    private lateinit var tvTotalOff: TextView
    private lateinit var timelineBar: TimelineBarView
    private lateinit var tvTodaySchedule: TextView
    private lateinit var cardTomorrow: LinearLayout
    private lateinit var tvTomorrowSchedule: TextView
    private lateinit var tvVersion: TextView

    private lateinit var btnQ12: MaterialButton
    private lateinit var btnQ21: MaterialButton
    private lateinit var btnQ41: MaterialButton
    private lateinit var btnRefresh: MaterialButton
    private lateinit var btnOpenSettings: MaterialButton

    private var currentQueue = "2.1"
    private val apiUrl = "https://pm-schedule-bot.onrender.com/api/status?queue="

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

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

    private fun initViews() {
        tvDate = findViewById(R.id.tv_date)
        cardStatus = findViewById(R.id.card_status)
        tvStatusIcon = findViewById(R.id.tv_status_icon)
        tvStatusBadge = findViewById(R.id.tv_status_badge)
        tvStatusSource = findViewById(R.id.tv_status_source)
        tvNextEvent = findViewById(R.id.tv_next_event)
        progressSegment = findViewById(R.id.progress_segment)
        tvSensor = findViewById(R.id.tv_sensor)
        tvTotalOff = findViewById(R.id.tv_total_off)
        timelineBar = findViewById(R.id.timeline_bar)
        tvTodaySchedule = findViewById(R.id.tv_today_schedule)
        cardTomorrow = findViewById(R.id.card_tomorrow)
        tvTomorrowSchedule = findViewById(R.id.tv_tomorrow_schedule)
        tvVersion = findViewById(R.id.tv_version)

        btnQ12 = findViewById(R.id.btn_q_1_2)
        btnQ21 = findViewById(R.id.btn_q_2_1)
        btnQ41 = findViewById(R.id.btn_q_4_1)
        btnRefresh = findViewById(R.id.btn_refresh)
        btnOpenSettings = findViewById(R.id.btn_open_settings)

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

    /** Подсвечиваем выбранную очередь акцентным цветом, остальные — нейтральные. */
    private fun updateQueueButtonsUi() {
        val accent = getColor(R.color.accent_blue)
        val neutralText = getColor(R.color.text_secondary)
        val transparent = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        listOf(btnQ12 to "1.2", btnQ21 to "2.1", btnQ41 to "4.1").forEach { (btn, q) ->
            if (q == currentQueue) {
                btn.backgroundTintList = ColorStateList.valueOf(accent)
                btn.setTextColor(getColor(R.color.white))
            } else {
                btn.backgroundTintList = transparent
                btn.setTextColor(neutralText)
            }
        }
    }

    private fun setupListeners() {
        btnQ12.setOnClickListener { selectQueue("1.2") }
        btnQ21.setOnClickListener { selectQueue("2.1") }
        btnQ41.setOnClickListener { selectQueue("4.1") }

        btnRefresh.setOnClickListener {
            loadStatusData()
            refreshWidgets()
        }

        btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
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
        btnRefresh.text = "⏳ Обновление..."
        if (tvStatusBadge.text.isNullOrBlank() || tvStatusBadge.text == "Загрузка...") {
            cardStatus.setBackgroundResource(R.drawable.bg_hero_loading)
        }
    }

    private fun hideLoadingState() {
        btnRefresh.isEnabled = true
        btnRefresh.text = "🔄 Обновить статус"
    }

    private fun loadStatusData() {
        showLoadingState()
        val queue = currentQueue
        thread {
            try {
                val conn = URL(apiUrl + queue).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    runOnUiThread {
                        hideLoadingState()
                        // Игнорируем ответ, если пользователь уже переключил очередь
                        if (queue == currentQueue) renderStatus(json)
                    }
                } else {
                    runOnUiThread {
                        hideLoadingState()
                        Toast.makeText(this, "Сервер ответил кодом ${conn.responseCode}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    hideLoadingState()
                    Toast.makeText(this, "Ошибка соединения: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun renderStatus(json: JSONObject) {
        val activeQ = json.optJSONObject("active_queue") ?: return

        val isPower = activeQ.optBoolean("power", true)
        val nextEvent = activeQ.optString("next_event_text", "")
        val totalOff = activeQ.optString("total_off_today", "")
        val dayRu = json.optString("day_ru", "")
        val nowTime = json.optString("now", "")
        val sensorObj = activeQ.optJSONObject("sensor")
        val hasSensor = sensorObj?.optBoolean("has_sensor", false) == true

        tvDate.text = if (dayRu.isNotEmpty()) "$dayRu • обновлено в $nowTime" else "Обновлено в $nowTime"

        // Главная карточка
        if (isPower) {
            cardStatus.setBackgroundResource(R.drawable.bg_hero_on)
            tvStatusIcon.text = "💡"
            tvStatusBadge.text = "Свет есть"
        } else {
            cardStatus.setBackgroundResource(R.drawable.bg_hero_off)
            tvStatusIcon.text = "🕯️"
            tvStatusBadge.text = "Света нет"
        }
        tvStatusSource.text = if (hasSensor) "по данным датчика • очередь $currentQueue"
        else "по графику ЦЕК • очередь $currentQueue"

        tvNextEvent.text = if (nextEvent.isNotEmpty()) "⏳ $nextEvent" else "Изменений не ожидается"

        val todayList = jsonArrayToList(activeQ.optJSONArray("schedule_today"))
        val tomorrowList = jsonArrayToList(activeQ.optJSONArray("schedule_tomorrow"))

        // Прогресс текущего отрезка (от прошлой смены до следующей)
        val progress = segmentProgress(todayList, nowTime)
        if (progress != null) {
            progressSegment.visibility = View.VISIBLE
            progressSegment.setProgressCompat((progress * 1000).toInt(), true)
        } else {
            progressSegment.visibility = View.GONE
        }

        // Датчик
        tvSensor.text = if (hasSensor) {
            sensorObj!!.optString("status_line", "")
                .replace(Regex("<[^>]*>"), "")
                .replace("📡 ", "")
        } else {
            "Для очереди $currentQueue датчик пока не подключён"
        }

        // График на сегодня
        timelineBar.setData(todayList, nowTime)
        tvTotalOff.text = if (todayList.isNotEmpty()) "без света: $totalOff" else ""
        tvTodaySchedule.text = if (todayList.isNotEmpty()) {
            todayList.joinToString("\n") { "🔴  ${it.replace("-", " – ")}" }
        } else {
            "🎉 Отключений на сегодня не запланировано"
        }

        // График на завтра
        if (tomorrowList.isNotEmpty()) {
            cardTomorrow.visibility = View.VISIBLE
            tvTomorrowSchedule.text = tomorrowList.joinToString("\n") { "🔴  ${it.replace("-", " – ")}" }
        } else {
            cardTomorrow.visibility = View.GONE
        }
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /**
     * Доля прошедшего времени в текущем отрезке между сменами состояния.
     * Например, если свет выключили в 09:00, а включат в 16:00, а сейчас 12:30 — вернёт 0.5.
     */
    private fun segmentProgress(intervals: List<String>, now: String): Float? {
        val nowMin = hmToMinutes(now) ?: return null
        val bounds = sortedSetOf(0, 24 * 60)
        intervals.forEach { iv ->
            val parts = iv.split("-")
            if (parts.size == 2) {
                hmToMinutes(parts[0])?.let { bounds.add(it) }
                hmToMinutes(parts[1])?.let { bounds.add(it) }
            }
        }
        val prev = bounds.filter { it <= nowMin }.maxOrNull() ?: return null
        val next = bounds.filter { it > nowMin }.minOrNull() ?: return null
        if (next <= prev) return null
        return (nowMin - prev).toFloat() / (next - prev)
    }

    private fun hmToMinutes(hm: String): Int? {
        val p = hm.trim().split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return h * 60 + m
    }
}
