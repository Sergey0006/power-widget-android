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

/** Общий рендерер для цветных виджетов (ColorPowerWidgetProvider и StripPowerWidgetProvider). */
internal fun buildColorViews(
    context: Context,
    ctx: Context,
    providerClass: Class<*>,
    appWidgetId: Int,
    queue: String,
    options: Bundle,
    status: PowerStatusData?,
    showTimer: Boolean,
    showSensor: Boolean,
    showTimeline: Boolean,
    alphaInt: Int,
    preferStripWhenShort: Boolean,
    defaultW: Int,
    defaultH: Int,
    requestOffset: Int,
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
        isColor = true,
        preferStripWhenShort = preferStripWhenShort,
        defaultW = defaultW,
        defaultH = defaultH
    )

    val layoutId = when (plan.tier) {
        WidgetTier.STRIP -> R.layout.widget_power_strip
        WidgetTier.SMALL -> R.layout.widget_power_color_small
        WidgetTier.MEDIUM -> R.layout.widget_power_color
        WidgetTier.LARGE, WidgetTier.FULLSCREEN -> R.layout.widget_power_color_large
    }

    val views = RemoteViews(context.packageName, layoutId)
    views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

    val openAppIntent = Intent(context, MainActivity::class.java)
    val openAppPendingIntent = PendingIntent.getActivity(
        context,
        appWidgetId + requestOffset,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

    val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
    }
    val configPendingIntent = PendingIntent.getActivity(
        context,
        appWidgetId + requestOffset + 4000,
        configIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    views.setOnClickPendingIntent(R.id.widget_queue_title, configPendingIntent)

    if (layoutId != R.layout.widget_power_color_small) {
        val refreshIntent = Intent(context, providerClass).apply {
            action = PowerWidgetProvider.ACTION_REFRESH
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context,
            appWidgetId + requestOffset + 1000,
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
        if (layoutId == R.layout.widget_power_strip) {
            StripPowerWidgetProvider.bindStripViews(ctx, views, plan, status, showTimer, showSensor, alphaInt)
            if (showUpdatingLabel && plan.widthDp >= 250) {
                views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_updating))
                views.setViewVisibility(R.id.widget_updated_at, View.VISIBLE)
            }
        } else {
            ColorPowerWidgetProvider.bindExpandedOrSmallColorViews(
                ctx = ctx,
                views = views,
                layoutId = layoutId,
                plan = plan,
                status = status,
                showTimer = showTimer,
                showSensor = showSensor,
                showTimeline = showTimeline,
                alphaInt = alphaInt
            )
            if (showUpdatingLabel && layoutId != R.layout.widget_power_color_small) {
                views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_updating))
            }
        }
    } else {
        val queueLabel = if (layoutId == R.layout.widget_power_strip) {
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
            R.layout.widget_power_strip -> {
                views.setViewVisibility(R.id.widget_status_icon, View.GONE)
                views.setViewVisibility(R.id.widget_sensor_badge, View.GONE)
            }
            R.layout.widget_power_color -> {
                views.setViewVisibility(R.id.widget_status_icon, View.GONE)
                views.setViewVisibility(R.id.widget_progress, View.GONE)
                views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
            }
            R.layout.widget_power_color_large -> {
                views.setViewVisibility(R.id.widget_status_icon, View.GONE)
                views.setViewVisibility(R.id.widget_progress, View.GONE)
                views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
                views.setViewVisibility(R.id.widget_balance_line, View.GONE)
                views.setViewVisibility(R.id.widget_tomorrow_layout, View.GONE)
            }
        }
    }
    return views
}

/**
 * Провайдер цветного виджета (карточка в стиле главного экрана приложения:
 * зелёный градиент при наличии света, красный при отключении).
 * Поддерживает плавное масштабирование от полоски 5×1 до полноэкранной панели.
 */
class ColorPowerWidgetProvider : AppWidgetProvider() {

    companion object {
        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            ColorPowerWidgetProvider().updateAppWidget(context, appWidgetManager, appWidgetId)
        }

        /** Заполняет Small, Medium, Large и Fullscreen макеты цветного виджета с учётом бюджета высоты и ширины. */
        fun bindExpandedOrSmallColorViews(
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
            val isSmall = (layoutId == R.layout.widget_power_color_small)
            val isLarge = (layoutId == R.layout.widget_power_color_large)

            val padPx = WidgetLayoutHelper.dpToPx(ctx, plan.paddingDp)
            views.setViewPadding(R.id.widget_content, padPx, padPx, padPx, padPx)

            val queueLabel = if (plan.shortQueueTitle) {
                "⚡️ ${ctx.getString(R.string.queue_short_fmt, status.queue)}"
            } else {
                "⚡️ ${ctx.getString(R.string.queue_fmt, status.queue)}"
            }
            views.setTextViewText(R.id.widget_queue_title, queueLabel)

            views.setImageViewResource(
                R.id.widget_background,
                if (status.isPowerOn) R.drawable.bg_hero_on else R.drawable.bg_hero_off
            )
            views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

            if (isSmall) {
                val title = ctx.getString(if (status.isPowerOn) R.string.power_on_title else R.string.power_off_title)
                views.setTextViewText(
                    R.id.widget_status_text,
                    if (status.isPowerOn) "💡 $title" else "🕯️ $title"
                )
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 11f, scale, 9f, 14f)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 14.5f, scale, 11f, 18f)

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

            // Шапка (Medium / Large / Fullscreen)
            val timeLabel = if (status.isFromCache) {
                ctx.getString(R.string.widget_offline_fmt, status.nowTime)
            } else {
                status.nowTime
            }
            views.setTextViewText(R.id.widget_updated_at, timeLabel)

            val title = ctx.getString(if (status.isPowerOn) R.string.power_on_title else R.string.power_off_title)
            if (plan.hideHeroIcon) {
                views.setViewVisibility(R.id.widget_status_icon, View.GONE)
                views.setTextViewText(
                    R.id.widget_status_text,
                    if (status.isPowerOn) "💡 $title" else "🕯️ $title"
                )
            } else {
                views.setViewVisibility(R.id.widget_status_icon, View.VISIBLE)
                views.setTextViewText(R.id.widget_status_icon, if (status.isPowerOn) "💡" else "🕯️")
                views.setTextViewText(R.id.widget_status_text, title)
            }

            if (isLarge) {
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 13f, scale, 10.5f, 19f)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_updated_at, 11f, scale, 9.5f, 16f)
                if (!plan.hideHeroIcon) {
                    WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_icon, 22f, scale, 16f, 34f)
                }
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 20f, scale, 15f, 32f)
            } else {
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 12.5f, scale, 10f, 15f)
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_updated_at, 11f, scale, 9f, 12.5f)
                if (!plan.hideHeroIcon) {
                    WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_icon, 20f, scale, 15f, 22f)
                }
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 18.5f, scale, 14f, 20f)
            }

            // Таймер или экстренная тревога
            val nextStr = if (status.isEmergency || (showTimer && status.nextEventText.isNotEmpty())) {
                WidgetLayoutHelper.formatCompactNextEvent(ctx, status, ultraCompact = plan.ultraCompactTimer)
            } else {
                ""
            }
            if (nextStr.isNotEmpty()) {
                views.setTextViewText(R.id.widget_next_event, nextStr)
                views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
                WidgetLayoutHelper.setScaledSp(
                    views,
                    R.id.widget_next_event,
                    if (isLarge) 12f else 11.5f,
                    scale,
                    9.5f,
                    if (isLarge) 18f else 13f
                )
            } else {
                views.setViewVisibility(R.id.widget_next_event, View.GONE)
            }

            // Прогресс-бар текущего интервала
            val scheduleList = status.scheduleToday
            val progress = PowerRepository.segmentProgress(scheduleList, status.nowTime)
            if (progress != null) {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setProgressBar(R.id.widget_progress, 1000, (progress * 1000).toInt(), false)
            } else {
                views.setViewVisibility(R.id.widget_progress, View.GONE)
            }

            // Датчик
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

            // График на сегодня
            if (isLarge) {
                views.setTextViewText(R.id.widget_timeline_title, ctx.getString(R.string.widget_timeline_title))
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_timeline_title, 11f, scale, 9.5f, 16.5f)
            }
            if (showTimeline && scheduleList.isNotEmpty()) {
                val timelineStr = WidgetLayoutHelper.formatTimelineForPlan(scheduleList, plan)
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

            // Расширенные блоки на большом / полноэкранном виджете (баланс суток + график на завтра)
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
        val views = buildColorViews(
            context = context,
            ctx = ctx,
            providerClass = ColorPowerWidgetProvider::class.java,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            preferStripWhenShort = false,
            defaultW = 260,
            defaultH = 120,
            requestOffset = 1000,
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
        if (intent.action == PowerWidgetProvider.ACTION_REFRESH) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, ColorPowerWidgetProvider::class.java)
            val allIds = appWidgetManager.getAppWidgetIds(thisWidget)
            if (allIds.isEmpty()) return
            val pendingResult = goAsync()
            updateWidgetsBatch(context, appWidgetManager, allIds, pendingResult)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val editor = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (id in appWidgetIds) {
            editor.remove("${PowerWidgetProvider.KEY_QUEUE}_$id")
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
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val queue = prefs.getString(
            "${PowerWidgetProvider.KEY_QUEUE}_$appWidgetId",
            prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE)
                ?: PowerWidgetProvider.DEFAULT_QUEUE
        ) ?: PowerWidgetProvider.DEFAULT_QUEUE
        val showSensor = prefs.getBoolean(
            "widget_show_sensor_$appWidgetId",
            prefs.getBoolean("widget_show_sensor_global", true)
        )
        val showTimer = prefs.getBoolean(
            "widget_show_timer_$appWidgetId",
            prefs.getBoolean("widget_show_timer_global", true)
        )
        val showTimeline = prefs.getBoolean(
            "widget_show_timeline_$appWidgetId",
            prefs.getBoolean("widget_show_timeline_global", true)
        )
        val transparency = prefs.getInt(
            "widget_transparency_$appWidgetId",
            prefs.getInt(PowerWidgetProvider.KEY_WIDGET_TRANSPARENCY, PowerWidgetProvider.DEFAULT_WIDGET_TRANSPARENCY)
        ).coerceIn(0, 100)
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
     * Обновляет все цветные виджеты одним фоновым запросом (снимок all_queues),
     * чтобы не создавать шторм запросов и уложиться в лимит BroadcastReceiver.goAsync() (~10 с).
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
            val initialViews = buildColorViews(
                context = context,
                ctx = ctx,
                providerClass = ColorPowerWidgetProvider::class.java,
                appWidgetId = snap.appWidgetId,
                queue = snap.queue,
                options = snap.options,
                status = snap.cached,
                showTimer = snap.showTimer,
                showSensor = snap.showSensor,
                showTimeline = snap.showTimeline,
                alphaInt = snap.alphaInt,
                preferStripWhenShort = false,
                defaultW = 260,
                defaultH = 120,
                requestOffset = 1000,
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
                    val updatedViews = buildColorViews(
                        context = context,
                        ctx = ctx,
                        providerClass = ColorPowerWidgetProvider::class.java,
                        appWidgetId = snap.appWidgetId,
                        queue = snap.queue,
                        options = snap.options,
                        status = status,
                        showTimer = snap.showTimer,
                        showSensor = snap.showSensor,
                        showTimeline = snap.showTimeline,
                        alphaInt = snap.alphaInt,
                        preferStripWhenShort = false,
                        defaultW = 260,
                        defaultH = 120,
                        requestOffset = 1000,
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
        val initialViews = buildColorViews(
            context = context,
            ctx = ctx,
            providerClass = ColorPowerWidgetProvider::class.java,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            preferStripWhenShort = false,
            defaultW = 260,
            defaultH = 120,
            requestOffset = 1000,
            showUpdatingLabel = true
        )
        appWidgetManager.updateAppWidget(snap.appWidgetId, initialViews)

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
                val updatedViews = buildColorViews(
                    context = context,
                    ctx = ctx,
                    providerClass = ColorPowerWidgetProvider::class.java,
                    appWidgetId = snap.appWidgetId,
                    queue = snap.queue,
                    options = snap.options,
                    status = status,
                    showTimer = snap.showTimer,
                    showSensor = snap.showSensor,
                    showTimeline = snap.showTimeline,
                    alphaInt = snap.alphaInt,
                    preferStripWhenShort = false,
                    defaultW = 260,
                    defaultH = 120,
                    requestOffset = 1000,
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
}
