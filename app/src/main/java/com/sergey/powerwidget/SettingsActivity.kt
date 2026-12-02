package com.sergey.powerwidget

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private enum class Section { MENU, WIDGETS, SOURCES, GITHUB, CONTACT }

    private var currentSection = Section.MENU
    private var selectedQueue = "2.1"
    private var initialQueue = "2.1"

    private lateinit var settingsScroll: ScrollView
    private lateinit var btnBack: Button
    private lateinit var headerTitle: TextView

    // Контейнеры разделов
    private lateinit var menuHub: View
    private lateinit var sectionWidgets: View
    private lateinit var sectionSources: View
    private lateinit var sectionGithub: View
    private lateinit var sectionContact: View

    // Пункты меню
    private lateinit var menuItemStyle: View
    private lateinit var tvCurrentStyleSubtitle: TextView
    private lateinit var menuItemWidgets: View
    private lateinit var menuItemSources: View
    private lateinit var menuItemGithub: View
    private lateinit var menuItemContact: View

    // Настройка виджетов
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

    // Предпросмотр виджета
    private lateinit var previewWidgetBg: View
    private lateinit var previewQueueTitle: TextView
    private lateinit var previewStatusText: TextView
    private lateinit var previewNextEvent: TextView
    private lateinit var previewSensorLine: TextView
    private lateinit var previewBadgeLayout: View

    // Источники, GitHub и связь
    private lateinit var btnSourceCekSite: Button
    private lateinit var btnSourceCekTg: Button
    private lateinit var btnSourceSvitlobotSite: Button
    private lateinit var btnSourceSvitlobotMap: Button
    private lateinit var btnGithubRepo: Button
    private lateinit var btnGithubReleases: Button
    private lateinit var btnGithubCheckUpdate: Button
    private lateinit var btnContactIssues: Button
    private lateinit var btnContactEmail: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        initViews()
        loadSavedConfig()
        setupListeners()
        updatePreview()
        openSection(Section.MENU)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentSection != Section.MENU) {
                    openSection(Section.MENU)
                } else {
                    finish()
                }
            }
        })
    }

    private fun initViews() {
        settingsScroll = findViewById(R.id.settings_scroll)
        btnBack = findViewById(R.id.settings_btn_back)
        headerTitle = findViewById(R.id.settings_header_title)

        menuHub = findViewById(R.id.settings_menu_hub)
        sectionWidgets = findViewById(R.id.section_widgets)
        sectionSources = findViewById(R.id.section_sources)
        sectionGithub = findViewById(R.id.section_github)
        sectionContact = findViewById(R.id.section_contact)

        menuItemStyle = findViewById(R.id.menu_item_style)
        tvCurrentStyleSubtitle = findViewById(R.id.tv_current_style_subtitle)
        menuItemWidgets = findViewById(R.id.menu_item_widgets)
        menuItemSources = findViewById(R.id.menu_item_sources)
        menuItemGithub = findViewById(R.id.menu_item_github)
        menuItemContact = findViewById(R.id.menu_item_contact)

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

        btnSourceCekSite = findViewById(R.id.btn_source_cek_site)
        btnSourceCekTg = findViewById(R.id.btn_source_cek_tg)
        btnSourceSvitlobotSite = findViewById(R.id.btn_source_svitlobot_site)
        btnSourceSvitlobotMap = findViewById(R.id.btn_source_svitlobot_map)
        btnGithubRepo = findViewById(R.id.btn_github_repo)
        btnGithubReleases = findViewById(R.id.btn_github_releases)
        btnGithubCheckUpdate = findViewById(R.id.btn_github_check_update)
        btnContactIssues = findViewById(R.id.btn_contact_issues)
        btnContactEmail = findViewById(R.id.btn_contact_email)

        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        tvVersion.text = "Версия: $versionName"
    }

    /** Переключает отображаемый раздел настроек и обновляет заголовок. */
    private fun openSection(section: Section) {
        currentSection = section
        menuHub.visibility = if (section == Section.MENU) View.VISIBLE else View.GONE
        sectionWidgets.visibility = if (section == Section.WIDGETS) View.VISIBLE else View.GONE
        sectionSources.visibility = if (section == Section.SOURCES) View.VISIBLE else View.GONE
        sectionGithub.visibility = if (section == Section.GITHUB) View.VISIBLE else View.GONE
        sectionContact.visibility = if (section == Section.CONTACT) View.VISIBLE else View.GONE

        headerTitle.text = when (section) {
            Section.MENU -> "⚙️ Настройки"
            Section.WIDGETS -> "🧩 Настройка виджетов"
            Section.SOURCES -> "📡 Источники данных"
            Section.GITHUB -> "💻 Проект на GitHub"
            Section.CONTACT -> "✉️ Связь"
        }
        settingsScroll.scrollTo(0, 0)
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        selectedQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        initialQueue = selectedQueue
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
        updateStyleSubtitle()
    }

    private fun updateStyleSubtitle() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val style = prefs.getString(MainActivity.KEY_APP_STYLE, MainActivity.STYLE_AURORA) ?: MainActivity.STYLE_AURORA
        tvCurrentStyleSubtitle.text = when (style) {
            MainActivity.STYLE_ECOFLOW -> "⚡ Кольцо EcoFlow"
            MainActivity.STYLE_CLASSIC -> "📋 Классический"
            else -> "🌌 Аврора Glass"
        }
    }

    private fun showStylePickerDialog() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val currentStyle = prefs.getString(MainActivity.KEY_APP_STYLE, MainActivity.STYLE_AURORA) ?: MainActivity.STYLE_AURORA
        val labels = arrayOf(
            "🌌 Аврора Glass (сияние и волна)",
            "⚡ Кольцо EcoFlow (приборная панель)",
            "📋 Классический (светлая / тёмная тема)"
        )
        val keys = arrayOf(MainActivity.STYLE_AURORA, MainActivity.STYLE_ECOFLOW, MainActivity.STYLE_CLASSIC)
        val currentIdx = keys.indexOf(currentStyle).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Стиль главного экрана")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.edit().putString(MainActivity.KEY_APP_STYLE, keys[which]).apply()
                updateStyleSubtitle()
                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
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
        btnBack.setOnClickListener {
            if (currentSection != Section.MENU) {
                openSection(Section.MENU)
            } else {
                finish()
            }
        }

        menuItemStyle.setOnClickListener { showStylePickerDialog() }
        menuItemWidgets.setOnClickListener { openSection(Section.WIDGETS) }
        menuItemSources.setOnClickListener { openSection(Section.SOURCES) }
        menuItemGithub.setOnClickListener { openSection(Section.GITHUB) }
        menuItemContact.setOnClickListener { openSection(Section.CONTACT) }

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

        btnSave.setOnClickListener { saveConfig() }
        btnCheckUpdate.setOnClickListener { AppUpdater.checkForUpdate(this, showToastIfLatest = true) }

        btnSourceCekSite.setOnClickListener { openUrl("https://cek.dp.ua") }
        btnSourceCekTg.setOnClickListener { openUrl("https://t.me/cek_info") }
        btnSourceSvitlobotSite.setOnClickListener { openUrl("https://svitlobot.in.ua") }
        btnSourceSvitlobotMap.setOnClickListener { openUrl("https://svitlobot.in.ua/map") }

        btnGithubRepo.setOnClickListener { openUrl("https://github.com/Sergey0006/power-widget-android") }
        btnGithubReleases.setOnClickListener { openUrl("https://github.com/Sergey0006/power-widget-android/releases") }
        btnGithubCheckUpdate.setOnClickListener { AppUpdater.checkForUpdate(this, showToastIfLatest = true) }

        btnContactIssues.setOnClickListener { openUrl("https://github.com/Sergey0006/power-widget-android/issues") }
        btnContactEmail.setOnClickListener { sendEmail() }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendEmail() {
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT_EMAIL")).apply {
                putExtra(Intent.EXTRA_SUBJECT, "Монитор Света — Обратная связь")
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Почтовое приложение не найдено ($CONTACT_EMAIL)", Toast.LENGTH_LONG).show()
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
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val classicIds = appWidgetManager.getAppWidgetIds(ComponentName(this, PowerWidgetProvider::class.java))
        val colorIds = appWidgetManager.getAppWidgetIds(ComponentName(this, ColorPowerWidgetProvider::class.java))

        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putString(PowerWidgetProvider.KEY_QUEUE, selectedQueue)
        prefs.putBoolean("widget_show_sensor_global", switchSensor.isChecked)
        prefs.putBoolean("widget_show_timer_global", switchTimer.isChecked)
        prefs.putBoolean("widget_show_timeline_global", switchTimeline.isChecked)
        prefs.putInt(PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY, seekTransparency.progress)

        // Применяем настройки и к уже размещённым виджетам, чтобы не перекрывались старыми индивидуальными ключами
        val queueChanged = selectedQueue != initialQueue
        (classicIds.toList() + colorIds.toList()).forEach { id ->
            prefs.putBoolean("widget_show_sensor_$id", switchSensor.isChecked)
            prefs.putBoolean("widget_show_timer_$id", switchTimer.isChecked)
            prefs.putBoolean("widget_show_timeline_$id", switchTimeline.isChecked)
            prefs.putInt("widget_transparency_$id", seekTransparency.progress)
            if (queueChanged) {
                prefs.putString("${PowerWidgetProvider.KEY_QUEUE}_$id", selectedQueue)
            }
        }
        prefs.apply()
        initialQueue = selectedQueue

        // Сразу перерисовываем все активные виджеты обоих типов
        classicIds.forEach { PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        colorIds.forEach { ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }

        Toast.makeText(this, "Настройки сохранены!", Toast.LENGTH_SHORT).show()
        openSection(Section.MENU)
    }

    companion object {
        private const val CONTACT_EMAIL = "sergejgardubej49@gmail.com"
    }
}
