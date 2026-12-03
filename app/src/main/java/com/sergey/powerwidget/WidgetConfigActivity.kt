package com.sergey.powerwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var selectedQueue = "2.1"

    private lateinit var btnQ12: MaterialButton
    private lateinit var btnQ21: MaterialButton
    private lateinit var btnQ41: MaterialButton
    private lateinit var switchSensor: SwitchMaterial
    private lateinit var switchTimer: SwitchMaterial
    private lateinit var switchTimeline: SwitchMaterial
    private lateinit var seekTransparency: SeekBar
    private lateinit var tvTransparency: TextView
    private lateinit var btnSave: Button

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        setContentView(R.layout.activity_widget_config)
        window.statusBarColor = Color.parseColor("#090D16")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        intent?.extras?.let {
            appWidgetId = it.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        }

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        initViews()
        loadSavedConfig()
        setupListeners()
    }

    private fun initViews() {
        btnQ12 = findViewById(R.id.cfg_btn_q12)
        btnQ21 = findViewById(R.id.cfg_btn_q21)
        btnQ41 = findViewById(R.id.cfg_btn_q41)
        switchSensor = findViewById(R.id.cfg_switch_sensor)
        switchTimer = findViewById(R.id.cfg_switch_timer)
        switchTimeline = findViewById(R.id.cfg_switch_timeline)
        seekTransparency = findViewById(R.id.cfg_seek_transparency)
        tvTransparency = findViewById(R.id.cfg_tv_transparency)
        btnSave = findViewById(R.id.cfg_btn_save)
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        selectedQueue = prefs.getString(
            "${PowerWidgetProvider.KEY_QUEUE}_$appWidgetId",
            prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        ) ?: "2.1"
        updateQueueButtonsUi()

        switchSensor.isChecked = prefs.getBoolean("widget_show_sensor_$appWidgetId", true)
        switchTimer.isChecked = prefs.getBoolean("widget_show_timer_$appWidgetId", true)
        switchTimeline.isChecked = prefs.getBoolean("widget_show_timeline_$appWidgetId", true)

        val transparency = prefs.getInt(
            "widget_transparency_$appWidgetId",
            prefs.getInt(PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY, 0)
        ).coerceIn(0, 100)
        seekTransparency.progress = transparency
        tvTransparency.text = getString(R.string.widget_cfg_transparency_fmt, transparency)
    }

    private fun setupListeners() {
        btnQ12.setOnClickListener { selectQueue("1.2") }
        btnQ21.setOnClickListener { selectQueue("2.1") }
        btnQ41.setOnClickListener { selectQueue("4.1") }

        seekTransparency.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvTransparency.text = getString(R.string.widget_cfg_transparency_fmt, progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        btnSave.setOnClickListener {
            saveAndFinish()
        }
    }

    private fun selectQueue(q: String) {
        selectedQueue = q
        updateQueueButtonsUi()
    }

    private fun updateQueueButtonsUi() {
        val activeBg = ColorStateList.valueOf(Color.parseColor("#14B8A6"))
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        val stroke = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
        val strokePx = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        val inactiveText = Color.parseColor("#B8FFFFFF")

        listOf(btnQ12 to "1.2", btnQ21 to "2.1", btnQ41 to "4.1").forEach { (btn, q) ->
            if (q == selectedQueue) {
                btn.backgroundTintList = activeBg
                btn.strokeWidth = 0
                btn.setTextColor(Color.WHITE)
            } else {
                btn.backgroundTintList = transparent
                btn.strokeColor = stroke
                btn.strokeWidth = strokePx
                btn.setTextColor(inactiveText)
            }
        }
    }

    private fun saveAndFinish() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putString("${PowerWidgetProvider.KEY_QUEUE}_$appWidgetId", selectedQueue)
        prefs.putBoolean("widget_show_sensor_$appWidgetId", switchSensor.isChecked)
        prefs.putBoolean("widget_show_timer_$appWidgetId", switchTimer.isChecked)
        prefs.putBoolean("widget_show_timeline_$appWidgetId", switchTimeline.isChecked)
        prefs.putInt("widget_transparency_$appWidgetId", seekTransparency.progress)
        prefs.apply()

        val appWidgetManager = AppWidgetManager.getInstance(this)
        val providerClass = appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider?.className
        if (providerClass == ColorPowerWidgetProvider::class.java.name) {
            ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, appWidgetId)
        } else {
            PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, appWidgetId)
        }

        val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(Activity.RESULT_OK, resultValue)
        finish()
    }
}
