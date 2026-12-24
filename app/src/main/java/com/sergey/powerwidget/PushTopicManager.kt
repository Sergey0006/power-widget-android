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
    private const val KEY_SUBSCRIBED_TOKEN = "fcm_subscribed_token_v1"
    private val syncLock = Any()

    fun queueTopic(queue: String): String =
        "queue_${queue.trim().replace(".", "_")}"

    fun sensorTopic(sensorId: String): String =
        "sensor_${sensorId.trim().replace(Regex("[^a-zA-Z0-9_.-]"), "_")}"

    /** Проверяет, есть ли неподтверждённые подписки/отписки FCM (или отсутствует сохранённый токен). */
    fun hasPendingChanges(context: Context): Boolean {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val savedToken = prefs.getString(KEY_SUBSCRIBED_TOKEN, null)
        if (savedToken.isNullOrBlank()) return true
        val confirmed = prefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet())?.toSet() ?: emptySet()
        return confirmed != computeDesiredTopics(appCtx)
    }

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
                    "1.2" -> PowerRepository.SENSOR_1_2_REPEATER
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
     * Подтверждает каждый топик в SharedPreferences ТОЛЬКО после успеха задачи Firebase,
     * а при смене FCM-токена (перенос бэкапа, переустановка) заново подписывает все топики.
     * Безопасно ничего не делает на устройствах без GMS или без сети.
     */
    fun syncSubscriptions(context: Context, force: Boolean = false) {
        val appCtx = context.applicationContext
        if (!PowerRepository.isNetworkAvailable(appCtx)) return

        val fcm = try {
            if (FirebaseApp.getApps(appCtx).isEmpty()) {
                FirebaseApp.initializeApp(appCtx) ?: return
            }
            FirebaseMessaging.getInstance()
        } catch (_: Throwable) {
            return
        }

        try {
            fcm.token.addOnSuccessListener { token ->
                if (token.isNullOrBlank()) return@addOnSuccessListener
                val toSubscribe: Set<String>
                val toUnsubscribe: Set<String>
                synchronized(syncLock) {
                    val prefs = appCtx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                    val savedToken = prefs.getString(KEY_SUBSCRIBED_TOKEN, null)
                    val tokenChanged = savedToken != token
                    val confirmed = if (tokenChanged) {
                        prefs.edit()
                            .putString(KEY_SUBSCRIBED_TOKEN, token)
                            .putStringSet(KEY_SUBSCRIBED_TOPICS, emptySet())
                            .apply()
                        emptySet()
                    } else {
                        prefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet())?.toSet() ?: emptySet()
                    }
                    val desired = computeDesiredTopics(appCtx)
                    val effectiveForce = force || tokenChanged
                    toSubscribe = if (effectiveForce) desired else (desired - confirmed)
                    toUnsubscribe = confirmed - desired
                }

                if (toSubscribe.isEmpty() && toUnsubscribe.isEmpty()) return@addOnSuccessListener

                toSubscribe.forEach { topic ->
                    try {
                        fcm.subscribeToTopic(topic).addOnSuccessListener {
                            markTopicConfirmed(appCtx, token, topic, subscribed = true)
                        }
                    } catch (_: Throwable) {
                    }
                }
                toUnsubscribe.forEach { topic ->
                    try {
                        fcm.unsubscribeFromTopic(topic).addOnSuccessListener {
                            markTopicConfirmed(appCtx, token, topic, subscribed = false)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun markTopicConfirmed(appCtx: Context, token: String, topic: String, subscribed: Boolean) {
        synchronized(syncLock) {
            val prefs = appCtx.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_SUBSCRIBED_TOKEN, null) != token) return
            val updated = HashSet<String>(prefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet()) ?: emptySet())
            val changed = if (subscribed) updated.add(topic) else updated.remove(topic)
            if (changed) {
                prefs.edit().putStringSet(KEY_SUBSCRIBED_TOPICS, updated).apply()
            }
        }
    }
}
