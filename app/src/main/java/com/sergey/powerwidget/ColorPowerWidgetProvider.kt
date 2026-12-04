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
 * Провайдер цветного виджета (карточка в стиле главного экрана приложения:
 * зелёный градиент при наличии света, красный при отключении).
 */
class ColorPowerWidgetProvider : AppWidgetProvider() {

    companion object {
        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            ColorPowerWidgetProvider().updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        val remaining = AtomicInteger(appWidgetIds.size)
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId, pendingResult, remaining)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateAppWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == PowerWidgetProvider.ACTION_REFRESH) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, ColorPowerWidgetProvider::class.java)
            val allIds = appWidgetManager.getAppWidgetIds(thisWidget)
            if (allIds.isEmpty()) return
            val pendingResult = goAsync()
            val remaining = AtomicInteger(allIds.size)
            for (id in allIds) {
                updateAppWidget(context, appWidgetManager, id, pendingResult, remaining)
            }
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

    private fun updateAppWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        pendingResult: BroadcastReceiver.PendingResult? = null,
        remaining: AtomicInteger? = null
    ) {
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

        val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 200)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100)

        val layoutId = when {
            minHeight < 90 || minWidth < 160 -> R.layout.widget_power_color_small
            minHeight >= 140 && minWidth >= 220 -> R.layout.widget_power_color_large
            else -> R.layout.widget_power_color
        }

        val views = RemoteViews(context.packageName, layoutId)

        val alphaInt = (255 * (100 - transparency)) / 100
        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

        // Клик по карточке открывает приложение
        val openAppIntent = Intent(context, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId + 1000,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

        // Клик по названию очереди открывает настройки именно этого виджета
        val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        val configPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId + 6000,
            configIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_queue_title, configPendingIntent)

        val ctx = LocaleHelper.wrap(context)

        // Сразу показываем пересчитанный офлайн-кэш, если он уже есть
        PowerRepository.getCachedStatus(ctx, queue)?.let { cached ->
            applyStatusToViews(ctx, views, layoutId, cached, showTimer, showSensor, showTimeline, alphaInt)
        }

        // Клик по кнопке обновления
        if (layoutId != R.layout.widget_power_color_small) {
            val refreshIntent = Intent(context, ColorPowerWidgetProvider::class.java).apply {
                action = PowerWidgetProvider.ACTION_REFRESH
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId + 2000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)
            views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_updating))
        }

        appWidgetManager.updateAppWidget(appWidgetId, views)

        thread {
            try {
                val freshShared = PowerRepository.getFreshOnlineFromCache(ctx, queue, maxAgeMs = 15_000L)
                val outcome = if (freshShared != null) {
                    FetchOutcome(status = freshShared)
                } else {
                    PowerRepository.fetchStatus(ctx, queue)
                }
                if (outcome.status != null && freshShared == null) {
                    PowerNotificationManager.handleStatusUpdate(ctx, outcome.status, allowNotify = true)
                    NotificationScheduler.scheduleReminders(ctx)
                }
                val status = outcome.status ?: PowerRepository.getCachedStatus(ctx, queue)
                if (status != null) {
                    applyStatusToViews(ctx, views, layoutId, status, showTimer, showSensor, showTimeline, alphaInt)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                } else if (layoutId != R.layout.widget_power_color_small) {
                    views.setTextViewText(R.id.widget_updated_at, ctx.getString(R.string.widget_network_error))
                    views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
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

    private fun applyStatusToViews(
        ctx: Context,
        views: RemoteViews,
        layoutId: Int,
        status: PowerStatusData,
        showTimer: Boolean,
        showSensor: Boolean,
        showTimeline: Boolean,
        alphaInt: Int
    ) {
        views.setTextViewText(R.id.widget_queue_title, "⚡️ ${ctx.getString(R.string.queue_fmt, status.queue)}")
        if (layoutId != R.layout.widget_power_color_small) {
            val timeLabel = if (status.isFromCache) {
                ctx.getString(R.string.widget_offline_fmt, status.nowTime)
            } else {
                status.nowTime
            }
            views.setTextViewText(R.id.widget_updated_at, timeLabel)
        }

        // Цвет фона и текст статуса (после смены ресурса обязательно восстанавливаем прозрачность)
        views.setImageViewResource(
            R.id.widget_background,
            if (status.isPowerOn) R.drawable.bg_hero_on else R.drawable.bg_hero_off
        )
        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

        if (layoutId == R.layout.widget_power_color_small) {
            val title = ctx.getString(if (status.isPowerOn) R.string.power_on_title else R.string.power_off_title)
            views.setTextViewText(
                R.id.widget_status_text,
                if (status.isPowerOn) "💡 $title" else "🕯️ $title"
            )
        } else {
            views.setTextViewText(R.id.widget_status_icon, if (status.isPowerOn) "💡" else "🕯️")
            views.setTextViewText(
                R.id.widget_status_text,
                ctx.getString(if (status.isPowerOn) R.string.power_on_title else R.string.power_off_title)
            )
        }

        // Таймер до следующей смены или тревога при экстренных отключениях
        if (status.isEmergency) {
            views.setTextViewText(R.id.widget_next_event, ctx.getString(R.string.widget_emergency_text))
            views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
        } else if (showTimer && status.nextEventText.isNotEmpty()) {
            views.setTextViewText(R.id.widget_next_event, "⏳ ${status.nextEventText}")
            views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_next_event, View.GONE)
        }

        if (layoutId != R.layout.widget_power_color_small) {
            // Прогресс текущего интервала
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
            } else {
                views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
            }

            // График на сегодня
            if (layoutId == R.layout.widget_power_color_large) {
                views.setTextViewText(R.id.widget_timeline_title, ctx.getString(R.string.widget_timeline_title))
            }
            if (showTimeline && scheduleList.isNotEmpty()) {
                val timelineStr = PowerRepository.formatWidgetTimeline(
                    scheduleList,
                    isLarge = (layoutId == R.layout.widget_power_color_large)
                )
                views.setTextViewText(R.id.widget_timeline_text, timelineStr)
                views.setViewVisibility(R.id.widget_timeline_layout, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
            }
        }
    }
}
