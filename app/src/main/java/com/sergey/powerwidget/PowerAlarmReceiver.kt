package com.sergey.powerwidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/**
 * Приёмник локальных будильников предупреждений (15/30 мин) и системных событий перезагрузки.
 */
class PowerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            NotificationScheduler.ACTION_SCHEDULE_REMINDER -> {
                if (!PowerNotificationManager.isRemindersEnabled(context)) {
                    NotificationScheduler.scheduleReminders(context)
                    return
                }

                val queue = intent.getStringExtra(NotificationScheduler.EXTRA_QUEUE) ?: "2.1"
                val isPowerOff = intent.getBooleanExtra(NotificationScheduler.EXTRA_IS_POWER_OFF, true)
                val eventHm = intent.getStringExtra(NotificationScheduler.EXTRA_EVENT_HM) ?: ""
                val leadMin = intent.getIntExtra(NotificationScheduler.EXTRA_LEAD_MIN, 15)
                val eventMillis = intent.getLongExtra(NotificationScheduler.EXTRA_EVENT_MILLIS, 0L)

                val activeQueue = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
                val isExpired = eventMillis > 0L && System.currentTimeMillis() >= eventMillis - 60_000L

                if (eventHm.isEmpty() || queue != activeQueue || isExpired) {
                    NotificationScheduler.scheduleReminders(context)
                    return
                }

                val pendingResult = goAsync()
                val appCtx = context.applicationContext
                thread {
                    try {
                        val freshCache = PowerRepository.getFreshOnlineFromCache(appCtx, queue, maxAgeMs = 60_000L)
                        val fetchedStatus = freshCache ?: PowerRepository.fetchStatus(
                            context = appCtx,
                            queue = queue,
                            maxAttempts = 1,
                            connectTimeoutMs = 3500,
                            readTimeoutMs = 3500
                        ).status
                        if (fetchedStatus != null && freshCache == null) {
                            PowerNotificationManager.handleStatusUpdate(appCtx, fetchedStatus, allowNotify = true)
                        }

                        val recentStatus = fetchedStatus ?: PowerRepository.getFreshOnlineFromCache(
                            appCtx,
                            queue,
                            maxAgeMs = 30 * 60_000L
                        )
                        val suppressByEmergency = recentStatus?.isEmergency == true
                        val suppressBySensor = recentStatus != null &&
                            recentStatus.hasSensor &&
                            recentStatus.sensorPower != null &&
                            ((!isPowerOff && recentStatus.sensorPower) || (isPowerOff && !recentStatus.sensorPower))

                        if (!suppressByEmergency && !suppressBySensor) {
                            PowerNotificationManager.showReminderNotification(
                                context = appCtx,
                                queue = queue,
                                isPowerOff = isPowerOff,
                                eventHm = eventHm,
                                leadMinutes = leadMin
                            )
                        }
                        NotificationScheduler.scheduleReminders(appCtx)
                    } finally {
                        try {
                            pendingResult.finish()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                PowerNotificationManager.createChannels(context)
                NotificationScheduler.syncAll(context)
            }
        }
    }
}
