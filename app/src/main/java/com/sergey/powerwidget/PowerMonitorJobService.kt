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
                val queue = QueuePrefs.getPrimaryQueue(appCtx)
                val outcome = PowerRepository.fetchStatus(appCtx, queue)
                val status = outcome.status
                if (status != null) {
                    PowerNotificationManager.handleAllFavoritesUpdate(appCtx, allowNotify = true)
                    NotificationScheduler.scheduleReminders(appCtx)
                    // Самовосстановление FCM-подписок при появлении сети
                    PushTopicManager.syncSubscriptions(appCtx)
                    // Обновляем все активные виджеты свежими данными из фоновой синхронизации
                    listOf(
                        PowerWidgetProvider::class.java,
                        ColorPowerWidgetProvider::class.java,
                        StripPowerWidgetProvider::class.java
                    ).forEach { cls ->
                        appCtx.sendBroadcast(android.content.Intent(appCtx, cls).apply {
                            action = PowerWidgetProvider.ACTION_REFRESH
                        })
                    }
                }
                // Резервная проверка обновлений в фоне (раз в 12 ч) на случай устройств без Google Services
                if (AppUpdater.shouldRunAutoCheck(appCtx)) {
                    AppUpdater.fetchLatestUpdateInfo(appCtx, timeoutMs = 4000)?.let { upd ->
                        PowerNotificationManager.handleAppUpdateAvailable(appCtx, upd.version)
                    }
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
