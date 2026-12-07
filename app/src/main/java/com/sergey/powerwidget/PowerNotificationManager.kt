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
 * - отслеживает изменения графика и состояния датчика только для основной очереди.
 */
object PowerNotificationManager {

    const val KEY_NOTIF_REMINDERS = "notif_reminders_enabled"
    const val KEY_NOTIF_LEAD_MINUTES = "notif_lead_minutes"
    const val KEY_NOTIF_SCHEDULE = "notif_schedule_changes"
    const val KEY_NOTIF_SENSOR = "notif_sensor_events"
    const val KEY_NOTIF_EMERGENCY = "notif_emergency_events"
    const val KEY_NOTIF_PERM_ASKED = "notif_permission_asked"

    const val CHANNEL_REMINDERS = "channel_reminders"
    const val CHANNEL_SCHEDULE = "channel_schedule"
    const val CHANNEL_SENSOR = "channel_sensor"
    const val CHANNEL_EMERGENCY = "channel_emergency"

    private const val KEY_LAST_DATE_PREFIX = "last_notif_date_"
    private const val KEY_LAST_TODAY_PREFIX = "last_notif_today_"
    private const val KEY_LAST_TOMORROW_PREFIX = "last_notif_tomorrow_"
    private const val KEY_LAST_SENSOR_POWER_PREFIX = "last_notif_sensor_power_"
    private const val KEY_LAST_SENSOR_SINCE_PREFIX = "last_notif_sensor_since_"
    private const val KEY_LAST_EMERGENCY = "last_notif_emergency_active"

    // Фиксированные ID по категориям: новое уведомление заменяет устаревшее, а не копит «кашу» в шторке
    private const val NOTIF_ID_REMINDER = 1001
    private const val NOTIF_ID_SCHEDULE_TODAY = 2001
    private const val NOTIF_ID_SCHEDULE_TOMORROW = 2002
    private const val NOTIF_ID_SENSOR = 3001
    private const val NOTIF_ID_EMERGENCY = 4001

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

    fun isEmergencyNotifEnabled(context: Context): Boolean =
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_EMERGENCY, true)

    /** Создаёт или обновляет названия 4 каналов уведомлений на выбранном языке. */
    fun createChannels(context: Context) {
        val ctx = LocaleHelper.wrap(context)
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val reminders = NotificationChannel(
            CHANNEL_REMINDERS,
            ctx.getString(R.string.channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = ctx.getString(R.string.channel_reminders_desc)
        }

        val schedule = NotificationChannel(
            CHANNEL_SCHEDULE,
            ctx.getString(R.string.channel_schedule_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = ctx.getString(R.string.channel_schedule_desc)
        }

        val sensor = NotificationChannel(
            CHANNEL_SENSOR,
            ctx.getString(R.string.channel_sensor_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = ctx.getString(R.string.channel_sensor_desc)
        }

        val emergency = NotificationChannel(
            CHANNEL_EMERGENCY,
            ctx.getString(R.string.channel_emergency_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = ctx.getString(R.string.channel_emergency_desc)
        }

        manager.createNotificationChannels(listOf(reminders, schedule, sensor, emergency))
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
        val ctx = LocaleHelper.wrap(context)
        val title = ctx.getString(
            if (isPowerOff) R.string.notif_rem_off_title_fmt else R.string.notif_rem_on_title_fmt,
            leadMinutes
        )
        val body = ctx.getString(
            if (isPowerOff) R.string.notif_rem_off_body_fmt else R.string.notif_rem_on_body_fmt,
            queue,
            eventHm
        )
        postNotification(ctx, CHANNEL_REMINDERS, NOTIF_ID_REMINDER, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    /** Показывает уведомление об изменении или появлении графика ЦЕК. */
    fun showScheduleNotification(
        context: Context,
        title: String,
        body: String,
        isTomorrow: Boolean
    ) {
        val notifId = if (isTomorrow) NOTIF_ID_SCHEDULE_TOMORROW else NOTIF_ID_SCHEDULE_TODAY
        postNotification(context, CHANNEL_SCHEDULE, notifId, title, body, NotificationCompat.PRIORITY_DEFAULT)
    }

    /** Показывает уведомление о срабатывании датчика (без адреса) и убирает устаревшее напоминание. */
    fun showSensorNotification(
        context: Context,
        queue: String,
        isPowerOn: Boolean,
        since: String
    ) {
        val ctx = LocaleHelper.wrap(context)
        val title = ctx.getString(if (isPowerOn) R.string.notif_sensor_on_title else R.string.notif_sensor_off_title)
        val sincePart = if (since.isNotEmpty()) ctx.getString(R.string.notif_sensor_since_fmt, since) else ""
        val body = ctx.getString(R.string.notif_sensor_body_fmt, queue, sincePart)
        // Если свет уже фактически переключился, старое предупреждение «через N мин.» больше не актуально
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ID_REMINDER)
        postNotification(ctx, CHANNEL_SENSOR, NOTIF_ID_SENSOR, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    /** Показывает срочное уведомление о вводе или отмене экстренных отключений (ГАВ / СГАВ). */
    fun showEmergencyNotification(context: Context, isStart: Boolean, detailText: String) {
        val ctx = LocaleHelper.wrap(context)
        val title = ctx.getString(
            if (isStart) R.string.notif_emergency_start_title else R.string.notif_emergency_stop_title
        )
        val body = if (isStart) {
            val clean = detailText.replace(Regex("<[^>]*>"), "").trim()
            if (clean.isNotEmpty()) {
                if (clean.length > 260) clean.take(257) + "…" else clean
            } else {
                ctx.getString(R.string.notif_emergency_start_body_default)
            }
        } else {
            ctx.getString(R.string.notif_emergency_stop_body)
        }
        postNotification(ctx, CHANNEL_EMERGENCY, NOTIF_ID_EMERGENCY, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    /** Убирает активные рабочие уведомления из шторки (например, когда пользователь уже открыл приложение). */
    fun clearActiveNotifications(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(NOTIF_ID_REMINDER)
        nm.cancel(NOTIF_ID_SCHEDULE_TODAY)
        nm.cancel(NOTIF_ID_SCHEDULE_TOMORROW)
        nm.cancel(NOTIF_ID_SENSOR)
        nm.cancel(NOTIF_ID_EMERGENCY)
    }

    /** Отправляет тестовое уведомление для проверки работы. */
    fun showTestNotification(context: Context) {
        val ctx = LocaleHelper.wrap(context)
        val queue = ctx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        val lead = getLeadMinutes(ctx)
        postNotification(
            ctx,
            CHANNEL_REMINDERS,
            9001,
            ctx.getString(R.string.notif_test_title),
            ctx.getString(R.string.notif_test_body_fmt, queue, lead),
            NotificationCompat.PRIORITY_HIGH
        )
    }

    /**
     * Сравнивает свежий онлайн-статус с сохранённым эталоном (строго для основной очереди)
     * и отправляет уведомления об изменении графика ЦЕК или переключении датчика.
     */
    fun handleStatusUpdate(context: Context, status: PowerStatusData, allowNotify: Boolean) {
        if (status.isFromCache) return

        val ctx = LocaleHelper.wrap(context)
        val prefs = ctx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)

        // Защита от уведомлений по другим очередям с отдельных виджетов
        val activeQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
        if (status.queue != activeQueue) return

        val q = status.queue
        val cal = Calendar.getInstance()
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        val yesterdayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(yesterdayCal.time)
        val todayStr = status.scheduleToday.joinToString(",")
        val tomorrowStr = status.scheduleTomorrow.joinToString(",")

        val savedDate = prefs.getString(KEY_LAST_DATE_PREFIX + q, null)
        val savedToday = prefs.getString(KEY_LAST_TODAY_PREFIX + q, "") ?: ""
        val savedTomorrow = prefs.getString(KEY_LAST_TOMORROW_PREFIX + q, "") ?: ""

        val todayChanged = (savedDate == todayIso && todayStr != savedToday) ||
            (savedDate == yesterdayIso && savedTomorrow.isNotEmpty() && todayStr != savedTomorrow)

        if (allowNotify && isScheduleNotifEnabled(ctx)) {
            val cleanNote = status.urgentNote.replace(Regex("<[^>]*>"), "").trim()
            val shortNote = if (cleanNote.length > 140) cleanNote.take(137) + "…" else cleanNote

            if (todayChanged) {
                val oldTodayRaw = if (savedDate == yesterdayIso) savedTomorrow else savedToday
                val oldTodayList = oldTodayRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }

                if (status.scheduleToday.isEmpty()) {
                    val baseBody = ctx.getString(R.string.notif_sched_canceled_body_fmt, q)
                    val fullBody = if (shortNote.isNotEmpty()) {
                        "$baseBody\n${ctx.getString(R.string.notif_sched_reason_fmt, shortNote)}"
                    } else {
                        baseBody
                    }
                    showScheduleNotification(
                        ctx,
                        ctx.getString(R.string.notif_sched_canceled_title),
                        fullBody,
                        isTomorrow = false
                    )
                } else {
                    val parts = mutableListOf(
                        ctx.getString(R.string.notif_sched_changed_body_fmt, q, status.scheduleToday.joinToString(", "))
                    )
                    if (oldTodayList.isNotEmpty()) {
                        val diff = PowerRepository.buildScheduleDiffText(ctx, oldTodayList, status.scheduleToday)
                        if (diff.isNotEmpty()) parts.add(diff)
                    }
                    if (shortNote.isNotEmpty()) {
                        parts.add(ctx.getString(R.string.notif_sched_reason_fmt, shortNote))
                    }
                    showScheduleNotification(
                        ctx,
                        ctx.getString(R.string.notif_sched_changed_today_title),
                        parts.joinToString("\n"),
                        isTomorrow = false
                    )
                }
            }

            if (tomorrowStr.isNotEmpty() && (savedDate != todayIso || tomorrowStr != savedTomorrow)) {
                val isNewTomorrow = (savedDate != todayIso || savedTomorrow.isEmpty())
                val title = ctx.getString(
                    if (isNewTomorrow) R.string.notif_sched_tomorrow_new_title
                    else R.string.notif_sched_tomorrow_changed_title
                )
                val parts = mutableListOf(
                    ctx.getString(R.string.notif_sched_changed_body_fmt, q, status.scheduleTomorrow.joinToString(", "))
                )
                if (!isNewTomorrow) {
                    val oldTomList = savedTomorrow.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val diffTom = PowerRepository.buildScheduleDiffText(ctx, oldTomList, status.scheduleTomorrow)
                    if (diffTom.isNotEmpty()) parts.add(diffTom)
                }
                showScheduleNotification(
                    ctx,
                    title,
                    parts.joinToString("\n"),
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

            if (savedPower != null && savedPower != newState && allowNotify && isSensorNotifEnabled(ctx)) {
                showSensorNotification(ctx, q, status.sensorPower, status.sensorSince)
            }

            editor.putString(KEY_LAST_SENSOR_POWER_PREFIX + q, newState)
            editor.putString(KEY_LAST_SENSOR_SINCE_PREFIX + q, status.sensorSince)
        }

        val newEm = if (status.isEmergency) "on" else "off"
        val savedEm = prefs.getString(KEY_LAST_EMERGENCY, null)
        if (savedEm != null && savedEm != newEm && allowNotify && isEmergencyNotifEnabled(ctx)) {
            showEmergencyNotification(ctx, isStart = status.isEmergency, detailText = status.emergencyText)
        }
        editor.putString(KEY_LAST_EMERGENCY, newEm)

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
