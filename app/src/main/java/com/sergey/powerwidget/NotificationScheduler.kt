package com.sergey.powerwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Планировщик локальных предупреждений (AlarmManager, работает без интернета)
 * и периодической фоновой проверки изменений графика и датчика (JobScheduler).
 */
object NotificationScheduler {

    const val ACTION_SCHEDULE_REMINDER = "com.sergey.powerwidget.ACTION_SCHEDULE_REMINDER"
    const val EXTRA_QUEUE = "extra_queue"
    const val EXTRA_IS_POWER_OFF = "extra_is_power_off"
    const val EXTRA_EVENT_HM = "extra_event_hm"
    const val EXTRA_LEAD_MIN = "extra_lead_min"
    const val EXTRA_EVENT_MILLIS = "extra_event_millis"

    private const val MAX_ALARMS = 10
    private const val BASE_REQUEST_CODE = 4100
    private const val MONITOR_JOB_ID = 7201

    private data class TransitionEvent(
        val queue: String,
        val notifyMillis: Long,
        val eventMillis: Long,
        val isPowerOff: Boolean,
        val eventHm: String
    )

    /** Возвращает очереди, по которым активны будильники-напоминания за 15/30 мин. */
    fun getReminderTargetQueues(context: Context): List<String> {
        return if (PowerNotificationManager.isRemindersAllFavorites(context)) {
            QueuePrefs.getNotifiableFavorites(context)
        } else {
            val primary = QueuePrefs.getPrimaryQueue(context)
            if (QueuePrefs.isQueueNotifEnabled(context, primary)) listOf(primary) else emptyList()
        }
    }

    /** Синхронизирует локальные напоминания, фоновую проверку и FCM-подписки. */
    fun syncAll(context: Context) {
        scheduleReminders(context)
        syncBackgroundMonitor(context)
        PushTopicManager.syncSubscriptions(context)
    }

    /** Планирует до 6 ближайших предупреждений за 15 или 30 минут по сохранённому графику. */
    fun scheduleReminders(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        cancelExistingAlarms(context, alarmManager)

        if (!PowerNotificationManager.isRemindersEnabled(context)) return

        val targetQueues = getReminderTargetQueues(context)
        if (targetQueues.isEmpty()) return

        val leadMinutes = PowerNotificationManager.getLeadMinutes(context)
        val kyivZone = ZoneId.of(PowerRepository.KYIV_TZ_ID)
        val todayDate = LocalDate.now(kyivZone)
        val nowMillis = System.currentTimeMillis()
        val events = mutableListOf<TransitionEvent>()

        for (queue in targetQueues) {
            val status = PowerRepository.getCachedStatus(context, queue) ?: continue
            val rawIntervals = mutableListOf<Pair<Int, Int>>()
            status.scheduleToday.forEach { raw ->
                parseIntervalMinutes(raw, dayOffsetMinutes = 0)?.let { rawIntervals.add(it) }
            }
            status.scheduleTomorrow.forEach { raw ->
                parseIntervalMinutes(raw, dayOffsetMinutes = 1440)?.let { rawIntervals.add(it) }
            }
            if (rawIntervals.isEmpty()) continue

            // Склеиваем соприкасающиеся интервалы (например 23:00-24:00 и 00:00-06:00), чтобы не слать лишних уведомлений в полночь
            val sorted = rawIntervals.sortedBy { it.first }
            val merged = mutableListOf<Pair<Int, Int>>()
            for (iv in sorted) {
                if (merged.isEmpty()) {
                    merged.add(iv)
                } else {
                    val last = merged.last()
                    if (iv.first <= last.second) {
                        merged[merged.lastIndex] = last.first to maxOf(last.second, iv.second)
                    } else {
                        merged.add(iv)
                    }
                }
            }

            for ((startMin, endMin) in merged) {
                val offEventMillis = absMinToKyivMillis(todayDate, startMin, kyivZone)
                val offNotifyMillis = offEventMillis - leadMinutes * 60_000L
                if (offNotifyMillis > nowMillis + 5_000L) {
                    events.add(
                        TransitionEvent(
                            queue = queue,
                            notifyMillis = offNotifyMillis,
                            eventMillis = offEventMillis,
                            isPowerOff = true,
                            eventHm = formatAbsMinuteHm(startMin)
                        )
                    )
                }

                val onEventMillis = absMinToKyivMillis(todayDate, endMin, kyivZone)
                val onNotifyMillis = onEventMillis - leadMinutes * 60_000L
                if (onNotifyMillis > nowMillis + 5_000L) {
                    events.add(
                        TransitionEvent(
                            queue = queue,
                            notifyMillis = onNotifyMillis,
                            eventMillis = onEventMillis,
                            isPowerOff = false,
                            eventHm = formatAbsMinuteHm(endMin)
                        )
                    )
                }
            }
        }

        events.sortedBy { it.notifyMillis }
            .take(MAX_ALARMS)
            .forEachIndexed { index, event ->
                val intent = Intent(context, PowerAlarmReceiver::class.java).apply {
                    action = ACTION_SCHEDULE_REMINDER
                    putExtra(EXTRA_QUEUE, event.queue)
                    putExtra(EXTRA_IS_POWER_OFF, event.isPowerOff)
                    putExtra(EXTRA_EVENT_HM, event.eventHm)
                    putExtra(EXTRA_LEAD_MIN, leadMinutes)
                    putExtra(EXTRA_EVENT_MILLIS, event.eventMillis)
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    BASE_REQUEST_CODE + index,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                scheduleAlarmCompat(alarmManager, event.notifyMillis, pendingIntent)
            }
    }

    /** Запускает или останавливает периодическую фоновую проверку изменений ЦЕК и датчика (раз в 15 минут). */
    fun syncBackgroundMonitor(context: Context) {
        val jobScheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val needMonitor = PowerNotificationManager.isScheduleNotifEnabled(context) ||
            PowerNotificationManager.isSensorNotifEnabled(context) ||
            PowerNotificationManager.isEmergencyNotifEnabled(context)

        if (!needMonitor) {
            jobScheduler.cancel(MONITOR_JOB_ID)
            return
        }

        if (jobScheduler.getPendingJob(MONITOR_JOB_ID) != null) return

        val periodMs = maxOf(15 * 60 * 1000L, JobInfo.getMinPeriodMillis())
        val jobInfo = JobInfo.Builder(
            MONITOR_JOB_ID,
            ComponentName(context, PowerMonitorJobService::class.java)
        )
            .setPeriodic(periodMs)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()

        jobScheduler.schedule(jobInfo)
    }

    private fun cancelExistingAlarms(context: Context, alarmManager: AlarmManager) {
        for (i in 0 until 12) {
            val intent = Intent(context, PowerAlarmReceiver::class.java).apply {
                action = ACTION_SCHEDULE_REMINDER
            }
            val pi = PendingIntent.getBroadcast(
                context,
                BASE_REQUEST_CODE + i,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun scheduleAlarmCompat(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun parseIntervalMinutes(raw: String, dayOffsetMinutes: Int): Pair<Int, Int>? {
        val (s, e) = PowerRepository.parseIntervalAcrossMidnight(raw) ?: return null
        return (dayOffsetMinutes + s) to (dayOffsetMinutes + e)
    }

    /** DST-безопасный перевод абсолютных минут от начала суток в миллисекунды по Киеву. */
    fun absMinToKyivMillis(
        baseDate: LocalDate,
        absMin: Int,
        kyivZone: ZoneId = ZoneId.of(PowerRepository.KYIV_TZ_ID)
    ): Long {
        val dayOffset = Math.floorDiv(absMin, 1440).toLong()
        val minOfDay = Math.floorMod(absMin, 1440)
        val targetDate = baseDate.plusDays(dayOffset)
        val targetTime = LocalTime.of(minOfDay / 60, minOfDay % 60)
        return targetDate.atTime(targetTime).atZone(kyivZone).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
    }

    private fun formatAbsMinuteHm(absMinute: Int): String {
        val mod = ((absMinute % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", mod / 60, mod % 60)
    }
}
