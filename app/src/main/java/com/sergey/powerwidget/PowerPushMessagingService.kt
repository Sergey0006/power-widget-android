package com.sergey.powerwidget

import android.content.Intent
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Приёмник мгновенных push-сообщений Firebase Cloud Messaging (data-only, priority=high).
 * Просыпается за 1–3 секунды даже при закрытом приложении:
 * - локализует уведомление на язык пользователя (RU/UK/EN);
 * - проверяет пользовательские фильтры и исключает дубли с фоновым JobScheduler;
 * - мгновенно обновляет все виджеты на рабочем столе и перепланирует будильники.
 */
class PowerPushMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PushTopicManager.syncSubscriptions(applicationContext, force = true)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        if (data.isEmpty()) return

        val appCtx = applicationContext
        PowerNotificationManager.createChannels(appCtx)

        val event = data["event"]?.trim().orEmpty()

        // 1. Объявление разработчика (/broadcast) показываем сразу из payload без лишнего запроса к серверу
        if (event == "broadcast") {
            val bcId = data["id"]?.trim().orEmpty()
            val bcText = data["text"]?.trim().orEmpty()
            if (bcText.isNotEmpty()) {
                PowerNotificationManager.handlePushBroadcast(appCtx, bcId, bcText)
            }
            return
        }

        // 1.5. Уведомление о выходе новой версии приложения (GitHub Releases)
        if (event == "app_update") {
            val newVer = data["version"]?.trim().orEmpty()
            if (newVer.isNotEmpty()) {
                PowerNotificationManager.handleAppUpdateAvailable(appCtx, newVer)
            }
            return
        }

        // 2. События графика ЦЕК, датчика и ГАВ/СГАВ:
        // сервер только что сам отправил пуш, поэтому Render уже бодр — делаем быстрый fetchStatus
        val primaryQueue = QueuePrefs.getPrimaryQueue(appCtx)
        val targetQueue = data["queue"]?.trim()?.takeIf { it.isNotEmpty() } ?: primaryQueue
        val fetchOutcome = PowerRepository.fetchStatus(
            context = appCtx,
            queue = targetQueue,
            maxAttempts = 2,
            connectTimeoutMs = 4500,
            readTimeoutMs = 7000
        )

        if (fetchOutcome.status != null) {
            PowerNotificationManager.handleAllFavoritesUpdate(appCtx, allowNotify = true)
            NotificationScheduler.scheduleReminders(appCtx)
            refreshAllWidgets(appCtx)
            return
        }

        // 3. Резервный путь на случай, если сеть телефона мигнула во время fetchStatus, но push от датчика дошёл
        if (event == "sensor") {
            val sensorQueue = data["queue"]?.trim().orEmpty()
            val sensorId = data["sensor_id"]?.trim().orEmpty()
            val isOnStr = data["is_on"]?.trim().orEmpty()
            val since = data["since"]?.trim().orEmpty()
            if (sensorQueue.isNotEmpty() && (isOnStr == "1" || isOnStr == "0")) {
                PowerNotificationManager.handlePushSensorFallback(
                    context = appCtx,
                    queue = sensorQueue,
                    sensorId = sensorId,
                    isPowerOn = (isOnStr == "1"),
                    since = since
                )
            }
        }
    }

    private fun refreshAllWidgets(appCtx: android.content.Context) {
        listOf(
            PowerWidgetProvider::class.java,
            ColorPowerWidgetProvider::class.java,
            StripPowerWidgetProvider::class.java
        ).forEach { cls ->
            appCtx.sendBroadcast(Intent(appCtx, cls).apply {
                action = PowerWidgetProvider.ACTION_REFRESH
            })
        }
    }
}
