package com.sergey.powerwidget

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import kotlin.concurrent.thread

/**
 * Периодическая фоновая задача (примерно раз в 15 минут):
 * проверяет обновления графика ЦЕК и срабатывания датчика «СвітлоБот».
 */
class PowerMonitorJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        thread {
            try {
                val appCtx = applicationContext
                val prefs = appCtx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                val queue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE) ?: "2.1"
                val outcome = PowerRepository.fetchStatus(appCtx, queue)
                val status = outcome.status
                if (status != null) {
                    PowerNotificationManager.handleStatusUpdate(appCtx, status, allowNotify = true)
                    NotificationScheduler.scheduleReminders(appCtx)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
