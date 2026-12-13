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

    /** Реальные очереди г. Жёлтые Воды (по официальной подомовой базе ЦЕК). */
    val ZHOVTI_VODY_QUEUES = listOf("1.2", "2.1", "4.1", "6.1")

    val DEFAULT_FAVORITES = listOf("1.2", "2.1", "4.1")
    val SENSOR_QUEUES = setOf("1.2", "2.1", "4.1")
    const val MAX_FAVORITES = 4

    private const val KEY_FAVORITE_QUEUES = "favorite_queues_csv"
    private const val KEY_PRIMARY_QUEUE = "primary_notif_queue"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"
    private const val KEY_MUTED_NOTIF_QUEUES = "muted_notif_queues_csv"
    private const val KEY_ZHOVTI_VODY_ONLY = "filter_zhovti_vody_only"

    fun hasSensor(queue: String): Boolean = queue in SENSOR_QUEUES

    /** Включён ли фильтр только жёлтоводских очередей (1.2, 2.1, 4.1, 6.1). */
    fun isZhovtiVodyOnly(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_ZHOVTI_VODY_ONLY)) {
            return prefs.getBoolean(KEY_ZHOVTI_VODY_ONLY, true)
        }
        // Если пользователь ранее уже выбрал очередь вне Жёлтых Вод (например 3.1), не скрываем её по умолчанию
        val favs = getFavorites(context)
        return favs.all { it in ZHOVTI_VODY_QUEUES }
    }

    fun setZhovtiVodyOnly(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ZHOVTI_VODY_ONLY, enabled)
            .apply()
    }

    /** Возвращает список очередей с учётом активного фильтра (Жёлтые Воды — 4, или все ЦЕК — 12). */
    fun getVisibleQueues(context: Context): List<String> =
        if (isZhovtiVodyOnly(context)) ZHOVTI_VODY_QUEUES else ALL_QUEUES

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

    /** Формат подписи вкладок избранных очередей в зависимости от их количества и ширины экрана. */
    enum class QueueTabFormat {
        FULL,
        SHORT,
        NUMBER
    }

    /** Подбирает формат подписи вкладок очередей под их количество и ширину экрана в dp. */
    fun chooseQueueTabFormat(count: Int, screenWidthDp: Float): QueueTabFormat = when {
        count <= 1 -> QueueTabFormat.FULL
        count == 2 -> if (screenWidthDp >= 350f) QueueTabFormat.FULL else QueueTabFormat.SHORT
        count == 3 -> QueueTabFormat.SHORT
        else -> QueueTabFormat.NUMBER
    }

    /** Сортирует очереди строго по возрастанию номера (1.1 < 1.2 < ... < 6.2). */
    fun sortQueues(queues: Iterable<String>): List<String> =
        queues.map { it.trim() }
            .filter { it in ALL_QUEUES }
            .distinct()
            .sortedBy { ALL_QUEUES.indexOf(it) }

    /** Возвращает список избранных очередей (от 1 до MAX_FAVORITES), отсортированный по возрастанию. */
    fun getFavorites(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVORITE_QUEUES, null)
        val parsed = if (raw.isNullOrBlank()) {
            DEFAULT_FAVORITES
        } else {
            sortQueues(raw.split(",")).take(MAX_FAVORITES)
        }
        return if (parsed.isNotEmpty()) sortQueues(parsed) else listOf(getPrimaryQueue(context))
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

    /** Сохраняет набор избранных очередей (в порядке возрастания) и основную очередь для уведомлений. */
    fun saveFavorites(context: Context, favorites: List<String>, primaryQueue: String) {
        val cleaned = sortQueues(favorites)
            .take(MAX_FAVORITES)
            .ifEmpty { listOf(PowerWidgetProvider.DEFAULT_QUEUE) }

        val safePrimary = if (primaryQueue in cleaned) primaryQueue else cleaned.first()

        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val prevMuted = getMutedNotifQueues(context).filter { it in cleaned }

        prefs.edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putString(KEY_FAVORITE_QUEUES, cleaned.joinToString(","))
            .putString(KEY_PRIMARY_QUEUE, safePrimary)
            .putString(PowerWidgetProvider.KEY_QUEUE, safePrimary)
            .putString(KEY_MUTED_NOTIF_QUEUES, prevMuted.joinToString(","))
            .apply()
    }

    /** Возвращает множество избранных очередей, у которых отключён колокольчик уведомлений. */
    fun getMutedNotifQueues(context: Context): Set<String> {
        val raw = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MUTED_NOTIF_QUEUES, "")
            .orEmpty()
        if (raw.isBlank()) return emptySet()
        return raw.split(",").map { it.trim() }.filter { it in ALL_QUEUES }.toSet()
    }

    /** Возвращает true, если для очереди [queue] включены уведомления (по умолчанию включено для всех избранных). */
    fun isQueueNotifEnabled(context: Context, queue: String): Boolean {
        return queue !in getMutedNotifQueues(context)
    }

    /** Сохраняет множество приглушённых очередей (оставляя только входящие в избранное). */
    fun saveMutedNotifQueues(context: Context, muted: Set<String>) {
        val favs = getFavorites(context).toSet()
        val cleaned = muted.filter { it in favs }
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MUTED_NOTIF_QUEUES, cleaned.joinToString(","))
            .apply()
    }

    /** Включает или отключает уведомления для конкретной очереди [queue]. */
    fun setQueueNotifEnabled(context: Context, queue: String, enabled: Boolean) {
        val muted = getMutedNotifQueues(context).toMutableSet()
        if (enabled) muted.remove(queue) else if (queue in ALL_QUEUES) muted.add(queue)
        saveMutedNotifQueues(context, muted)
    }

    /** Возвращает избранные очереди со включёнными уведомлениями, отсортированные по возрастанию. */
    fun getNotifiableFavorites(context: Context): List<String> {
        val favs = getFavorites(context)
        val muted = getMutedNotifQueues(context)
        return favs.filter { it !in muted }
    }
}
