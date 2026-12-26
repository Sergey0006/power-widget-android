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
 * Провайдер компактного горизонтального виджета-полоски (5×1).
 * При растяжении по вертикали превращается в адаптивную цветную карточку.
 */
class StripPowerWidgetProvider : AppWidgetProvider() {

    companion object {
        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            StripPowerWidgetProvider().updateAppWidget(context, appWidgetManager, appWidgetId)
        }

        /** Заполняет горизонтальный макет-полоску (используется и полоской, и цветным виджетом при сжатии). */
        fun bindStripViews(
            ctx: Context,
            views: RemoteViews,
            plan: WidgetLayoutPlan,
            status: PowerStatusData,
            showTimer: Boolean,
            showSensor: Boolean,
            alphaInt: Int
        ) {
            views.setImageViewResource(
                R.id.widget_background,
                if (status.isPowerOn) R.drawable.bg_hero_on else R.drawable.bg_hero_off
            )
            views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

            val scale = plan.scale
            val hPad = WidgetLayoutHelper.dpToPx(ctx, plan.paddingDp)
            val vPad = WidgetLayoutHelper.dpToPx(ctx, (4f * scale).coerceIn(2f, 8f))
            views.setViewPadding(R.id.widget_content, hPad, vPad, hPad, vPad)

            if (plan.hideHeroIcon) {
                views.setViewVisibility(R.id.widget_status_icon, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_status_icon, View.VISIBLE)
                views.setTextViewText(R.id.widget_status_icon, if (status.isPowerOn) "💡" else "🕯️")
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_icon, 16f, scale, 12f, 20f)
            }

            views.setTextViewText(R.id.widget_queue_title, status.queue)
            val title = ctx.getString(if (status.isPowerOn) R.string.power_on_title else R.string.power_off_title)
            views.setTextViewText(
                R.id.widget_status_text,
                if (plan.hideHeroIcon) (if (status.isPowerOn) "💡 $title" else "🕯️ $title") else title
            )

            WidgetLayoutHelper.setScaledSp(views, R.id.widget_queue_title, 12f, scale, 10f, 15f)
            WidgetLayoutHelper.setScaledSp(views, R.id.widget_status_text, 14f, scale, 11f, 18f)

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
                WidgetLayoutHelper.setScaledSp(views, R.id.widget_next_event, 11.5f, scale, 9.5f, 15f)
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
            providerClass = StripPowerWidgetProvider::class.java,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            preferStripWhenShort = true,
            defaultW = 320,
            defaultH = 56,
            requestOffset = 3000,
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
            val thisWidget = ComponentName(context, StripPowerWidgetProvider::class.java)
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
     * Обновляет все полоски-виджеты одним фоновым запросом (снимок all_queues),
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
                providerClass = StripPowerWidgetProvider::class.java,
                appWidgetId = snap.appWidgetId,
                queue = snap.queue,
                options = snap.options,
                status = snap.cached,
                showTimer = snap.showTimer,
                showSensor = snap.showSensor,
                showTimeline = snap.showTimeline,
                alphaInt = snap.alphaInt,
                preferStripWhenShort = true,
                defaultW = 320,
                defaultH = 56,
                requestOffset = 3000,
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
                        providerClass = StripPowerWidgetProvider::class.java,
                        appWidgetId = snap.appWidgetId,
                        queue = snap.queue,
                        options = snap.options,
                        status = status,
                        showTimer = snap.showTimer,
                        showSensor = snap.showSensor,
                        showTimeline = snap.showTimeline,
                        alphaInt = snap.alphaInt,
                        preferStripWhenShort = true,
                        defaultW = 320,
                        defaultH = 56,
                        requestOffset = 3000,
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
            providerClass = StripPowerWidgetProvider::class.java,
            appWidgetId = snap.appWidgetId,
            queue = snap.queue,
            options = snap.options,
            status = snap.cached,
            showTimer = snap.showTimer,
            showSensor = snap.showSensor,
            showTimeline = snap.showTimeline,
            alphaInt = snap.alphaInt,
            preferStripWhenShort = true,
            defaultW = 320,
            defaultH = 56,
            requestOffset = 3000,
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
                    providerClass = StripPowerWidgetProvider::class.java,
                    appWidgetId = snap.appWidgetId,
                    queue = snap.queue,
                    options = snap.options,
                    status = status,
                    showTimer = snap.showTimer,
                    showSensor = snap.showSensor,
                    showTimeline = snap.showTimeline,
                    alphaInt = snap.alphaInt,
                    preferStripWhenShort = true,
                    defaultW = 320,
                    defaultH = 56,
                    requestOffset = 3000,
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
