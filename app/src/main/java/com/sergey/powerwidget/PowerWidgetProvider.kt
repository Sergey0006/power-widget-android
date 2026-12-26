package com.sergey.powerwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Провайдер тёмного виджета отключений света на рабочем столе Android.
 * Поддерживает адаптивные размеры от полоски 5×1 до полноэкранного табло,
 * кастомизацию и повторную настройку по клику на заголовок.
 */
class PowerWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH = "com.sergey.powerwidget.ACTION_REFRESH"
        const val PREFS_NAME = "power_widget_prefs"
        const val KEY_QUEUE = "selected_queue"
        const val KEY_WIDGET_TRANSPARENCY = "widget_transparency"
        const val DEFAULT_WIDGET_TRANSPARENCY = 0
        const val DEFAULT_QUEUE = "2.1"

        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            PowerWidgetProvider().updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        updateWidgetsBatch(context, appWidgetManager, appWidgetIds, pendingResult)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val ctx = LocaleHelper.wrap(context)
        val snap = readWidgetConfigSnapshot(context, ctx, appWidgetManager, appWidgetId, overrideOptions = newOptions)
        val views = buildDarkViews(
            context = context,
            ctx = ctx,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            showUpdatingLabel = (snap.cached == null)
        )
        appWidgetManager.updateAppWidget(snap.appWidgetId, views)
        if (snap.cached == null) {
            val pendingResult = goAsync()
            updateAppWidget(
                context = context.applicationContext,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                pendingResult = pendingResult,
                overrideOptions = newOptions
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, PowerWidgetProvider::class.java)
            val allIds = appWidgetManager.getAppWidgetIds(thisWidget)
            if (allIds.isEmpty()) return
            val pendingResult = goAsync()
            updateWidgetsBatch(context, appWidgetManager, allIds, pendingResult)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (id in appWidgetIds) {
            editor.remove("${KEY_QUEUE}_$id")
                .remove("widget_show_sensor_$id")
                .remove("widget_show_timer_$id")
                .remove("widget_show_timeline_$id")
                .remove("widget_transparency_$id")
        }
        editor.apply()
    }

    private data class WidgetConfigSnapshot(
        val appWidgetId: Int,
        val queue: String,
        val showSensor: Boolean,
        val showTimer: Boolean,
        val showTimeline: Boolean,
        val alphaInt: Int,
        val options: Bundle,
        val cached: PowerStatusData?
    )

    private fun readWidgetConfigSnapshot(
        context: Context,
        ctx: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        overrideOptions: Bundle? = null
    ): WidgetConfigSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val queue = prefs.getString("${KEY_QUEUE}_$appWidgetId",
            prefs.getString(KEY_QUEUE, DEFAULT_QUEUE) ?: DEFAULT_QUEUE) ?: DEFAULT_QUEUE
        val showSensor = prefs.getBoolean("widget_show_sensor_$appWidgetId",
            prefs.getBoolean("widget_show_sensor_global", true))
        val showTimer = prefs.getBoolean("widget_show_timer_$appWidgetId",
            prefs.getBoolean("widget_show_timer_global", true))
        val showTimeline = prefs.getBoolean("widget_show_timeline_$appWidgetId",
            prefs.getBoolean("widget_show_timeline_global", true))
        val transparency = prefs.getInt("widget_transparency_$appWidgetId",
            prefs.getInt(KEY_WIDGET_TRANSPARENCY, DEFAULT_WIDGET_TRANSPARENCY)).coerceIn(0, 100)
        val options = overrideOptions ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
        val alphaInt = (255 * (100 - transparency)) / 100
        val cached = PowerRepository.getCachedStatus(ctx, queue)
        return WidgetConfigSnapshot(
            appWidgetId = appWidgetId,
            queue = queue,
            showSensor = showSensor,
            showTimer = showTimer,
            showTimeline = showTimeline,
            alphaInt = alphaInt,
            options = options,
            cached = cached
        )
    }

    /**
     * Обновляет все виджеты этого типа одним фоновым запросом (снимок all_queues),
     * чтобы не создавать шторм запросов и гарантированно уложиться в лимит BroadcastReceiver.goAsync() (~10 с).
     */
    private fun updateWidgetsBatch(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        pendingResult: BroadcastReceiver.PendingResult
    ) {
        val ctx = LocaleHelper.wrap(context)
        val snapshots = appWidgetIds.map { id ->
            val snap = readWidgetConfigSnapshot(context, ctx, appWidgetManager, id)
            val initialViews = buildDarkViews(
                context = context,
                ctx = ctx,
                appWidgetId = snap.appWidgetId,
                queue = snap.queue,
                options = snap.options,
                status = snap.cached,
                showTimer = snap.showTimer,
                showSensor = snap.showSensor,
                showTimeline = snap.showTimeline,
                alphaInt = snap.alphaInt,
                showUpdatingLabel = true
            )
            appWidgetManager.updateAppWidget(snap.appWidgetId, initialViews)
            snap
        }

        val primaryWidgetQueue = snapshots.first().queue
        thread {
            try {
                val freshShared = PowerRepository.getFreshOnlineFromCache(ctx, primaryWidgetQueue, maxAgeMs = 20_000L)
                val fetchedOnline = if (freshShared == null) {
                    PowerRepository.fetchStatus(
                        context = ctx,
                        queue = primaryWidgetQueue,
                        maxAttempts = 1,
                        connectTimeoutMs = 3500,
                        readTimeoutMs = 4000
                    ).status
                } else {
                    null
                }
                if (fetchedOnline != null) {
                    PowerNotificationManager.handleAllFavoritesUpdate(ctx, allowNotify = true)
                    NotificationScheduler.scheduleReminders(ctx)
                }
                for (snap in snapshots) {
                    val status = PowerRepository.getFreshOnlineFromCache(ctx, snap.queue, maxAgeMs = 30_000L)
                        ?: PowerRepository.getCachedStatus(ctx, snap.queue)
                        ?: snap.cached
                    val updatedViews = buildDarkViews(
                        context = context,
                        ctx = ctx,
                        appWidgetId = snap.appWidgetId,
                        queue = snap.queue,
                        options = snap.options,
                        status = status,
                        showTimer = snap.showTimer,
                        showSensor = snap.showSensor,
                        showTimeline = snap.showTimeline,
                        alphaInt = snap.alphaInt,
                        showNetworkError = (status == null)
                    )
                    appWidgetManager.updateAppWidget(snap.appWidgetId, updatedViews)
                }
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun updateAppWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        pendingResult: BroadcastReceiver.PendingResult? = null,
        remaining: AtomicInteger? = null,
        overrideOptions: Bundle? = null
    ) {
        val ctx = LocaleHelper.wrap(context)
        val snap = readWidgetConfigSnapshot(context, ctx, appWidgetManager, appWidgetId, overrideOptions)
        val initialViews = buildDarkViews(
            context = context,
            ctx = ctx,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            showUpdatingLabel = true
        )
        appWidgetManager.updateAppWidget(snap.appWidgetId, initialViews)

        // Одиночный фоновый запрос с жёсткими таймаутами, чтобы не подвесить виджет и не поймать ANR
        thread {
            try {
                val freshShared = PowerRepository.getFreshOnlineFromCache(ctx, snap.queue, maxAgeMs = 20_000L)
                val outcome = if (freshShared != null) {
                    FetchOutcome(status = freshShared)
                } else {
                    PowerRepository.fetchStatus(
                        context = ctx,
                        queue = snap.queue,
                        maxAttempts = 1,
                        connectTimeoutMs = 3500,
                        readTimeoutMs = 4000
                    )
                }
                if (outcome.status != null && freshShared == null) {
                    PowerNotificationManager.handleAllFavoritesUpdate(ctx, allowNotify = true)
                    NotificationScheduler.scheduleReminders(ctx)
                }
                val status = outcome.status ?: snap.cached
                val updatedViews = buildDarkViews(
                    context = context,
                    ctx = ctx,
                    appWidgetId = snap.appWidgetId,
                    queue = snap.queue,
                    options = snap.options,
                    status = status,
                    showTimer = snap.showTimer,
                    showSensor = snap.showSensor,
                    showTimeline = snap.showTimeline,
                    alphaInt = snap.alphaInt,
                    showNetworkError = (status == null)
                )
                appWidgetManager.updateAppWidget(snap.appWidgetId, updatedViews)
            } finally {
                if (pendingResult != null && (remaining == null || remaining.decrementAndGet() <= 0)) {
                    try {
                        pendingResult.finish()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun buildDarkViews(
        context: Context,
        ctx: Context,
        appWidgetId: Int,
        queue: String,
        options: Bundle,
        status: PowerStatusData?,
        showTimer: Boolean,
        showSensor: Boolean,
        showTimeline: Boolean,
        alphaInt: Int,
        showUpdatingLabel: Boolean = false,
        showNetworkError: Boolean = false
    ): RemoteViews {
        val plan = WidgetLayoutHelper.buildPlan(
            context = context,
            options = options,
            status = status,
            showSensor = showSensor,
            showTimer = showTimer,
            showTimeline = showTimeline,
            isColor = false,
            preferStripWhenShort = false,
            defaultW = 260,
            defaultH = 120
        )

        val layoutId = when (plan.tier) {
            WidgetTier.STRIP -> R.layout.widget_power_strip_dark
            WidgetTier.SMALL -> R.layout.widget_power_small
            WidgetTier.MEDIUM -> R.layout.widget_power
            WidgetTier.LARGE, WidgetTier.FULLSCREEN -> R.layout.widget_power_large
        }

        val views = RemoteViews(context.packageName, layoutId)
        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

        val openAppIntent = Intent(context, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

        val configIntent = Intent(context, WidgetConfigActivity::class.java)
        configIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        val configPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId + 5000,
            configIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_queue_title, configPendingIntent)

        if (layoutId != R.layout.widget_power_small) {
            val refreshIntent = Intent(context, PowerWidgetProvider::class.java)
            refreshIntent.action = ACTION_REFRESH
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)
            if (showUpdatingLabel) {
                views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_updating))
            } else if (showNetworkError) {
                views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_network_error))
            }
        }

        if (status != null) {
            applyStatusToViews(ctx, views, layoutId, plan, status, showTimer, showSensor, showTimeline, alphaInt)
            if (showUpdatingLabel && layoutId != R.layout.widget_power_small) {
                views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_updating))
            }
        } else {
            val queueLabel = if (layoutId == R.layout.widget_power_strip_dark) {
                queue
            } else if (plan.shortQueueTitle) {
                "⚡️ ${ctx.getString(R.string.queue_short_fmt, queue)}"
            } else {
                "⚡️ ${ctx.getString(R.string.queue_fmt, queue)}"
            }
            views.setTextViewText(R.id.widget_queue_title, queueLabel)
            val emptyText = ctx.getString(if (showUpdatingLabel) R.string.widget_updating else R.string.widget_network_error)
            views.setTextViewText(R.id.widget_status_text, emptyText)
            views.setViewVisibility(R.id.widget_next_event, View.GONE)
            when (layoutId) {
                R.layout.widget_power_strip_dark -> {
                    views.setViewVisibility(R.id.widget_sensor_badge, View.GONE)
                }
                R.layout.widget_power -> {
                    views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                    views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
                }
                R.layout.widget_power_large -> {
                    views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                    views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
                    views.setViewVisibility(R.id.widget_balance_line, View.GONE)
                    views.setViewVisibility(R.id.widget_tomorrow_layout, View.GONE)
                }
            }
        }

        return views
    }

    private fun applyStatusToViews(
        ctx: Context,
        views: RemoteViews,
        layoutId: Int,
        plan: WidgetLayoutPlan,
        status: PowerStatusData,
        showTimer: Boolean,
        showSensor: Boolean,
        showTimeline: Boolean,
        alphaInt: Int
    ) {
        val scale = plan.scale
        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

        if (layoutId == R.layout.widget_power_strip_dark) {
            val hPad = WidgetLayoutHelper.dpToPx(ctx, plan.paddingDp)
            val vPad = WidgetLayoutHelper.dpToPx(ctx, (4f * scale).coerceIn(2f, 8f))
            views.setViewPadding(R.id.widget_content, hPad, vPad, hPad, vPad)

            views.setImageViewResource(
                R.id.widget_badge_bg,
                if (status.isPowerOn) R.drawable.bg_badge_on else R.drawable.bg_badge_off
            )
            views.setTextViewText(R.id.widget_queue_title, status.queue)
            views.setTextViewText(
                R.id.widget_status_text,
                if (status.isPowerOn) "🟢 ${ctx.getString(R.string.power_on)}" else "🔴 ${ctx.getString(R.string.power_off)}"
            )

            WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 12f, scale, 10f, 15f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 13f, scale, 10.5f, 17f)

            if (showSensor && status.hasSensor) {
                views.setTextViewText(
                    R.id.widget_sensor_badge,
                    if (status.sensorPower == true) "📡🟢" else if (status.sensorPower == false) "📡🔴" else "📡"
                )
                views.setViewVisibility(R.id.widget_sensor_badge, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_sensor_badge, 11f, scale, 9f, 14f)
            } else {
                views.setViewVisibility(R.id.widget_sensor_badge, View.GONE)
            }

            val eventStr = if (status.isEmergency || (showTimer && status.nextEventText.isNotEmpty())) {
                WidgetLayoutHelper.formatCompactNextEvent(ctx, status, ultraCompact = true)
            } else {
                ""
            }
            if (eventStr.isNotEmpty()) {
                views.setTextViewText(R.id.widget_next_event, eventStr)
                views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_next_event, 11f, scale, 9f, 14.5f)
            } else {
                views.setViewVisibility(R.id.widget_next_event, View.GONE)
            }

            if (plan.widthDp >= 250) {
                val timeLabel = if (status.isFromCache) {
                    ctx.getString(R.string.widget_offline_fmt, status.nowTime)
                } else {
                    status.nowTime
                }
                views.setTextViewText(R.id.widget_updated_at, timeLabel)
                views.setViewVisibility(R.id.widget_updated_at, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_updated_at, 10.5f, scale, 9f, 13f)
            } else {
                views.setViewVisibility(R.id.widget_updated_at, View.GONE)
            }
            return
        }

        val isSmall = (layoutId == R.layout.widget_power_small)
        val isLarge = (layoutId == R.layout.widget_power_large)

        val padPx = WidgetLayoutHelper.dpToPx(ctx, plan.paddingDp)
        views.setViewPadding(R.id.widget_content, padPx, padPx, padPx, padPx)

        val queueLabel = if (plan.shortQueueTitle) {
            "⚡️ ${ctx.getString(R.string.queue_short_fmt, status.queue)}"
        } else {
            "⚡️ ${ctx.getString(R.string.queue_fmt, status.queue)}"
        }
        views.setTextViewText(R.id.widget_queue_title, queueLabel)

        if (status.isPowerOn) {
            views.setTextViewText(R.id.widget_status_text, "🟢 ${ctx.getString(R.string.power_on)}")
            views.setImageViewResource(R.id.widget_badge_bg, R.drawable.bg_badge_on)
        } else {
            views.setTextViewText(R.id.widget_status_text, "🔴 ${ctx.getString(R.string.power_off)}")
            views.setImageViewResource(R.id.widget_badge_bg, R.drawable.bg_badge_off)
        }

        if (isSmall) {
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 11f, scale, 9f, 14f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 13f, scale, 10.5f, 17f)
            val compactEvent = if (status.isEmergency || (showTimer && status.nextEventText.isNotEmpty())) {
                WidgetLayoutHelper.formatCompactNextEvent(ctx, status, ultraCompact = true)
            } else {
                ""
            }
            if (compactEvent.isNotEmpty()) {
                views.setTextViewText(R.id.widget_next_event, compactEvent)
                views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_next_event, 11f, scale, 9f, 13.5f)
            } else {
                views.setViewVisibility(R.id.widget_next_event, View.GONE)
            }
            return
        }

        val timeLabel = if (status.isFromCache) {
            ctx.getString(R.string.widget_offline_fmt, status.nowTime)
        } else {
            status.nowTime
        }
        views.setTextViewText(R.id.widget_updated_at, timeLabel)

        if (isLarge) {
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 13.5f, scale, 10.5f, 19f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_updated_at, 11f, scale, 9.5f, 16f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 16f, scale, 12.5f, 26f)
        } else {
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 13.5f, scale, 10.5f, 15.5f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_updated_at, 11f, scale, 9f, 12.5f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 15.5f, scale, 12f, 18f)
        }

        val nextEventStr = if (status.isEmergency || (showTimer && status.nextEventText.isNotEmpty())) {
            WidgetLayoutHelper.formatCompactNextEvent(ctx, status, ultraCompact = plan.ultraCompactTimer)
        } else {
            ""
        }
        if (nextEventStr.isNotEmpty()) {
            views.setTextViewText(R.id.widget_next_event, nextEventStr)
            views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
            WidgetLayoutHelper.setScaledSp(
                views,
                R.id.widget_next_event,
                12f,
                scale,
                9.5f,
                if (isLarge) 17.5f else 13f
            )
        } else {
            views.setViewVisibility(R.id.widget_next_event, View.GONE)
        }

        if (showSensor && status.hasSensor && status.widgetSensorText.isNotEmpty()) {
            views.setTextViewText(R.id.widget_sensor_line, status.widgetSensorText)
            views.setViewVisibility(R.id.widget_sensor_line, View.VISIBLE)
            WidgetLayoutHelper.setScaledSp(
                views,
                R.id.widget_sensor_line,
                11f,
                scale,
                9f,
                if (isLarge) 16.5f else 12f
            )
        } else {
            views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
        }

        if (isLarge) {
            views.setTextViewText(R.id.widget_timeline_title, ctx.getString(R.string.widget_timeline_title))
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_timeline_title, 11f, scale, 9.5f, 16.5f)
        }
        if (showTimeline && status.scheduleToday.isNotEmpty()) {
            val timelineStr = WidgetLayoutHelper.formatTimelineForPlan(status.scheduleToday, plan)
            views.setTextViewText(R.id.widget_timeline_text, timelineStr)
            views.setViewVisibility(R.id.widget_timeline_layout, View.VISIBLE)
            WidgetLayoutHelper.setScaledSp(
                views,
                R.id.widget_timeline_text,
                11f,
                scale,
                9f,
                if (isLarge) 16.5f else 12f
            )
        } else {
            views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
        }

        if (isLarge) {
            val balanceStr = if (plan.showBalance) WidgetLayoutHelper.formatDayBalanceLine(ctx, status) else ""
            if (balanceStr.isNotEmpty()) {
                views.setTextViewText(R.id.widget_balance_line, balanceStr)
                views.setViewVisibility(R.id.widget_balance_line, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_balance_line, 11f, scale, 9.5f, 16.5f)
            } else {
                views.setViewVisibility(R.id.widget_balance_line, View.GONE)
            }

            if (plan.showTomorrow && status.scheduleTomorrow.isNotEmpty()) {
                views.setTextViewText(R.id.widget_tomorrow_title, ctx.getString(R.string.widget_tomorrow_title))
                views.setTextViewText(
                    R.id.widget_tomorrow_text,
                    WidgetLayoutHelper.formatTimelineForPlan(status.scheduleTomorrow, plan)
                )
                views.setViewVisibility(R.id.widget_tomorrow_layout, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_tomorrow_title, 11f, scale, 9.5f, 16.5f)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_tomorrow_text, 11f, scale, 9.5f, 16.5f)
            } else {
                views.setViewVisibility(R.id.widget_tomorrow_layout, View.GONE)
            }
        }
    }
}
