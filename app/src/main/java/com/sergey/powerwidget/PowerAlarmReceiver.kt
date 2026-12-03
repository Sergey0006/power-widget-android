package com.sergey.powerwidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Приёмник локальных будильников предупреждений (15/30 мин) и системных событий перезагрузки.
 */
class PowerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            NotificationScheduler.ACTION_SCHEDULE_REMINDER -> {
                if (PowerNotificationManager.isRemindersEnabled(context)) {
                    val queue = intent.getStringExtra(NotificationScheduler.EXTRA_QUEUE) ?: "2.1"
                    val isPowerOff = intent.getBooleanExtra(NotificationScheduler.EXTRA_IS_POWER_OFF, true)
                    val eventHm = intent.getStringExtra(NotificationScheduler.EXTRA_EVENT_HM) ?: ""
                    val leadMin = intent.getIntExtra(NotificationScheduler.EXTRA_LEAD_MIN, 15)
                    val eventMillis = intent.getLongExtra(NotificationScheduler.EXTRA_EVENT_MILLIS, 0L)

                    val activeQueue = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
                    val isExpired = eventMillis > 0L && System.currentTimeMillis() >= eventMillis - 60_000L

                    if (eventHm.isNotEmpty() && queue == activeQueue && !isExpired) {
                        PowerNotificationManager.showReminderNotification(
                            context = context,
                            queue = queue,
                            isPowerOff = isPowerOff,
                            eventHm = eventHm,
                            leadMinutes = leadMin
                        )
                    }
                }
                NotificationScheduler.scheduleReminders(context)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                PowerNotificationManager.createChannels(context)
                NotificationScheduler.syncAll(context)
            }
        }
    }
}
