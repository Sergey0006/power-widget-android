package com.sergey.powerwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Провайдер цветного виджета (карточка в стиле главного экрана приложения:
 * зелёный градиент при наличии света, красный при отключении).
 */
class ColorPowerWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val BASE_API_URL = "https://pm-schedule-bot.onrender.com/api/status?queue="

        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            ColorPowerWidgetProvider().updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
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
            for (id in allIds) {
                updateAppWidget(context, appWidgetManager, id)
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

    private fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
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
            views.setTextViewText(R.id.widget_updated_at, "Обновление...")
        }

        appWidgetManager.updateAppWidget(appWidgetId, views)

        thread {
            try {
                val conn = URL(BASE_API_URL + queue).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val activeQ = json.optJSONObject("active_queue") ?: return@thread

                    val isPower = activeQ.optBoolean("power", true)
                    val nextEvent = activeQ.optString("next_event_text", "")
                    val sensorObj = activeQ.optJSONObject("sensor")
                    val updatedTime = json.optString("now", "")
                    val todaySchedule = activeQ.optJSONArray("schedule_today")
                        ?: activeQ.optJSONArray("today_schedule")

                    views.setTextViewText(R.id.widget_queue_title, "⚡️ Очередь $queue")
                    if (layoutId != R.layout.widget_power_color_small) {
                        views.setTextViewText(R.id.widget_updated_at, updatedTime)
                    }

                    // Цвет фона и текст статуса
                    views.setImageViewResource(
                        R.id.widget_background,
                        if (isPower) R.drawable.bg_hero_on else R.drawable.bg_hero_off
                    )
                    views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

                    if (layoutId == R.layout.widget_power_color_small) {
                        views.setTextViewText(
                            R.id.widget_status_text,
                            if (isPower) "💡 Свет есть" else "🕯️ Света нет"
                        )
                    } else {
                        views.setTextViewText(R.id.widget_status_icon, if (isPower) "💡" else "🕯️")
                        views.setTextViewText(R.id.widget_status_text, if (isPower) "Свет есть" else "Света нет")
                    }

                    // Таймер до следующей смены
                    if (showTimer && nextEvent.isNotEmpty()) {
                        views.setTextViewText(R.id.widget_next_event, "⏳ $nextEvent")
                        views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
                    } else {
                        views.setViewVisibility(R.id.widget_next_event, View.GONE)
                    }

                    if (layoutId != R.layout.widget_power_color_small) {
                        // Прогресс текущего интервала
                        val scheduleList = jsonArrayToList(todaySchedule)
                        val progress = segmentProgress(scheduleList, updatedTime)
                        if (progress != null) {
                            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                            views.setProgressBar(R.id.widget_progress, 1000, (progress * 1000).toInt(), false)
                        } else {
                            views.setViewVisibility(R.id.widget_progress, View.GONE)
                        }

                        // Датчик
                        if (showSensor && sensorObj != null && sensorObj.optBoolean("has_sensor", false)) {
                            val sensorLine = sensorObj.optString("status_line", "").replace(Regex("<[^>]*>"), "")
                            views.setTextViewText(R.id.widget_sensor_line, sensorLine)
                            views.setViewVisibility(R.id.widget_sensor_line, View.VISIBLE)
                        } else {
                            views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                        }

                        // График на сегодня
                        if (showTimeline && scheduleList.isNotEmpty()) {
                            val timelineStr = if (layoutId == R.layout.widget_power_color_large) {
                                "• " + scheduleList.joinToString("\n• ")
                            } else {
                                "📅 " + scheduleList.joinToString(", ")
                            }
                            views.setTextViewText(R.id.widget_timeline_text, timelineStr)
                            views.setViewVisibility(R.id.widget_timeline_layout, View.VISIBLE)
                        } else {
                            views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
                        }
                    }

                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            } catch (_: Exception) {
                if (layoutId != R.layout.widget_power_color_small) {
                    views.setTextViewText(R.id.widget_updated_at, "Ошибка сети")
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
        }
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /** Доля прошедшего времени в текущем отрезке между сменами состояния. */
    private fun segmentProgress(intervals: List<String>, now: String): Float? {
        val nowMin = hmToMinutes(now) ?: return null
        val bounds = sortedSetOf(0, 24 * 60)
        intervals.forEach { iv ->
            val parts = iv.split("-")
            if (parts.size == 2) {
                hmToMinutes(parts[0])?.let { bounds.add(it) }
                hmToMinutes(parts[1])?.let { bounds.add(it) }
            }
        }
        val prev = bounds.filter { it <= nowMin }.maxOrNull() ?: return null
        val next = bounds.filter { it > nowMin }.minOrNull() ?: return null
        if (next <= prev) return null
        return (nowMin - prev).toFloat() / (next - prev)
    }

    private fun hmToMinutes(hm: String): Int? {
        val p = hm.trim().split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return h * 60 + m
    }
}
