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
 * Провайдер виджета отключений света на рабочем столе Android.
 * Поддерживает адаптивные размеры (Small, Medium, Large), кастомизацию и повторную настройку по клику на заголовок.
 */
class PowerWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH = "com.sergey.powerwidget.ACTION_REFRESH"
        private const val BASE_API_URL = "https://pm-schedule-bot.onrender.com/api/status?queue="
        const val PREFS_NAME = "power_widget_prefs"
        const val KEY_QUEUE = "selected_queue"
        const val KEY_WIDGET_TRANSPARENCY = "widget_transparency"
        const val DEFAULT_WIDGET_TRANSPARENCY = 0
        const val DEFAULT_QUEUE = "2.1"

        fun updateAppWidgetStatic(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val provider = PowerWidgetProvider()
            provider.updateAppWidget(context, appWidgetManager, appWidgetId)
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
        if (intent.action == ACTION_REFRESH) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, PowerWidgetProvider::class.java)
            val allIds = appWidgetManager.getAppWidgetIds(thisWidget)
            for (id in allIds) {
                updateAppWidget(context, appWidgetManager, id)
            }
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

    private fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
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

        val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 200)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100)

        // Динамический выбор макета в зависимости от высоты/ширины при изменении размера
        val layoutId = when {
            minHeight < 90 || minWidth < 160 -> R.layout.widget_power_small
            minHeight >= 140 && minWidth >= 220 -> R.layout.widget_power_large
            else -> R.layout.widget_power
        }

        val views = RemoteViews(context.packageName, layoutId)

        val alphaInt = (255 * (100 - transparency)) / 100
        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)

        // Клик по телу виджета открывает главное приложение
        val openAppIntent = Intent(context, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

        // Клик по заголовку очереди открывает настройки этого виджета (повторная кастомизация)
        val configIntent = Intent(context, WidgetConfigActivity::class.java)
        configIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        val configPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId + 5000,
            configIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_queue_title, configPendingIntent)

        // Клик по кнопке Обновить вызывает принудительный перерасчет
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
            views.setTextViewText(R.id.widget_updated_at, "Обновление...")
        }

        appWidgetManager.updateAppWidget(appWidgetId, views)

        // Фоновый запрос к серверу
        thread {
            try {
                val url = URL(BASE_API_URL + queue)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val activeQ: JSONObject? = json.optJSONObject("active_queue")

                    if (activeQ != null) {
                        val isPower = activeQ.optBoolean("power", true)
                        val nextEvent = activeQ.optString("next_event_text", "")
                        val sensorObj = activeQ.optJSONObject("sensor")
                        val updatedTime = json.optString("now", "")
                        val todaySchedule: JSONArray? = activeQ.optJSONArray("schedule_today")
                            ?: activeQ.optJSONArray("today_schedule")

                        views.setTextViewText(R.id.widget_queue_title, "⚡️ Очередь $queue")
                        if (layoutId != R.layout.widget_power_small) {
                            views.setTextViewText(R.id.widget_updated_at, updatedTime)
                        }

                        if (isPower) {
                            views.setTextViewText(R.id.widget_status_text, "🟢 СВЕТ ЕСТЬ")
                            views.setImageViewResource(R.id.widget_badge_bg, R.drawable.bg_badge_on)
                        } else {
                            views.setTextViewText(R.id.widget_status_text, "🔴 СВЕТА НЕТ")
                            views.setImageViewResource(R.id.widget_badge_bg, R.drawable.bg_badge_off)
                        }

                        if (showTimer && nextEvent.isNotEmpty()) {
                            views.setTextViewText(R.id.widget_next_event, nextEvent)
                            views.setViewVisibility(R.id.widget_next_event, View.VISIBLE)
                        } else {
                            views.setViewVisibility(R.id.widget_next_event, View.GONE)
                        }

                        if (layoutId != R.layout.widget_power_small && showSensor && sensorObj != null && sensorObj.optBoolean("has_sensor", false)) {
                            val sensorLine = sensorObj.optString("status_line", "").replace(Regex("<[^>]*>"), "")
                            views.setTextViewText(R.id.widget_sensor_line, sensorLine)
                            views.setViewVisibility(R.id.widget_sensor_line, View.VISIBLE)
                        } else if (layoutId != R.layout.widget_power_small) {
                            views.setViewVisibility(R.id.widget_sensor_line, View.GONE)
                        }

                        if (layoutId == R.layout.widget_power_large || layoutId == R.layout.widget_power) {
                            if (showTimeline && todaySchedule != null && todaySchedule.length() > 0) {
                                val list = mutableListOf<String>()
                                for (i in 0 until todaySchedule.length()) {
                                    list.add(todaySchedule.getString(i))
                                }
                                val timelineStr = if (layoutId == R.layout.widget_power_large) {
                                    "• " + list.joinToString("\n• ")
                                } else {
                                    "📅 " + list.joinToString(", ")
                                }
                                views.setTextViewText(R.id.widget_timeline_text, timelineStr)
                                views.setViewVisibility(R.id.widget_timeline_layout, View.VISIBLE)
                            } else {
                                views.setViewVisibility(R.id.widget_timeline_layout, View.GONE)
                            }
                        }

                        views.setInt(R.id.widget_background, "setImageAlpha", alphaInt)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                }
            } catch (e: Exception) {
                if (layoutId != R.layout.widget_power_small) {
                    views.setTextViewText(R.id.widget_updated_at, "Ошибка сети")
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
        }
    }
}
