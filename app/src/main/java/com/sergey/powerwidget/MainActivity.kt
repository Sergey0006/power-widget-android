package com.sergey.powerwidget

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var auroraRoot: AuroraBackgroundLayout
    private lateinit var auroraWave: AuroraWaveView
    private lateinit var tvDate: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvTimerCaption: TextView
    private lateinit var tvBigTimer: TextView
    private lateinit var tvNextEvent: TextView
    private lateinit var tvStatusSource: TextView
    private lateinit var cardSensor: View
    private lateinit var tvSensor: TextView
    private lateinit var tvDayBalance: TextView
    private lateinit var tvTotalOff: TextView
    private lateinit var tvWaveInspect: TextView
    private lateinit var btnWave6h: TextView
    private lateinit var btnWave12h: TextView
    private lateinit var btnWave24h: TextView
    private lateinit var llTodaySchedule: LinearLayout
    private lateinit var tvTodayEmpty: TextView
    private lateinit var cardTomorrow: LinearLayout
    private lateinit var tvTomorrowTotalOff: TextView
    private lateinit var llTomorrowSchedule: LinearLayout
    private lateinit var tvTomorrowEmpty: TextView
    private var cardFavoritesBar: LinearLayout? = null
    private var cardHeroCockpit: LinearLayout? = null
    private var ivWaveIcon: ImageView? = null
    private var ivSensorIcon: ImageView? = null
    private var cardBalance: LinearLayout? = null
    private var ivBalanceIcon: ImageView? = null
    private var tvBalancePct: TextView? = null
    private var viewBalanceBarOn: View? = null
    private var viewBalanceBarOff: View? = null
    private var cardToday: LinearLayout? = null
    private var ivTodayIcon: ImageView? = null
    private var ivTomorrowIcon: ImageView? = null
    private lateinit var bannerOffline: View
    private lateinit var bannerEmergency: View
    private lateinit var bannerScheduleNote: View
    private lateinit var tvScheduleNoteSubtitle: TextView
    private lateinit var bannerRepairs: View
    private lateinit var ivRepairsBannerIcon: ImageView
    private lateinit var tvRepairsBannerTitle: TextView
    private lateinit var tvRepairsBannerSubtitle: TextView
    private lateinit var ivRepairsBannerChevron: ImageView

    private lateinit var llFavoriteQueues: LinearLayout
    private lateinit var btnRefresh: View
    private lateinit var ivRefreshIcon: ImageView
    private lateinit var btnOpenSettings: View
    private lateinit var drawerController: AllQueuesDrawerController

    private var currentQueue = "2.1"
    private var favoriteQueues = listOf("1.2", "2.1", "4.1")
    private var appliedLang = LocaleHelper.LANG_UK
    private var appliedTheme = AppTheme.THEME_LAMP
    private var refreshAnimator: ObjectAnimator? = null
    private var lastStatus: PowerStatusData? = null
    private var lastEffectiveTodayList: List<String> = emptyList()
    private var skipFirstNetworkFetch = false
    private var waveWindowHours = 24

    /** Нужно ли сыграть каскад карточек при ближайшей отрисовке (вход на экран или смена очереди). */
    private var pendingCascade = true
    private var lastCascadeStartMs = 0L

    /** Предыдущие интервалы текущей очереди — чтобы подсвечивать только изменившиеся окна графика. */
    private var lastRenderedQueueForDiff: String? = null
    private var lastRenderedTodayIntervals: Set<String> = emptySet()
    private var lastRenderedTomorrowIntervals: Set<String> = emptySet()

    private val resetRefreshIconRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            ivRefreshIcon.setImageResource(R.drawable.ic_refresh_white)
            ivRefreshIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#E6FFFFFF"))
        }
    }

    private val minuteTickerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val minuteTickerRunnable = object : Runnable {
        override fun run() {
            tickLocalClock()
            scheduleNextMinuteTick()
        }
    }
    private val foregroundSyncRunnable = object : Runnable {
        override fun run() {
            syncQuietlyInForeground()
            scheduleNextForegroundSync()
        }
    }

    companion object {
        const val EXTRA_FROM_SPLASH = "extra_from_splash"
        const val EXTRA_FRESH_FETCHED = "extra_fresh_fetched"
        private const val FOREGROUND_SYNC_INTERVAL_MS = 3 * 60 * 1000L
        private const val KEY_WAVE_WINDOW_HOURS = "wave_window_hours"
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            NotificationScheduler.syncAll(this)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedLang = LocaleHelper.getLanguage(this)
        appliedTheme = AppTheme.getTheme(this)
        val rawWindow = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_WAVE_WINDOW_HOURS, 24)
        waveWindowHours = if (rawWindow == 6 || rawWindow == 12) rawWindow else 24
        setContentView(R.layout.activity_main_cockpit)
        configureStatusBar()

        initViews()
        applyThemeToViews()
        loadSavedQueue()
        setupListeners()

        PowerNotificationManager.createChannels(this)
        requestNotificationPermissionIfNeeded()
        NotificationScheduler.syncAll(this)

        val openFromUpdateNotif = intent.getBooleanExtra(AppUpdater.EXTRA_OPEN_UPDATE, false)
        val fromSplash = (savedInstanceState == null) && intent.getBooleanExtra(EXTRA_FROM_SPLASH, false)
        skipFirstNetworkFetch = fromSplash && intent.getBooleanExtra(EXTRA_FRESH_FETCHED, false)
        if (openFromUpdateNotif) {
            intent.removeExtra(AppUpdater.EXTRA_OPEN_UPDATE)
            PowerNotificationManager.cancelAppUpdateNotification(this)
            AppUpdater.checkForUpdate(this, showToastIfLatest = false, forceCheck = true)
        } else if (fromSplash) {
            AppUpdater.showPendingUpdateIfAny(this)
        } else {
            // Проверяем наличие обновлений в фоне при прямом запуске MainActivity
            AppUpdater.checkForUpdate(this, showToastIfLatest = false)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            if (intent.getBooleanExtra(AppUpdater.EXTRA_OPEN_UPDATE, false)) {
                intent.removeExtra(AppUpdater.EXTRA_OPEN_UPDATE)
                PowerNotificationManager.cancelAppUpdateNotification(this)
                AppUpdater.checkForUpdate(this, showToastIfLatest = false, forceCheck = true)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (PowerNotificationManager.hasNotificationPermission(this)) return
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(PowerNotificationManager.KEY_NOTIF_PERM_ASKED, false)) {
            prefs.edit().putBoolean(PowerNotificationManager.KEY_NOTIF_PERM_ASKED, true).apply()
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        if (LocaleHelper.getLanguage(this) != appliedLang) {
            recreate()
            return
        }
        val curTheme = AppTheme.getTheme(this)
        if (curTheme != appliedTheme) {
            recreate()
            return
        }
        PowerNotificationManager.clearActiveNotifications(this)
        scheduleNextMinuteTick()
        scheduleNextForegroundSync()
        loadSavedQueue()
        if (skipFirstNetworkFetch) {
            skipFirstNetworkFetch = false
            val preloaded = PowerRepository.preloadedStatus
            PowerRepository.preloadedStatus = null
            if (preloaded != null && preloaded.queue == currentQueue) {
                renderStatus(preloaded)
                return
            }
            val freshOnline = PowerRepository.getFreshOnlineFromCache(this, currentQueue, maxAgeMs = 90_000L)
            if (freshOnline != null) {
                renderStatus(freshOnline)
                return
            }
        }
        lastStatus?.let { updateRepairsBanner(it.repairs) }
        loadStatusData()
    }

    override fun onPause() {
        minuteTickerHandler.removeCallbacks(minuteTickerRunnable)
        minuteTickerHandler.removeCallbacks(foregroundSyncRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        minuteTickerHandler.removeCallbacks(minuteTickerRunnable)
        minuteTickerHandler.removeCallbacks(foregroundSyncRunnable)
        minuteTickerHandler.removeCallbacks(resetRefreshIconRunnable)
        refreshAnimator?.cancel()
        refreshAnimator = null
        super.onDestroy()
    }

    private fun scheduleNextForegroundSync() {
        minuteTickerHandler.removeCallbacks(foregroundSyncRunnable)
        minuteTickerHandler.postDelayed(foregroundSyncRunnable, FOREGROUND_SYNC_INTERVAL_MS)
    }

    /** Тихая синхронизация датчика и графика раз в 3 минуты строго пока экран открыт. */
    private fun syncQuietlyInForeground() {
        if (isFinishing || isDestroyed) return
        if (!PowerRepository.isNetworkAvailable(this)) return
        val queue = currentQueue
        thread {
            val outcome = PowerRepository.fetchStatus(
                this,
                queue,
                maxAttempts = 1,
                connectTimeoutMs = 6000,
                readTimeoutMs = 8000
            )
            runOnUiThread {
                if (isFinishing || isDestroyed || queue != currentQueue) return@runOnUiThread
                val online = outcome.status ?: return@runOnUiThread
                PowerNotificationManager.handleAllFavoritesUpdate(this, allowNotify = false)
                NotificationScheduler.scheduleReminders(this)
                renderStatus(online)
                refreshWidgets()
            }
        }
    }

    private fun scheduleNextMinuteTick() {
        minuteTickerHandler.removeCallbacks(minuteTickerRunnable)
        val nowMs = System.currentTimeMillis()
        val delayMs = (60_000L - (nowMs % 60_000L)) + 200L
        minuteTickerHandler.postDelayed(minuteTickerRunnable, delayMs)
    }

    private fun tickLocalClock() {
        if (isFinishing || isDestroyed) return
        val current = lastStatus ?: return
        val cal = PowerRepository.kyivCalendar()
        val nowHm = String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        if (nowHm == current.nowTime) return

        val recalculated = PowerRepository.getCachedStatus(this, currentQueue)
        if (recalculated != null) {
            val effectivePowerOn = if (current.hasSensor && current.sensorPower != null && !current.isFromCache) {
                current.sensorPower
            } else {
                recalculated.isPowerOn
            }
            val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val synced = PowerRepository.syncNextEventWithPowerState(
                actualPowerOn = effectivePowerOn,
                nowMin = nowMin,
                todayList = recalculated.scheduleToday,
                tomorrowList = recalculated.scheduleTomorrow,
                nextEventType = recalculated.nextEventType,
                nextEventTime = recalculated.nextEventTime,
                isTomorrowEvent = recalculated.isNextEventTomorrow
            )
            val sameEvent = synced.nextEventType == recalculated.nextEventType &&
                synced.nextEventTime == recalculated.nextEventTime &&
                synced.isTomorrow == recalculated.isNextEventTomorrow
            val updated = current.copy(
                isPowerOn = effectivePowerOn,
                nowTime = nowHm,
                dayRu = recalculated.dayRu,
                scheduleToday = recalculated.scheduleToday,
                scheduleTomorrow = recalculated.scheduleTomorrow,
                totalOffToday = recalculated.totalOffToday,
                nextEventTime = synced.nextEventTime,
                nextEventType = synced.nextEventType,
                nextEventText = if (sameEvent) recalculated.nextEventText else "",
                nextEventShort = if (sameEvent) recalculated.nextEventShort else "",
                isNextEventTomorrow = synced.isTomorrow
            )
            renderStatus(updated)
        } else {
            renderStatus(current.copy(nowTime = nowHm))
        }
    }

    private fun configureStatusBar() {
        window.statusBarColor = AppTheme.getPalette(this).baseBgColor
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
    }

    /** Применяет единую палитру «Лампа» (Cockpit) к элементам экрана. */
    private fun applyThemeToViews() {
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        window.statusBarColor = palette.baseBgColor
        auroraRoot.setThemePalette(palette)
        auroraWave.setThemeColors(palette.powerOnAccent, palette.waveMidColor, palette.powerOffAccent)
        updateWaveRangeUi()
        if (::drawerController.isInitialized) {
            drawerController.applyTheme()
        }

        val applyCardBg: (View?) -> Unit = { v ->
            v?.background = AppTheme.makeRoundedDrawable(
                fillColor = palette.cardBgColor,
                strokeColor = palette.cardStrokeColor,
                cornerDp = 18f,
                strokeDp = 1f,
                density = density
            )
        }
        applyCardBg(cardFavoritesBar)
        applyCardBg(cardSensor)
        applyCardBg(cardBalance)
        applyCardBg(cardToday)
        applyCardBg(cardTomorrow)

        val accentTint = ColorStateList.valueOf(palette.powerOnAccent)
        ivWaveIcon?.imageTintList = accentTint
        ivSensorIcon?.imageTintList = accentTint
        ivBalanceIcon?.imageTintList = accentTint
        ivTodayIcon?.imageTintList = accentTint
        ivTomorrowIcon?.imageTintList = accentTint
        cardHeroCockpit?.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.heroCardBgColor,
            strokeColor = palette.heroStrokeOnColor,
            cornerDp = 22f,
            strokeDp = 1.3f,
            density = density
        )
    }

    private fun initViews() {
        auroraRoot = findViewById(R.id.aurora_root)
        auroraWave = findViewById(R.id.aurora_wave)
        cardFavoritesBar = findViewById(R.id.card_favorites_bar)
        cardHeroCockpit = findViewById(R.id.card_hero_cockpit)
        ivWaveIcon = findViewById(R.id.iv_wave_icon)
        ivSensorIcon = findViewById(R.id.iv_sensor_icon)
        cardBalance = findViewById(R.id.card_balance)
        ivBalanceIcon = findViewById(R.id.iv_balance_icon)
        tvBalancePct = findViewById(R.id.tv_balance_pct)
        viewBalanceBarOn = findViewById(R.id.view_balance_bar_on)
        viewBalanceBarOff = findViewById(R.id.view_balance_bar_off)
        cardToday = findViewById(R.id.card_today)
        ivTodayIcon = findViewById(R.id.iv_today_icon)
        ivTomorrowIcon = findViewById(R.id.iv_tomorrow_icon)
        tvDate = findViewById(R.id.tv_date)
        findViewById<TextView>(R.id.tv_app_title)?.isSelected = true
        tvDate.isSelected = true
        tvStatusBadge = findViewById(R.id.tv_status_badge)
        tvTimerCaption = findViewById(R.id.tv_timer_caption)
        tvBigTimer = findViewById(R.id.tv_big_timer)
        tvNextEvent = findViewById(R.id.tv_next_event)
        tvStatusSource = findViewById(R.id.tv_status_source)
        cardSensor = findViewById(R.id.card_sensor)
        tvSensor = findViewById(R.id.tv_sensor)
        tvDayBalance = findViewById(R.id.tv_day_balance)
        tvTotalOff = findViewById(R.id.tv_total_off)
        tvWaveInspect = findViewById(R.id.tv_wave_inspect)
        btnWave6h = findViewById(R.id.btn_wave_6h)
        btnWave12h = findViewById(R.id.btn_wave_12h)
        btnWave24h = findViewById(R.id.btn_wave_24h)
        llTodaySchedule = findViewById(R.id.ll_today_schedule)
        tvTodayEmpty = findViewById(R.id.tv_today_empty)
        cardTomorrow = findViewById(R.id.card_tomorrow)
        tvTomorrowTotalOff = findViewById(R.id.tv_tomorrow_total_off)
        llTomorrowSchedule = findViewById(R.id.ll_tomorrow_schedule)
        tvTomorrowEmpty = findViewById(R.id.tv_tomorrow_empty)
        bannerOffline = findViewById(R.id.banner_offline)
        bannerEmergency = findViewById(R.id.banner_emergency)
        bannerScheduleNote = findViewById(R.id.banner_schedule_note)
        tvScheduleNoteSubtitle = findViewById(R.id.tv_schedule_note_subtitle)
        bannerRepairs = findViewById(R.id.banner_repairs)
        ivRepairsBannerIcon = findViewById(R.id.iv_repairs_banner_icon)
        tvRepairsBannerTitle = findViewById(R.id.tv_repairs_banner_title)
        tvRepairsBannerSubtitle = findViewById(R.id.tv_repairs_banner_subtitle)
        ivRepairsBannerChevron = findViewById(R.id.iv_repairs_banner_chevron)

        llFavoriteQueues = findViewById(R.id.ll_favorite_queues)
        btnRefresh = findViewById(R.id.btn_refresh)
        ivRefreshIcon = findViewById(R.id.iv_refresh_icon)
        btnOpenSettings = findViewById(R.id.btn_open_settings)

        drawerController = AllQueuesDrawerController(this)
        drawerController.setup(currentQueue, favoriteQueues)
    }

    private fun loadSavedQueue() {
        favoriteQueues = QueuePrefs.getFavorites(this)
        currentQueue = QueuePrefs.getSelectedViewQueue(this)
        renderFavoriteChips()
        drawerController.updateSelection(currentQueue, favoriteQueues)
    }

    private fun selectQueue(q: String) {
        if (q == currentQueue) return
        pendingCascade = true
        currentQueue = q
        QueuePrefs.setSelectedViewQueue(this, q)
        renderFavoriteChips()
        drawerController.updateSelection(currentQueue, favoriteQueues)
        val freshFromShared = PowerRepository.getFreshOnlineFromCache(this, q, maxAgeMs = 90_000L)
        if (freshFromShared != null) {
            renderStatus(freshFromShared)
        } else {
            loadStatusData()
        }
    }

    /** Отрисовывает чипы избранных очередей с живым индикатором статуса (●) и отметкой основной ★. */
    private fun renderFavoriteChips() {
        val rawDisplayed = if (currentQueue in favoriteQueues) {
            favoriteQueues
        } else {
            listOf(currentQueue) + favoriteQueues
        }
        val displayed = QueuePrefs.sortQueues(rawDisplayed).take(QueuePrefs.MAX_FAVORITES)
        val palette = AppTheme.getPalette(this)
        val primaryQueue = QueuePrefs.getPrimaryQueue(this)
        val density = resources.displayMetrics.density
        val gapPx = (4 * density).toInt()
        val chipHeightPx = (36 * density).toInt()
        val activeBg = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        val transparent = ColorStateList.valueOf(Color.TRANSPARENT)
        val inactiveText = Color.parseColor("#CCF1F5F9")
        val screenWidthDp = resources.displayMetrics.widthPixels / density
        val tabFormat = QueuePrefs.chooseQueueTabFormat(displayed.size, screenWidthDp)

        llFavoriteQueues.removeAllViews()
        displayed.forEachIndexed { idx, q ->
            val cached = PowerRepository.getCachedStatus(this, q)
            val isSelected = (q == currentQueue)
            val isPrimary = (q == primaryQueue && displayed.size > 1)

            val label = SpannableStringBuilder().apply {
                if (isPrimary) {
                    val starStart = length
                    append("★ ")
                    setSpan(
                        ForegroundColorSpan(if (isSelected) Color.parseColor("#FEF08A") else Color.parseColor("#FBBF24")),
                        starStart,
                        length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                append(
                    when (tabFormat) {
                        QueuePrefs.QueueTabFormat.FULL -> getString(R.string.quick_view_queue_fmt, q)
                        QueuePrefs.QueueTabFormat.SHORT -> getString(R.string.queue_short_fmt, q)
                        QueuePrefs.QueueTabFormat.NUMBER -> q
                    }
                )
                if (cached != null) {
                    append(" ")
                    val dotStart = length
                    append("●")
                    val dotColor = if (cached.isPowerOn) {
                        if (isSelected) Color.WHITE else palette.powerOnAccent
                    } else {
                        if (isSelected) Color.parseColor("#FEE2E2") else palette.powerOffAccent
                    }
                    setSpan(ForegroundColorSpan(dotColor), dotStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }

            val btn = MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, chipHeightPx, 1f).apply {
                    if (idx > 0) marginStart = gapPx
                }
                strokeWidth = 0
                text = label
                isAllCaps = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = when {
                    displayed.size >= 4 -> 12.5f
                    displayed.size == 2 && tabFormat == QueuePrefs.QueueTabFormat.FULL -> 12.5f
                    else -> 13f
                }
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                insetTop = 0
                insetBottom = 0
                setPadding((4 * density).toInt(), 0, (4 * density).toInt(), 0)
                cornerRadius = (12 * density).toInt()
                backgroundTintList = if (isSelected) activeBg else transparent
                setTextColor(if (isSelected) Color.WHITE else inactiveText)
                setOnClickListener { selectQueue(q) }
            }
            llFavoriteQueues.addView(btn)
        }
    }

    private fun setupListeners() {
        btnRefresh.setOnClickListener {
            loadStatusData(userInitiated = true)
            refreshWidgets()
        }

        btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        cardSensor.setOnClickListener {
            showSensorHistoryDialog()
        }

        cardBalance?.setOnClickListener {
            showDayBalanceDialog()
        }

        bannerEmergency.setOnClickListener {
            showEmergencyDialog()
        }

        bannerScheduleNote.setOnClickListener {
            showScheduleNoteDialog()
        }

        bannerRepairs.setOnClickListener {
            showRepairsDialog()
        }

        btnWave6h.setOnClickListener { setWaveWindowHours(6) }
        btnWave12h.setOnClickListener { setWaveWindowHours(12) }
        btnWave24h.setOnClickListener { setWaveWindowHours(24) }

        auroraWave.onScrubListener = { info ->
            if (info != null) {
                val pal = AppTheme.getPalette(this)
                val statusText = getString(if (info.isPowerOn) R.string.power_on_title else R.string.power_off_title)
                val suffix = info.intervalText?.let { " ($it)" } ?: ""
                tvWaveInspect.text = "${info.timeHm} • $statusText$suffix"
                tvWaveInspect.setTextColor(if (info.isPowerOn) pal.powerOnAccent else pal.powerOffAccent)
            } else {
                tvWaveInspect.text = getString(R.string.wave_hint)
                tvWaveInspect.setTextColor(Color.parseColor("#80FFFFFF"))
            }
        }
    }

    private fun setWaveWindowHours(hours: Int) {
        if (hours == waveWindowHours) return
        waveWindowHours = hours
        getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_WAVE_WINDOW_HOURS, hours)
            .apply()
        updateWaveRangeUi()
        tvWaveInspect.text = getString(R.string.wave_hint)
        tvWaveInspect.setTextColor(Color.parseColor("#80FFFFFF"))
        lastStatus?.let { status ->
            val effective = PowerRepository.buildEffectiveScheduleForToday(this, status)
            auroraWave.setData(effective, status.nowTime, status.isPowerOn, status.scheduleTomorrow, waveWindowHours)
        }
    }

    private fun updateWaveRangeUi() {
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        val options = listOf(
            6 to btnWave6h,
            12 to btnWave12h,
            24 to btnWave24h
        )
        options.forEach { (hrs, btn) ->
            val selected = (hrs == waveWindowHours)
            if (selected) {
                btn.background = AppTheme.makeRoundedDrawable(
                    fillColor = palette.powerOnPrimaryFill,
                    strokeColor = Color.TRANSPARENT,
                    cornerDp = 10f,
                    strokeDp = 0f,
                    density = density
                )
                btn.setTextColor(palette.powerOnPrimaryText)
            } else {
                btn.background = null
                btn.setTextColor(Color.parseColor("#B3FFFFFF"))
            }
        }
    }

    private fun refreshWidgets() {
        listOf(
            PowerWidgetProvider::class.java,
            ColorPowerWidgetProvider::class.java,
            StripPowerWidgetProvider::class.java
        ).forEach { cls ->
            val intent = Intent(this, cls).apply {
                action = PowerWidgetProvider.ACTION_REFRESH
            }
            sendBroadcast(intent)
        }
    }

    private fun showLoadingState() {
        minuteTickerHandler.removeCallbacks(resetRefreshIconRunnable)
        ivRefreshIcon.setImageResource(R.drawable.ic_refresh_white)
        ivRefreshIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#E6FFFFFF"))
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
        if (tvStatusBadge.text.isNullOrBlank() || tvStatusBadge.text.toString() == getString(R.string.loading_upper)) {
            auroraRoot.setPowerState(null)
        }
    }

    private fun hideLoadingState() {
        btnRefresh.isEnabled = true
        refreshAnimator?.cancel()
        ivRefreshIcon.rotation = 0f
    }

    private fun loadStatusData(userInitiated: Boolean = false) {
        if (userInitiated) {
            scheduleNextForegroundSync()
        }
        val queue = currentQueue
        // Сначала мгновенно показываем пересчитанный офлайн-кэш, чтобы не мигал пустой экран
        PowerRepository.getCachedStatus(this, queue)?.let { cached ->
            if (queue == currentQueue) {
                renderStatus(cached)
            }
        }

        showLoadingState()
        thread {
            val outcome = PowerRepository.fetchStatus(this, queue, maxAttempts = 2)
            runOnUiThread {
                hideLoadingState()
                if (queue != currentQueue) return@runOnUiThread

                val online = outcome.status
                if (online != null) {
                    PowerNotificationManager.handleAllFavoritesUpdate(this, allowNotify = false)
                    NotificationScheduler.scheduleReminders(this)
                    renderStatus(online)
                    // Ручное обновление: волна по карточкам, галочка ✓ на кнопке и лёгкий тактильный отклик
                    if (userInitiated) {
                        btnRefresh.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        showRefreshConfirmedIcon()
                        if (android.os.SystemClock.uptimeMillis() - lastCascadeStartMs > 700L) {
                            CardAnimator.refreshWave(collectAnimatedCards())
                        }
                    }
                } else {
                    val fallback = PowerRepository.getCachedStatus(this, queue)
                    if (fallback != null) {
                        renderStatus(fallback)
                        if (userInitiated) {
                            Toast.makeText(this, getString(R.string.toast_offline_fallback), Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(
                            this,
                            outcome.errorMessage ?: getString(R.string.toast_connection_error),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    private fun renderStatus(status: PowerStatusData) {
        lastStatus = status
        renderFavoriteChips()
        drawerController.refreshIfOpen(currentQueue, favoriteQueues)
        val isPower = status.isPowerOn
        val nextEventShort = status.nextEventShort
        val nextEventTime = status.nextEventTime
        val totalOff = status.totalOffToday
        val dayRu = status.dayRu
        val nowTime = status.nowTime
        val hasSensor = status.hasSensor
        val isOffline = status.isFromCache

        bannerOffline.visibility = if (isOffline) View.VISIBLE else View.GONE
        bannerEmergency.visibility = if (status.isEmergency) View.VISIBLE else View.GONE

        val showScheduleNote = !status.isEmergency && status.urgentNote.isNotEmpty()
        bannerScheduleNote.visibility = if (showScheduleNote) View.VISIBLE else View.GONE
        if (showScheduleNote) {
            tvScheduleNoteSubtitle.text = if (status.scheduleUpdatedAt.isNotEmpty()) {
                getString(R.string.schedule_note_banner_subtitle_time_fmt, status.scheduleUpdatedAt)
            } else {
                getString(R.string.schedule_note_banner_subtitle_default)
            }
        }

        updateRepairsBanner(status.repairs)

        val newDateText = if (isOffline) {
            if (dayRu.isNotEmpty()) getString(R.string.offline_at_fmt, dayRu, nowTime)
            else getString(R.string.offline_at_short_fmt, nowTime)
        } else {
            if (dayRu.isNotEmpty()) getString(R.string.updated_at_fmt, dayRu, nowTime)
            else getString(R.string.updated_at_short_fmt, nowTime)
        }
        if (tvDate.text?.toString() != newDateText) {
            tvDate.text = newDateText
        }
        if (!tvDate.isSelected) {
            tvDate.isSelected = true
        }

        val todayList = status.scheduleToday
        val tomorrowList = status.scheduleTomorrow
        val effectiveTodayList = PowerRepository.buildEffectiveScheduleForToday(this, status)
        lastEffectiveTodayList = effectiveTodayList

        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        auroraRoot.setPowerState(isPower)
        cardHeroCockpit?.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.heroCardBgColor,
            strokeColor = if (isPower) palette.heroStrokeOnColor else palette.heroStrokeOffColor,
            cornerDp = 22f,
            strokeDp = 1.3f,
            density = density
        )
        val statusAccent = if (isPower) palette.powerOnAccent else palette.powerOffAccent
        tvStatusBadge.text = "●  ${getString(if (isPower) R.string.power_on else R.string.power_off)}"
        tvStatusBadge.setTextColor(statusAccent)
        tvStatusBadge.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(statusAccent, 0x26),
            strokeColor = AppTheme.withAlpha(statusAccent, 0x55),
            cornerDp = 10f,
            strokeDp = 1f,
            density = density
        )

        if (status.nextEventType.isNotEmpty() && nextEventTime.isNotEmpty()) {
            tvTimerCaption.visibility = View.VISIBLE
            tvTimerCaption.text = getString(
                if (status.nextEventType == "on") R.string.timer_caption_on else R.string.timer_caption_off
            )
            CardAnimator.animateTextChange(
                tvBigTimer,
                buildBigTimerText(nowTime, nextEventTime, status.isNextEventTomorrow)
            )
            tvNextEvent.text = getString(
                if (status.isNextEventTomorrow) R.string.at_time_tomorrow_fmt else R.string.at_time_fmt,
                nextEventTime
            )
        } else {
            tvTimerCaption.visibility = View.GONE
            tvBigTimer.text = "--"
            tvNextEvent.text = if (nextEventShort.isNotEmpty()) {
                nextEventShort
            } else {
                getString(R.string.no_changes_expected)
            }
        }

        auroraWave.setData(effectiveTodayList, nowTime, isPower, tomorrowList, waveWindowHours)

        val qShort = getString(R.string.queue_short_fmt, currentQueue)
        if (isOffline) {
            tvStatusSource.setBackgroundResource(R.drawable.bg_offline_pill)
            tvStatusSource.setTextColor(Color.parseColor("#FDE68A"))
            tvStatusSource.text = getString(R.string.source_offline_fmt, qShort)
        } else {
            tvStatusSource.setBackgroundResource(R.drawable.bg_glass_pill)
            tvStatusSource.setTextColor(Color.parseColor("#E6FFFFFF"))
            tvStatusSource.text = if (hasSensor) {
                getString(R.string.source_live_fmt, qShort)
            } else {
                getString(R.string.source_schedule_fmt, qShort)
            }
        }

        if (status.secondarySensorHint.isNotEmpty()) {
            val pal2 = AppTheme.getPalette(this)
            val sb = SpannableStringBuilder(status.sensorText)
            sb.append("\n")
            val hStart = sb.length
            sb.append(status.secondarySensorHint)
            sb.setSpan(ForegroundColorSpan(pal2.powerOnAccent), hStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(0.88f), hStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            tvSensor.text = sb
        } else {
            tvSensor.text = status.sensorText
        }
        if (!isOffline) {
            status.broadcast?.let { showBroadcastIfUnseen(it) }
        }
        tvDayBalance.text = buildBalanceText(effectiveTodayList)
        val balanceNowMin = PowerRepository.hmToMinutes(nowTime) ?: 0
        val balanceStats = PowerRepository.computeDayBreakdown(effectiveTodayList, balanceNowMin)
        tvBalancePct?.text = "${balanceStats.onPercent}%"
        tvBalancePct?.setTextColor(palette.powerOnAccent)
        applyBalanceBar(viewBalanceBarOn, viewBalanceBarOff, balanceStats.onMinutes, balanceStats.offMinutes, palette)

        val effectiveTotalOff = if (effectiveTodayList == todayList) {
            totalOff
        } else {
            PowerRepository.formatDuration(this, PowerRepository.totalOffMinutes(effectiveTodayList))
        }
        tvTotalOff.text = if (effectiveTodayList.isNotEmpty() || todayList.isNotEmpty()) {
            getString(R.string.without_power_fmt, effectiveTotalOff)
        } else {
            ""
        }
        val nowMinutes = PowerRepository.hmToMinutes(nowTime)
        val sameQueueForDiff = (lastRenderedQueueForDiff == currentQueue)
        val changedToday = if (sameQueueForDiff && lastRenderedTodayIntervals.isNotEmpty()) {
            todayList.filter { it !in lastRenderedTodayIntervals }.toSet()
        } else {
            emptySet()
        }
        val changedTomorrow = if (sameQueueForDiff && lastRenderedTomorrowIntervals.isNotEmpty()) {
            tomorrowList.filter { it !in lastRenderedTomorrowIntervals }.toSet()
        } else {
            emptySet()
        }
        lastRenderedQueueForDiff = currentQueue
        lastRenderedTodayIntervals = todayList.toSet()
        lastRenderedTomorrowIntervals = tomorrowList.toSet()

        renderScheduleGrid(
            llTodaySchedule,
            tvTodayEmpty,
            todayList,
            getString(R.string.no_outages_today),
            nowMinutes,
            changedToday
        )

        cardTomorrow.visibility = View.VISIBLE
        if (tomorrowList.isNotEmpty()) {
            val tomOff = PowerRepository.formatDuration(this, PowerRepository.totalOffMinutes(tomorrowList))
            tvTomorrowTotalOff.text = getString(R.string.without_power_fmt, tomOff)
        } else {
            tvTomorrowTotalOff.text = ""
        }
        renderScheduleGrid(
            llTomorrowSchedule,
            tvTomorrowEmpty,
            tomorrowList,
            getString(R.string.tomorrow_not_published),
            null,
            changedTomorrow
        )

        if (pendingCascade) {
            pendingCascade = false
            lastCascadeStartMs = android.os.SystemClock.uptimeMillis()
            CardAnimator.cascadeIn(collectAnimatedCards())
        }
    }

    /** Показывает короткую зелёную галочку ✓ на кнопке обновления после успешного ручного обновления. */
    private fun showRefreshConfirmedIcon() {
        minuteTickerHandler.removeCallbacks(resetRefreshIconRunnable)
        val pal = AppTheme.getPalette(this)
        ivRefreshIcon.setImageResource(R.drawable.ic_check)
        ivRefreshIcon.imageTintList = ColorStateList.valueOf(pal.powerOnAccent)
        CardAnimator.popConfirm(ivRefreshIcon)
        minuteTickerHandler.postDelayed(resetRefreshIconRunnable, 1100L)
    }

    /**
     * Карточки главного экрана для анимации: прямые потомки содержимого скролла, кроме шапки
     * (с кнопкой обновления) и панели избранных очередей (чтобы нажатая вкладка не мигала).
     */
    private fun collectAnimatedCards(): List<View> {
        val content = auroraRoot.getChildAt(0) as? ViewGroup ?: return emptyList()
        var favoritesTop: View? = llFavoriteQueues
        while (favoritesTop != null && favoritesTop.parent !== content) {
            favoritesTop = favoritesTop.parent as? View
        }
        val result = ArrayList<View>()
        for (i in 1 until content.childCount) {
            val child = content.getChildAt(i)
            if (child.visibility != View.VISIBLE || child === favoritesTop) continue
            result.add(child)
        }
        return result
    }

    /** Форматирует крупный таймер в стиле «3ч 11м» с уменьшенными буквами единиц измерения. */
    private fun buildBigTimerText(nowHm: String, targetHm: String, isTomorrow: Boolean = false): CharSequence {
        val diff = PowerRepository.remainingMinutes(nowHm, targetHm, isTomorrow) ?: return "--"
        val h = diff / 60
        val m = diff % 60
        val hUnit = getString(R.string.unit_h_short)
        val mUnit = getString(R.string.unit_m_short)
        val unitColor = Color.parseColor("#99FFFFFF")

        return SpannableStringBuilder().apply {
            if (h > 0) {
                append(h.toString())
                val hStart = length
                append(hUnit)
                setSpan(RelativeSizeSpan(0.46f), hStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(unitColor), hStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(" ")
                append(String.format(Locale.US, "%02d", m))
            } else {
                append(m.toString())
            }
            val mStart = length
            append(mUnit)
            setSpan(RelativeSizeSpan(0.46f), mStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(unitColor), mStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Форматирует баланс суток с цветными точками вместо эмодзи. */
    private fun buildBalanceText(todayList: List<String>): CharSequence {
        val offMins = PowerRepository.totalOffMinutes(todayList)
        val onHours = (1440 - offMins) / 60.0
        val offHours = offMins / 60.0

        val palette = AppTheme.getPalette(this)
        val onText = "● ${getString(R.string.hours_short_fmt, onHours)}"
        val offText = "● ${getString(R.string.hours_short_fmt, offHours)}"
        val sep = "   "

        return SpannableStringBuilder().apply {
            append(onText)
            setSpan(ForegroundColorSpan(palette.powerOnAccent), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(sep)
            val offDotStart = length
            append(offText)
            setSpan(
                ForegroundColorSpan(palette.powerOffAccent),
                offDotStart,
                offDotStart + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    /** Отображает интервалы компактными капсулами-чипами (по 2 или 3 в ряд) с подсветкой текущего и прошедших. */
    private fun renderScheduleGrid(
        container: LinearLayout,
        emptyView: TextView,
        intervals: List<String>,
        emptyText: String,
        nowMinutes: Int? = null,
        highlightedIntervals: Set<String> = emptySet()
    ) {
        container.removeAllViews()
        if (intervals.isEmpty()) {
            container.visibility = View.GONE
            emptyView.text = emptyText
            emptyView.visibility = View.VISIBLE
            return
        }

        container.visibility = View.VISIBLE
        emptyView.visibility = View.GONE

        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        val gapPx = (6 * density).toInt()
        val padV = (7 * density).toInt()
        val padH = (6 * density).toInt()
        val colsCount = if (intervals.size >= 5) 3 else 2
        val textSp = if (colsCount == 3) 11.5f else 12.5f

        val rows = intervals.chunked(colsCount)
        rows.forEachIndexed { rowIdx, rowItems ->
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx < rows.lastIndex) bottomMargin = gapPx
                }
            }

            for (colIdx in 0 until colsCount) {
                val slotParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (colIdx < colsCount - 1) marginEnd = gapPx
                }

                if (colIdx < rowItems.size) {
                    val interval = rowItems[colIdx]
                    val state = classifyIntervalState(interval, nowMinutes)
                    val formatted = interval.replace("-", "–")
                    val chipText = SpannableStringBuilder().apply {
                        when (state) {
                            IntervalUiState.PASSED -> append("✓ $formatted")
                            IntervalUiState.ACTIVE_NOW, IntervalUiState.UPCOMING -> {
                                append("● $formatted")
                                setSpan(
                                    ForegroundColorSpan(palette.powerOffAccent),
                                    0,
                                    1,
                                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                        }
                    }

                    val (fillColor, strokeColor, textColor, isBold) = when (state) {
                        IntervalUiState.PASSED -> listOf(
                            Color.parseColor("#10FFFFFF"),
                            Color.parseColor("#1CFFFFFF"),
                            Color.parseColor("#88FFFFFF"),
                            false
                        )
                        IntervalUiState.ACTIVE_NOW -> listOf(
                            AppTheme.withAlpha(palette.powerOffAccent, 0x38),
                            AppTheme.withAlpha(palette.powerOffAccent, 0xA6),
                            Color.WHITE,
                            true
                        )
                        IntervalUiState.UPCOMING -> listOf(
                            Color.parseColor("#18FFFFFF"),
                            Color.parseColor("#2EFFFFFF"),
                            Color.WHITE,
                            false
                        )
                    }

                    val isChanged = interval in highlightedIntervals
                    val chipView = TextView(this).apply {
                        layoutParams = slotParams
                        maxLines = 1
                        gravity = Gravity.CENTER
                        fontFeatureSettings = "tnum"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
                        setTextColor(textColor as Int)
                        typeface = if ((isBold as Boolean) || isChanged) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        setPadding(padH, padV, padH, padV)
                        background = AppTheme.makeRoundedDrawable(
                            fillColor = if (isChanged) Color.parseColor("#33FBBF24") else (fillColor as Int),
                            strokeColor = if (isChanged) Color.parseColor("#D9FBBF24") else (strokeColor as Int),
                            cornerDp = 10f,
                            strokeDp = if (isChanged) 1.4f else 1f,
                            density = density
                        )
                        text = chipText
                    }
                    if (isChanged) {
                        CardAnimator.pulseHighlight(chipView)
                    }
                    rowLayout.addView(chipView)
                } else {
                    val spacer = android.widget.Space(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (colIdx < colsCount - 1) marginEnd = gapPx
                        }
                    }
                    rowLayout.addView(spacer)
                }
            }
            container.addView(rowLayout)
        }
    }

    private enum class IntervalUiState { PASSED, ACTIVE_NOW, UPCOMING }

    private fun classifyIntervalState(interval: String, nowMinutes: Int?): IntervalUiState {
        if (nowMinutes == null) return IntervalUiState.UPCOMING
        val parts = interval.split("-")
        if (parts.size != 2) return IntervalUiState.UPCOMING
        val startMin = PowerRepository.hmToMinutes(parts[0]) ?: return IntervalUiState.UPCOMING
        var endMin = PowerRepository.hmToMinutes(parts[1]) ?: return IntervalUiState.UPCOMING
        if (endMin == 0) endMin = 1440
        return when {
            nowMinutes >= endMin -> IntervalUiState.PASSED
            nowMinutes in startMin until endMin -> IntervalUiState.ACTIVE_NOW
            else -> IntervalUiState.UPCOMING
        }
    }

    /** Создаёт диалог в едином стиле «Аврора Glass» на 90% ширины экрана. */
    private fun createAuroraDialog(layoutRes: Int): Dialog {
        return Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(layoutRes)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    (resources.displayMetrics.widthPixels * 0.90).toInt(),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        }
    }

    /** Настраивает пропорциональную двухцветную полосу баланса суток. */
    private fun applyBalanceBar(
        barOn: View?,
        barOff: View?,
        onMinutes: Int,
        offMinutes: Int,
        palette: ThemePalette
    ) {
        barOn?.setBackgroundColor(AppTheme.withAlpha(palette.powerOnAccent, 0xE6))
        barOff?.setBackgroundColor(AppTheme.withAlpha(palette.powerOffAccent, 0xD9))
        val onLp = barOn?.layoutParams as? LinearLayout.LayoutParams
        val offLp = barOff?.layoutParams as? LinearLayout.LayoutParams
        if (onLp != null && offLp != null) {
            onLp.weight = onMinutes.coerceAtLeast(0).toFloat()
            offLp.weight = offMinutes.coerceAtLeast(0).toFloat()
            barOn.visibility = if (onMinutes > 0) View.VISIBLE else View.GONE
            barOff.visibility = if (offMinutes > 0) View.VISIBLE else View.GONE
            barOn.requestLayout()
            barOff.requestLayout()
        }
    }

    /** Открывает окно детального разбора баланса суток (прошло/осталось, эффект датчика, завтра). */
    private fun showDayBalanceDialog() {
        val status = lastStatus ?: return
        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        val dialog = createAuroraDialog(R.layout.dialog_day_balance)

        val effectiveToday = lastEffectiveTodayList.ifEmpty { status.scheduleToday }
        val nowMin = PowerRepository.hmToMinutes(status.nowTime) ?: 0
        val stats = PowerRepository.computeDayBreakdown(effectiveToday, nowMin)

        val ivIcon = dialog.findViewById<ImageView>(R.id.iv_bd_icon)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_bd_title)
        val tvPctBadge = dialog.findViewById<TextView>(R.id.tv_bd_pct_badge)
        val barOn = dialog.findViewById<View>(R.id.view_bd_bar_on)
        val barOff = dialog.findViewById<View>(R.id.view_bd_bar_off)
        val tvTotals = dialog.findViewById<TextView>(R.id.tv_bd_totals)
        val tvPassed = dialog.findViewById<TextView>(R.id.tv_bd_passed)
        val tvRemaining = dialog.findViewById<TextView>(R.id.tv_bd_remaining)
        val tvSensorDiff = dialog.findViewById<TextView>(R.id.tv_bd_sensor_diff)
        val tvTomorrow = dialog.findViewById<TextView>(R.id.tv_bd_tomorrow)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_bd_close)

        ivIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)
        val qLabel = getString(R.string.queue_short_fmt, status.queue)
        tvTitle.text = getString(R.string.balance_dialog_title_fmt, qLabel)
        tvPctBadge.text = getString(R.string.balance_pct_on_fmt, stats.onPercent)
        tvPctBadge.setTextColor(palette.powerOnAccent)
        tvPctBadge.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x26),
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x55),
            cornerDp = 10f,
            strokeDp = 1f,
            density = density
        )

        applyBalanceBar(barOn, barOff, stats.onMinutes, stats.offMinutes, palette)
        tvTotals.text = getString(
            R.string.balance_dialog_totals_fmt,
            PowerRepository.formatDuration(this, stats.onMinutes),
            PowerRepository.formatDuration(this, stats.offMinutes)
        )

        tvPassed.text = getString(
            R.string.balance_dialog_passed_fmt,
            PowerRepository.formatDuration(this, stats.passedOnMinutes),
            PowerRepository.formatDuration(this, stats.passedOffMinutes)
        )
        tvRemaining.text = getString(
            R.string.balance_dialog_remaining_fmt,
            PowerRepository.formatDuration(this, stats.remainingOnMinutes),
            PowerRepository.formatDuration(this, stats.remainingOffMinutes)
        )

        if (status.hasSensor && !status.isFromCache) {
            val plannedOffMins = PowerRepository.totalOffMinutes(status.scheduleToday)
            val savedMins = plannedOffMins - stats.offMinutes
            tvSensorDiff.visibility = View.VISIBLE
            when {
                savedMins > 0 -> {
                    tvSensorDiff.text = getString(
                        R.string.balance_dialog_sensor_saved_fmt,
                        PowerRepository.formatDuration(this, plannedOffMins),
                        PowerRepository.formatDuration(this, stats.offMinutes),
                        PowerRepository.formatDuration(this, savedMins)
                    )
                    tvSensorDiff.setTextColor(palette.powerOnAccent)
                }
                savedMins < 0 -> {
                    tvSensorDiff.text = getString(
                        R.string.balance_dialog_sensor_longer_fmt,
                        PowerRepository.formatDuration(this, plannedOffMins),
                        PowerRepository.formatDuration(this, stats.offMinutes),
                        PowerRepository.formatDuration(this, -savedMins)
                    )
                    tvSensorDiff.setTextColor(palette.powerOffAccent)
                }
                else -> {
                    tvSensorDiff.text = getString(
                        R.string.balance_dialog_sensor_exact_fmt,
                        PowerRepository.formatDuration(this, stats.offMinutes)
                    )
                    tvSensorDiff.setTextColor(Color.parseColor("#E6FFFFFF"))
                }
            }
        } else {
            tvSensorDiff.visibility = View.GONE
        }

        if (status.scheduleTomorrow.isNotEmpty()) {
            val tomOff = PowerRepository.totalOffMinutes(status.scheduleTomorrow)
            val tomStr = PowerRepository.formatDuration(this, tomOff)
            val delta = tomOff - stats.offMinutes
            tvTomorrow.text = when {
                delta > 0 -> getString(
                    R.string.balance_dialog_tomorrow_more_fmt,
                    tomStr,
                    PowerRepository.formatDuration(this, delta)
                )
                delta < 0 -> getString(
                    R.string.balance_dialog_tomorrow_less_fmt,
                    tomStr,
                    PowerRepository.formatDuration(this, -delta)
                )
                else -> getString(R.string.balance_dialog_tomorrow_same_fmt, tomStr)
            }
        } else {
            tvTomorrow.text = getString(R.string.balance_dialog_tomorrow_empty)
        }

        btnClose.backgroundTintList = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        btnClose.setTextColor(palette.powerOnPrimaryText)
        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /** Показывает модальное окно с текстом экстренных / аварийных отключений ЦЕК. */
    private fun showEmergencyDialog() {
        val dialog = createAuroraDialog(R.layout.dialog_emergency_info)
        val tvBody = dialog.findViewById<TextView>(R.id.tv_emergency_body)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_close_emergency)

        val raw = lastStatus?.emergencyText.orEmpty().replace(Regex("<[^>]*>"), "").trim()
        tvBody.text = raw.ifEmpty { getString(R.string.emergency_dialog_default) }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /** Показывает причину дневного обновления / дополнительного отключения из канала ЦЕК. */
    private fun showScheduleNoteDialog() {
        val raw = lastStatus?.urgentNote.orEmpty().replace(Regex("<[^>]*>"), "").trim()
        if (raw.isEmpty()) return

        val dialog = createAuroraDialog(R.layout.dialog_emergency_info)
        val ivIcon = dialog.findViewById<ImageView>(R.id.iv_emergency_icon)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_emergency_title)
        val tvBody = dialog.findViewById<TextView>(R.id.tv_emergency_body)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_close_emergency)

        ivIcon.setImageResource(R.drawable.ic_bolt_thin)
        ivIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#FBBF24"))
        tvTitle.text = getString(R.string.schedule_note_dialog_title)
        tvBody.text = raw
        btnClose.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#D97706"))
        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /** Показывает баннер ремонтов на главном экране строго при совпадении с выбранным адресом. */
    private fun updateRepairsBanner(repairs: List<RepairOutageItem>) {
        if (repairs.isEmpty()) {
            bannerRepairs.visibility = View.GONE
            return
        }
        val matchedAddresses = repairs.flatMap {
            AddressMatcher.findMatchingUserAddresses(this, it.addresses)
        }.distinct()

        if (matchedAddresses.isEmpty()) {
            bannerRepairs.visibility = View.GONE
            return
        }

        bannerRepairs.visibility = View.VISIBLE
        bannerRepairs.setBackgroundResource(R.drawable.bg_schedule_note_banner)
        ivRepairsBannerIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#FBBF24"))
        tvRepairsBannerTitle.text = getString(R.string.repairs_banner_match_title_fmt)
        tvRepairsBannerTitle.setTextColor(Color.parseColor("#FDE68A"))
        tvRepairsBannerSubtitle.text = getString(
            R.string.repairs_banner_matched_one_fmt,
            matchedAddresses.joinToString(", ")
        )
        tvRepairsBannerSubtitle.setTextColor(Color.parseColor("#E6FEF3C7"))
        ivRepairsBannerChevron.imageTintList = ColorStateList.valueOf(Color.parseColor("#99FDE68A"))
    }

    /** Показывает актуальные плановые и аварийные ремонты ЦЕК по г. Жёлтые Воды. */
    private fun showRepairsDialog() {
        val rawItems = lastStatus?.repairs.orEmpty()
        if (rawItems.isEmpty()) return

        val paired = rawItems.map { item ->
            item to AddressMatcher.findMatchingUserAddresses(this, item.addresses)
        }.sortedByDescending { it.second.isNotEmpty() }

        val dialog = createAuroraDialog(R.layout.dialog_repairs_info)
        val svRepairs = dialog.findViewById<ScrollView>(R.id.sv_repairs)
        val llContainer = dialog.findViewById<LinearLayout>(R.id.ll_repairs_container)
        val btnManageAddresses = dialog.findViewById<MaterialButton>(R.id.btn_manage_addresses)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_close_repairs)
        val density = resources.displayMetrics.density

        btnManageAddresses.text = getString(R.string.btn_all_repairs_and_addresses)

        if (paired.size > 3) {
            svRepairs.layoutParams = svRepairs.layoutParams.apply {
                height = (320 * density).toInt()
            }
        }

        val vPad = (10 * density).toInt()
        val matchPad = (12 * density).toInt()
        val smallGap = (4 * density).toInt()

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

            llContainer.addView(card)

            if (index < paired.lastIndex && !isMatch) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                }
                llContainer.addView(divider)
            }
        }

        btnManageAddresses.setOnClickListener {
            dialog.dismiss()
            startActivity(
                Intent(this, SettingsActivity::class.java).apply {
                    putExtra(SettingsActivity.EXTRA_OPEN_SECTION, SettingsActivity.SECTION_REPAIRS)
                }
            )
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /** Показывает модальное окно с мини-историей включений/отключений по датчику и выбором датчика для 2.1. */
    /** Показывает информационное объявление (/broadcast) один раз в красивом диалоге при открытии приложения. */
    private fun showBroadcastIfUnseen(notice: BroadcastNotice) {
        if (isFinishing || isDestroyed) return
        val prefs = getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString("seen_broadcast_ui_id", null) == notice.id) return
        prefs.edit().putString("seen_broadcast_ui_id", notice.id).apply()

        val palette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density
        val dialog = createAuroraDialog(R.layout.dialog_app_update)
        val flIconBg = dialog.findViewById<android.widget.FrameLayout>(R.id.fl_update_icon_bg)
        val ivIcon = dialog.findViewById<ImageView>(R.id.iv_update_icon)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_update_title)
        val tvBadge = dialog.findViewById<TextView>(R.id.tv_update_version_badge)
        val tvNotes = dialog.findViewById<TextView>(R.id.tv_update_notes)
        val btnLater = dialog.findViewById<MaterialButton>(R.id.btn_update_later)
        val btnNow = dialog.findViewById<MaterialButton>(R.id.btn_update_now)

        flIconBg.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x24),
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x55),
            cornerDp = 12f,
            strokeDp = 1f,
            density = density
        )
        ivIcon.setImageResource(R.drawable.ic_bell)
        ivIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)

        tvTitle.text = getString(R.string.broadcast_dialog_title)
        if (notice.createdAt.isNotEmpty()) {
            tvBadge.text = notice.createdAt
            tvBadge.setTextColor(palette.powerOnAccent)
            tvBadge.background = AppTheme.makeRoundedDrawable(
                fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x22),
                strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x4D),
                cornerDp = 8f,
                strokeDp = 1f,
                density = density
            )
        } else {
            tvBadge.visibility = View.GONE
        }

        tvNotes.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = palette.cardStrokeColor,
            cornerDp = 14f,
            strokeDp = 1f,
            density = density
        )
        tvNotes.text = notice.text
        btnLater.visibility = View.GONE
        btnNow.text = getString(R.string.broadcast_btn_ok)
        btnNow.backgroundTintList = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        btnNow.setTextColor(palette.powerOnPrimaryText)
        btnNow.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun showSensorHistoryDialog() {
        val dialog = createAuroraDialog(R.layout.dialog_sensor_history)
        val dialogPalette = AppTheme.getPalette(this)
        val density = resources.displayMetrics.density

        val ivIcon = dialog.findViewById<ImageView>(R.id.iv_dialog_sensor_icon)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_dialog_title)
        val tvSubtitle = dialog.findViewById<TextView>(R.id.tv_dialog_subtitle)
        val llTrackingRow = dialog.findViewById<View>(R.id.ll_sensor_tracking_row)
        val switchTracking = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switch_sensor_tracking)
        val llPicker21 = dialog.findViewById<View>(R.id.ll_sensor_picker_21)
        val tvPickerLabel = dialog.findViewById<TextView>(R.id.tv_sensor_picker_label)
        val llPickerCapsule = dialog.findViewById<View>(R.id.ll_sensor_picker_21_capsule)
        val btnHrush = dialog.findViewById<TextView>(R.id.btn_sensor_21_hrush)
        val btnMudroho = dialog.findViewById<TextView>(R.id.btn_sensor_21_mudroho)
        val svHistory = dialog.findViewById<ScrollView>(R.id.sv_history)
        val llContainer = dialog.findViewById<LinearLayout>(R.id.ll_history_container)
        val tvEmpty = dialog.findViewById<TextView>(R.id.tv_history_empty)
        val tvHint = dialog.findViewById<TextView>(R.id.tv_history_hint)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_close_history)

        ivIcon.imageTintList = ColorStateList.valueOf(dialogPalette.powerOnAccent)
        btnClose.backgroundTintList = ColorStateList.valueOf(dialogPalette.powerOnPrimaryFill)
        btnClose.setTextColor(dialogPalette.powerOnPrimaryText)

        tvTitle.text = getString(R.string.history_title_fmt, currentQueue)
        val queueSnapshot = currentQueue

        fun updateSubtitleForQueue() {
            val (addrRes, sensorMatchStrings) = when (queueSnapshot) {
                "1.2" -> {
                    val isPhone = PowerRepository.getPreferredSensor12(this) == PowerRepository.SENSOR_1_2_PHONE
                    if (isPhone) {
                        R.string.sensor_active_addr_12_phone to listOf("вул. Грушевського, 72", "ул. Грушевского, 72")
                    } else {
                        R.string.sensor_active_addr_12 to listOf("вул. Героїв Чорнобиля, 15", "ул. Героев Чернобыля, 15")
                    }
                }
                "2.1" -> {
                    val isMudroho = PowerRepository.getPreferredSensor21(this) == PowerRepository.SENSOR_2_1_MUDROHO
                    if (isMudroho) {
                        R.string.sensor_active_addr_21_mudroho to listOf("вул. Ярослава Мудрого, 8", "ул. Ярослава Мудрого, 8")
                    } else {
                        R.string.sensor_active_addr_21_hrush to listOf("вул. Грушевського, 70", "ул. Грушевского, 70")
                    }
                }
                "4.1" -> R.string.sensor_active_addr_41 to listOf("вул. Авангардна, 125", "ул. Авангардная, 125")
                else -> null to emptyList()
            }
            val trackingOn = PowerRepository.isSensorTrackingEnabled(this, queueSnapshot)
            if (addrRes != null) {
                val addrLine = getString(addrRes)
                if (!trackingOn) {
                    tvSubtitle.text = addrLine + "\n" + getString(R.string.sensor_tracking_disabled)
                } else {
                    val isSameBuilding = AddressMatcher.findMatchingUserAddresses(this, sensorMatchStrings.joinToString("; ")).isNotEmpty()
                    val note = if (isSameBuilding) {
                        addrLine + "\n" + getString(R.string.sensor_home_match)
                    } else {
                        addrLine + "\n" + getString(R.string.sensor_district_shift_note)
                    }
                    tvSubtitle.text = note + "\n" + getString(R.string.history_subtitle)
                }
            } else {
                tvSubtitle.text = getString(R.string.history_subtitle)
            }
        }
        updateSubtitleForQueue()

        val hasConfigurableSensor = queueSnapshot in QueuePrefs.SENSOR_QUEUES || lastStatus?.isSensorConfigured == true
        if (hasConfigurableSensor) {
            llTrackingRow.visibility = View.VISIBLE
            llTrackingRow.background = AppTheme.makeRoundedDrawable(
                fillColor = dialogPalette.cardBgColor,
                strokeColor = dialogPalette.cardStrokeColor,
                cornerDp = 12f,
                strokeDp = 1f,
                density = density
            )
            switchTracking.isChecked = PowerRepository.isSensorTrackingEnabled(this, queueSnapshot)
            switchTracking.setOnCheckedChangeListener { _, isChecked ->
                PowerRepository.setSensorTrackingEnabled(this, queueSnapshot, isChecked)
                updateSubtitleForQueue()
                llPicker21.alpha = if (isChecked) 1.0f else 0.45f
                val updated = PowerRepository.getFreshOnlineFromCache(this, queueSnapshot, maxAgeMs = 600_000L)
                    ?: PowerRepository.getCachedStatus(this, queueSnapshot)
                if (updated != null && currentQueue == queueSnapshot) {
                    renderStatus(updated)
                }
                refreshWidgets()
            }
        } else {
            llTrackingRow.visibility = View.GONE
        }

        fun renderPickerSelection() {
            if (queueSnapshot != "2.1" && queueSnapshot != "1.2") {
                llPicker21.visibility = View.GONE
                return
            }
            llPicker21.visibility = View.VISIBLE
            llPicker21.alpha = if (PowerRepository.isSensorTrackingEnabled(this, queueSnapshot)) 1.0f else 0.45f
            llPickerCapsule.background = AppTheme.makeRoundedDrawable(
                fillColor = dialogPalette.cardBgColor,
                strokeColor = dialogPalette.cardStrokeColor,
                cornerDp = 12f,
                strokeDp = 1f,
                density = density
            )
            val isSecondSelected = if (queueSnapshot == "1.2") {
                tvPickerLabel.text = getString(R.string.sensor_12_picker_label)
                btnHrush.text = getString(R.string.sensor_12_opt_repeater)
                btnMudroho.text = getString(R.string.sensor_12_opt_phone)
                PowerRepository.getPreferredSensor12(this) == PowerRepository.SENSOR_1_2_PHONE
            } else {
                tvPickerLabel.text = getString(R.string.sensor_21_picker_label)
                btnHrush.text = getString(R.string.sensor_21_opt_hrush)
                btnMudroho.text = getString(R.string.sensor_21_opt_mudroho)
                PowerRepository.getPreferredSensor21(this) == PowerRepository.SENSOR_2_1_MUDROHO
            }
            listOf(btnHrush to !isSecondSelected, btnMudroho to isSecondSelected).forEach { (btn, selected) ->
                if (selected) {
                    btn.background = AppTheme.makeRoundedDrawable(
                        fillColor = dialogPalette.powerOnPrimaryFill,
                        strokeColor = Color.TRANSPARENT,
                        cornerDp = 9f,
                        strokeDp = 0f,
                        density = density
                    )
                    btn.setTextColor(dialogPalette.powerOnPrimaryText)
                } else {
                    btn.background = null
                    btn.setTextColor(Color.parseColor("#B3FFFFFF"))
                }
            }
        }

        fun populateHistoryRows() {
            llContainer.removeAllViews()
            val items = PowerRepository.getSensorHistory(this, queueSnapshot)
            if (items.isEmpty()) {
                svHistory.visibility = View.GONE
                tvEmpty.visibility = View.VISIBLE
                if (lastStatus?.hasSensor == false && lastStatus?.isSensorConfigured == false) {
                    tvEmpty.text = getString(R.string.history_empty_no_sensor_fmt, queueSnapshot)
                    tvHint.visibility = View.GONE
                } else {
                    tvEmpty.text = getString(R.string.history_empty_pending)
                    tvHint.visibility = View.VISIBLE
                }
                return
            }

            svHistory.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
            tvHint.visibility = View.VISIBLE

            svHistory.layoutParams = svHistory.layoutParams.apply {
                height = if (items.size > 6) (260 * density).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT
            }

            val vPad = (10 * density).toInt()
            val dotMargin = (10 * density).toInt()
            val timeMargin = (12 * density).toInt()

            items.forEachIndexed { index, item ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, vPad, 0, vPad)
                }

                val tvDot = TextView(this).apply {
                    text = "●"
                    textSize = 12f
                    setTextColor(if (item.isPowerOn) dialogPalette.powerOnAccent else dialogPalette.powerOffAccent)
                    setPadding(0, 0, dotMargin, 0)
                }

                val tvTime = TextView(this).apply {
                    text = item.time
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setPadding(0, 0, timeMargin, 0)
                }

                val tvState = TextView(this).apply {
                    text = getString(if (item.isPowerOn) R.string.history_turned_on else R.string.history_turned_off)
                    textSize = 14f
                    setTextColor(Color.parseColor("#E6FFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val tvDate = TextView(this).apply {
                    text = formatHistoryDate(item.date)
                    textSize = 12f
                    setTextColor(Color.parseColor("#80FFFFFF"))
                }

                row.addView(tvDot)
                row.addView(tvTime)
                row.addView(tvState)
                row.addView(tvDate)
                llContainer.addView(row)

                if (index < items.lastIndex) {
                    val divider = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            (1 * density).toInt().coerceAtLeast(1)
                        )
                        setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                    }
                    llContainer.addView(divider)
                }
            }
        }

        fun onSelectSensor21(targetSensorId: String) {
            if (PowerRepository.getPreferredSensor21(this) == targetSensorId) return
            PowerRepository.setPreferredSensor21(this, targetSensorId)
            updateSubtitleForQueue()
            renderPickerSelection()
            populateHistoryRows()

            val updated = PowerRepository.getFreshOnlineFromCache(this, "2.1", maxAgeMs = 600_000L)
                ?: PowerRepository.getCachedStatus(this, "2.1")
            if (updated != null && currentQueue == "2.1") {
                renderStatus(updated)
            }
            refreshWidgets()

            thread {
                PowerRepository.syncDirectSvitlobotHistoryIfNeeded(this, "2.1", force = true)
                runOnUiThread {
                    if (dialog.isShowing) {
                        populateHistoryRows()
                    }
                }
            }
        }

        fun onSelectSensor12(targetSensorId: String) {
            if (PowerRepository.getPreferredSensor12(this) == targetSensorId) return
            PowerRepository.setPreferredSensor12(this, targetSensorId)
            updateSubtitleForQueue()
            renderPickerSelection()
            populateHistoryRows()

            val updated = PowerRepository.getFreshOnlineFromCache(this, "1.2", maxAgeMs = 600_000L)
                ?: PowerRepository.getCachedStatus(this, "1.2")
            if (updated != null && currentQueue == "1.2") {
                renderStatus(updated)
            }
            refreshWidgets()
        }

        btnHrush.setOnClickListener {
            if (queueSnapshot == "1.2") {
                onSelectSensor12(PowerRepository.SENSOR_1_2_REPEATER)
            } else {
                onSelectSensor21(PowerRepository.SENSOR_2_1_HRUSHEVSKOHO)
            }
        }
        btnMudroho.setOnClickListener {
            if (queueSnapshot == "1.2") {
                onSelectSensor12(PowerRepository.SENSOR_1_2_PHONE)
            } else {
                onSelectSensor21(PowerRepository.SENSOR_2_1_MUDROHO)
            }
        }

        renderPickerSelection()
        populateHistoryRows()

        // Фоновая подгрузка полной истории для 2.1 (Мудрого, 8) или 4.1 (Авангардна, 125)
        if (queueSnapshot == "4.1" || (queueSnapshot == "2.1" && PowerRepository.getPreferredSensor21(this) == PowerRepository.SENSOR_2_1_MUDROHO)) {
            thread {
                PowerRepository.syncDirectSvitlobotHistoryIfNeeded(this, queueSnapshot, force = false)
                runOnUiThread {
                    if (dialog.isShowing) {
                        populateHistoryRows()
                    }
                }
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun formatHistoryDate(isoDate: String): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = PowerRepository.kyivTimeZone()
        }
        val cal = PowerRepository.kyivCalendar()
        val todayIso = sdf.format(cal.time)
        if (isoDate == todayIso) return getString(R.string.date_today)

        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterdayIso = sdf.format(cal.time)
        if (isoDate == yesterdayIso) return getString(R.string.date_yesterday)

        val parts = isoDate.split("-")
        return if (parts.size == 3) "${parts[2]}.${parts[1]}" else isoDate
    }
}
