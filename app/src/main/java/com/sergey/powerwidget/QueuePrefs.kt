package com.sergey.powerwidget

import android.content.Context

/**
 * Централизованное управление списком всех очередей ЦЕК (1.1–6.2),
 * избранными очередями пользователя, основной очередью для уведомлений
 * и флагом прохождения первого запуска (onboarding) без потери данных при обновлении.
 */
object QueuePrefs {

    val ALL_QUEUES = listOf(
        "1.1", "1.2",
        "2.1", "2.2",
        "3.1", "3.2",
        "4.1", "4.2",
        "5.1", "5.2",
        "6.1", "6.2"
    )

    val DEFAULT_FAVORITES = listOf("1.2", "2.1", "4.1")
    val SENSOR_QUEUES = setOf("1.2", "2.1")
    const val MAX_FAVORITES = 4

    private const val KEY_FAVORITE_QUEUES = "favorite_queues_csv"
    private const val KEY_PRIMARY_QUEUE = "primary_notif_queue"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"

    fun hasSensor(queue: String): Boolean = queue in SENSOR_QUEUES

    /**
     * Возвращает true только при абсолютно первом запуске приложения.
     * Для пользователей, обновившихся со старых версий, мягко переносит данные и пропускает мастер.
     */
    fun needsOnboarding(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ONBOARDING_DONE, false)) {
            return false
        }
        val hasLegacyState = prefs.contains(PowerWidgetProvider.KEY_QUEUE) ||
            prefs.contains("cached_all_json") ||
            prefs.contains("user_repair_addresses") ||
            prefs.contains("widget_show_sensor_global")

        if (hasLegacyState) {
            val legacyQueue = prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE)
                ?.takeIf { it in ALL_QUEUES } ?: PowerWidgetProvider.DEFAULT_QUEUE
            val legacyFavs = if (legacyQueue in DEFAULT_FAVORITES) {
                DEFAULT_FAVORITES
            } else {
                listOf(legacyQueue) + DEFAULT_FAVORITES.take(MAX_FAVORITES - 1)
            }
            prefs.edit()
                .putBoolean(KEY_ONBOARDING_DONE, true)
                .putString(KEY_FAVORITE_QUEUES, legacyFavs.joinToString(","))
                .putString(KEY_PRIMARY_QUEUE, legacyQueue)
                .apply()
            return false
        }
        return true
    }

    fun markOnboardingDone(context: Context) {
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .apply()
    }

    /** Возвращает список избранных очередей (от 1 до MAX_FAVORITES) в сохранённом порядке. */
    fun getFavorites(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVORITE_QUEUES, null)
        val parsed = if (raw.isNullOrBlank()) {
            DEFAULT_FAVORITES
        } else {
            raw.split(",")
                .map { it.trim() }
                .filter { it in ALL_QUEUES }
                .distinct()
                .take(MAX_FAVORITES)
        }
        return if (parsed.isNotEmpty()) parsed else listOf(getPrimaryQueue(context))
    }

    /** Возвращает основную очередь (используется для уведомлений, напоминаний и старта). */
    fun getPrimaryQueue(context: Context): String {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val primary = prefs.getString(KEY_PRIMARY_QUEUE, null)?.takeIf { it in ALL_QUEUES }
        if (primary != null) return primary
        return prefs.getString(PowerWidgetProvider.KEY_QUEUE, PowerWidgetProvider.DEFAULT_QUEUE)
            ?.takeIf { it in ALL_QUEUES } ?: PowerWidgetProvider.DEFAULT_QUEUE
    }

    /** Возвращает очередь, открытую на главном экране (гарантирует наличие в избранном). */
    fun getSelectedViewQueue(context: Context): String {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PowerWidgetProvider.KEY_QUEUE, null)?.takeIf { it in ALL_QUEUES }
        val favs = getFavorites(context)
        return when {
            raw != null && raw in favs -> raw
            raw != null -> raw
            else -> getPrimaryQueue(context)
        }
    }

    /** Переключает просматриваемую вкладку на главном экране, не меняя основную очередь уведомлений. */
    fun setSelectedViewQueue(context: Context, queue: String) {
        if (queue !in ALL_QUEUES) return
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PowerWidgetProvider.KEY_QUEUE, queue)
            .apply()
    }

    /** Сохраняет набор избранных очередей и основную очередь для уведомлений. */
    fun saveFavorites(context: Context, favorites: List<String>, primaryQueue: String) {
        val cleaned = favorites
            .map { it.trim() }
            .filter { it in ALL_QUEUES }
            .distinct()
            .take(MAX_FAVORITES)
            .ifEmpty { listOf(PowerWidgetProvider.DEFAULT_QUEUE) }

        val safePrimary = if (primaryQueue in cleaned) primaryQueue else cleaned.first()

        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putString(KEY_FAVORITE_QUEUES, cleaned.joinToString(","))
            .putString(KEY_PRIMARY_QUEUE, safePrimary)
            .putString(PowerWidgetProvider.KEY_QUEUE, safePrimary)
            .apply()
    }
}
