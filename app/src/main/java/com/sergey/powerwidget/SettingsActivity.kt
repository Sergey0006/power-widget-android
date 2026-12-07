package com.sergey.powerwidget

import android.Manifest
import android.app.Dialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private enum class Section { MENU, WIDGETS, NOTIFICATIONS, SOURCES, GITHUB, CONTACT }

    private var currentSection = Section.MENU
    private var selectedQueue = "2.1"
    private var initialQueue = "2.1"
    private var selectedLeadMinutes = 15

    private lateinit var settingsScroll: ScrollView
    private lateinit var btnBack: Button
    private lateinit var headerTitle: TextView

    // Контейнеры разделов
    private lateinit var menuHub: View
    private lateinit var sectionWidgets: View
    private lateinit var sectionNotifications: View
    private lateinit var sectionSources: View
    private lateinit var sectionGithub: View
    private lateinit var sectionContact: View

    // Пункты меню
    private lateinit var menuItemWidgets: View
    private lateinit var menuItemNotifications: View
    private lateinit var tvNotifMenuSubtitle: TextView
    private lateinit var menuItemLanguage: View
    private lateinit var tvLanguageSubtitle: TextView
    private lateinit var menuItemAddresses: View
    private lateinit var tvAddressesSubtitle: TextView
    private lateinit var menuItemSources: View
    private lateinit var menuItemGithub: View
    private lateinit var menuItemContact: View

    // Настройка уведомлений
    private lateinit var cardNotifPermission: View
    private lateinit var btnRequestNotifPermission: Button
    private lateinit var tvNotifActiveQueue: TextView
    private lateinit var switchNotifReminders: SwitchMaterial
    private lateinit var layoutLeadSelector: View
    private lateinit var btnLead15: MaterialButton
    private lateinit var btnLead30: MaterialButton
    private lateinit var switchNotifSchedule: SwitchMaterial
    private lateinit var switchNotifSensor: SwitchMaterial
    private lateinit var switchNotifEmergency: SwitchMaterial
    private lateinit var btnTestNotification: Button
    private lateinit var btnSaveNotifications: Button

    // Настройка виджетов
    private lateinit var btnQ12: MaterialButton
    private lateinit var btnQ21: MaterialButton
    private lateinit var btnQ41: MaterialButton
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

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        updateNotificationPermissionBanner()
        if (granted) {
            NotificationScheduler.syncAll(this)
            Toast.makeText(this, getString(R.string.toast_notif_granted), Toast.LENGTH_SHORT).show()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        window.statusBarColor = Color.parseColor("#090D16")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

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
        sectionNotifications = findViewById(R.id.section_notifications)
        sectionSources = findViewById(R.id.section_sources)
        sectionGithub = findViewById(R.id.section_github)
        sectionContact = findViewById(R.id.section_contact)

        menuItemWidgets = findViewById(R.id.menu_item_widgets)
        menuItemNotifications = findViewById(R.id.menu_item_notifications)
        tvNotifMenuSubtitle = findViewById(R.id.tv_notif_menu_subtitle)
        menuItemLanguage = findViewById(R.id.menu_item_language)
        tvLanguageSubtitle = findViewById(R.id.tv_language_subtitle)
        menuItemAddresses = findViewById(R.id.menu_item_addresses)
        tvAddressesSubtitle = findViewById(R.id.tv_addresses_subtitle)
        menuItemSources = findViewById(R.id.menu_item_sources)
        menuItemGithub = findViewById(R.id.menu_item_github)
        menuItemContact = findViewById(R.id.menu_item_contact)

        cardNotifPermission = findViewById(R.id.card_notif_permission)
        btnRequestNotifPermission = findViewById(R.id.btn_request_notif_permission)
        tvNotifActiveQueue = findViewById(R.id.tv_notif_active_queue)
        switchNotifReminders = findViewById(R.id.switch_notif_reminders)
        layoutLeadSelector = findViewById(R.id.layout_lead_selector)
        btnLead15 = findViewById(R.id.btn_lead_15)
        btnLead30 = findViewById(R.id.btn_lead_30)
        switchNotifSchedule = findViewById(R.id.switch_notif_schedule)
        switchNotifSensor = findViewById(R.id.switch_notif_sensor)
        switchNotifEmergency = findViewById(R.id.switch_notif_emergency)
        btnTestNotification = findViewById(R.id.btn_test_notification)
        btnSaveNotifications = findViewById(R.id.btn_save_notifications)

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
        tvVersion.text = getString(R.string.version_fmt, versionName)
        btnContactEmail.text = getString(R.string.contact_btn_email_fmt, CONTACT_EMAIL)
    }

    override fun onResume() {
        super.onResume()
        updateNotificationPermissionBanner()
        updateNotifMenuSubtitle()
        updateAddressesMenuSubtitle()
        tvLanguageSubtitle.text = LocaleHelper.getLanguageDisplayName(LocaleHelper.getLanguage(this))
    }

    /** Переключает отображаемый раздел настроек и обновляет заголовок. */
    private fun openSection(section: Section) {
        currentSection = section
        menuHub.visibility = if (section == Section.MENU) View.VISIBLE else View.GONE
        sectionWidgets.visibility = if (section == Section.WIDGETS) View.VISIBLE else View.GONE
        sectionNotifications.visibility = if (section == Section.NOTIFICATIONS) View.VISIBLE else View.GONE
        sectionSources.visibility = if (section == Section.SOURCES) View.VISIBLE else View.GONE
        sectionGithub.visibility = if (section == Section.GITHUB) View.VISIBLE else View.GONE
        sectionContact.visibility = if (section == Section.CONTACT) View.VISIBLE else View.GONE

        headerTitle.text = when (section) {
            Section.MENU -> getString(R.string.settings_title)
            Section.WIDGETS -> getString(R.string.settings_widgets_title)
            Section.NOTIFICATIONS -> getString(R.string.settings_notif_title)
            Section.SOURCES -> getString(R.string.settings_sources_title)
            Section.GITHUB -> getString(R.string.settings_github_title)
            Section.CONTACT -> getString(R.string.settings_contact_title)
        }
        if (section == Section.NOTIFICATIONS) {
            updateNotificationPermissionBanner()
            tvNotifActiveQueue.text = getString(R.string.notif_active_queue_fmt, selectedQueue)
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

        // Настройки уведомлений и языка
        switchNotifReminders.isChecked = PowerNotificationManager.isRemindersEnabled(this)
        selectedLeadMinutes = PowerNotificationManager.getLeadMinutes(this)
        switchNotifSchedule.isChecked = PowerNotificationManager.isScheduleNotifEnabled(this)
        switchNotifSensor.isChecked = PowerNotificationManager.isSensorNotifEnabled(this)
        switchNotifEmergency.isChecked = PowerNotificationManager.isEmergencyNotifEnabled(this)
        updateLeadButtonsUi()
        updateNotificationPermissionBanner()
        updateNotifMenuSubtitle()
        tvNotifActiveQueue.text = getString(R.string.notif_active_queue_fmt, selectedQueue)
        tvLanguageSubtitle.text = LocaleHelper.getLanguageDisplayName(LocaleHelper.getLanguage(this))
    }

    private fun updateTransparencyLabel(value: Int) {
        tvTransparency.text = getString(R.string.transparency_label_fmt, value)
        val alphaInt = (255 * (100 - value)) / 100
        previewWidgetBg.background?.alpha = alphaInt
    }

    private fun updatePreview() {
        previewQueueTitle.text = "⚡️ ${getString(R.string.queue_fmt, selectedQueue)}"
        previewNextEvent.text = if (switchTimer.isChecked) getString(R.string.preview_next_event_sample) else ""
        previewNextEvent.visibility = if (switchTimer.isChecked) View.VISIBLE else View.GONE
        previewSensorLine.text = getString(R.string.preview_sensor_sample)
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

        menuItemWidgets.setOnClickListener { openSection(Section.WIDGETS) }
        menuItemNotifications.setOnClickListener { openSection(Section.NOTIFICATIONS) }
        menuItemLanguage.setOnClickListener { showLanguagePickerDialog() }
        menuItemAddresses.setOnClickListener {
            AddressMatcher.showAddressesDialog(this) { updateAddressesMenuSubtitle() }
        }
        menuItemSources.setOnClickListener { openSection(Section.SOURCES) }
        menuItemGithub.setOnClickListener { openSection(Section.GITHUB) }
        menuItemContact.setOnClickListener { openSection(Section.CONTACT) }

        btnRequestNotifPermission.setOnClickListener { requestNotificationPermissionOrOpenSettings() }
        switchNotifReminders.setOnCheckedChangeListener { _, _ -> updateLeadButtonsUi() }
        btnLead15.setOnClickListener {
            selectedLeadMinutes = 15
            updateLeadButtonsUi()
        }
        btnLead30.setOnClickListener {
            selectedLeadMinutes = 30
            updateLeadButtonsUi()
        }
        btnTestNotification.setOnClickListener {
            if (!PowerNotificationManager.hasNotificationPermission(this)) {
                requestNotificationPermissionOrOpenSettings()
            } else {
                PowerNotificationManager.showTestNotification(this)
                Toast.makeText(this, getString(R.string.toast_test_sent), Toast.LENGTH_SHORT).show()
            }
        }
        btnSaveNotifications.setOnClickListener { saveNotificationSettings() }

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

    /** Показывает диалог выбора языка (Русский / Українська / English). */
    private fun showLanguagePickerDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_language_picker)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.90).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val currentLang = LocaleHelper.getLanguage(this)
        dialog.findViewById<View>(R.id.iv_check_ru).visibility =
            if (currentLang == LocaleHelper.LANG_RU) View.VISIBLE else View.GONE
        dialog.findViewById<View>(R.id.iv_check_uk).visibility =
            if (currentLang == LocaleHelper.LANG_UK) View.VISIBLE else View.GONE
        dialog.findViewById<View>(R.id.iv_check_en).visibility =
            if (currentLang == LocaleHelper.LANG_EN) View.VISIBLE else View.GONE

        val applyLanguage: (String) -> Unit = { chosen ->
            dialog.dismiss()
            if (chosen != currentLang) {
                LocaleHelper.setLanguage(this, chosen)
                PowerNotificationManager.createChannels(this)
                refreshAllWidgets()
                recreate()
            }
        }

        dialog.findViewById<View>(R.id.row_lang_ru).setOnClickListener { applyLanguage(LocaleHelper.LANG_RU) }
        dialog.findViewById<View>(R.id.row_lang_uk).setOnClickListener { applyLanguage(LocaleHelper.LANG_UK) }
        dialog.findViewById<View>(R.id.row_lang_en).setOnClickListener { applyLanguage(LocaleHelper.LANG_EN) }
        dialog.findViewById<View>(R.id.btn_close_lang).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun refreshAllWidgets() {
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val classicIds = appWidgetManager.getAppWidgetIds(ComponentName(this, PowerWidgetProvider::class.java))
        val colorIds = appWidgetManager.getAppWidgetIds(ComponentName(this, ColorPowerWidgetProvider::class.java))
        classicIds.forEach { PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        colorIds.forEach { ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_open_link_error), Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendEmail() {
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT_EMAIL")).apply {
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.email_subject))
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                this,
                getString(R.string.toast_no_email_app_fmt, CONTACT_EMAIL),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun selectQueue(q: String) {
        selectedQueue = q
        updateQueueButtonsUi()
        updatePreview()
    }

    private fun updateQueueButtonsUi() {
        applySegmentedButtonsStyle(
            listOf(btnQ12 to (selectedQueue == "1.2"), btnQ21 to (selectedQueue == "2.1"), btnQ41 to (selectedQueue == "4.1"))
        )
    }

    private fun updateLeadButtonsUi() {
        layoutLeadSelector.visibility = if (switchNotifReminders.isChecked) View.VISIBLE else View.GONE
        applySegmentedButtonsStyle(
            listOf(btnLead15 to (selectedLeadMinutes == 15), btnLead30 to (selectedLeadMinutes == 30))
        )
    }

    private fun applySegmentedButtonsStyle(buttons: List<Pair<MaterialButton, Boolean>>) {
        val activeBg = ColorStateList.valueOf(Color.parseColor("#14B8A6"))
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        val stroke = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
        val strokePx = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        val inactiveText = Color.parseColor("#B8FFFFFF")

        buttons.forEach { (btn, isActive) ->
            if (isActive) {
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

    private fun updateNotificationPermissionBanner() {
        val hasPerm = PowerNotificationManager.hasNotificationPermission(this)
        cardNotifPermission.visibility = if (hasPerm) View.GONE else View.VISIBLE
    }

    private fun updateNotifMenuSubtitle() {
        val reminders = PowerNotificationManager.isRemindersEnabled(this)
        val schedule = PowerNotificationManager.isScheduleNotifEnabled(this)
        val sensor = PowerNotificationManager.isSensorNotifEnabled(this)
        val emergency = PowerNotificationManager.isEmergencyNotifEnabled(this)
        val lead = PowerNotificationManager.getLeadMinutes(this)

        tvNotifMenuSubtitle.text = when {
            !PowerNotificationManager.hasNotificationPermission(this) ->
                getString(R.string.settings_notif_subtitle_perm)
            !reminders && !schedule && !sensor && !emergency ->
                getString(R.string.settings_notif_subtitle_off)
            reminders ->
                getString(R.string.settings_notif_subtitle_reminders_fmt, lead)
            else ->
                getString(R.string.settings_notif_subtitle_active)
        }
    }

    private fun updateAddressesMenuSubtitle() {
        val addrs = AddressMatcher.getAddresses(this)
        if (addrs.isEmpty()) {
            tvAddressesSubtitle.text = getString(R.string.settings_addresses_subtitle_empty)
            tvAddressesSubtitle.setTextColor(Color.parseColor("#99FFFFFF"))
        } else {
            val preview = addrs.joinToString(", ")
            tvAddressesSubtitle.text = getString(R.string.settings_addresses_subtitle_fmt, preview)
            tvAddressesSubtitle.setTextColor(Color.parseColor("#2DD4BF"))
        }
    }

    private fun requestNotificationPermissionOrOpenSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val alreadyAsked = prefs.getBoolean(PowerNotificationManager.KEY_NOTIF_PERM_ASKED, false)
            if (alreadyAsked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                openAppNotificationSettings()
            } else {
                prefs.edit().putBoolean(PowerNotificationManager.KEY_NOTIF_PERM_ASKED, true).apply()
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            openAppNotificationSettings()
        }
    }

    private fun openAppNotificationSettings() {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.toast_open_system_notif), Toast.LENGTH_LONG).show()
        }
    }

    private fun saveNotificationSettings() {
        getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(PowerNotificationManager.KEY_NOTIF_REMINDERS, switchNotifReminders.isChecked)
            .putInt(PowerNotificationManager.KEY_NOTIF_LEAD_MINUTES, selectedLeadMinutes)
            .putBoolean(PowerNotificationManager.KEY_NOTIF_SCHEDULE, switchNotifSchedule.isChecked)
            .putBoolean(PowerNotificationManager.KEY_NOTIF_SENSOR, switchNotifSensor.isChecked)
            .putBoolean(PowerNotificationManager.KEY_NOTIF_EMERGENCY, switchNotifEmergency.isChecked)
            .apply()

        NotificationScheduler.syncAll(this)
        updateNotifMenuSubtitle()
        Toast.makeText(this, getString(R.string.toast_notif_saved), Toast.LENGTH_SHORT).show()
        openSection(Section.MENU)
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
        if (queueChanged) {
            NotificationScheduler.scheduleReminders(this)
        }

        // Сразу перерисовываем все активные виджеты обоих типов
        classicIds.forEach { PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        colorIds.forEach { ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }

        Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()
        openSection(Section.MENU)
    }

    companion object {
        private const val CONTACT_EMAIL = "sergejgardubej49@gmail.com"
    }
}
