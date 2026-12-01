package com.sergey.powerwidget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private var selectedQueue = "2.1"

    private lateinit var btnBack: Button
    private lateinit var btnQ12: Button
    private lateinit var btnQ21: Button
    private lateinit var btnQ41: Button
    private lateinit var switchSensor: SwitchMaterial
    private lateinit var switchTimer: SwitchMaterial
    private lateinit var switchTimeline: SwitchMaterial
    private lateinit var seekTransparency: SeekBar
    private lateinit var tvTransparency: TextView
    private lateinit var btnSave: Button
    private lateinit var btnCheckUpdate: Button
    private lateinit var tvVersion: TextView

    // Preview views
    private lateinit var previewWidgetBg: View
    private lateinit var previewQueueTitle: TextView
    private lateinit var previewStatusText: TextView
    private lateinit var previewNextEvent: TextView
    private lateinit var previewSensorLine: TextView
    private lateinit var previewBadgeLayout: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        initViews()
        loadSavedConfig()
        setupListeners()
        updatePreview()
    }

    private fun initViews() {
        btnBack = findViewById(R.id.settings_btn_back)
        btnQ12 = findViewById(R.id.settings_btn_q12)
        btnQ21 = findViewById(R.id.settings_btn_q21)
        btnQ41 = findViewById(R.id.settings_btn_q41)
        switchSensor = findViewById(R.id.settings_switch_sensor)
        switchTimer = findViewById(R.id.settings_switch_timer)
        switchTimeline = findViewById(R.id.settings_switch_timeline)
        seekTransparency = findViewById(R.id.settings_seek_transparency)
        tvTransparency = findViewById(R.id.settings_tv_transparency)
        btnSave = findViewById(R.id.settings_btn_save)
        btnCheckUpdate = findViewById(R.id.settings_btn_check_update)
        tvVersion = findViewById(R.id.settings_tv_version)

        previewWidgetBg = findViewById(R.id.preview_widget_bg)
        previewQueueTitle = findViewById(R.id.preview_queue_title)
        previewStatusText = findViewById(R.id.preview_status_text)
        previewNextEvent = findViewById(R.id.preview_next_event)
        previewSensorLine = findViewById(R.id.preview_sensor_line)
        previewBadgeLayout = findViewById(R.id.preview_badge_layout)

        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        tvVersion.text = "Версия: $versionName"
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        selectedQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        updateQueueButtonsUi()

        switchSensor.isChecked = prefs.getBoolean("widget_show_sensor_global", true)
        switchTimer.isChecked = prefs.getBoolean("widget_show_timer_global", true)
        switchTimeline.isChecked = prefs.getBoolean("widget_show_timeline_global", true)

        val transparency = prefs.getInt(
            PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY,
            PowerWidgetProvider.DEFAULT_WIDGET_TRANSPARENCY
        ).coerceIn(0, 100)

        seekTransparency.progress = transparency
        updateTransparencyLabel(transparency)
    }

    private fun updateTransparencyLabel(value: Int) {
        tvTransparency.text = "Прозрачность фона виджета: $value%"
        val alphaInt = (255 * (100 - value)) / 100
        previewWidgetBg.background?.alpha = alphaInt
    }

    private fun updatePreview() {
        previewQueueTitle.text = "⚡️ Очередь $selectedQueue"
        previewNextEvent.text = if (switchTimer.isChecked) "⏳ Отключение в 15:00 (через 1 ч. 50 мин.)" else ""
        previewNextEvent.visibility = if (switchTimer.isChecked) View.VISIBLE else View.GONE
        previewSensorLine.text = "📡 Датчик (Грушевского, 70): 🟢 Свет есть"
        previewSensorLine.visibility = if (switchSensor.isChecked) View.VISIBLE else View.GONE
    }

    private fun setupListeners() {
        btnBack.setOnClickListener { finish() }

        btnQ12.setOnClickListener { selectQueue("1.2") }
        btnQ21.setOnClickListener { selectQueue("2.1") }
        btnQ41.setOnClickListener { selectQueue("4.1") }

        seekTransparency.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateTransparencyLabel(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        switchSensor.setOnCheckedChangeListener { _, _ -> updatePreview() }
        switchTimer.setOnCheckedChangeListener { _, _ -> updatePreview() }

        btnSave.setOnClickListener {
            saveConfig()
        }

        btnCheckUpdate.setOnClickListener {
            AppUpdater.checkForUpdate(this, showToastIfLatest = true)
        }
    }

    private fun selectQueue(q: String) {
        selectedQueue = q
        updateQueueButtonsUi()
        updatePreview()
    }

    private fun updateQueueButtonsUi() {
        btnQ12.alpha = if (selectedQueue == "1.2") 1.0f else 0.6f
        btnQ21.alpha = if (selectedQueue == "2.1") 1.0f else 0.6f
        btnQ41.alpha = if (selectedQueue == "4.1") 1.0f else 0.6f
    }

    private fun saveConfig() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putString(PowerWidgetProvider.KEY_QUEUE, selectedQueue)
        prefs.putBoolean("widget_show_sensor_global", switchSensor.isChecked)
        prefs.putBoolean("widget_show_timer_global", switchTimer.isChecked)
        prefs.putBoolean("widget_show_timeline_global", switchTimeline.isChecked)
        prefs.putInt(PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY, seekTransparency.progress)
        prefs.apply()

        // Обновляем оба типа виджетов
        listOf(PowerWidgetProvider::class.java, ColorPowerWidgetProvider::class.java).forEach { cls ->
            val intent = Intent(this, cls).apply {
                action = PowerWidgetProvider.ACTION_REFRESH
            }
            sendBroadcast(intent)
        }

        Toast.makeText(this, "Настройки сохранены!", Toast.LENGTH_SHORT).show()
        finish()
    }
}
