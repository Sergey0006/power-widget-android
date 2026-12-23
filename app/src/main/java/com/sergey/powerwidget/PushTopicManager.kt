package com.sergey.powerwidget

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/**
 * Управляет подписками на FCM-топики (Firebase Cloud Messaging) без хранения токенов на сервере:
 * - all_users: общие объявления (/broadcast) и городские аварии (ГАВ/СГАВ);
 * - queue_X_Y: изменения графика ЦЕК по избранным очередям пользователя с включёнными уведомлениями;
 * - sensor_<id>: мгновенные события выбранного пользователем датчика (только если датчик и уведомления включены).
 */
object PushTopicManager {

    const val TOPIC_ALL = "all_users"
    private const val KEY_SUBSCRIBED_TOPICS = "fcm_subscribed_topics_v1"

    fun queueTopic(queue: String): String =
        "queue_${queue.trim().replace(".", "_")}"

    fun sensorTopic(sensorId: String): String =
        "sensor_${sensorId.trim().replace(Regex("[^a-zA-Z0-9_.-]"), "_")}"

    /** Вычисляет целевой набор топиков исходя из текущих настроек пользователя. */
    fun computeDesiredTopics(context: Context): Set<String> {
        val desired = linkedSetOf(TOPIC_ALL)
        val notifiableFavs = QueuePrefs.getNotifiableFavorites(context)
        val schedEnabled = PowerNotificationManager.isScheduleNotifEnabled(context)
        val emergencyEnabled = PowerNotificationManager.isEmergencyNotifEnabled(context)
        val sensorEnabled = PowerNotificationManager.isSensorNotifEnabled(context)

        for (q in notifiableFavs) {
            if (schedEnabled || emergencyEnabled) {
                desired.add(queueTopic(q))
            }
            if (sensorEnabled && PowerRepository.isSensorTrackingEnabled(context, q)) {
                val activeSensorId = when (q) {
                    "1.2" -> PowerRepository.getPreferredSensor12(context)
                    "2.1" -> PowerRepository.getPreferredSensor21(context)
                    "4.1" -> PowerRepository.SENSOR_4_1_AVANGARDNA
                    else -> null
                }
                if (activeSensorId != null) {
                    desired.add(sensorTopic(activeSensorId))
                }
            }
        }
        return desired
    }

    /**
     * Синхронизирует подписки устройства с Firebase Messaging.
     * Безопасно ничего не делает на устройствах без GMS или если google-services.json не подключён.
     */
    fun syncSubscriptions(context: Context, force: Boolean = false) {
        val appCtx = context.applicationContext
        val fcm = try {
            if (FirebaseApp.getApps(appCtx).isEmpty()) {
                FirebaseApp.initializeApp(appCtx) ?: return
            }
            FirebaseMessaging.getInstance()
        } catch (_: Throwable) {
            return
        }

        val prefs = appCtx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val currentSaved = prefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet())?.toSet() ?: emptySet()
        val desired = computeDesiredTopics(appCtx)

        val toSubscribe = if (force) desired else (desired - currentSaved)
        val toUnsubscribe = currentSaved - desired

        if (toSubscribe.isEmpty() && toUnsubscribe.isEmpty()) return

        toSubscribe.forEach { topic ->
            try {
                fcm.subscribeToTopic(topic)
            } catch (_: Throwable) {
            }
        }
        toUnsubscribe.forEach { topic ->
            try {
                fcm.unsubscribeFromTopic(topic)
            } catch (_: Throwable) {
            }
        }

        prefs.edit().putStringSet(KEY_SUBSCRIBED_TOPICS, desired).apply()
    }
}
