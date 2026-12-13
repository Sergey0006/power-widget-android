package com.sergey.powerwidget

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.button.MaterialButton

/**
 * Управляет выдвижной боковой панелью «Все очереди ЦЕК» (1.1–6.2),
 * мини-статистикой по городу и окном быстрого просмотра выбранной очереди.
 */
class AllQueuesDrawerController(
    private val activity: AppCompatActivity
) {
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var drawerPanelRoot: View
    private lateinit var btnOpenDrawer: View
    private lateinit var btnDrawerClose: View
    private lateinit var tvDrawerUpdated: TextView
    private lateinit var llDrawerRegionFilter: LinearLayout
    private lateinit var btnDrawerFilterZv: TextView
    private lateinit var btnDrawerFilterAll: TextView
    private lateinit var cardDrawerSummary: View
    private lateinit var tvDrawerSummaryCaption: TextView
    private lateinit var tvDrawerSummaryCount: TextView
    private lateinit var viewDrawerBarOn: View
    private lateinit var viewDrawerBarOff: View
    private lateinit var tvDrawerSummaryAvg: TextView
    private lateinit var llDrawerQueuesList: LinearLayout
    private lateinit var tvDrawerEmpty: TextView
    private lateinit var cardDrawerMap: View
    private lateinit var ivDrawerMapIcon: ImageView
    private lateinit var ivDrawerMapChevron: ImageView

    private var lastCurrentQueue: String = "2.1"
    private var lastFavorites: List<String> = QueuePrefs.DEFAULT_FAVORITES

    private val backPressedCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (isOpen()) {
                drawerLayout.closeDrawer(GravityCompat.START)
            }
        }
    }

    /** Инициализирует ссылки на элементы панели и блокирует краевой свайп открытия в пользу системного «Назад». */
    fun setup(initialQueue: String, initialFavorites: List<String>) {
        lastCurrentQueue = initialQueue
        lastFavorites = initialFavorites

        drawerLayout = activity.findViewById(R.id.drawer_layout)
        drawerPanelRoot = activity.findViewById(R.id.drawer_panel_root)
        btnOpenDrawer = activity.findViewById(R.id.btn_open_drawer)
        btnDrawerClose = activity.findViewById(R.id.btn_drawer_close)
        tvDrawerUpdated = activity.findViewById(R.id.tv_drawer_updated)
        llDrawerRegionFilter = activity.findViewById(R.id.ll_drawer_region_filter)
        btnDrawerFilterZv = activity.findViewById(R.id.btn_drawer_filter_zv)
        btnDrawerFilterAll = activity.findViewById(R.id.btn_drawer_filter_all)
        cardDrawerSummary = activity.findViewById(R.id.card_drawer_summary)
        tvDrawerSummaryCaption = activity.findViewById(R.id.tv_drawer_summary_caption)
        tvDrawerSummaryCount = activity.findViewById(R.id.tv_drawer_summary_count)
        viewDrawerBarOn = activity.findViewById(R.id.view_drawer_bar_on)
        viewDrawerBarOff = activity.findViewById(R.id.view_drawer_bar_off)
        tvDrawerSummaryAvg = activity.findViewById(R.id.tv_drawer_summary_avg)
        llDrawerQueuesList = activity.findViewById(R.id.ll_drawer_queues_list)
        tvDrawerEmpty = activity.findViewById(R.id.tv_drawer_empty)
        cardDrawerMap = activity.findViewById(R.id.card_drawer_map)
        ivDrawerMapIcon = activity.findViewById(R.id.iv_drawer_map_icon)
        ivDrawerMapChevron = activity.findViewById(R.id.iv_drawer_map_chevron)

        val dm = activity.resources.displayMetrics
        val targetWidth = minOf((dm.widthPixels * 0.84f).toInt(), (328 * dm.density).toInt())
        drawerPanelRoot.layoutParams = drawerPanelRoot.layoutParams.apply {
            width = targetWidth
        }

        // Открытие только по кнопке, чтобы не мешать жесту «Назад» в MIUI
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
        drawerLayout.setScrimColor(Color.parseColor("#B804060B"))

        activity.onBackPressedDispatcher.addCallback(activity, backPressedCallback)
        drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.START)
                backPressedCallback.isEnabled = true
            }

            override fun onDrawerClosed(drawerView: View) {
                drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
                backPressedCallback.isEnabled = false
            }
        })

        btnOpenDrawer.setOnClickListener {
            render(lastCurrentQueue, lastFavorites)
            drawerLayout.openDrawer(GravityCompat.START)
        }
        btnDrawerClose.setOnClickListener {
            drawerLayout.closeDrawer(GravityCompat.START)
        }
        cardDrawerMap.setOnClickListener {
            drawerLayout.closeDrawer(GravityCompat.START)
            activity.startActivity(Intent(activity, PowerMapActivity::class.java))
        }
        btnDrawerFilterZv.setOnClickListener {
            if (!QueuePrefs.isZhovtiVodyOnly(activity)) {
                QueuePrefs.setZhovtiVodyOnly(activity, true)
                render(lastCurrentQueue, lastFavorites)
            }
        }
        btnDrawerFilterAll.setOnClickListener {
            if (QueuePrefs.isZhovtiVodyOnly(activity)) {
                QueuePrefs.setZhovtiVodyOnly(activity, false)
                render(lastCurrentQueue, lastFavorites)
            }
        }

        applyTheme()
    }

    fun isOpen(): Boolean = ::drawerLayout.isInitialized && drawerLayout.isDrawerOpen(GravityCompat.START)

    /** Обновляет цвета панели и сводки в соответствии с выбранной темой («Лампа» / «Аврора»). */
    fun applyTheme() {
        if (!::drawerPanelRoot.isInitialized) return
        val palette = AppTheme.getPalette(activity)
        val density = activity.resources.displayMetrics.density

        drawerPanelRoot.setBackgroundColor(palette.baseBgColor)
        cardDrawerSummary.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x45),
            cornerDp = 16f,
            strokeDp = 1f,
            density = density
        )
        tvDrawerSummaryCaption.setTextColor(palette.powerOnAccent)
        viewDrawerBarOn.setBackgroundColor(palette.powerOnAccent)
        viewDrawerBarOff.setBackgroundColor(palette.powerOffAccent)

        cardDrawerMap.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x55),
            cornerDp = 14f,
            strokeDp = 1f,
            density = density
        )
        ivDrawerMapIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)
        ivDrawerMapChevron.imageTintList = ColorStateList.valueOf(AppTheme.withAlpha(palette.powerOnAccent, 0xCC))

        if (isOpen()) {
            render(lastCurrentQueue, lastFavorites)
        }
    }

    /** Перерисовывает список очередей, если панель сейчас открыта. */
    fun refreshIfOpen(currentQueue: String, favoriteQueues: List<String>) {
        lastCurrentQueue = currentQueue
        lastFavorites = favoriteQueues
        if (isOpen()) {
            render(currentQueue, favoriteQueues)
        }
    }

    /** Актуализирует кэшированную выбранную и избранные очереди для следующего открытия панели. */
    fun updateSelection(currentQueue: String, favoriteQueues: List<String>) {
        lastCurrentQueue = currentQueue
        lastFavorites = favoriteQueues
    }

    private fun render(currentQueue: String, favoriteQueues: List<String>) {
        val summary = PowerRepository.getAllQueuesOverview(activity)
        val palette = AppTheme.getPalette(activity)
        val density = activity.resources.displayMetrics.density
        val isZvOnly = QueuePrefs.isZhovtiVodyOnly(activity)

        llDrawerRegionFilter.background = AppTheme.makeRoundedDrawable(
            fillColor = palette.cardBgColor,
            strokeColor = Color.parseColor("#26FFFFFF"),
            cornerDp = 11f,
            strokeDp = 1f,
            density = density
        )
        val activeTabBg = AppTheme.makeRoundedDrawable(
            fillColor = palette.powerOnPrimaryFill,
            strokeColor = Color.TRANSPARENT,
            cornerDp = 8.5f,
            strokeDp = 0f,
            density = density
        )
        btnDrawerFilterZv.background = if (isZvOnly) activeTabBg else null
        btnDrawerFilterZv.setTextColor(if (isZvOnly) palette.powerOnPrimaryText else Color.parseColor("#A6FFFFFF"))
        btnDrawerFilterAll.background = if (!isZvOnly) activeTabBg else null
        btnDrawerFilterAll.setTextColor(if (!isZvOnly) palette.powerOnPrimaryText else Color.parseColor("#A6FFFFFF"))

        llDrawerQueuesList.removeAllViews()
        if (summary.items.isEmpty()) {
            tvDrawerUpdated.text = ""
            tvDrawerSummaryCount.text = "—"
            tvDrawerSummaryAvg.text = ""
            tvDrawerEmpty.visibility = View.VISIBLE
            return
        }

        tvDrawerEmpty.visibility = View.GONE
        tvDrawerUpdated.text = activity.getString(
            R.string.drawer_updated_fmt,
            summary.updatedHm,
            summary.items.size
        )
        tvDrawerSummaryCount.text = activity.getString(
            R.string.drawer_summary_count_fmt,
            summary.powerOnCount,
            summary.items.size
        )

        val onWeight = summary.powerOnCount.coerceAtLeast(0).toFloat()
        val offWeight = (summary.items.size - summary.powerOnCount).coerceAtLeast(0).toFloat()
        (viewDrawerBarOn.layoutParams as LinearLayout.LayoutParams).weight = if (onWeight == 0f && offWeight == 0f) 1f else onWeight
        (viewDrawerBarOff.layoutParams as LinearLayout.LayoutParams).weight = if (onWeight == 0f && offWeight == 0f) 0f else offWeight
        viewDrawerBarOn.visibility = if (summary.powerOnCount > 0) View.VISIBLE else View.GONE
        viewDrawerBarOff.visibility = if (summary.powerOnCount < summary.items.size) View.VISIBLE else View.GONE
        viewDrawerBarOn.requestLayout()
        viewDrawerBarOff.requestLayout()

        val avgStr = activity.getString(R.string.hours_short_fmt, summary.avgOffMinutes / 60.0)
        tvDrawerSummaryAvg.text = activity.getString(R.string.drawer_avg_off_fmt, avgStr)

        summary.items.forEachIndexed { index, item ->
            val isCurrent = item.queue == currentQueue
            val isFav = item.queue in favoriteQueues
            val rowView = buildQueueRow(item, isCurrent, isFav, palette, density)
            if (index > 0) {
                (rowView.layoutParams as LinearLayout.LayoutParams).topMargin = (7 * density).toInt()
            }
            llDrawerQueuesList.addView(rowView)
        }
    }

    private fun buildQueueRow(
        item: PowerStatusData,
        isCurrent: Boolean,
        isFav: Boolean,
        palette: ThemePalette,
        density: Float
    ): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding((10 * density).toInt(), (9 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            background = AppTheme.makeRoundedDrawable(
                fillColor = if (isCurrent) AppTheme.withAlpha(palette.powerOnPrimaryFill, 0x26) else palette.cardBgColor,
                strokeColor = if (isCurrent) AppTheme.withAlpha(palette.powerOnAccent, 0x99) else palette.cardStrokeColor,
                cornerDp = 14f,
                strokeDp = if (isCurrent) 1.2f else 1f,
                density = density
            )
            setOnClickListener {
                showQuickViewDialog(item)
            }
        }

        val topLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val badgeText = if (isCurrent) "★ ${item.queue}" else item.queue
        val queueBadge = TextView(activity).apply {
            text = badgeText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isCurrent) palette.powerOnPrimaryText else Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = (46 * density).toInt()
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            background = AppTheme.makeRoundedDrawable(
                fillColor = if (isCurrent) palette.powerOnPrimaryFill else Color.parseColor("#202738"),
                strokeColor = Color.TRANSPARENT,
                cornerDp = 9f,
                strokeDp = 0f,
                density = density
            )
        }
        topLine.addView(queueBadge)

        val dotColor = if (item.isPowerOn) palette.powerOnAccent else palette.powerOffAccent
        val statusStr = buildCompactStatusText(item)
        val statusSpan = SpannableStringBuilder().apply {
            append("● ")
            setSpan(ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(statusStr)
        }
        val tvStatus = TextView(activity).apply {
            text = statusSpan
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#F0F4FA"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (8 * density).toInt()
                marginEnd = (6 * density).toInt()
            }
        }
        topLine.addView(tvStatus)

        val effectiveToday = PowerRepository.buildEffectiveScheduleForToday(activity, item)
        val offMins = PowerRepository.totalOffMinutes(effectiveToday)
        val rightCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val tvOff = TextView(activity).apply {
            text = activity.getString(R.string.hours_short_fmt, offMins / 60.0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#DCE3F0"))
            gravity = Gravity.END
        }
        rightCol.addView(tvOff)

        if (item.hasSensor) {
            val tvLive = TextView(activity).apply {
                text = activity.getString(R.string.drawer_row_badge_live)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(palette.powerOnAccent)
                setPadding((5 * density).toInt(), (1 * density).toInt(), (5 * density).toInt(), (1 * density).toInt())
                background = AppTheme.makeRoundedDrawable(
                    fillColor = Color.parseColor("#18FFFFFF"),
                    strokeColor = Color.TRANSPARENT,
                    cornerDp = 5f,
                    strokeDp = 0f,
                    density = density
                )
            }
            rightCol.addView(tvLive)
        } else if (isFav && !isCurrent) {
            val tvStar = TextView(activity).apply {
                text = "★"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(palette.powerOnAccent)
                gravity = Gravity.END
            }
            rightCol.addView(tvStar)
        }
        topLine.addView(rightCol)
        row.addView(topLine)

        // Тонкая полоска суточного баланса внизу карточки
        val strip = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (3 * density).toInt()
            ).apply {
                topMargin = (7 * density).toInt()
            }
        }
        val onMins = (1440 - offMins).coerceAtLeast(0)
        val vOn = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, onMins.toFloat())
            setBackgroundColor(AppTheme.withAlpha(palette.powerOnAccent, 0xCC))
        }
        val vOff = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, offMins.toFloat())
            setBackgroundColor(AppTheme.withAlpha(palette.powerOffAccent, 0xB8))
        }
        if (onMins > 0) strip.addView(vOn)
        if (offMins > 0) strip.addView(vOff)
        row.addView(strip)

        return row
    }

    private fun buildCompactStatusText(item: PowerStatusData): String {
        return when {
            item.isPowerOn && item.nextEventTime.isNotEmpty() ->
                activity.getString(R.string.drawer_row_on_until_fmt, item.nextEventTime)
            item.isPowerOn ->
                activity.getString(R.string.drawer_row_on_all_day)
            !item.isPowerOn && item.nextEventTime.isNotEmpty() ->
                activity.getString(R.string.drawer_row_off_until_fmt, item.nextEventTime)
            else ->
                activity.getString(R.string.drawer_row_off_now)
        }
    }

    /** Показывает компактное окно расписания на сегодня и завтра для выбранной очереди из панели. */
    private fun showQuickViewDialog(item: PowerStatusData) {
        val palette = AppTheme.getPalette(activity)
        val density = activity.resources.displayMetrics.density
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_queue_quick_view)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        }

        val tvQueue = dialog.findViewById<TextView>(R.id.tv_qv_queue)
        val tvBadge = dialog.findViewById<TextView>(R.id.tv_qv_badge)
        val tvNextEvent = dialog.findViewById<TextView>(R.id.tv_qv_next_event)
        val tvSensor = dialog.findViewById<TextView>(R.id.tv_qv_sensor)
        val tvAlert = dialog.findViewById<TextView>(R.id.tv_qv_alert)
        val tvTodayOff = dialog.findViewById<TextView>(R.id.tv_qv_today_off)
        val llToday = dialog.findViewById<LinearLayout>(R.id.ll_qv_today_intervals)
        val tvTodayEmpty = dialog.findViewById<TextView>(R.id.tv_qv_today_empty)
        val tvTomOff = dialog.findViewById<TextView>(R.id.tv_qv_tomorrow_off)
        val llTomorrow = dialog.findViewById<LinearLayout>(R.id.ll_qv_tomorrow_intervals)
        val tvTomEmpty = dialog.findViewById<TextView>(R.id.tv_qv_tomorrow_empty)
        val btnClose = dialog.findViewById<MaterialButton>(R.id.btn_qv_close)

        tvQueue.text = activity.getString(R.string.quick_view_queue_fmt, item.queue)
        val statusAccent = if (item.isPowerOn) palette.powerOnAccent else palette.powerOffAccent
        tvBadge.text = "● ${activity.getString(if (item.isPowerOn) R.string.power_on else R.string.power_off)}"
        tvBadge.setTextColor(statusAccent)
        tvBadge.background = AppTheme.makeRoundedDrawable(
            fillColor = AppTheme.withAlpha(statusAccent, 0x26),
            strokeColor = AppTheme.withAlpha(statusAccent, 0x55),
            cornerDp = 10f,
            strokeDp = 1f,
            density = density
        )

        if (item.nextEventText.isNotEmpty()) {
            tvNextEvent.visibility = View.VISIBLE
            tvNextEvent.text = item.nextEventText
        } else {
            tvNextEvent.visibility = View.GONE
        }

        if (item.hasSensor || item.isSensorConfigured) {
            tvSensor.visibility = View.VISIBLE
            tvSensor.text = item.sensorText
            tvSensor.setTextColor(if (item.sensorPower == false) palette.powerOffAccent else palette.powerOnAccent)
        } else {
            tvSensor.visibility = View.GONE
        }

        val alertMsg = listOf(item.emergencyText, item.urgentNote)
            .map { it.replace(Regex("<[^>]*>"), "").trim() }
            .firstOrNull { it.isNotEmpty() }
        if (!alertMsg.isNullOrEmpty()) {
            tvAlert.visibility = View.VISIBLE
            tvAlert.text = alertMsg
        } else {
            tvAlert.visibility = View.GONE
        }

        val nowMin = PowerRepository.hmToMinutes(item.nowTime)
        renderQuickIntervals(llToday, tvTodayEmpty, tvTodayOff, item.scheduleToday, nowMin)
        renderQuickIntervals(llTomorrow, tvTomEmpty, tvTomOff, item.scheduleTomorrow, null)

        btnClose.backgroundTintList = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        btnClose.setTextColor(palette.powerOnPrimaryText)
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
    }

    private fun renderQuickIntervals(
        container: LinearLayout,
        emptyView: TextView,
        totalOffView: TextView,
        intervals: List<String>,
        nowMinutes: Int?
    ) {
        container.removeAllViews()
        if (intervals.isEmpty()) {
            container.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            totalOffView.text = ""
            return
        }

        container.visibility = View.VISIBLE
        emptyView.visibility = View.GONE
        val offDur = PowerRepository.formatDuration(activity, PowerRepository.totalOffMinutes(intervals))
        totalOffView.text = activity.getString(R.string.without_power_fmt, offDur)

        val density = activity.resources.displayMetrics.density
        val passedColor = Color.parseColor("#2DD4BF")
        val pendingColor = Color.parseColor("#F87171")

        intervals.forEach { iv ->
            val parts = iv.split("-")
            val isPassed = if (nowMinutes != null && parts.size == 2) {
                var endMin = PowerRepository.hmToMinutes(parts[1]) ?: -1
                if (endMin == 0) endMin = 1440
                endMin in 1..nowMinutes
            } else {
                false
            }
            val dotColor = if (isPassed) passedColor else pendingColor
            val prefix = if (isPassed) "✓ " else "● "
            val span = SpannableStringBuilder().apply {
                append(prefix)
                setSpan(ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(iv.replace("-", " – "))
            }
            val tv = TextView(activity).apply {
                text = span
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (isPassed) Color.parseColor("#99FFFFFF") else Color.WHITE)
                setPadding(0, (3 * density).toInt(), 0, (3 * density).toInt())
            }
            container.addView(tv)
        }
    }
}
