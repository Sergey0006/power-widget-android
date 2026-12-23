package com.sergey.powerwidget

import android.Manifest
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.Dialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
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

    private enum class Section { MENU, QUEUES, WIDGETS, NOTIFICATIONS, REPAIRS, OTHER }

    private var currentSection = Section.MENU
    private var selectedQueue = "2.1"
    private var initialQueue = "2.1"
    private val editFavorites = mutableListOf<String>()
    private val editMutedQueues = mutableSetOf<String>()
    private var editPrimaryQueue = "2.1"
    private var selectedLeadMinutes = 15
    private var cachedRepairs: List<RepairOutageItem> = emptyList()
    private var suppressStreetSuggestions = false

    private lateinit var settingsScroll: ScrollView
    private lateinit var btnBack: Button
    private lateinit var headerTitle: TextView

    // Контейнеры разделов
    private lateinit var menuHub: View
    private lateinit var sectionQueues: View
    private lateinit var sectionWidgets: View
    private lateinit var sectionNotifications: View
    private lateinit var sectionRepairs: View
    private lateinit var sectionOther: View

    // Пункты меню и переключатель темы
    private lateinit var menuItemQueues: View
    private lateinit var tvQueuesMenuSubtitle: TextView
    private lateinit var menuItemWidgets: View

    // Раздел избранных очередей
    private lateinit var settingsQueuesGrid: LinearLayout
    private lateinit var tvQueuesCount: TextView
    private lateinit var settingsQueuesPrimaryBlock: View
    private lateinit var settingsQueuesPrimaryChips: LinearLayout
    private lateinit var settingsQueuesNotifBlock: View
    private lateinit var settingsQueuesNotifChips: LinearLayout
    private lateinit var btnSaveQueues: MaterialButton
    private lateinit var menuItemNotifications: View
    private lateinit var tvNotifMenuSubtitle: TextView
    private lateinit var menuItemLanguage: View
    private lateinit var tvLanguageSubtitle: TextView
    private lateinit var menuItemRepairs: View
    private lateinit var ivRepairsMenuIcon: ImageView
    private lateinit var tvRepairsMenuSubtitle: TextView
    private lateinit var menuItemOther: View
    private lateinit var menuItemExperiments: View
    private lateinit var tvExpMenuBadge: TextView
    private lateinit var tvExpMenuSubtitle: TextView

    // Раздел ремонтов и личных адресов
    private lateinit var etStreetInput: EditText
    private lateinit var llStreetSuggestions: LinearLayout
    private lateinit var etHouseInput: EditText
    private lateinit var btnAddAddress: MaterialButton
    private lateinit var tvSavedAddressesEmpty: TextView
    private lateinit var llSavedAddresses: LinearLayout
    private lateinit var tvSettingsRepairsHeader: TextView
    private lateinit var tvSettingsRepairsEmpty: TextView
    private lateinit var llSettingsRepairsContainer: LinearLayout

    // Настройка уведомлений
    private lateinit var cardNotifPermission: View
    private lateinit var btnRequestNotifPermission: Button
    private lateinit var tvNotifActiveQueue: TextView
    private lateinit var switchNotifReminders: SwitchMaterial
    private lateinit var layoutLeadSelector: View
    private lateinit var btnLead15: MaterialButton
    private lateinit var btnLead30: MaterialButton
    private lateinit var switchNotifRemindersAll: SwitchMaterial
    private lateinit var switchNotifSchedule: SwitchMaterial
    private lateinit var switchNotifSensor: SwitchMaterial
    private lateinit var switchNotifEmergency: SwitchMaterial
    private lateinit var tvDiagPerm: TextView
    private lateinit var tvDiagBattery: TextView
    private lateinit var tvDiagAlarm: TextView
    private lateinit var btnXiaomiGuide: MaterialButton
    private lateinit var btnSaveNotifications: MaterialButton

    // Настройка виджетов
    private lateinit var settingsWidgetQueuesGrid: LinearLayout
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
        applySettingsTheme()
        setupListeners()
        updatePreview()
        cachedRepairs = PowerRepository.getCachedRepairs(this)
        val startSection = when (intent.getStringExtra(EXTRA_OPEN_SECTION)) {
            SECTION_REPAIRS -> Section.REPAIRS
            SECTION_QUEUES -> Section.QUEUES
            else -> Section.MENU
        }
        openSection(startSection)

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
        sectionQueues = findViewById(R.id.section_queues)
        sectionWidgets = findViewById(R.id.section_widgets)
        sectionNotifications = findViewById(R.id.section_notifications)
        sectionRepairs = findViewById(R.id.section_repairs)
        sectionOther = findViewById(R.id.section_other)


        menuItemQueues = findViewById(R.id.menu_item_queues)
        tvQueuesMenuSubtitle = findViewById(R.id.tv_queues_menu_subtitle)
        menuItemWidgets = findViewById(R.id.menu_item_widgets)

        settingsQueuesGrid = findViewById(R.id.settings_queues_grid)
        tvQueuesCount = findViewById(R.id.settings_tv_queues_count)
        settingsQueuesPrimaryBlock = findViewById(R.id.settings_queues_primary_block)
        settingsQueuesPrimaryChips = findViewById(R.id.settings_queues_primary_chips)
        settingsQueuesNotifBlock = findViewById(R.id.settings_queues_notif_block)
        settingsQueuesNotifChips = findViewById(R.id.settings_queues_notif_chips)
        btnSaveQueues = findViewById(R.id.settings_btn_save_queues)
        menuItemNotifications = findViewById(R.id.menu_item_notifications)
        tvNotifMenuSubtitle = findViewById(R.id.tv_notif_menu_subtitle)
        menuItemLanguage = findViewById(R.id.menu_item_language)
        tvLanguageSubtitle = findViewById(R.id.tv_language_subtitle)
        menuItemRepairs = findViewById(R.id.menu_item_repairs)
        ivRepairsMenuIcon = findViewById(R.id.iv_repairs_menu_icon)
        tvRepairsMenuSubtitle = findViewById(R.id.tv_repairs_menu_subtitle)
        menuItemOther = findViewById(R.id.menu_item_other)
        menuItemExperiments = findViewById(R.id.menu_item_experiments)
        tvExpMenuBadge = findViewById(R.id.tv_exp_menu_badge)
        tvExpMenuSubtitle = findViewById(R.id.tv_exp_menu_subtitle)

        etStreetInput = findViewById(R.id.et_street_input)
        llStreetSuggestions = findViewById(R.id.ll_street_suggestions)
        etHouseInput = findViewById(R.id.et_house_input)
        btnAddAddress = findViewById(R.id.btn_add_address)
        tvSavedAddressesEmpty = findViewById(R.id.tv_saved_addresses_empty)
        llSavedAddresses = findViewById(R.id.ll_saved_addresses)
        tvSettingsRepairsHeader = findViewById(R.id.tv_settings_repairs_header)
        tvSettingsRepairsEmpty = findViewById(R.id.tv_settings_repairs_empty)
        llSettingsRepairsContainer = findViewById(R.id.ll_settings_repairs_container)

        cardNotifPermission = findViewById(R.id.card_notif_permission)
        btnRequestNotifPermission = findViewById(R.id.btn_request_notif_permission)
        tvNotifActiveQueue = findViewById(R.id.tv_notif_active_queue)
        switchNotifReminders = findViewById(R.id.switch_notif_reminders)
        layoutLeadSelector = findViewById(R.id.layout_lead_selector)
        btnLead15 = findViewById(R.id.btn_lead_15)
        btnLead30 = findViewById(R.id.btn_lead_30)
        switchNotifRemindersAll = findViewById(R.id.switch_notif_reminders_all)
        switchNotifSchedule = findViewById(R.id.switch_notif_schedule)
        switchNotifSensor = findViewById(R.id.switch_notif_sensor)
        switchNotifEmergency = findViewById(R.id.switch_notif_emergency)
        tvDiagPerm = findViewById(R.id.tv_diag_perm)
        tvDiagBattery = findViewById(R.id.tv_diag_battery)
        tvDiagAlarm = findViewById(R.id.tv_diag_alarm)
        btnXiaomiGuide = findViewById(R.id.btn_xiaomi_guide)
        btnSaveNotifications = findViewById(R.id.btn_save_notifications)

        settingsWidgetQueuesGrid = findViewById(R.id.settings_widget_queues_grid)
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
        cachedRepairs = PowerRepository.getCachedRepairs(this)
        updateNotificationPermissionBanner()
        updateNotifMenuSubtitle()
        updateRepairsMenuSubtitle()
        updateDeliveryDiagnostics()
        updateExpMenuCardStyle()
        if (currentSection == Section.REPAIRS) {
            renderSavedAddresses()
            renderCityRepairs()
        }
        tvLanguageSubtitle.text = LocaleHelper.getLanguageDisplayName(LocaleHelper.getLanguage(this))
    }

    /** Переключает отображаемый раздел настроек и обновляет заголовок. */
    private fun openSection(section: Section) {
        currentSection = section
        menuHub.visibility = if (section == Section.MENU) View.VISIBLE else View.GONE
        sectionQueues.visibility = if (section == Section.QUEUES) View.VISIBLE else View.GONE
        sectionWidgets.visibility = if (section == Section.WIDGETS) View.VISIBLE else View.GONE
        sectionNotifications.visibility = if (section == Section.NOTIFICATIONS) View.VISIBLE else View.GONE
        sectionRepairs.visibility = if (section == Section.REPAIRS) View.VISIBLE else View.GONE
        sectionOther.visibility = if (section == Section.OTHER) View.VISIBLE else View.GONE

        headerTitle.text = when (section) {
            Section.MENU -> getString(R.string.settings_title)
            Section.QUEUES -> getString(R.string.settings_queues_title)
            Section.WIDGETS -> getString(R.string.settings_widgets_title)
            Section.NOTIFICATIONS -> getString(R.string.settings_notif_title)
            Section.REPAIRS -> getString(R.string.settings_repairs_title)
            Section.OTHER -> getString(R.string.settings_other_title)
        }
        if (section == Section.QUEUES) {
            renderQueuesEditor()
        } else if (section == Section.NOTIFICATIONS) {
            updateNotificationPermissionBanner()
            updateNotifActiveQueueHeader()
            updateDeliveryDiagnostics()
        } else if (section == Section.REPAIRS) {
            renderSavedAddresses()
            renderCityRepairs()
        }
        settingsScroll.scrollTo(0, 0)
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        selectedQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        initialQueue = selectedQueue
        editFavorites.clear()
        editFavorites.addAll(QueuePrefs.getFavorites(this))
        editMutedQueues.clear()
        editMutedQueues.addAll(QueuePrefs.getMutedNotifQueues(this))
        editPrimaryQueue = QueuePrefs.getPrimaryQueue(this)
        updateQueueButtonsUi()
        updateQueuesMenuSubtitle()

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
        switchNotifRemindersAll.isChecked = PowerNotificationManager.isRemindersAllFavorites(this)
        switchNotifSchedule.isChecked = PowerNotificationManager.isScheduleNotifEnabled(this)
        switchNotifSensor.isChecked = PowerNotificationManager.isSensorNotifEnabled(this)
        switchNotifEmergency.isChecked = PowerNotificationManager.isEmergencyNotifEnabled(this)
        updateLeadButtonsUi()
        updateNotificationPermissionBanner()
        updateNotifMenuSubtitle()
        updateNotifActiveQueueHeader()
        updateDeliveryDiagnostics()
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


        menuItemQueues.setOnClickListener { openSection(Section.QUEUES) }
        menuItemWidgets.setOnClickListener { openSection(Section.WIDGETS) }
        menuItemNotifications.setOnClickListener { openSection(Section.NOTIFICATIONS) }
        menuItemLanguage.setOnClickListener { showLanguagePickerDialog() }
        menuItemRepairs.setOnClickListener { openSection(Section.REPAIRS) }
        menuItemOther.setOnClickListener { openSection(Section.OTHER) }
        menuItemExperiments.setOnClickListener {
            startActivity(Intent(this, ExperimentsActivity::class.java))
        }
        btnSaveQueues.setOnClickListener { saveFavoritesSection() }

        etStreetInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressStreetSuggestions) {
                    suppressStreetSuggestions = false
                    return
                }
                val query = s?.toString().orEmpty()
                renderStreetSuggestions(AddressMatcher.suggestStreets(this@SettingsActivity, query, cachedRepairs))
            }
        })

        btnAddAddress.setOnClickListener {
            val streetRaw = etStreetInput.text.toString().trim()
            val houseRaw = etHouseInput.text.toString().trim()
            if (streetRaw.isEmpty()) {
                Toast.makeText(this, getString(R.string.toast_enter_street), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val (savedAddr, wasCorrected) = AddressMatcher.addAddress(this, streetRaw, houseRaw, cachedRepairs)
            if (savedAddr.isNotEmpty()) {
                val msg = if (wasCorrected) {
                    getString(R.string.toast_street_corrected_fmt, savedAddr)
                } else {
                    getString(R.string.toast_addresses_saved)
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                suppressStreetSuggestions = true
                etStreetInput.setText("")
                etHouseInput.setText("")
                llStreetSuggestions.visibility = View.GONE
                renderSavedAddresses()
                renderCityRepairs()
                updateRepairsMenuSubtitle()
            }
        }

        btnRequestNotifPermission.setOnClickListener { requestNotificationPermissionOrOpenSettings() }
        tvDiagPerm.setOnClickListener { requestNotificationPermissionOrOpenSettings() }
        tvDiagBattery.setOnClickListener { openBatteryOptimizationSettings() }
        tvDiagAlarm.setOnClickListener { openExactAlarmSettings() }
        btnXiaomiGuide.setOnClickListener { showXiaomiGuideDialog() }
        switchNotifReminders.setOnCheckedChangeListener { _, _ -> updateLeadButtonsUi() }
        btnLead15.setOnClickListener {
            selectedLeadMinutes = 15
            updateLeadButtonsUi()
        }
        btnLead30.setOnClickListener {
            selectedLeadMinutes = 30
            updateLeadButtonsUi()
        }
        btnSaveNotifications.setOnClickListener { saveNotificationSettings() }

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
        val stripIds = appWidgetManager.getAppWidgetIds(ComponentName(this, StripPowerWidgetProvider::class.java))
        classicIds.forEach { PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        colorIds.forEach { ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        stripIds.forEach { StripPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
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
        QueuePickerUi.renderQueueGrid(
            context = this,
            container = settingsWidgetQueuesGrid,
            selectedQueues = setOf(selectedQueue),
            primaryQueue = selectedQueue,
            multiSelect = false,
            columns = 4
        ) { q ->
            selectQueue(q)
        }
    }

    private fun updateQueuesMenuSubtitle() {
        val favs = QueuePrefs.getFavorites(this)
        val primary = QueuePrefs.getPrimaryQueue(this)
        tvQueuesMenuSubtitle.text = getString(
            R.string.settings_queues_subtitle_fmt,
            primary,
            favs.joinToString(", ")
        )
    }

    private fun renderQueuesEditor() {
        QueuePickerUi.renderQueueGrid(
            context = this,
            container = settingsQueuesGrid,
            selectedQueues = editFavorites.toSet(),
            primaryQueue = editPrimaryQueue,
            multiSelect = true,
            columns = 3
        ) { q ->
            if (q in editFavorites) {
                if (editFavorites.size <= 1) {
                    Toast.makeText(this, getString(R.string.onb_pick_at_least_one), Toast.LENGTH_SHORT).show()
                    return@renderQueueGrid
                }
                editFavorites.remove(q)
                if (editPrimaryQueue == q) {
                    editPrimaryQueue = editFavorites.first()
                }
            } else {
                if (editFavorites.size >= QueuePrefs.MAX_FAVORITES) {
                    Toast.makeText(this, getString(R.string.onb_max_favorites_toast), Toast.LENGTH_SHORT).show()
                    return@renderQueueGrid
                }
                editFavorites.add(q)
            }
            val sorted = QueuePrefs.sortQueues(editFavorites)
            editFavorites.clear()
            editFavorites.addAll(sorted)
            renderQueuesEditor()
        }

        tvQueuesCount.text = getString(R.string.onb_selected_count_fmt, editFavorites.size)
        if (editFavorites.size >= 2) {
            settingsQueuesPrimaryBlock.visibility = View.VISIBLE
            QueuePickerUi.renderPrimaryChips(
                context = this,
                container = settingsQueuesPrimaryChips,
                favorites = editFavorites,
                primaryQueue = editPrimaryQueue
            ) { newPrimary ->
                editPrimaryQueue = newPrimary
                renderQueuesEditor()
            }
        } else {
            settingsQueuesPrimaryBlock.visibility = View.GONE
        }

        QueuePickerUi.renderNotifToggleChips(
            context = this,
            container = settingsQueuesNotifChips,
            favorites = editFavorites,
            mutedQueues = editMutedQueues
        ) { q ->
            if (q in editMutedQueues) editMutedQueues.remove(q) else editMutedQueues.add(q)
            renderQueuesEditor()
        }
    }

    private fun saveFavoritesSection() {
        if (editFavorites.isEmpty()) {
            Toast.makeText(this, getString(R.string.onb_pick_at_least_one), Toast.LENGTH_SHORT).show()
            return
        }
        val prevPrimary = QueuePrefs.getPrimaryQueue(this)
        QueuePrefs.saveFavorites(this, editFavorites, editPrimaryQueue)
        QueuePrefs.saveMutedNotifQueues(this, editMutedQueues)
        selectedQueue = QueuePrefs.getPrimaryQueue(this)
        initialQueue = selectedQueue
        updateQueueButtonsUi()
        updateQueuesMenuSubtitle()
        updateNotifActiveQueueHeader()
        NotificationScheduler.syncAll(this)
        refreshAllWidgets()
        if (selectedQueue != prevPrimary) {
            updateNotifMenuSubtitle()
        }
        Toast.makeText(this, getString(R.string.toast_queues_saved), Toast.LENGTH_SHORT).show()
        if (intent.getStringExtra(EXTRA_OPEN_SECTION) == SECTION_QUEUES) {
            finish()
        } else {
            openSection(Section.MENU)
        }
    }

    private fun updateLeadButtonsUi() {
        layoutLeadSelector.visibility = if (switchNotifReminders.isChecked) View.VISIBLE else View.GONE
        switchNotifRemindersAll.isEnabled = switchNotifReminders.isChecked
        applySegmentedButtonsStyle(
            listOf(btnLead15 to (selectedLeadMinutes == 15), btnLead30 to (selectedLeadMinutes == 30))
        )
    }

    /** Применяет единую палитру «Лампа» к экрану настроек. */
    private fun applySettingsTheme() {
        val palette = AppTheme.getPalette(this)
        window.statusBarColor = palette.baseBgColor
        settingsScroll.setBackgroundColor(palette.baseBgColor)

        updateLeadButtonsUi()

        val fillTint = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        btnSaveQueues.backgroundTintList = fillTint
        btnSaveNotifications.backgroundTintList = fillTint
        btnSave.backgroundTintList = fillTint
        tvNotifActiveQueue.setTextColor(palette.powerOnAccent)
        tvLanguageSubtitle.setTextColor(palette.powerOnAccent)

        val accentTint = ColorStateList.valueOf(palette.powerOnAccent)
        listOf(menuItemWidgets, menuItemNotifications, menuItemLanguage, menuItemOther).forEach { row ->
            ((row as? ViewGroup)?.getChildAt(0) as? ImageView)?.imageTintList = accentTint
        }
        (btnCheckUpdate as? MaterialButton)?.apply {
            setTextColor(palette.powerOnAccent)
            iconTint = accentTint
            strokeColor = ColorStateList.valueOf(AppTheme.withAlpha(palette.powerOnAccent, 0x55))
        }
        updateNotifMenuSubtitle()
        updateRepairsMenuSubtitle()
        updateExpMenuCardStyle()

        updateQueueButtonsUi()
        if (currentSection == Section.QUEUES) {
            renderQueuesEditor()
        }
    }

    private fun updateExpMenuCardStyle() {
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        // Спокойная карточка в стиле остальных разделов; янтарный акцент только на бейдже БЕТА
        menuItemExperiments.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = palette.cardStrokeColor,
            cornerDp = 16f,
            strokeDp = 1f,
            density = density
        )
        tvExpMenuBadge.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x26),
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x66),
            cornerDp = 7f,
            strokeDp = 1f,
            density = density
        )
        tvExpMenuSubtitle.text = getString(
            if (ForecastEngine.isForecasterEnabled(this)) {
                R.string.settings_exp_subtitle_on
            } else {
                R.string.settings_exp_subtitle_off
            }
        )
    }

    private fun applySegmentedButtonsStyle(buttons: List<Pair<MaterialButton, Boolean>>) {
        val palette = AppTheme.getPalette(this)
        val activeBg = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        val stroke = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
        val strokePx = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        val inactiveText = Color.parseColor("#B8FFFFFF")

        buttons.forEach { (btn, isActive) ->
            if (isActive) {
                btn.backgroundTintList = activeBg
                btn.strokeWidth = 0
                btn.setTextColor(palette.powerOnPrimaryText)
            } else {
                btn.backgroundTintList = transparent
                btn.strokeColor = stroke
                btn.strokeWidth = strokePx
                btn.setTextColor(inactiveText)
            }
        }
    }

    private fun updateNotifActiveQueueHeader() {
        val primary = QueuePrefs.getPrimaryQueue(this)
        val notifiable = QueuePrefs.getNotifiableFavorites(this)
        val extraCount = notifiable.count { it != primary }
        tvNotifActiveQueue.text = when {
            notifiable.isEmpty() -> getString(R.string.notif_active_queue_none)
            extraCount > 0 -> getString(R.string.notif_active_queue_multi_fmt, primary, extraCount)
            else -> getString(R.string.notif_active_queue_fmt, primary)
        }
    }

    private fun updateDeliveryDiagnostics() {
        val permOk = PowerNotificationManager.hasNotificationPermission(this)
        tvDiagPerm.text = getString(if (permOk) R.string.notif_diag_perm_ok else R.string.notif_diag_perm_warn)
        tvDiagPerm.setTextColor(Color.parseColor(if (permOk) "#D1FAE5" else "#FDE68A"))

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = pm?.isIgnoringBatteryOptimizations(packageName) == true
        tvDiagBattery.text = getString(if (batteryOk) R.string.notif_diag_battery_ok else R.string.notif_diag_battery_warn)
        tvDiagBattery.setTextColor(Color.parseColor(if (batteryOk) "#D1FAE5" else "#FDE68A"))

        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val alarmOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am?.canScheduleExactAlarms() == true
        } else {
            true
        }
        tvDiagAlarm.text = getString(if (alarmOk) R.string.notif_diag_alarm_ok else R.string.notif_diag_alarm_warn)
        tvDiagAlarm.setTextColor(Color.parseColor(if (alarmOk) "#D1FAE5" else "#FDE68A"))
    }

    private fun openBatteryOptimizationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:$packageName")
                    }
                )
                return
            } catch (_: Exception) {
            }
        }
        openAppDetailsSettings()
    }

    private fun openAppDetailsSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
        } catch (_: Exception) {
        }
    }

    private fun showXiaomiGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.xiaomi_guide_dialog_title))
            .setMessage(getString(R.string.xiaomi_guide_dialog_body))
            .setPositiveButton(getString(R.string.xiaomi_guide_btn_open)) { _, _ ->
                val autostartOpened = try {
                    startActivity(
                        Intent().apply {
                            component = ComponentName(
                                "com.miui.securitycenter",
                                "com.miui.permcenter.autostart.AutoStartManagementActivity"
                            )
                        }
                    )
                    true
                } catch (_: Exception) {
                    false
                }
                if (!autostartOpened) {
                    openAppDetailsSettings()
                }
            }
            .setNegativeButton(getString(R.string.btn_close), null)
            .show()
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

        val hasPerm = PowerNotificationManager.hasNotificationPermission(this)
        val palette = AppTheme.getPalette(this)
        tvNotifMenuSubtitle.text = when {
            !hasPerm ->
                getString(R.string.settings_notif_subtitle_perm)
            !reminders && !schedule && !sensor && !emergency ->
                getString(R.string.settings_notif_subtitle_off)
            reminders ->
                getString(R.string.settings_notif_subtitle_reminders_fmt, lead)
            else ->
                getString(R.string.settings_notif_subtitle_active)
        }
        tvNotifMenuSubtitle.setTextColor(
            if (!hasPerm) Color.parseColor("#FDE68A")
            else if (!reminders && !schedule && !sensor && !emergency) Color.parseColor("#99FFFFFF")
            else palette.powerOnAccent
        )
    }

    private fun updateRepairsMenuSubtitle() {
        val addrs = AddressMatcher.getAddresses(this)
        val matchedCount = cachedRepairs.count {
            AddressMatcher.findMatchingUserAddresses(this, it.addresses).isNotEmpty()
        }
        val palette = AppTheme.getPalette(this)
        when {
            matchedCount > 0 -> {
                ivRepairsMenuIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#FBBF24"))
                tvRepairsMenuSubtitle.text = getString(R.string.settings_repairs_subtitle_match_fmt, matchedCount)
                tvRepairsMenuSubtitle.setTextColor(Color.parseColor("#FBBF24"))
            }
            addrs.isEmpty() && cachedRepairs.isEmpty() -> {
                ivRepairsMenuIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)
                tvRepairsMenuSubtitle.text = getString(R.string.settings_repairs_subtitle_empty)
                tvRepairsMenuSubtitle.setTextColor(Color.parseColor("#99FFFFFF"))
            }
            else -> {
                ivRepairsMenuIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)
                tvRepairsMenuSubtitle.text = getString(
                    R.string.settings_repairs_subtitle_info_fmt,
                    addrs.size,
                    cachedRepairs.size
                )
                tvRepairsMenuSubtitle.setTextColor(
                    if (addrs.isNotEmpty()) palette.powerOnAccent else Color.parseColor("#99FFFFFF")
                )
            }
        }
    }

    private fun renderStreetSuggestions(suggestions: List<StreetSuggestion>) {
        llStreetSuggestions.removeAllViews()
        if (suggestions.isEmpty()) {
            llStreetSuggestions.visibility = View.GONE
            return
        }
        llStreetSuggestions.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val hPad = (12 * density).toInt()
        val vPad = (9 * density).toInt()

        suggestions.forEachIndexed { idx, sug ->
            val itemLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(hPad, vPad, hPad, vPad)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    suppressStreetSuggestions = true
                    etStreetInput.setText(sug.officialName)
                    etStreetInput.setSelection(sug.officialName.length)
                    llStreetSuggestions.visibility = View.GONE
                    etHouseInput.requestFocus()
                }
            }

            val tvName = TextView(this).apply {
                text = sug.officialName
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            }
            itemLayout.addView(tvName)

            val hintText = when {
                sug.matchedAlias != null -> getString(R.string.suggestion_alias_fmt, sug.matchedAlias)
                sug.isCorrection -> getString(R.string.suggestion_typo_hint)
                else -> null
            }
            if (hintText != null) {
                val tvHint = TextView(this).apply {
                    text = hintText
                    textSize = 11f
                    setTextColor(Color.parseColor("#FBBF24"))
                }
                itemLayout.addView(tvHint)
            }

            llStreetSuggestions.addView(itemLayout)

            if (idx < suggestions.lastIndex) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                }
                llStreetSuggestions.addView(divider)
            }
        }
    }

    private fun renderSavedAddresses() {
        llSavedAddresses.removeAllViews()
        val addrs = AddressMatcher.getAddresses(this)
        if (addrs.isEmpty()) {
            tvSavedAddressesEmpty.visibility = View.VISIBLE
            return
        }
        tvSavedAddressesEmpty.visibility = View.GONE
        val density = resources.displayMetrics.density
        val hPad = (12 * density).toInt()
        val vPad = (9 * density).toInt()
        val gap = (6 * density).toInt()

        addrs.forEach { addr ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_input_aurora)
                setPadding(hPad, vPad, (8 * density).toInt(), vPad)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = gap
                }
            }

            val tvAddr = TextView(this).apply {
                text = "📍 $addr"
                textSize = 13f
                setTextColor(Color.parseColor("#F2FFFFFF"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvRemove = TextView(this).apply {
                text = "✕"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F87171"))
                setPadding((10 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    AddressMatcher.removeAddress(this@SettingsActivity, addr)
                    renderSavedAddresses()
                    renderCityRepairs()
                    updateRepairsMenuSubtitle()
                }
            }

            row.addView(tvAddr)
            row.addView(tvRemove)
            llSavedAddresses.addView(row)
        }
    }

    private fun renderCityRepairs() {
        llSettingsRepairsContainer.removeAllViews()
        tvSettingsRepairsHeader.text = getString(R.string.settings_repairs_list_title_fmt, cachedRepairs.size)
        if (cachedRepairs.isEmpty()) {
            tvSettingsRepairsEmpty.visibility = View.VISIBLE
            return
        }
        tvSettingsRepairsEmpty.visibility = View.GONE
        val density = resources.displayMetrics.density
        val vPad = (10 * density).toInt()
        val matchPad = (12 * density).toInt()
        val smallGap = (4 * density).toInt()

        val paired = cachedRepairs.map { item ->
            item to AddressMatcher.findMatchingUserAddresses(this, item.addresses)
        }.sortedByDescending { it.second.isNotEmpty() }

        paired.forEachIndexed { index, (item, matches) ->
            val isMatch = matches.isNotEmpty()
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                if (isMatch) {
                    setBackgroundResource(R.drawable.bg_repair_match_card)
                    setPadding(matchPad, vPad, matchPad, vPad)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (6 * density).toInt()
                        bottomMargin = (4 * density).toInt()
                    }
                } else {
                    setPadding(0, vPad, 0, vPad)
                }
            }

            if (isMatch) {
                val tvBadge = TextView(this).apply {
                    text = getString(R.string.repair_match_badge_fmt, matches.joinToString(", "))
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#FBBF24"))
                    setPadding(0, 0, 0, smallGap)
                }
                card.addView(tvBadge)
            }

            val tvType = TextView(this).apply {
                text = getString(if (item.isAccident) R.string.repair_type_accident else R.string.repair_type_planned)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(if (item.isAccident) "#F87171" else "#38BDF8"))
            }
            card.addView(tvType)

            if (item.start.isNotEmpty() || item.end.isNotEmpty()) {
                val tvPeriod = TextView(this).apply {
                    text = getString(R.string.repair_period_fmt, item.start, item.end)
                    textSize = 12f
                    setTextColor(Color.parseColor("#FDE68A"))
                    setPadding(0, smallGap, 0, 0)
                }
                card.addView(tvPeriod)
            }

            val tvAddr = TextView(this).apply {
                text = item.addresses
                textSize = 13f
                setTextColor(Color.parseColor("#F2FFFFFF"))
                setPadding(0, smallGap, 0, 0)
            }
            card.addView(tvAddr)

            if (item.reason.isNotEmpty()) {
                val tvReason = TextView(this).apply {
                    text = item.reason
                    textSize = 12f
                    setTextColor(Color.parseColor("#99FFFFFF"))
                    setPadding(0, smallGap, 0, 0)
                }
                card.addView(tvReason)
            }

            llSettingsRepairsContainer.addView(card)

            if (index < paired.lastIndex && !isMatch) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                }
                llSettingsRepairsContainer.addView(divider)
            }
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
            .putBoolean(PowerNotificationManager.KEY_NOTIF_REMINDERS_ALL_FAVS, switchNotifRemindersAll.isChecked)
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
        val stripIds = appWidgetManager.getAppWidgetIds(ComponentName(this, StripPowerWidgetProvider::class.java))

        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putString(PowerWidgetProvider.KEY_QUEUE, selectedQueue)
        prefs.putBoolean("widget_show_sensor_global", switchSensor.isChecked)
        prefs.putBoolean("widget_show_timer_global", switchTimer.isChecked)
        prefs.putBoolean("widget_show_timeline_global", switchTimeline.isChecked)
        prefs.putInt(PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY, seekTransparency.progress)

        // Применяем настройки и к уже размещённым виджетам, чтобы не перекрывались старыми индивидуальными ключами
        val queueChanged = selectedQueue != initialQueue
        (classicIds.toList() + colorIds.toList() + stripIds.toList()).forEach { id ->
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

        // Сразу перерисовываем все активные виджеты всех типов
        classicIds.forEach { PowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        colorIds.forEach { ColorPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }
        stripIds.forEach { StripPowerWidgetProvider.updateAppWidgetStatic(this, appWidgetManager, it) }

        Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()
        openSection(Section.MENU)
    }

    companion object {
        private const val CONTACT_EMAIL = "sergejgardubej49@gmail.com"
        const val EXTRA_OPEN_SECTION = "open_section"
        const val SECTION_REPAIRS = "repairs"
        const val SECTION_QUEUES = "queues"
    }
}
