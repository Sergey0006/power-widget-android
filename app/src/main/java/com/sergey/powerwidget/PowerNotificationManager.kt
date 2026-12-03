package com.sergey.powerwidget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Централизованный менеджер уведомлений:
 * - создаёт 3 отдельных канала уведомлений (предупреждения, график ЦЕК, датчик);
 * - проверяет разрешение POST_NOTIFICATIONS;
 * - отслеживает изменения графика и состояния датчика без ложных срабатываний.
 */
object PowerNotificationManager {

    const val KEY_NOTIF_REMINDERS = "notif_reminders_enabled"
    const val KEY_NOTIF_LEAD_MINUTES = "notif_lead_minutes"
    const val KEY_NOTIF_SCHEDULE = "notif_schedule_changes"
    const val KEY_NOTIF_SENSOR = "notif_sensor_events"
    const val KEY_NOTIF_PERM_ASKED = "notif_permission_asked"

    const val CHANNEL_REMINDERS = "channel_reminders"
    const val CHANNEL_SCHEDULE = "channel_schedule"
    const val CHANNEL_SENSOR = "channel_sensor"

    private const val KEY_LAST_DATE_PREFIX = "last_notif_date_"
    private const val KEY_LAST_TODAY_PREFIX = "last_notif_today_"
    private const val KEY_LAST_TOMORROW_PREFIX = "last_notif_tomorrow_"
    private const val KEY_LAST_SENSOR_POWER_PREFIX = "last_notif_sensor_power_"
    private const val KEY_LAST_SENSOR_SINCE_PREFIX = "last_notif_sensor_since_"

    fun isRemindersEnabled(context: Context): Boolean =
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_REMINDERS, true)

    fun getLeadMinutes(context: Context): Int {
        val raw = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_NOTIF_LEAD_MINUTES, 15)
        return if (raw == 30) 30 else 15
    }

    fun isScheduleNotifEnabled(context: Context): Boolean =
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_SCHEDULE, true)

    fun isSensorNotifEnabled(context: Context): Boolean =
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_SENSOR, true)

    /** Создаёт 3 канала уведомлений (Android 8+). */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val reminders = NotificationChannel(
            CHANNEL_REMINDERS,
            "Предупреждения по графику",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Напоминания за 15 или 30 минут до отключения и включения света"
        }

        val schedule = NotificationChannel(
            CHANNEL_SCHEDULE,
            "Изменения графика ЦЕК",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Появление графика на завтра и изменения расписания на сегодня"
        }

        val sensor = NotificationChannel(
            CHANNEL_SENSOR,
            "Датчик света",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Фактическое включение и отключение света по датчику"
        }

        manager.createNotificationChannels(listOf(reminders, schedule, sensor))
    }

    /** Проверяет, разрешена ли отправка уведомлений в системе. */
    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    /** Показывает локальное предупреждение за 15 или 30 минут до события. */
    fun showReminderNotification(
        context: Context,
        queue: String,
        isPowerOff: Boolean,
        eventHm: String,
        leadMinutes: Int
    ) {
        val title = if (isPowerOff) {
            "Через $leadMinutes мин. отключение света"
        } else {
            "Через $leadMinutes мин. включение света"
        }
        val body = if (isPowerOff) {
            "Очередь $queue • по графику отключение в $eventHm"
        } else {
            "Очередь $queue • по графику включение в $eventHm"
        }
        val notifId = 1000 + (queue.hashCode() and 0xFF) * 10 + if (isPowerOff) 1 else 2
        postNotification(context, CHANNEL_REMINDERS, notifId, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    /** Показывает уведомление об изменении или появлении графика ЦЕК. */
    fun showScheduleNotification(
        context: Context,
        queue: String,
        title: String,
        body: String,
        isTomorrow: Boolean
    ) {
        val notifId = 2000 + (queue.hashCode() and 0xFF) * 10 + if (isTomorrow) 1 else 0
        postNotification(context, CHANNEL_SCHEDULE, notifId, title, body, NotificationCompat.PRIORITY_DEFAULT)
    }

    /** Показывает уведомление о срабатывании датчика (без адреса). */
    fun showSensorNotification(
        context: Context,
        queue: String,
        isPowerOn: Boolean,
        since: String
    ) {
        val title = if (isPowerOn) "Свет включили!" else "Свет отключили"
        val sincePart = if (since.isNotEmpty()) " с $since" else ""
        val body = "Очередь $queue • по датчику$sincePart"
        val notifId = 3000 + (queue.hashCode() and 0xFF)
        postNotification(context, CHANNEL_SENSOR, notifId, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    /** Отправляет тестовое уведомление для проверки работы. */
    fun showTestNotification(context: Context) {
        val queue = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        val lead = getLeadMinutes(context)
        postNotification(
            context,
            CHANNEL_REMINDERS,
            9001,
            "Уведомления работают",
            "Очередь $queue • предупреждения настроены за $lead мин. до событий",
            NotificationCompat.PRIORITY_HIGH
        )
    }

    /**
     * Сравнивает свежий онлайн-статус с сохранённым эталоном и отправляет уведомления
     * об изменении графика ЦЕК или переключении датчика.
     */
    fun handleStatusUpdate(context: Context, status: PowerStatusData, allowNotify: Boolean) {
        if (status.isFromCache) return

        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val q = status.queue
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
        val todayStr = status.scheduleToday.joinToString(",")
        val tomorrowStr = status.scheduleTomorrow.joinToString(",")

        val savedDate = prefs.getString(KEY_LAST_DATE_PREFIX + q, null)
        val savedToday = prefs.getString(KEY_LAST_TODAY_PREFIX + q, "") ?: ""
        val savedTomorrow = prefs.getString(KEY_LAST_TOMORROW_PREFIX + q, "") ?: ""

        if (savedDate == todayIso && allowNotify && isScheduleNotifEnabled(context)) {
            if (todayStr != savedToday) {
                if (status.scheduleToday.isEmpty()) {
                    showScheduleNotification(
                        context,
                        q,
                        "График отключений отменён",
                        "Очередь $q • отключений на сегодня больше не запланировано",
                        isTomorrow = false
                    )
                } else {
                    showScheduleNotification(
                        context,
                        q,
                        "Изменился график на сегодня",
                        "Очередь $q • ${status.scheduleToday.joinToString(", ")}",
                        isTomorrow = false
                    )
                }
            }

            if (tomorrowStr.isNotEmpty() && tomorrowStr != savedTomorrow) {
                val title = if (savedTomorrow.isEmpty()) {
                    "Появился график на завтра"
                } else {
                    "Изменился график на завтра"
                }
                showScheduleNotification(
                    context,
                    q,
                    title,
                    "Очередь $q • ${status.scheduleTomorrow.joinToString(", ")}",
                    isTomorrow = true
                )
            }
        }

        val editor = prefs.edit()
            .putString(KEY_LAST_DATE_PREFIX + q, todayIso)
            .putString(KEY_LAST_TODAY_PREFIX + q, todayStr)
            .putString(KEY_LAST_TOMORROW_PREFIX + q, tomorrowStr)

        if (status.hasSensor && status.sensorPower != null) {
            val newState = if (status.sensorPower) "on" else "off"
            val savedPower = prefs.getString(KEY_LAST_SENSOR_POWER_PREFIX + q, null)

            if (savedPower != null && savedPower != newState && allowNotify && isSensorNotifEnabled(context)) {
                showSensorNotification(context, q, status.sensorPower, status.sensorSince)
            }

            editor.putString(KEY_LAST_SENSOR_POWER_PREFIX + q, newState)
            editor.putString(KEY_LAST_SENSOR_SINCE_PREFIX + q, status.sensorSince)
        }

        editor.apply()
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        priority: Int
    ) {
        createChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_bolt_thin)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }
}
