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
    const val KEY_NOTIF_REMINDERS_ALL_FAVS = "notif_reminders_all_favs"

    const val CHANNEL_REMINDERS = "channel_reminders"
    const val CHANNEL_SCHEDULE = "channel_schedule"
    const val CHANNEL_SENSOR = "channel_sensor"
    const val CHANNEL_EMERGENCY = "channel_emergency"

    private const val KEY_LAST_DATE_PREFIX = "last_notif_date_"
    private const val KEY_LAST_TODAY_PREFIX = "last_notif_today_"
    private const val KEY_LAST_TOMORROW_PREFIX = "last_notif_tomorrow_"
    private const val KEY_LAST_SENSOR_POWER_PREFIX = "last_notif_sensor_power_"
    private const val KEY_LAST_SENSOR_SINCE_PREFIX = "last_notif_sensor_since_"
    private const val KEY_LAST_EMERGENCY_PREFIX = "last_notif_emergency_"
    private const val KEY_LAST_EMERGENCY_LEGACY = "last_notif_emergency_active"
    private const val KEY_LAST_BROADCAST_ID = "last_notif_broadcast_id"
    private const val KEY_LAST_UPDATE_NOTIF_VERSION = "last_notif_app_update_ver"
    private const val NOTIF_ID_BROADCAST = 2505
    private const val NOTIF_ID_APP_UPDATE = 2506

    // Раздельные ID для индивидуальных событий и сводных карточек по графикам/авариям
    private const val NOTIF_ID_REMINDER_BASE = 1001
    private const val NOTIF_ID_SCHEDULE_TODAY = 2001
    private const val NOTIF_ID_SCHEDULE_TOMORROW = 2002
    private const val NOTIF_ID_SENSOR_BASE = 3001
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

    fun isRemindersAllFavorites(context: Context): Boolean =
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_REMINDERS_ALL_FAVS, false)

    private fun queueIndex(queue: String): Int =
        QueuePrefs.ALL_QUEUES.indexOf(queue).coerceAtLeast(0)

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
        val remId = NOTIF_ID_REMINDER_BASE + queueIndex(queue)
        postNotification(
            ctx,
            CHANNEL_REMINDERS,
            remId,
            title,
            body,
            NotificationCompat.PRIORITY_HIGH
        )
    }

    /** Показывает уведомление об изменении или появлении графика ЦЕК. */
    fun showScheduleNotification(
        context: Context,
        title: String,
        body: String,
        isTomorrow: Boolean
    ) {
        val notifId = if (isTomorrow) NOTIF_ID_SCHEDULE_TOMORROW else NOTIF_ID_SCHEDULE_TODAY
        postNotification(
            context,
            CHANNEL_SCHEDULE,
            notifId,
            title,
            body,
            NotificationCompat.PRIORITY_DEFAULT
        )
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
        val qIdx = queueIndex(queue)
        // Если свет уже фактически переключился, старое предупреждение «через N мин.» для этой очереди больше не актуально
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ID_REMINDER_BASE + qIdx)
        postNotification(
            ctx,
            CHANNEL_SENSOR,
            NOTIF_ID_SENSOR_BASE + qIdx,
            title,
            body,
            NotificationCompat.PRIORITY_HIGH
        )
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

    /** Показывает обычное информационное объявление от разработчика (/broadcast). */
    fun showBroadcastNotification(context: Context, text: String) {
        val ctx = LocaleHelper.wrap(context)
        val title = ctx.getString(R.string.notif_broadcast_title)
        val clean = text.replace(Regex("<[^>]*>"), "").trim()
        if (clean.isEmpty()) return
        val body = if (clean.length > 260) clean.take(257) + "…" else clean
        postNotification(ctx, CHANNEL_SCHEDULE, NOTIF_ID_BROADCAST, title, body, NotificationCompat.PRIORITY_DEFAULT)
    }

    /** Убирает активные рабочие уведомления из шторки (например, когда пользователь уже открыл приложение). */
    fun clearActiveNotifications(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        for (i in 0..14) {
            nm.cancel(NOTIF_ID_REMINDER_BASE + i)
            nm.cancel(NOTIF_ID_SENSOR_BASE + i)
        }
        nm.cancel(NOTIF_ID_SCHEDULE_TODAY)
        nm.cancel(NOTIF_ID_SCHEDULE_TOMORROW)
        nm.cancel(NOTIF_ID_EMERGENCY)
    }

    private data class TodayChangeBlock(
        val queue: String,
        val isCanceled: Boolean,
        val title: String,
        val body: String
    )

    private data class TomorrowChangeBlock(
        val queue: String,
        val isNew: Boolean,
        val title: String,
        val body: String
    )

    private data class EmergencyChangeBlock(
        val queue: String,
        val isStart: Boolean,
        val detailText: String
    )

    /**
     * Обёртка совместимости: при наличии свежего снимка all_queues сразу проверяет все избранные очереди.
     */
    fun handleStatusUpdate(context: Context, status: PowerStatusData, allowNotify: Boolean) {
        if (status.isFromCache) return
        if (handleAllFavoritesUpdate(context, allowNotify)) return
        val favs = QueuePrefs.getFavorites(context)
        if (status.queue in favs) {
            processStatusesList(context, listOf(status), allowNotify)
        }
    }

    /**
     * Проверяет изменения графиков, датчика и ГАВ/СГАВ сразу по всем избранным очередям
     * без лишних сетевых запросов, объединяя одновременные события в сводные уведомления.
     */
    fun handleAllFavoritesUpdate(context: Context, allowNotify: Boolean): Boolean {
        val favs = QueuePrefs.getFavorites(context)
        val statuses = favs.mapNotNull { q ->
            PowerRepository.getFreshOnlineFromCache(context, q, maxAgeMs = 180_000L)
        }
        if (statuses.isEmpty()) return false
        processStatusesList(context, statuses, allowNotify)
        return true
    }

    private val stateLock = Any()

    /**
     * Синхронизирует сохранённое состояние датчика после переключения тумблера «Учитывать датчик»
     * или смены выбранного датчика, чтобы повторное включение не вызвало ложный старый push.
     */
    fun syncSensorNotifBaseline(context: Context, queue: String) {
        synchronized(stateLock) {
            val ctx = LocaleHelper.wrap(context)
            val prefs = ctx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val sensorKey = PowerRepository.historyStorageKey(ctx, queue)
            val editor = prefs.edit()
            if (!PowerRepository.isSensorTrackingEnabled(ctx, queue)) {
                editor.remove(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey)
                    .remove(KEY_LAST_SENSOR_SINCE_PREFIX + sensorKey)
            } else {
                val fresh = PowerRepository.getFreshOnlineFromCache(ctx, queue, maxAgeMs = 30 * 60_000L)
                if (fresh != null && fresh.hasSensor && fresh.sensorPower != null) {
                    editor.putString(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey, if (fresh.sensorPower) "on" else "off")
                        .putString(KEY_LAST_SENSOR_SINCE_PREFIX + sensorKey, fresh.sensorSince)
                } else {
                    editor.remove(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey)
                        .remove(KEY_LAST_SENSOR_SINCE_PREFIX + sensorKey)
                }
            }
            editor.apply()
        }
        PushTopicManager.syncSubscriptions(context)
    }

    /**
     * Показывает мгновенное объявление (/broadcast), полученное через FCM push,
     * и запоминает его id под stateLock, чтобы не продублировать при следующем открытии.
     */
    fun handlePushBroadcast(context: Context, broadcastId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val shouldShow = synchronized(stateLock) {
            val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val effectiveId = broadcastId.ifEmpty { "push_${clean.hashCode()}" }
            val lastId = prefs.getString(KEY_LAST_BROADCAST_ID, null)
            if (lastId == effectiveId) {
                false
            } else {
                prefs.edit().putString(KEY_LAST_BROADCAST_ID, effectiveId).commit()
                true
            }
        }
        if (shouldShow) {
            showBroadcastNotification(context, clean)
        }
    }

    /**
     * Показывает однократное системное уведомление о доступном обновлении приложения.
     * Сравнивает версию с установленной и гарантирует показ не более 1 раза на версию.
     */
    fun handleAppUpdateAvailable(context: Context, version: String) {
        val cleanVer = version.trim().removePrefix("v")
        if (cleanVer.isEmpty()) return
        val currentVer = AppUpdater.getInstalledVersionName(context)
        if (!AppUpdater.isNewerVersion(cleanVer, currentVer)) return

        val shouldShow = synchronized(stateLock) {
            val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val lastNotified = prefs.getString(KEY_LAST_UPDATE_NOTIF_VERSION, null)
            if (lastNotified == cleanVer) {
                false
            } else {
                prefs.edit().putString(KEY_LAST_UPDATE_NOTIF_VERSION, cleanVer).commit()
                true
            }
        }
        if (!shouldShow) return

        val ctx = LocaleHelper.wrap(context)
        val title = ctx.getString(R.string.notif_app_update_title_fmt, cleanVer)
        val body = ctx.getString(R.string.notif_app_update_body)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AppUpdater.EXTRA_OPEN_UPDATE, true)
        }
        postNotification(
            ctx,
            CHANNEL_SCHEDULE,
            NOTIF_ID_APP_UPDATE,
            title,
            body,
            NotificationCompat.PRIORITY_DEFAULT,
            customIntent = openIntent
        )
    }

    fun cancelAppUpdateNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID_APP_UPDATE)
    }

    /**
     * Резервный показ пуша от датчика напрямую из FCM payload, если fetchStatus не успел ответить.
     * Проверяет все пользовательские фильтры и обновляет baseline, чтобы избежать дубля.
     */
    fun handlePushSensorFallback(
        context: Context,
        queue: String,
        sensorId: String,
        isPowerOn: Boolean,
        since: String
    ) {
        val ctx = LocaleHelper.wrap(context)
        if (!isSensorNotifEnabled(ctx)) return
        if (!QueuePrefs.isQueueNotifEnabled(ctx, queue)) return
        if (!PowerRepository.isSensorTrackingEnabled(ctx, queue)) return

        val expectedSensorId = when (queue) {
            "1.2" -> PowerRepository.getPreferredSensor12(ctx)
            "2.1" -> PowerRepository.getPreferredSensor21(ctx)
            "4.1" -> PowerRepository.SENSOR_4_1_AVANGARDNA
            else -> ""
        }
        if (sensorId.isNotEmpty() && expectedSensorId.isNotEmpty() && sensorId != expectedSensorId) {
            return
        }

        val shouldShow = synchronized(stateLock) {
            val prefs = ctx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val sensorKey = PowerRepository.historyStorageKey(ctx, queue)
            val newState = if (isPowerOn) "on" else "off"
            val savedPower = prefs.getString(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey, null)
            if (savedPower == newState) {
                false
            } else {
                prefs.edit()
                    .putString(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey, newState)
                    .putString(KEY_LAST_SENSOR_SINCE_PREFIX + sensorKey, since)
                    .commit()
                true
            }
        }
        if (shouldShow) {
            showSensorNotification(ctx, queue, isPowerOn, since)
        }
    }

    private fun processStatusesList(context: Context, statuses: List<PowerStatusData>, allowNotify: Boolean) {
        val ctx = LocaleHelper.wrap(context)
        val todayBlocks = mutableListOf<TodayChangeBlock>()
        val tomorrowBlocks = mutableListOf<TomorrowChangeBlock>()
        val emergencyBlocks = mutableListOf<EmergencyChangeBlock>()
        val sensorAlerts = mutableListOf<Triple<String, Boolean, String>>()
        var broadcastToShow: BroadcastNotice? = null

        synchronized(stateLock) {
            val prefs = ctx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val primaryQueue = QueuePrefs.getPrimaryQueue(ctx)
            val cal = PowerRepository.kyivCalendar()
            val sdfIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = PowerRepository.kyivTimeZone()
            }
            val todayIso = sdfIso.format(cal.time)
            val yesterdayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
            val yesterdayIso = sdfIso.format(yesterdayCal.time)
            val editor = prefs.edit()

            for (status in statuses) {
            if (status.isFromCache) continue
            val q = status.queue
            val notifyForQ = allowNotify && QueuePrefs.isQueueNotifEnabled(ctx, q)

            val todayStr = status.scheduleToday.joinToString(",")
            val tomorrowStr = status.scheduleTomorrow.joinToString(",")
            val savedDate = prefs.getString(KEY_LAST_DATE_PREFIX + q, null)
            val savedToday = prefs.getString(KEY_LAST_TODAY_PREFIX + q, "") ?: ""
            val savedTomorrow = prefs.getString(KEY_LAST_TOMORROW_PREFIX + q, "") ?: ""

            val todayChanged = (savedDate == todayIso && todayStr != savedToday) ||
                (savedDate == yesterdayIso && savedTomorrow.isNotEmpty() && todayStr != savedTomorrow)

            if (notifyForQ && isScheduleNotifEnabled(ctx)) {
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
                        todayBlocks.add(
                            TodayChangeBlock(
                                queue = q,
                                isCanceled = true,
                                title = ctx.getString(R.string.notif_sched_canceled_title),
                                body = fullBody
                            )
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
                        todayBlocks.add(
                            TodayChangeBlock(
                                queue = q,
                                isCanceled = false,
                                title = ctx.getString(R.string.notif_sched_changed_today_title),
                                body = parts.joinToString("\n")
                            )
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
                    tomorrowBlocks.add(
                        TomorrowChangeBlock(
                            queue = q,
                            isNew = isNewTomorrow,
                            title = title,
                            body = parts.joinToString("\n")
                        )
                    )
                }
            }

            editor.putString(KEY_LAST_DATE_PREFIX + q, todayIso)
                .putString(KEY_LAST_TODAY_PREFIX + q, todayStr)
                .putString(KEY_LAST_TOMORROW_PREFIX + q, tomorrowStr)

            if (status.hasSensor && status.sensorPower != null) {
                val sensorKey = PowerRepository.historyStorageKey(ctx, q)
                val newState = if (status.sensorPower) "on" else "off"
                val savedPower = prefs.getString(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey, null)
                if (savedPower != null && savedPower != newState && notifyForQ && isSensorNotifEnabled(ctx)) {
                    sensorAlerts.add(Triple(q, status.sensorPower, status.sensorSince))
                }
                editor.putString(KEY_LAST_SENSOR_POWER_PREFIX + sensorKey, newState)
                    .putString(KEY_LAST_SENSOR_SINCE_PREFIX + sensorKey, status.sensorSince)
            }

            val newEm = if (status.isEmergency) "on" else "off"
            val perQueueEm = prefs.getString(KEY_LAST_EMERGENCY_PREFIX + q, null)
            val savedEm = perQueueEm ?: if (q == primaryQueue) prefs.getString(KEY_LAST_EMERGENCY_LEGACY, null) else null
            if (savedEm != null && savedEm != newEm && notifyForQ && isEmergencyNotifEnabled(ctx)) {
                emergencyBlocks.add(EmergencyChangeBlock(q, status.isEmergency, status.emergencyText))
            }
            editor.putString(KEY_LAST_EMERGENCY_PREFIX + q, newEm)
            }

            // Проверяем информационное объявление (/broadcast) один раз на новый id
            val anyBroadcast = statuses.firstNotNullOfOrNull { it.broadcast }
            if (anyBroadcast != null) {
                val lastBcId = prefs.getString(KEY_LAST_BROADCAST_ID, null)
                if (lastBcId != anyBroadcast.id) {
                    editor.putString(KEY_LAST_BROADCAST_ID, anyBroadcast.id)
                    if (allowNotify) {
                        broadcastToShow = anyBroadcast
                    }
                }
            }

            editor.commit()
        }

        sensorAlerts.forEach { (q, isPowerOn, since) ->
            showSensorNotification(ctx, q, isPowerOn, since)
        }
        broadcastToShow?.let { bc ->
            showBroadcastNotification(ctx, bc.text)
        }

        if (todayBlocks.size == 1) {
            val b = todayBlocks.first()
            showScheduleNotification(ctx, b.title, b.body, isTomorrow = false)
        } else if (todayBlocks.size >= 2) {
            val queuesCsv = todayBlocks.joinToString(", ") { it.queue }
            val title = ctx.getString(R.string.notif_sched_changed_today_multi_fmt, queuesCsv)
            val body = todayBlocks.joinToString("\n\n") { it.body }
            showScheduleNotification(ctx, title, body, isTomorrow = false)
        }

        if (tomorrowBlocks.size == 1) {
            val b = tomorrowBlocks.first()
            showScheduleNotification(ctx, b.title, b.body, isTomorrow = true)
        } else if (tomorrowBlocks.size >= 2) {
            val queuesCsv = tomorrowBlocks.joinToString(", ") { it.queue }
            val allNew = tomorrowBlocks.all { it.isNew }
            val titleRes = if (allNew) {
                R.string.notif_sched_tomorrow_new_multi_fmt
            } else {
                R.string.notif_sched_tomorrow_changed_multi_fmt
            }
            val title = ctx.getString(titleRes, queuesCsv)
            val body = tomorrowBlocks.joinToString("\n\n") { it.body }
            showScheduleNotification(ctx, title, body, isTomorrow = true)
        }

        if (emergencyBlocks.size == 1) {
            val b = emergencyBlocks.first()
            val prefix = ctx.getString(R.string.notif_emergency_multi_queues_fmt, b.queue)
            val detail = if (b.detailText.isNotEmpty()) "$prefix\n${b.detailText}" else prefix
            showEmergencyNotification(ctx, isStart = b.isStart, detailText = detail)
        } else if (emergencyBlocks.size >= 2) {
            val firstStart = emergencyBlocks.any { it.isStart }
            val queuesCsv = emergencyBlocks.filter { it.isStart == firstStart }.joinToString(", ") { it.queue }
            val firstText = emergencyBlocks.firstOrNull { it.isStart == firstStart && it.detailText.isNotEmpty() }?.detailText.orEmpty()
            val prefix = ctx.getString(R.string.notif_emergency_multi_queues_fmt, queuesCsv)
            val detail = if (firstText.isNotEmpty()) "$prefix\n$firstText" else prefix
            showEmergencyNotification(ctx, isStart = firstStart, detailText = detail)
        }
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        priority: Int,
        customIntent: Intent? = null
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

        val openIntent = customIntent ?: Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_bolt_thin)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    }
}
