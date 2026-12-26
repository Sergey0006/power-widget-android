package com.sergey.powerwidget

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Запись в мини-истории срабатываний датчика.
 */
data class SensorHistoryItem(
    val isPowerOn: Boolean,
    val time: String,   // "HH:MM"
    val date: String    // "yyyy-MM-dd"
)

/**
 * Запись о плановом или аварийном ремонте по городу с сайта ЦЕК.
 */
data class RepairOutageItem(
    val type: String,
    val isAccident: Boolean,
    val addresses: String,
    val reason: String,
    val start: String,
    val end: String
)

/** Информационное объявление от разработчика (/broadcast). */
data class BroadcastNotice(
    val id: String,
    val text: String,
    val createdAt: String = ""
)

/**
 * Единая модель состояния электроснабжения для приложения и виджетов.
 */
data class PowerStatusData(
    val queue: String,
    val isPowerOn: Boolean,
    val nowTime: String,
    val dayRu: String,
    val nextEventTime: String,
    val nextEventType: String, // "on", "off" или ""
    val nextEventText: String,
    val scheduleToday: List<String>,
    val scheduleTomorrow: List<String>,
    val totalOffToday: String,
    val hasSensor: Boolean,
    val sensorText: String,
    val isFromCache: Boolean,
    val sensorPower: Boolean? = null,
    val sensorSince: String = "",
    val widgetSensorText: String = "",
    val nextEventShort: String = "",
    val isNextEventTomorrow: Boolean = false,
    val isEmergency: Boolean = false,
    val emergencyText: String = "",
    val urgentNote: String = "",
    val scheduleUpdatedAt: String = "",
    val repairs: List<RepairOutageItem> = emptyList(),
    val isSensorConfigured: Boolean = false,
    val secondarySensorHint: String = "",
    val broadcast: BroadcastNotice? = null
)

/**
 * Результат сетевого запроса к серверу.
 */
data class FetchOutcome(
    val status: PowerStatusData?,
    val errorMessage: String? = null
)

/**
 * Сводка состояния по всем 12 очередям ЦЕК для выдвижной боковой панели.
 */
data class CityQueuesSummary(
    val items: List<PowerStatusData>,
    val powerOnCount: Int,
    val avgOffMinutes: Int,
    val updatedHm: String,
    val isFromCache: Boolean
)

/**
 * Детальный разбор суточного баланса: общие итоги, прошедшая и оставшаяся части суток.
 */
data class DayBreakdownStats(
    val onMinutes: Int,
    val offMinutes: Int,
    val onPercent: Int,
    val passedOnMinutes: Int,
    val passedOffMinutes: Int,
    val remainingOnMinutes: Int,
    val remainingOffMinutes: Int
)

/**
 * Единое хранилище данных о графиках отключений:
 * - сетевая загрузка статуса по очереди;
 * - кэширование последнего успешного JSON и даты по каждой очереди;
 * - локальный пересчёт статуса, таймера и баланса суток в офлайн-режиме;
 * - накопление мини-истории событий датчика.
 */
object PowerRepository {
    private const val BASE_API_URL = "https://pm-schedule-bot.onrender.com/api/status?queue="
    private const val PREFS_NAME = "power_widget_prefs"
    private const val KEY_CACHED_JSON_PREFIX = "cached_json_"
    private const val KEY_CACHED_DATE_PREFIX = "cached_date_"
    private const val KEY_CACHED_ALL_JSON = "cached_all_json"
    private const val KEY_CACHED_ALL_DATE = "cached_all_date"
    private const val KEY_CACHED_ALL_TIME_MS = "cached_all_time_ms"
    private const val KEY_SENSOR_HISTORY_PREFIX = "sensor_history_"
    private const val KEY_PREFERRED_SENSOR_2_1 = "preferred_sensor_2_1"
    private const val KEY_SENSOR_TRACKING_PREFIX = "sensor_tracking_enabled_"
    private const val KEY_CHANNEL_SYNC_MS_PREFIX = "channel_hist_sync_ms_"
    private const val MAX_SENSOR_HISTORY_ITEMS = 30

    /** Часовой пояс графиков ЦЕК; 'Europe/Kiev' есть во всех версиях tzdata, включая старые Android. */
    const val KYIV_TZ_ID = "Europe/Kiev"
    private val kyivZoneId: ZoneId = ZoneId.of(KYIV_TZ_ID)

    const val SENSOR_1_2_REPEATER = "xiaomi_1_2"

    const val SENSOR_2_1_HRUSHEVSKOHO = "svitlobot_7037"
    const val SENSOR_2_1_MUDROHO = "svitlobot_ZhovtoVody"
    const val SENSOR_4_1_AVANGARDNA = "svitlobot_Avangardna125"
    /** Отдельный ключ истории для датчика Авангардна, 125 (не смешивается с датчиком очереди 4.1). */
    const val STORAGE_KEY_4_1_AVANGARDNA = "4.1_avangardna"

    fun getPreferredSensor21(context: Context): String {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PREFERRED_SENSOR_2_1, SENSOR_2_1_HRUSHEVSKOHO)
        return if (raw == SENSOR_2_1_MUDROHO) SENSOR_2_1_MUDROHO else SENSOR_2_1_HRUSHEVSKOHO
    }

    fun setPreferredSensor21(context: Context, sensorId: String) {
        val safe = if (sensorId == SENSOR_2_1_MUDROHO) SENSOR_2_1_MUDROHO else SENSOR_2_1_HRUSHEVSKOHO
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFERRED_SENSOR_2_1, safe)
            .apply()
        PowerNotificationManager.syncSensorNotifBaseline(context, "2.1")
    }

    /** Включено ли отслеживание датчика для конкретной очереди (по умолчанию true). */
    fun isSensorTrackingEnabled(context: Context, queue: String): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SENSOR_TRACKING_PREFIX + queue, true)
    }

    /** Сохраняет выбор пользователя: учитывать датчик для очереди или ориентироваться только на график. */
    fun setSensorTrackingEnabled(context: Context, queue: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SENSOR_TRACKING_PREFIX + queue, enabled)
            .apply()
        PowerNotificationManager.syncSensorNotifBaseline(context, queue)
    }

    fun historyStorageKey(context: Context, queue: String): String {
        if (queue == "2.1" && getPreferredSensor21(context) == SENSOR_2_1_MUDROHO) return "2.1_mudroho"
        if (queue == "4.1" && !isDefault41SensorActive(context)) return STORAGE_KEY_4_1_AVANGARDNA
        return queue
    }

    /** Совпадает с логикой resolveEffectiveSensorObj: для 4.1 штатный датчик очереди имеет приоритет. */
    private fun isDefault41SensorActive(context: Context): Boolean {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CACHED_ALL_JSON, null) ?: return false
        return try {
            JSONObject(raw).optJSONObject("all_queues")?.optJSONObject("4.1")
                ?.optJSONObject("sensor")?.optBoolean("has_sensor", false) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildSensorObjFromMapPoint(mapSensors: JSONArray?, targetId: String): JSONObject? {
        if (mapSensors == null) return null
        for (i in 0 until mapSensors.length()) {
            val item = mapSensors.optJSONObject(i) ?: continue
            if (item.optString("id", "") == targetId) {
                val hasPower = !item.isNull("power")
                return JSONObject().apply {
                    put("has_sensor", hasPower)
                    put("configured", true)
                    if (hasPower) {
                        put("power", item.optBoolean("power", true))
                    }
                    put("since", item.optString("since", ""))
                    put("event_date", item.optString("event_date", ""))
                }
            }
        }
        return null
    }

    private fun resolveEffectiveSensorObj(
        context: Context,
        queue: String,
        queueObj: JSONObject,
        rootJson: JSONObject
    ): JSONObject? {
        val defaultSensor = queueObj.optJSONObject("sensor")
        val mapSensors = rootJson.optJSONArray("map_sensors")
        if (queue == "2.1" && getPreferredSensor21(context) == SENSOR_2_1_MUDROHO) {
            return buildSensorObjFromMapPoint(mapSensors, SENSOR_2_1_MUDROHO)
                ?: JSONObject().put("has_sensor", false).put("configured", true)
        }
        if (queue == "4.1") {
            if (defaultSensor?.optBoolean("has_sensor", false) == true) {
                return defaultSensor
            }
            buildSensorObjFromMapPoint(mapSensors, SENSOR_4_1_AVANGARDNA)?.let { return it }
        }
        return defaultSensor
    }

    /**
     * Подгружает актуальную историю срабатываний датчика из Neon DB API (/api/sensors/history)
     * для всех очередей с датчиками (1.2, оба датчика 2.1, 4.1 Авангардна 125).
     * Если БД временно недоступна — тихо использует резервный разбор t.me/s/<channel>.
     * Возвращает true, если удалось получить и обновить события.
     */
    fun syncDirectSvitlobotHistoryIfNeeded(context: Context, queue: String, force: Boolean = false): Boolean {
        if (!isSensorTrackingEnabled(context, queue)) return false
        val sensorId: String
        val storageKey: String
        val tgChannel: String?
        when {
            queue == "1.2" -> {
                sensorId = SENSOR_1_2_REPEATER
                storageKey = "1.2"
                tgChannel = null
            }
            queue == "2.1" && getPreferredSensor21(context) == SENSOR_2_1_MUDROHO -> {
                sensorId = SENSOR_2_1_MUDROHO
                storageKey = "2.1_mudroho"
                tgChannel = SENSOR_2_1_MUDROHO
            }
            queue == "2.1" -> {
                sensorId = SENSOR_2_1_HRUSHEVSKOHO
                storageKey = "2.1"
                tgChannel = SENSOR_2_1_HRUSHEVSKOHO
            }
            queue == "4.1" -> {
                sensorId = SENSOR_4_1_AVANGARDNA
                storageKey = historyStorageKey(context, queue)
                tgChannel = SENSOR_4_1_AVANGARDNA
            }
            else -> return false
        }
        if (!isNetworkAvailable(context)) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSync = prefs.getLong(KEY_CHANNEL_SYNC_MS_PREFIX + storageKey, 0L)
        val existing = readSensorHistory(prefs, storageKey)
        if (!force && existing.size >= 3 && (System.currentTimeMillis() - lastSync) in 0..180_000L) {
            return false
        }

        val todayIso = formatIsoDate(kyivCalendar())
        val historyArr = fetchSensorHistoryFromNeonApi(sensorId)
            ?: (if (tgChannel != null) fetchSensorHistoryFromTelegramChannel(tgChannel, todayIso) else null)
            ?: return false

        if (historyArr.length() == 0) return false

        val syntheticQ = JSONObject().put(
            "sensor",
            JSONObject().put("has_sensor", true).put("history", historyArr)
        )
        appendSensorHistoryForQueue(prefs, storageKey, syntheticQ, todayIso)
        prefs.edit().putLong(KEY_CHANNEL_SYNC_MS_PREFIX + storageKey, System.currentTimeMillis()).apply()
        return true
    }

    /** Загружает чистую JSON-историю датчика из нашего сервера (Neon PostgreSQL). */
    private fun fetchSensorHistoryFromNeonApi(sensorId: String): JSONArray? {
        var conn: HttpURLConnection? = null
        return try {
            val url = "https://pm-schedule-bot.onrender.com/api/sensors/history?sensor_id=$sensorId&limit=30"
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 7000
                useCaches = false
                setRequestProperty("User-Agent", "PowerWidgetAndroid")
            }
            if (conn.responseCode != 200) return null
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) return null
            val events = json.optJSONArray("events") ?: return null
            if (events.length() == 0) return null
            val out = JSONArray()
            for (i in 0 until events.length()) {
                val ev = events.optJSONObject(i) ?: continue
                val hm = normalizeHm(ev.optString("event_time", "").trim()) ?: continue
                val date = normalizeIsoDate(ev.optString("event_date", "")) ?: continue
                out.put(JSONObject().apply {
                    put("power", ev.optBoolean("is_on", true))
                    put("time", hm)
                    put("date", date)
                })
            }
            if (out.length() > 0) out else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Резервный разбор публичной страницы канала Світлобота (на случай недоступности Neon API). */
    private fun fetchSensorHistoryFromTelegramChannel(channel: String, todayIso: String): JSONArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://t.me/s/$channel").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 5000
                useCaches = false
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode != 200) return null
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            val msgRegex = Regex("""<div class="tgme_widget_message_text[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL))
            val dtRegex = Regex("""<time datetime="([^"]+)"""")
            val eventRegex = Regex("""(🟢|🔴)\s*(\d{1,2}:\d{2})\s+Світло\s+(з['’ʼ]?явилося|зникло)""", RegexOption.IGNORE_CASE)
            val tagStrip = Regex("""<[^>]+>""")

            val historyArr = JSONArray()
            val chunks = html.split("tgme_widget_message_wrap")
            for (chunk in chunks.drop(1)) {
                val txtRaw = msgRegex.find(chunk)?.groupValues?.get(1) ?: continue
                val decoded = txtRaw
                    .replace("<br/>", "\n")
                    .replace("<br>", "\n")
                    .replace("&#39;", "'")
                    .replace("&#x27;", "'")
                    .replace("&apos;", "'")
                    .replace("&nbsp;", " ")
                val cleanTxt = tagStrip.replace(decoded, " ")
                val evMatch = eventRegex.find(cleanTxt) ?: continue
                val icon = evMatch.groupValues[1]
                var hm = evMatch.groupValues[2].trim()
                if (hm.length == 4) hm = "0$hm"
                val isOn = icon == "🟢" || evMatch.groupValues[3].lowercase().contains("явилося")
                val dtIso = dtRegex.find(chunk)?.groupValues?.get(1).orEmpty()
                val evDate = try {
                    if (dtIso.isNotEmpty()) {
                        resolvePostDateForTime(dtIso, hm)
                    } else todayIso
                } catch (_: Exception) {
                    todayIso
                }
                historyArr.put(JSONObject().apply {
                    put("power", isOn)
                    put("time", hm)
                    put("date", evDate)
                })
            }
            if (historyArr.length() > 0) historyArr else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Свежий статус, предварительно загруженный на экране SplashActivity. */
    @Volatile
    var preloadedStatus: PowerStatusData? = null

    /** Быстрая проверка наличия интернет-соединения, чтобы не ждать таймаутов в офлайне. */
    fun isNetworkAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Загружает актуальный статус с сервера (с повтором при обрывах слабого канала)
     * и сохраняет единый снимок для всех очередей в кэш.
     */
    fun fetchStatus(
        context: Context,
        queue: String,
        maxAttempts: Int = 2,
        connectTimeoutMs: Int = 8000,
        readTimeoutMs: Int = 10000
    ): FetchOutcome {
        val ctx = LocaleHelper.wrap(context)
        if (!isNetworkAvailable(context)) {
            return FetchOutcome(status = null, errorMessage = ctx.getString(R.string.toast_connection_error))
        }

        val attempts = maxAttempts.coerceAtLeast(1)
        var lastError: String? = null

        for (attempt in 1..attempts) {
            var conn: HttpURLConnection? = null
            try {
                val extraMs = (attempt - 1) * 4000
                conn = (URL(BASE_API_URL + queue).openConnection() as HttpURLConnection).apply {
                    connectTimeout = connectTimeoutMs + extraMs
                    readTimeout = readTimeoutMs + extraMs
                    useCaches = false
                }

                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    saveCache(context, queue, body, json)
                    recordSensorHistoryFromJson(context, queue, json)
                    return FetchOutcome(status = parseOnlineJson(context, queue, json, isFromCache = false))
                } else {
                    lastError = ctx.getString(R.string.server_error_code_fmt, code)
                    if (code !in 500..599) {
                        return FetchOutcome(status = null, errorMessage = lastError)
                    }
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage ?: ctx.getString(R.string.toast_connection_error)
            } finally {
                conn?.disconnect()
            }

            if (attempt < attempts) {
                try {
                    Thread.sleep(900L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        return FetchOutcome(status = null, errorMessage = lastError ?: ctx.getString(R.string.toast_connection_error))
    }

    /**
     * Возвращает кэшированный статус для указанной очереди (из общего снимка all_queues
     * или индивидуального кэша), пересчитанный на текущую минуту устройства.
     */
    fun getCachedStatus(context: Context, queue: String): PowerStatusData? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val allJson = prefs.getString(KEY_CACHED_ALL_JSON, null)
        val allDate = prefs.getString(KEY_CACHED_ALL_DATE, null)
        if (!allJson.isNullOrEmpty()) {
            try {
                recalculateOffline(context, queue, JSONObject(allJson), allDate)?.let { return it }
            } catch (_: Exception) {
            }
        }

        val rawJson = prefs.getString(KEY_CACHED_JSON_PREFIX + queue, null) ?: return null
        val cachedDate = prefs.getString(KEY_CACHED_DATE_PREFIX + queue, null)

        return try {
            val json = JSONObject(rawJson)
            recalculateOffline(context, queue, json, cachedDate)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Если свежий общий снимок всех очередей загружен недавно (до maxAgeMs),
     * возвращает онлайн-статус для выбранной очереди без лишнего запроса в сеть.
     */
    fun getFreshOnlineFromCache(context: Context, queue: String, maxAgeMs: Long = 90_000L): PowerStatusData? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedMs = prefs.getLong(KEY_CACHED_ALL_TIME_MS, 0L)
        val age = System.currentTimeMillis() - savedMs
        if (age !in 0..maxAgeMs) return null
        val todayIso = formatIsoDate(kyivCalendar())
        val savedDate = prefs.getString(KEY_CACHED_ALL_DATE, null)
        if (savedDate != null && savedDate != todayIso) return null
        val allJson = prefs.getString(KEY_CACHED_ALL_JSON, null) ?: return null
        return try {
            val jsonObj = JSONObject(allJson)
            refreshOnlineTimestamp(context, parseOnlineJson(context, queue, jsonObj, isFromCache = false))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Строит сводку по всем 12 очередям ЦЕК из общего кэша `all_queues` без дополнительных сетевых запросов.
     */
    fun getAllQueuesOverview(context: Context, freshMaxAgeMs: Long = 300_000L): CityQueuesSummary {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedMs = prefs.getLong(KEY_CACHED_ALL_TIME_MS, 0L)
        val age = System.currentTimeMillis() - savedMs
        val allJson = prefs.getString(KEY_CACHED_ALL_JSON, null)
        val allDate = prefs.getString(KEY_CACHED_ALL_DATE, null)
        val todayIso = formatIsoDate(kyivCalendar())
        val isFreshOnline = (age in 0..freshMaxAgeMs) && (allDate == null || allDate == todayIso)
        val liveNow = currentHm()

        val jsonObj = if (!allJson.isNullOrEmpty()) {
            try {
                JSONObject(allJson)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val items = QueuePrefs.getVisibleQueues(context).mapNotNull { q ->
            if (jsonObj != null) {
                val parsed = if (isFreshOnline) {
                    refreshOnlineTimestamp(context, parseOnlineJson(context, q, jsonObj, isFromCache = false), liveNow)
                } else {
                    recalculateOffline(context, q, jsonObj, allDate)
                }
                parsed ?: getCachedStatus(context, q)
            } else {
                getCachedStatus(context, q)
            }
        }
        val updatedHm = items.firstOrNull()?.nowTime?.takeIf { it.isNotEmpty() } ?: liveNow
        return buildCitySummaryFromStatuses(items, updatedHm, isFromCache = !isFreshOnline)
    }

    fun buildCitySummaryFromStatuses(
        items: List<PowerStatusData>,
        updatedHm: String,
        isFromCache: Boolean
    ): CityQueuesSummary {
        val powerOnCount = items.count { it.isPowerOn }
        val avgOffMinutes = if (items.isNotEmpty()) {
            items.sumOf { totalOffMinutes(it.scheduleToday) } / items.size
        } else {
            0
        }
        return CityQueuesSummary(
            items = items,
            powerOnCount = powerOnCount,
            avgOffMinutes = avgOffMinutes,
            updatedHm = updatedHm,
            isFromCache = isFromCache
        )
    }

    private fun refreshOnlineTimestamp(
        context: Context,
        parsed: PowerStatusData?,
        liveNow: String = currentHm()
    ): PowerStatusData? {
        if (parsed == null) return null
        val ctx = LocaleHelper.wrap(context)
        val adjusted = recomputeEventForLiveTime(parsed, liveNow)
        val refreshedShort = if (adjusted.nextEventType.isNotEmpty() && adjusted.nextEventTime.isNotEmpty()) {
            buildShortEventText(ctx, adjusted.nextEventType, adjusted.nextEventTime, adjusted.isNextEventTomorrow)
        } else {
            ""
        }
        val refreshedText = if (adjusted.nextEventType.isNotEmpty() && adjusted.nextEventTime.isNotEmpty()) {
            val rem = remainingMinutes(liveNow, adjusted.nextEventTime, adjusted.isNextEventTomorrow) ?: 0
            buildWidgetEventText(ctx, adjusted.nextEventType, adjusted.nextEventTime, rem, adjusted.isNextEventTomorrow)
        } else {
            ""
        }
        return adjusted.copy(
            nowTime = liveNow,
            nextEventShort = refreshedShort,
            nextEventText = refreshedText
        )
    }

    /** Пересчитывает закэшированный онлайн-статус, если за время жизни кэша пройдена граница окна графика. */
    fun recomputeEventForLiveTime(parsed: PowerStatusData, liveNow: String): PowerStatusData {
        val liveMin = hmToMinutes(liveNow) ?: return parsed
        val rawTargetMin = hmToMinutes(parsed.nextEventTime)
        // Конец сегодняшнего окна "00:00" соответствует 1440 мин, а не 0 мин — иначе в 23:55 сработал бы ложный пересчёт.
        val effectiveTargetMin = if (rawTargetMin == 0 && !parsed.isNextEventTomorrow) 1440 else rawTargetMin
        val crossedBoundary = !parsed.isNextEventTomorrow && effectiveTargetMin != null && liveMin >= effectiveTargetMin
        if (!crossedBoundary) return parsed

        val sched = computeScheduleEvent(liveMin, parsed.scheduleToday, parsed.scheduleTomorrow)
        val actualOn = if (parsed.hasSensor && parsed.sensorPower != null) parsed.sensorPower else sched.isPowerOn
        val synced = syncNextEventWithPowerState(
            actualPowerOn = actualOn,
            nowMin = liveMin,
            todayList = parsed.scheduleToday,
            tomorrowList = parsed.scheduleTomorrow,
            nextEventType = sched.nextEventType,
            nextEventTime = sched.nextEventTime,
            isTomorrowEvent = sched.isTomorrow
        )
        return parsed.copy(
            isPowerOn = actualOn,
            nextEventType = synced.nextEventType,
            nextEventTime = synced.nextEventTime,
            isNextEventTomorrow = synced.isTomorrow
        )
    }

    /**
     * Возвращает сохранённую мини-историю срабатываний датчика (от новых к старым).
     */
    fun getSensorHistory(context: Context, queue: String): List<SensorHistoryItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storageKey = historyStorageKey(context, queue)
        val saved = readSensorHistory(prefs, storageKey)
        if (saved.isNotEmpty()) return saved

        // Если история ещё не успела сохраниться отдельно, пробуем извлечь текущее событие из кэша
        val rawJson = prefs.getString(KEY_CACHED_ALL_JSON, null)
            ?: prefs.getString(KEY_CACHED_JSON_PREFIX + queue, null)
            ?: return emptyList()
        return try {
            val json = JSONObject(rawJson)
            recordSensorHistoryFromJson(context, queue, json)
            readSensorHistory(prefs, storageKey)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Возвращает актуальный закэшированный на сегодня список ремонтов ЦЕК по Жёлтым Водам. */
    fun getCachedRepairs(context: Context): List<RepairOutageItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cal = kyivCalendar()
        val todayIso = formatIsoDate(cal)
        val cachedDate = prefs.getString(KEY_CACHED_ALL_DATE, null)
        if (cachedDate != todayIso) return emptyList()
        val allJson = prefs.getString(KEY_CACHED_ALL_JSON, null) ?: return emptyList()
        return try {
            val json = JSONObject(allJson)
            filterActiveRepairs(parseRepairs(json.optJSONArray("repairs")), cal)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCache(context: Context, queue: String, rawJson: String, json: JSONObject? = null) {
        val cacheDate = json?.let { normalizeIsoDate(it.optString("date", "")) }
            ?: formatIsoDate(kyivCalendar())
        val hasAllQueues = json?.optJSONObject("all_queues") != null
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (hasAllQueues) {
            // Единый снимок для всех очередей — удаляем старые поочередные дубли, чтобы не раздувать XML
            editor.putString(KEY_CACHED_ALL_JSON, rawJson)
                .putString(KEY_CACHED_ALL_DATE, cacheDate)
                .putLong(KEY_CACHED_ALL_TIME_MS, System.currentTimeMillis())
            for (q in QueuePrefs.ALL_QUEUES) {
                editor.remove(KEY_CACHED_JSON_PREFIX + q)
                    .remove(KEY_CACHED_DATE_PREFIX + q)
            }
        } else {
            editor.putString(KEY_CACHED_JSON_PREFIX + queue, rawJson)
                .putString(KEY_CACHED_DATE_PREFIX + queue, cacheDate)
        }
        editor.apply()
    }

    private fun resolveQueueJson(json: JSONObject, queue: String): JSONObject? {
        json.optJSONObject("all_queues")?.optJSONObject(queue)?.let { return it }
        val active = json.optJSONObject("active_queue") ?: return null
        val activeName = active.optString("queue", "")
        return if (activeName.isEmpty() || activeName == queue) active else null
    }

    private fun recordSensorHistoryFromJson(context: Context, fallbackQueue: String, json: JSONObject) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fallbackDate = normalizeIsoDate(json.optString("date", "")) ?: formatIsoDate(kyivCalendar())
        val allQueuesObj = json.optJSONObject("all_queues")

        if (allQueuesObj != null) {
            val keys = allQueuesObj.keys()
            while (keys.hasNext()) {
                val q = keys.next()
                val qObj = allQueuesObj.optJSONObject(q) ?: continue
                appendSensorHistoryForQueue(prefs, q, qObj, fallbackDate)
            }
        } else {
            val activeQ = json.optJSONObject("active_queue") ?: return
            appendSensorHistoryForQueue(prefs, fallbackQueue, activeQ, fallbackDate)
        }

        // Отдельно фиксируем события из map_sensors для альтернативного датчика 2.1 и датчика 4.1
        val mapSensors = json.optJSONArray("map_sensors")
        buildSensorObjFromMapPoint(mapSensors, SENSOR_2_1_MUDROHO)?.let { sObj ->
            appendSensorHistoryForQueue(prefs, "2.1_mudroho", JSONObject().put("sensor", sObj), fallbackDate)
        }
        buildSensorObjFromMapPoint(mapSensors, SENSOR_4_1_AVANGARDNA)?.let { sObj ->
            appendSensorHistoryForQueue(prefs, STORAGE_KEY_4_1_AVANGARDNA, JSONObject().put("sensor", sObj), fallbackDate)
        }
    }

    private fun appendSensorHistoryForQueue(
        prefs: android.content.SharedPreferences,
        queue: String,
        queueObj: JSONObject,
        fallbackDate: String
    ) {
        val sensorObj = queueObj.optJSONObject("sensor") ?: return
        if (!sensorObj.optBoolean("has_sensor", false)) return

        val merged = mutableListOf<SensorHistoryItem>()

        // Подхватываем историю с сервера, если он её передаёт в массиве sensor.history
        val serverItems = mutableListOf<SensorHistoryItem>()
        val serverHistory = sensorObj.optJSONArray("history")
        if (serverHistory != null) {
            for (i in 0 until serverHistory.length()) {
                val item = serverHistory.optJSONObject(i) ?: continue
                val time = normalizeHm(item.optString("time", item.optString("since", "")).trim()) ?: continue
                val date = normalizeIsoDate(item.optString("date", item.optString("event_date", "")))
                    ?: fallbackDate
                val power = item.optBoolean("power", true)
                serverItems.add(SensorHistoryItem(isPowerOn = power, time = time, date = date))
            }
        }

        // Если сервер прислал полную историю (>= 3 записей, как Світлобот), считаем её авторитетной
        // за покрытый ею период и оставляем из локального кэша только более старые записи.
        val savedLocal = readSensorHistory(prefs, queue)
        if (serverItems.size >= 3) {
            val oldestServerKey = serverItems.minOf { "${it.date} ${it.time}" }
            merged.addAll(savedLocal.filter { "${it.date} ${it.time}" < oldestServerKey })
            merged.addAll(serverItems)
        } else {
            merged.addAll(savedLocal)
            merged.addAll(serverItems)
        }

        // Добавляем текущее состояние датчика
        val since = normalizeHm(sensorObj.optString("since", "").trim()).orEmpty()
        if (since.isNotEmpty() && !sensorObj.isNull("power")) {
            val eventDate = normalizeIsoDate(sensorObj.optString("event_date", "")) ?: fallbackDate
            val power = sensorObj.optBoolean("power", true)
            merged.add(SensorHistoryItem(isPowerOn = power, time = since, date = eventDate))
        }

        // Отсекаем фантомные записи «из будущего» (при рассинхроне дат / переходе через полночь)
        val nowCal = kyivCalendar()
        val todayIso = formatIsoDate(nowCal)
        val nowPlusGraceMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE) + 5

        val chronological = merged
            .filter { item ->
                val itemMin = hmToMinutes(item.time) ?: return@filter false
                when {
                    item.date > todayIso -> false
                    item.date == todayIso && itemMin > nowPlusGraceMin -> false
                    else -> true
                }
            }
            .distinctBy { "${it.date}|${it.time}|${it.isPowerOn}" }
            .sortedBy { "${it.date} ${it.time}" }

        // Схлопываем подряд идущие одинаковые статусы (например, ложную метку рестарта Render
        // для Xiaomi-датчика, когда свет и так уже был включён) — сохраняем более раннее начало.
        val dedupedChrono = mutableListOf<SensorHistoryItem>()
        for (item in chronological) {
            if (dedupedChrono.isEmpty() || dedupedChrono.last().isPowerOn != item.isPowerOn) {
                dedupedChrono.add(item)
            }
        }

        val cleaned = dedupedChrono
            .asReversed()
            .take(MAX_SENSOR_HISTORY_ITEMS)

        val arr = JSONArray()
        for (item in cleaned) {
            arr.put(JSONObject().apply {
                put("power", item.isPowerOn)
                put("time", item.time)
                put("date", item.date)
            })
        }
        prefs.edit().putString(KEY_SENSOR_HISTORY_PREFIX + queue, arr.toString()).apply()
    }

    private fun readSensorHistory(prefs: android.content.SharedPreferences, queue: String): List<SensorHistoryItem> {
        val raw = prefs.getString(KEY_SENSOR_HISTORY_PREFIX + queue, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<SensorHistoryItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val time = normalizeHm(obj.optString("time", "").trim()).orEmpty()
                val date = obj.optString("date", "").trim()
                if (time.isNotEmpty() && date.isNotEmpty()) {
                    result.add(
                        SensorHistoryItem(
                            isPowerOn = obj.optBoolean("power", true),
                            time = time,
                            date = date
                        )
                    )
                }
            }
            result.sortedByDescending { "${it.date} ${it.time}" }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizeIsoDate(raw: String): String? {
        val trimmed = raw.trim()
        if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(trimmed)) return trimmed
        if (Regex("\\d{2}\\.\\d{2}\\.\\d{4}").matches(trimmed)) {
            val p = trimmed.split(".")
            return "${p[2]}-${p[1]}-${p[0]}"
        }
        return null
    }

    private fun parseOnlineJson(context: Context, queue: String, json: JSONObject, isFromCache: Boolean): PowerStatusData? {
        val ctx = LocaleHelper.wrap(context)
        val activeQ = resolveQueueJson(json, queue) ?: return null
        val sensorObj = resolveEffectiveSensorObj(context, queue, activeQ, json)
        val rawHasSensor = sensorObj?.optBoolean("has_sensor", false) == true
        val isSensorConfigured = rawHasSensor || (sensorObj?.optBoolean("configured", false) == true)
        val isTrackingEnabled = isSensorTrackingEnabled(context, queue)
        val hasSensor = rawHasSensor && isTrackingEnabled

        val sensorPower: Boolean?
        val sensorSince: String
        val sensorText: String
        val widgetSensorText: String

        if (isSensorConfigured && !isTrackingEnabled) {
            sensorPower = null
            sensorSince = ""
            sensorText = ctx.getString(R.string.sensor_tracking_disabled)
            widgetSensorText = ""
        } else if (hasSensor && sensorObj != null) {
            val sPower = if (sensorObj.isNull("power")) {
                activeQ.optBoolean("power", true)
            } else {
                sensorObj.optBoolean("power", true)
            }
            val rawSince = sensorObj.optString("since", "").trim()
            val historySince = getSensorHistory(context, queue)
                .firstOrNull()
                ?.takeIf { it.isPowerOn == sPower && it.time.isNotEmpty() }
                ?.time
            // Если после перезапуска Render сервер прислал сброшенное время старта (например 22:43),
            // а в склеенной локальной истории сохранено истинное начало текущего состояния (21:01), берём его.
            val sSince = historySince ?: rawSince
            val sinceSuffix = if (sSince.isNotEmpty()) ctx.getString(R.string.sensor_since_fmt, sSince) else ""
            sensorPower = sPower
            sensorSince = sSince
            sensorText = ctx.getString(
                if (sPower) R.string.sensor_online_on else R.string.sensor_online_off,
                sinceSuffix
            )
            widgetSensorText = ctx.getString(
                if (sPower) R.string.widget_sensor_on else R.string.widget_sensor_off,
                sinceSuffix
            )
        } else {
            sensorPower = null
            sensorSince = ""
            sensorText = ctx.getString(
                if (isSensorConfigured) R.string.sensor_waiting_signal_fmt else R.string.sensor_not_connected_fmt,
                queue
            )
            widgetSensorText = ""
        }

        val nowTime = json.optString("now", currentHm())
        val todayList = jsonArrayToList(activeQ.optJSONArray("schedule_today"))
        val tomorrowList = jsonArrayToList(activeQ.optJSONArray("schedule_tomorrow"))
        val nowMin = hmToMinutes(nowTime) ?: 0

        val actualPowerOn: Boolean
        var nextEventType: String
        var nextEventTime: String
        var isTomorrowEvent: Boolean
        val rawNextText = activeQ.optString("next_event_text", "")

        if (isSensorConfigured && !isTrackingEnabled) {
            // Пользователь отключил датчик: считаем статус и ближайшее событие строго по графику ЦЕК,
            // игнорируя серверные поля power/next_event_*, в которые мог быть подмешан датчик.
            val sched = computeScheduleEvent(nowMin, todayList, tomorrowList)
            actualPowerOn = sched.isPowerOn
            nextEventType = sched.nextEventType
            nextEventTime = sched.nextEventTime
            isTomorrowEvent = sched.isTomorrow
        } else {
            actualPowerOn = if (hasSensor && sensorPower != null) sensorPower else activeQ.optBoolean("power", true)
            val rawType = activeQ.optString("next_event_type", "")
            nextEventType = if (rawType == "on" || rawType == "off") rawType else ""
            val rawNextTime = activeQ.optString("next_event_time", "")
            nextEventTime = Regex("\\d{1,2}:\\d{2}").find(rawNextTime)?.value?.let {
                if (it.length == 4) "0$it" else it
            } ?: ""
            isTomorrowEvent = activeQ.optBoolean("is_next_event_tomorrow", false) ||
                rawNextTime.contains("завтра", ignoreCase = true) ||
                rawNextText.contains("завтра", ignoreCase = true)

            // Клиентская защита: синхронизируем ближайшее событие с фактическим состоянием выбранного датчика
            val synced = syncNextEventWithPowerState(
                actualPowerOn = actualPowerOn,
                nowMin = nowMin,
                todayList = todayList,
                tomorrowList = tomorrowList,
                nextEventType = nextEventType,
                nextEventTime = nextEventTime,
                isTomorrowEvent = isTomorrowEvent
            )
            nextEventType = synced.nextEventType
            nextEventTime = synced.nextEventTime
            isTomorrowEvent = synced.isTomorrow
        }

        val nextEventShort: String
        val nextEventText: String
        if (nextEventType.isNotEmpty() && nextEventTime.isNotEmpty()) {
            val remMins = remainingMinutes(nowTime, nextEventTime, isTomorrowEvent) ?: 0
            nextEventShort = buildShortEventText(ctx, nextEventType, nextEventTime, isTomorrowEvent)
            nextEventText = buildWidgetEventText(ctx, nextEventType, nextEventTime, remMins, isTomorrowEvent)
        } else {
            nextEventShort = ""
            nextEventText = if (actualPowerOn && todayList.isEmpty() && tomorrowList.isEmpty()) "" else rawNextText
        }

        val dayIso = normalizeIsoDate(json.optString("date", ""))
        val dayLocalized = if (dayIso != null) {
            parseIsoCalendar(dayIso)?.let { formatLocalizedDay(ctx, it) } ?: json.optString("day_ru", "")
        } else {
            json.optString("day_ru", "")
        }
        val totalOffStr = formatDuration(ctx, totalOffMinutes(todayList))
        val (isEmergency, emergencyText, urgentNote) = resolveQueueAlerts(queue, json, activeQ, allowTodayAlerts = true)
        val scheduleUpdatedAt = json.optString("schedule_updated_at", "").trim()
        val repairs = parseRepairs(json.optJSONArray("repairs"))
        val broadcast = parseBroadcast(json.optJSONObject("broadcast"))
        val secondaryHint = if (isTrackingEnabled) {
            buildSecondarySensorHint(ctx, context, queue, activeQ, json, sensorPower)
        } else {
            ""
        }

        return PowerStatusData(
            queue = queue,
            isPowerOn = actualPowerOn,
            nowTime = nowTime,
            dayRu = dayLocalized,
            nextEventTime = nextEventTime,
            nextEventType = nextEventType,
            nextEventText = nextEventText,
            scheduleToday = todayList,
            scheduleTomorrow = tomorrowList,
            totalOffToday = totalOffStr,
            hasSensor = hasSensor,
            sensorText = sensorText,
            isFromCache = isFromCache,
            sensorPower = sensorPower,
            sensorSince = sensorSince,
            widgetSensorText = widgetSensorText,
            nextEventShort = nextEventShort,
            isNextEventTomorrow = isTomorrowEvent,
            isEmergency = isEmergency,
            emergencyText = emergencyText,
            urgentNote = urgentNote,
            scheduleUpdatedAt = scheduleUpdatedAt,
            repairs = repairs,
            isSensorConfigured = isSensorConfigured,
            secondarySensorHint = secondaryHint,
            broadcast = broadcast
        )
    }

    data class ScheduleEventCalc(
        val isPowerOn: Boolean,
        val nextEventType: String,
        val nextEventTime: String,
        val isTomorrow: Boolean
    )

    fun computeScheduleEvent(
        nowMin: Int,
        todayList: List<String>,
        tomorrowList: List<String>
    ): ScheduleEventCalc {
        val parsedToday = todayList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
        val parsedTomorrow = tomorrowList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
        val activeOff = parsedToday.firstOrNull { (start, end) -> nowMin in start until end }
        if (activeOff != null) {
            var endMinTotal = activeOff.second
            if (endMinTotal == 1440 && parsedTomorrow.isNotEmpty() && parsedTomorrow.first().first == 0) {
                endMinTotal = 1440 + parsedTomorrow.first().second
            }
            val displayEndHm = when (endMinTotal) {
                1440 -> "00:00"
                2880 -> "24:00"
                else -> {
                    val displayEndMin = endMinTotal % 1440
                    String.format(Locale.US, "%02d:%02d", displayEndMin / 60, displayEndMin % 60)
                }
            }
            return ScheduleEventCalc(
                isPowerOn = false,
                nextEventType = "on",
                nextEventTime = displayEndHm,
                isTomorrow = endMinTotal > 1440
            )
        }
        val nextToday = parsedToday.firstOrNull { it.first > nowMin }
        if (nextToday != null) {
            val startHm = String.format(Locale.US, "%02d:%02d", nextToday.first / 60, nextToday.first % 60)
            return ScheduleEventCalc(
                isPowerOn = true,
                nextEventType = "off",
                nextEventTime = startHm,
                isTomorrow = false
            )
        }
        if (parsedTomorrow.isNotEmpty()) {
            val nextTom = parsedTomorrow.first()
            val startHm = String.format(Locale.US, "%02d:%02d", nextTom.first / 60, nextTom.first % 60)
            return ScheduleEventCalc(
                isPowerOn = true,
                nextEventType = "off",
                nextEventTime = startHm,
                isTomorrow = true
            )
        }
        return ScheduleEventCalc(isPowerOn = true, nextEventType = "", nextEventTime = "", isTomorrow = false)
    }

    fun syncNextEventWithPowerState(
        actualPowerOn: Boolean,
        nowMin: Int,
        todayList: List<String>,
        tomorrowList: List<String>,
        nextEventType: String,
        nextEventTime: String,
        isTomorrowEvent: Boolean
    ): ScheduleEventCalc {
        if (actualPowerOn && nextEventType == "on") {
            val nextToday = todayList.mapNotNull { parseInterval(it) }
                .sortedBy { it.first }
                .firstOrNull { it.first > nowMin }
            if (nextToday != null) {
                return ScheduleEventCalc(
                    isPowerOn = true,
                    nextEventType = "off",
                    nextEventTime = String.format(Locale.US, "%02d:%02d", nextToday.first / 60, nextToday.first % 60),
                    isTomorrow = false
                )
            }
            val firstTomorrow = tomorrowList.mapNotNull { parseInterval(it) }.minByOrNull { it.first }
            if (firstTomorrow != null) {
                return ScheduleEventCalc(
                    isPowerOn = true,
                    nextEventType = "off",
                    nextEventTime = String.format(Locale.US, "%02d:%02d", firstTomorrow.first / 60, firstTomorrow.first % 60),
                    isTomorrow = true
                )
            }
            return ScheduleEventCalc(isPowerOn = true, nextEventType = "", nextEventTime = "", isTomorrow = false)
        } else if (!actualPowerOn && nextEventType == "off") {
            val parsedToday = todayList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
            val parsedTomorrow = tomorrowList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
            val activeWindow = parsedToday.firstOrNull { nowMin in it.first until it.second }
            if (activeWindow != null) {
                var endMinTotal = activeWindow.second
                if (endMinTotal == 1440 && parsedTomorrow.isNotEmpty() && parsedTomorrow.first().first == 0) {
                    endMinTotal = 1440 + parsedTomorrow.first().second
                }
                val displayEndHm = when (endMinTotal) {
                    1440 -> "00:00"
                    2880 -> "24:00"
                    else -> {
                        val displayEndMin = endMinTotal % 1440
                        String.format(Locale.US, "%02d:%02d", displayEndMin / 60, displayEndMin % 60)
                    }
                }
                return ScheduleEventCalc(
                    isPowerOn = false,
                    nextEventType = "on",
                    nextEventTime = displayEndHm,
                    isTomorrow = endMinTotal > 1440
                )
            }
            return ScheduleEventCalc(isPowerOn = false, nextEventType = "", nextEventTime = "", isTomorrow = false)
        }
        return ScheduleEventCalc(
            isPowerOn = actualPowerOn,
            nextEventType = nextEventType,
            nextEventTime = nextEventTime,
            isTomorrow = isTomorrowEvent
        )
    }

    private fun recalculateOffline(context: Context, queue: String, json: JSONObject, cachedDate: String?): PowerStatusData? {
        val ctx = LocaleHelper.wrap(context)
        val activeQ = resolveQueueJson(json, queue) ?: return null
        val cal = kyivCalendar()
        val todayIso = formatIsoDate(cal)
        val yesterdayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayIso = formatIsoDate(yesterdayCal)

        val rawToday = jsonArrayToList(activeQ.optJSONArray("schedule_today"))
        val rawTomorrow = jsonArrayToList(activeQ.optJSONArray("schedule_tomorrow"))

        // Если кэш вчерашний, переносим график «на завтра» в «на сегодня»
        val (todayList, tomorrowList) = when (cachedDate) {
            todayIso -> rawToday to rawTomorrow
            yesterdayIso -> rawTomorrow to emptyList()
            else -> emptyList<String>() to emptyList()
        }

        val nowHour = cal.get(Calendar.HOUR_OF_DAY)
        val nowMinute = cal.get(Calendar.MINUTE)
        val nowMin = nowHour * 60 + nowMinute
        val nowHm = String.format(Locale.US, "%02d:%02d", nowHour, nowMinute)
        val dayLocalized = formatLocalizedDay(ctx, cal)

        val parsedToday = todayList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
        val parsedTomorrow = tomorrowList.mapNotNull { parseInterval(it) }.sortedBy { it.first }

        val activeOff = parsedToday.firstOrNull { (start, end) -> nowMin in start until end }
        val isPowerOn = activeOff == null

        var nextEventTime = ""
        var nextEventType = ""
        var nextEventText = ""
        var nextEventShort = ""
        var isTomorrowEvent = false

        if (!isPowerOn && activeOff != null) {
            nextEventType = "on"
            var endMinTotal = activeOff.second
            // Если отключение до 24:00, а на завтра начинается с 00:00 — объединяем интервал
            if (endMinTotal == 1440 && parsedTomorrow.isNotEmpty() && parsedTomorrow.first().first == 0) {
                endMinTotal = 1440 + parsedTomorrow.first().second
            }
            isTomorrowEvent = endMinTotal > 1440
            val displayEndHm = when (endMinTotal) {
                1440 -> "00:00"
                2880 -> "24:00"
                else -> {
                    val displayEndMin = endMinTotal % 1440
                    String.format(Locale.US, "%02d:%02d", displayEndMin / 60, displayEndMin % 60)
                }
            }
            nextEventTime = displayEndHm
            val remaining = remainingMinutes(nowHm, displayEndHm, isTomorrowEvent) ?: (endMinTotal - nowMin).coerceAtLeast(0)
            nextEventText = buildWidgetEventText(ctx, "on", displayEndHm, remaining, isTomorrow = isTomorrowEvent)
            nextEventShort = buildShortEventText(ctx, "on", displayEndHm, isTomorrow = isTomorrowEvent)
        } else {
            val nextToday = parsedToday.firstOrNull { it.first > nowMin }
            if (nextToday != null) {
                nextEventType = "off"
                val startHm = String.format(Locale.US, "%02d:%02d", nextToday.first / 60, nextToday.first % 60)
                nextEventTime = startHm
                val remaining = nextToday.first - nowMin
                nextEventText = buildWidgetEventText(ctx, "off", startHm, remaining, isTomorrow = false)
                nextEventShort = buildShortEventText(ctx, "off", startHm, isTomorrow = false)
            } else if (parsedTomorrow.isNotEmpty()) {
                nextEventType = "off"
                isTomorrowEvent = true
                val nextTom = parsedTomorrow.first()
                val startHm = String.format(Locale.US, "%02d:%02d", nextTom.first / 60, nextTom.first % 60)
                nextEventTime = startHm
                val remaining = (1440 - nowMin) + nextTom.first
                nextEventText = buildWidgetEventText(ctx, "off", startHm, remaining, isTomorrow = true)
                nextEventShort = buildShortEventText(ctx, "off", startHm, isTomorrow = true)
            }
        }

        val offMinutes = totalOffMinutes(todayList)
        val totalOffStr = formatDuration(ctx, offMinutes)

        val sensorObj = resolveEffectiveSensorObj(context, queue, activeQ, json)
        val rawHasSensor = sensorObj?.optBoolean("has_sensor", false) == true
        val isSensorConfigured = rawHasSensor || (sensorObj?.optBoolean("configured", false) == true)
        val isTrackingEnabled = isSensorTrackingEnabled(context, queue)
        val hasSensor = rawHasSensor && isTrackingEnabled
        val sensorText = when {
            isSensorConfigured && !isTrackingEnabled -> ctx.getString(R.string.sensor_tracking_disabled)
            hasSensor -> ctx.getString(R.string.sensor_offline_with_sensor)
            isSensorConfigured -> ctx.getString(R.string.sensor_waiting_signal_fmt, queue)
            else -> ctx.getString(R.string.sensor_offline_no_sensor)
        }
        val widgetSensorText = if (hasSensor) ctx.getString(R.string.widget_sensor_offline) else ""
        val (isEmergency, emergencyText, urgentNote) = resolveQueueAlerts(
            queue, json, activeQ, allowTodayAlerts = (cachedDate == todayIso)
        )
        val scheduleUpdatedAt = if (cachedDate == todayIso) json.optString("schedule_updated_at", "").trim() else ""
        val repairs = if (cachedDate == todayIso) filterActiveRepairs(parseRepairs(json.optJSONArray("repairs")), cal) else emptyList()

        return PowerStatusData(
            queue = queue,
            isPowerOn = isPowerOn,
            nowTime = nowHm,
            dayRu = dayLocalized,
            nextEventTime = nextEventTime,
            nextEventType = nextEventType,
            nextEventText = nextEventText,
            scheduleToday = todayList,
            scheduleTomorrow = tomorrowList,
            totalOffToday = totalOffStr,
            hasSensor = hasSensor,
            sensorText = sensorText,
            isFromCache = true,
            sensorPower = null,
            sensorSince = "",
            widgetSensorText = widgetSensorText,
            nextEventShort = nextEventShort,
            isNextEventTomorrow = isTomorrowEvent,
            isEmergency = isEmergency,
            emergencyText = emergencyText,
            urgentNote = urgentNote,
            scheduleUpdatedAt = scheduleUpdatedAt,
            repairs = repairs,
            isSensorConfigured = isSensorConfigured
        )
    }

    fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.optString(i)
            if (item.isNotEmpty()) list.add(item)
        }
        return list
    }

    private fun parseBroadcast(obj: JSONObject?): BroadcastNotice? {
        if (obj == null) return null
        val id = obj.optString("id", "").trim()
        val text = obj.optString("text", "").trim()
        if (id.isEmpty() || text.isEmpty()) return null
        return BroadcastNotice(id = id, text = text, createdAt = obj.optString("created_at", "").trim())
    }

    /**
     * Формирует короткую подсказку со второго датчика очереди (1.2 или 2.1),
     * ТОЛЬКО если его статус расходится с выбранным основным датчиком.
     */
    private fun buildSecondarySensorHint(
        ctx: Context,
        rawContext: Context,
        queue: String,
        queueObj: JSONObject,
        rootJson: JSONObject,
        primaryPower: Boolean?
    ): String {
        if (primaryPower == null) return ""
        val mapSensors = rootJson.optJSONArray("map_sensors")
        val (otherObj, otherShortName) = when (queue) {
            "2.1" -> {
                if (getPreferredSensor21(rawContext) == SENSOR_2_1_MUDROHO) {
                    queueObj.optJSONObject("sensor") to ctx.getString(R.string.sensor_short_hrush70)
                } else {
                    buildSensorObjFromMapPoint(mapSensors, SENSOR_2_1_MUDROHO) to ctx.getString(R.string.sensor_short_mudroho8)
                }
            }
            else -> return ""
        }
        if (otherObj == null || !otherObj.optBoolean("has_sensor", false) || otherObj.isNull("power")) {
            return ""
        }
        val otherPower = otherObj.optBoolean("power", primaryPower)
        if (otherPower == primaryPower) return ""
        val fmtRes = if (otherPower) R.string.sensor_secondary_on_fmt else R.string.sensor_secondary_off_fmt
        return ctx.getString(fmtRes, otherShortName)
    }

    private fun parseRepairs(arr: JSONArray?): List<RepairOutageItem> {
        if (arr == null) return emptyList()
        val list = mutableListOf<RepairOutageItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val addresses = obj.optString("addresses", "").trim()
            if (addresses.isEmpty()) continue
            list.add(
                RepairOutageItem(
                    type = obj.optString("type", "").trim(),
                    isAccident = obj.optBoolean("is_accident", false),
                    addresses = addresses,
                    reason = obj.optString("reason", "").trim(),
                    start = obj.optString("start", "").trim(),
                    end = obj.optString("end", "").trim()
                )
            )
        }
        return list
    }

    private fun filterActiveRepairs(items: List<RepairOutageItem>, nowCal: Calendar): List<RepairOutageItem> {
        if (items.isEmpty()) return emptyList()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(KYIV_TZ_ID)
        }
        val nowMs = nowCal.timeInMillis
        return items.filter { item ->
            if (item.end.length >= 16) {
                try {
                    val endDate = sdf.parse(item.end.substring(0, 16))
                    if (endDate != null && nowMs > endDate.time) {
                        return@filter false
                    }
                } catch (_: Exception) {
                }
            }
            true
        }
    }

    /** Формирует наглядное сравнение «Было → Стало» для уведомления об изменении графика. */
    fun buildScheduleDiffText(
        context: Context,
        oldIntervals: List<String>,
        newIntervals: List<String>
    ): String {
        val ctx = LocaleHelper.wrap(context)
        val oldClean = oldIntervals.map { it.trim() }.filter { it.isNotEmpty() }
        val newClean = newIntervals.map { it.trim() }.filter { it.isNotEmpty() }
        if (oldClean == newClean) return ""

        val oldSet = oldClean.toSet()
        val newSet = newClean.toSet()
        val removed = oldClean.filter { it !in newSet }
        val added = newClean.filter { it !in oldSet }

        val lines = mutableListOf<String>()
        if (removed.isNotEmpty()) {
            lines.add(ctx.getString(R.string.notif_diff_removed_fmt, removed.joinToString(", ") { it.replace("-", " – ") }))
        }
        if (added.isNotEmpty()) {
            lines.add(ctx.getString(R.string.notif_diff_added_fmt, added.joinToString(", ") { it.replace("-", " – ") }))
        }

        val oldMins = totalOffMinutes(oldClean)
        val newMins = totalOffMinutes(newClean)
        val delta = newMins - oldMins
        val oldTxt = formatDuration(ctx, oldMins)
        val newTxt = formatDuration(ctx, newMins)
        when {
            delta > 0 -> lines.add(ctx.getString(R.string.notif_diff_delta_plus_fmt, oldTxt, newTxt, formatDuration(ctx, delta)))
            delta < 0 -> lines.add(ctx.getString(R.string.notif_diff_delta_minus_fmt, oldTxt, newTxt, formatDuration(ctx, -delta)))
            else -> lines.add(ctx.getString(R.string.notif_diff_delta_same_fmt, newTxt))
        }
        return lines.joinToString("\n")
    }

    /** Форматирует список интервалов для виджета (в Large по 2 в ряд, если больше 4). */
    fun formatWidgetTimeline(intervals: List<String>, isLarge: Boolean): String {
        if (!isLarge) return "📅 " + intervals.joinToString(", ")
        return if (intervals.size > 4) {
            intervals.chunked(2).joinToString("\n") { row ->
                row.joinToString("   ") { "• $it" }
            }
        } else {
            "• " + intervals.joinToString("\n• ")
        }
    }

    fun formatRemainingTimer(nowHm: String, targetHm: String, isTomorrow: Boolean = false): String {
        val diff = remainingMinutes(nowHm, targetHm, isTomorrow) ?: return "--:--"
        if (diff == 0) return "00:00"
        return String.format(Locale.US, "%02d:%02d", diff / 60, diff % 60)
    }

    fun totalOffMinutes(intervals: List<String>): Int {
        var total = 0
        for (item in intervals) {
            val pair = parseInterval(item) ?: continue
            total += pair.second - pair.first
        }
        return total.coerceIn(0, 1440)
    }

    /** Вычисляет общий суточный баланс и разбивку на прошедшую/будущую части дня. */
    fun computeDayBreakdown(intervals: List<String>, nowMin: Int): DayBreakdownStats {
        val clampedNow = nowMin.coerceIn(0, 1440)
        var totalOff = 0
        var passedOff = 0
        var remainingOff = 0

        for (item in intervals) {
            val (s, e) = parseInterval(item) ?: continue
            totalOff += (e - s)
            if (s < clampedNow) {
                passedOff += (minOf(e, clampedNow) - s).coerceAtLeast(0)
            }
            if (e > clampedNow) {
                remainingOff += (e - maxOf(s, clampedNow)).coerceAtLeast(0)
            }
        }

        val offMinutes = totalOff.coerceIn(0, 1440)
        val onMinutes = (1440 - offMinutes).coerceIn(0, 1440)
        val onPercent = ((onMinutes * 100.0) / 1440.0).roundToInt().coerceIn(0, 100)
        val safePassedOff = passedOff.coerceIn(0, clampedNow)
        val safePassedOn = (clampedNow - safePassedOff).coerceAtLeast(0)
        val safeRemOff = remainingOff.coerceIn(0, 1440 - clampedNow)
        val safeRemOn = ((1440 - clampedNow) - safeRemOff).coerceAtLeast(0)

        return DayBreakdownStats(
            onMinutes = onMinutes,
            offMinutes = offMinutes,
            onPercent = onPercent,
            passedOnMinutes = safePassedOn,
            passedOffMinutes = safePassedOff,
            remainingOnMinutes = safeRemOn,
            remainingOffMinutes = safeRemOff
        )
    }

    /**
     * Строит фактический + оставшийся плановый график для «Волны суток» и «Баланса суток»:
     * - прошедшая часть дня [0..nowMin) корректируется по истории и текущему статусу датчика (если он есть);
     * - если по датчику свет включили раньше конца текущего планового отключения, его остаток [nowMin..end) очищается;
     * - официальный список интервалов ЦЕК на экране при этом остаётся без изменений.
     */
    fun buildEffectiveScheduleForToday(context: Context, status: PowerStatusData): List<String> {
        if (!status.hasSensor || status.isFromCache) return status.scheduleToday
        val nowMin = hmToMinutes(status.nowTime) ?: return status.scheduleToday
        val todayIso = formatIsoDate(kyivCalendar())
        val historyList = getSensorHistory(context, status.queue)
        return computeEffectiveScheduleIntervals(
            plannedIntervals = status.scheduleToday,
            nowMin = nowMin,
            history = historyList,
            todayIso = todayIso,
            sensorPower = status.sensorPower,
            sensorSince = status.sensorSince
        )
    }

    /**
     * Чистый расчёт фактического + оставшегося планового графика для «Волны суток» и «Баланса суток»:
     * - прошедшая часть [0..nowMin) строится по факту срабатываний датчика;
     * - будущая часть [nowMin..1440) сохраняет плановый график, поэтому затянувшийся свет
     *   или досрочное включение «съедают» текущее отключение динамически минута за минутой,
     *   не стирая весь оставшийся плановый интервал авансом.
     */
    fun computeEffectiveScheduleIntervals(
        plannedIntervals: List<String>,
        nowMin: Int,
        history: List<SensorHistoryItem>,
        todayIso: String,
        sensorPower: Boolean?,
        sensorSince: String
    ): List<String> {
        val offMap = BooleanArray(1440)
        for (raw in plannedIntervals) {
            val pair = parseInterval(raw) ?: continue
            for (m in pair.first until pair.second) {
                offMap[m] = true
            }
        }

        val historyList = history.toMutableList()
        if (sensorPower != null && sensorSince.isNotEmpty()) {
            val alreadyPresent = historyList.any {
                it.time == sensorSince && it.isPowerOn == sensorPower
            }
            if (!alreadyPresent) {
                val sinceMin = hmToMinutes(sensorSince)
                // Если время начала состояния позже текущей минуты, значит событие произошло минимум вчера
                val inferredDate = if (sinceMin != null && sinceMin > nowMin) {
                    runCatching { LocalDate.parse(todayIso).minusDays(1).toString() }.getOrDefault("0000-01-01")
                } else {
                    todayIso
                }
                historyList.add(SensorHistoryItem(isPowerOn = sensorPower, time = sensorSince, date = inferredDate))
            }
        }
        if (historyList.isEmpty()) return plannedIntervals

        val sorted = historyList.sortedWith(compareBy({ it.date }, { it.time }))
        val prevBeforeToday = sorted.lastOrNull { it.date < todayIso }
        val todayEvents = sorted
            .filter { it.date == todayIso }
            .mapNotNull { item ->
                val min = hmToMinutes(item.time) ?: return@mapNotNull null
                if (min in 0..nowMin) min to item.isPowerOn else null
            }
            .sortedBy { it.first }

        if (todayEvents.isNotEmpty()) {
            if (prevBeforeToday != null) {
                val initOff = !prevBeforeToday.isPowerOn
                for (m in 0 until todayEvents[0].first) {
                    offMap[m] = initOff
                }
            }
            for (i in todayEvents.indices) {
                val startM = todayEvents[i].first
                val endM = if (i + 1 < todayEvents.size) todayEvents[i + 1].first else nowMin
                val isOff = !todayEvents[i].second
                for (m in startM until endM) {
                    offMap[m] = isOff
                }
            }
        } else if (prevBeforeToday != null && sensorPower != null) {
            val isOff = !sensorPower
            for (m in 0 until nowMin) {
                offMap[m] = isOff
            }
        }

        val result = mutableListOf<String>()
        var spanStart = -1
        for (m in 0 until 1440) {
            if (offMap[m]) {
                if (spanStart == -1) spanStart = m
            } else if (spanStart != -1) {
                result.add("${formatMinuteHm(spanStart)}-${formatMinuteHm(m)}")
                spanStart = -1
            }
        }
        if (spanStart != -1) {
            result.add("${formatMinuteHm(spanStart)}-24:00")
        }
        return result
    }

    private fun formatMinuteHm(totalMin: Int): String {
        if (totalMin >= 1440) return "24:00"
        val safe = totalMin.coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }

    /** Доля прошедшего времени в текущем отрезке между сменами состояния. */
    fun segmentProgress(intervals: List<String>, now: String): Float? {
        val nowMin = hmToMinutes(now) ?: return null
        val bounds = sortedSetOf(0, 1440)
        for (item in intervals) {
            val pair = parseInterval(item) ?: continue
            bounds.add(pair.first)
            bounds.add(pair.second)
        }
        val prev = bounds.filter { it <= nowMin }.maxOrNull() ?: return null
        val next = bounds.filter { it > nowMin }.minOrNull() ?: return null
        if (next <= prev) return null
        return ((nowMin - prev).toFloat() / (next - prev)).coerceIn(0f, 1f)
    }

    /** Приводит время к виду HH:MM с ведущим нулём ("9:05" -> "09:05"); null, если время некорректно. */
    fun normalizeHm(raw: String): String? {
        val mins = hmToMinutes(raw) ?: return null
        if (mins == 1440) return "24:00"
        return String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)
    }

    fun hmToMinutes(hm: String): Int? {
        val parts = hm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h == 24 && m == 0) return 1440
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /** Корректирует дату Telegram-поста СвітлоБота при публикации сразу после полуночи для события 23:xx. */
    fun resolvePostDateForTime(dtIso: String, eventHm: String): String {
        val postZdt = OffsetDateTime.parse(dtIso).atZoneSameInstant(kyivZoneId)
        val postDate = postZdt.toLocalDate()
        val evMin = hmToMinutes(eventHm) ?: return postDate.toString()
        val postMin = postZdt.hour * 60 + postZdt.minute
        return when {
            evMin - postMin > 720 -> postDate.minusDays(1).toString()
            postMin - evMin > 720 -> postDate.plusDays(1).toString()
            else -> postDate.toString()
        }
    }

    fun remainingMinutes(
        nowHm: String,
        targetHm: String,
        isTomorrow: Boolean = false,
        baseDate: LocalDate = LocalDate.now(kyivZoneId)
    ): Int? {
        if (targetHm.isBlank()) return null
        val nowMin = hmToMinutes(nowHm) ?: return null
        val targetMin = hmToMinutes(targetHm) ?: return null
        val nowDate = if (nowMin == 1440) baseDate.plusDays(1) else baseDate
        val nowTime = LocalTime.of((nowMin % 1440) / 60, nowMin % 60)
        val nowZdt = nowDate.atTime(nowTime).atZone(kyivZoneId).withEarlierOffsetAtOverlap()

        val targetDayOffset = when {
            isTomorrow && targetMin == 1440 -> 2L
            isTomorrow -> 1L
            targetMin == 1440 -> 1L
            targetMin < nowMin -> 1L
            else -> 0L
        }
        val targetDate = baseDate.plusDays(targetDayOffset)
        val targetTime = LocalTime.of((targetMin % 1440) / 60, targetMin % 60)
        val targetZdt = targetDate.atTime(targetTime).atZone(kyivZoneId).withEarlierOffsetAtOverlap()
        return Duration.between(nowZdt, targetZdt).toMinutes().toInt().coerceAtLeast(0)
    }

    private val subQueueRegex = Regex("(?<!\\d)([1-6]\\.[12])(?!\\d)")
    private val groupQueueRegex = Regex(
        "(?:(?:під|под)?(?:черг|очеред)\\p{L}*)\\s*(?:№\\s*)?([1-6])(?!\\s*[.,]\\s*\\d|\\d)|([1-6])(?:-?\\p{L}{0,3})\\s*(?:під|под)?(?:черг|очеред)\\p{L}*",
        RegexOption.IGNORE_CASE
    )

    /**
     * Проверяет, относится ли текст изменения/аварии к выбранной очереди [queue]:
     * если в тексте указаны конкретные очереди (например `4.1` или `4 черга`),
     * пропускает уведомление только для них; общие сообщения без номера очереди подходят всем.
     */
    fun isTextRelevantToQueue(text: String, queue: String): Boolean {
        if (text.isBlank()) return false
        val subMatches = subQueueRegex.findAll(text).map { it.groupValues[1] }.toSet()
        if (subMatches.isNotEmpty()) {
            return queue in subMatches
        }
        val groupMatches = groupQueueRegex.findAll(text)
            .mapNotNull { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.takeIf { it.isNotEmpty() } }
            .toSet()
        if (groupMatches.isNotEmpty()) {
            val myGroup = queue.substringBefore('.')
            return myGroup in groupMatches
        }
        return true
    }

    /** Извлекает флаги экстренных отключений и заметки об изменениях строго для очереди [queue]. */
    private fun resolveQueueAlerts(
        queue: String,
        json: JSONObject,
        activeQ: JSONObject,
        allowTodayAlerts: Boolean
    ): Triple<Boolean, String, String> {
        if (!allowTodayAlerts) return Triple(false, "", "")

        val rawUrgent = if (activeQ.has("urgent_note")) {
            activeQ.optString("urgent_note", "").trim()
        } else {
            json.optString("urgent_note", "").trim()
        }
        val urgentNote = if (rawUrgent.isNotEmpty() && isTextRelevantToQueue(rawUrgent, queue)) {
            rawUrgent
        } else {
            ""
        }

        val rawEm = if (activeQ.has("emergency")) {
            activeQ.optBoolean("emergency", false)
        } else {
            json.optBoolean("emergency", false)
        }
        val rawEmText = if (activeQ.has("emergency_text")) {
            activeQ.optString("emergency_text", "").trim()
        } else {
            json.optString("emergency_text", "").trim()
        }
        val emRelevant = rawEm && (rawEmText.isEmpty() || isTextRelevantToQueue(rawEmText, queue))
        val isEmergency = emRelevant
        val emergencyText = if (emRelevant) rawEmText else ""

        return Triple(isEmergency, emergencyText, urgentNote)
    }

    fun formatDuration(context: Context, totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return context.getString(R.string.duration_hm_fmt, h, m)
    }

    private fun buildShortEventText(ctx: Context, eventType: String, timeHm: String, isTomorrow: Boolean): String {
        return when {
            eventType == "on" -> ctx.getString(R.string.until_on_fmt, timeHm)
            isTomorrow -> ctx.getString(R.string.until_off_tomorrow_fmt, timeHm)
            else -> ctx.getString(R.string.until_off_fmt, timeHm)
        }
    }

    private fun buildWidgetEventText(
        ctx: Context,
        eventType: String,
        timeHm: String,
        remainingMinutes: Int,
        isTomorrow: Boolean
    ): String {
        val dur = formatDuration(ctx, remainingMinutes)
        return when {
            eventType == "on" -> ctx.getString(R.string.widget_on_fmt, timeHm, dur)
            isTomorrow -> ctx.getString(R.string.widget_off_tomorrow_fmt, timeHm, dur)
            else -> ctx.getString(R.string.widget_off_fmt, timeHm, dur)
        }
    }

    /**
     * Разбирает интервал "HH:MM-HH:MM" внутри суток: результат всегда в диапазоне 0..1440.
     * Интервалы через полночь (22:00-02:00) здесь намеренно отбрасываются: массивы по минутам суток
     * и суточный баланс не должны получать значения больше 1440.
     */
    fun parseInterval(interval: String): Pair<Int, Int>? {
        val parts = interval.split("-")
        if (parts.size != 2) return null
        val start = hmToMinutes(parts[0]) ?: return null
        var end = hmToMinutes(parts[1]) ?: return null
        if (end == 0) end = 1440
        if (end <= start) return null
        return start to end
    }

    /**
     * То же, что parseInterval, но интервал через полночь (22:00-02:00) возвращается с концом
     * больше 1440 (1320 to 1560). Использовать ТОЛЬКО для абсолютных меток времени (уведомления),
     * но не для массивов по минутам суток и подсчёта баланса.
     */
    fun parseIntervalAcrossMidnight(interval: String): Pair<Int, Int>? {
        val parts = interval.split("-")
        if (parts.size != 2) return null
        val start = hmToMinutes(parts[0]) ?: return null
        var end = hmToMinutes(parts[1]) ?: return null
        if (end == 0) end = 1440
        if (end == start) return null
        if (end < start) end += 1440
        return start to end
    }

    fun kyivTimeZone(): TimeZone = TimeZone.getTimeZone(KYIV_TZ_ID)

    fun kyivCalendar(): Calendar = Calendar.getInstance(kyivTimeZone())

    private fun parseIsoCalendar(isoDate: String): Calendar? {
        val parts = isoDate.split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        return kyivCalendar().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
        }
    }

    private fun formatIsoDate(cal: Calendar): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = kyivTimeZone()
        }
        return sdf.format(cal.time)
    }

    private fun currentHm(): String {
        val cal = kyivCalendar()
        return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    private fun formatLocalizedDay(ctx: Context, cal: Calendar): String {
        val lang = LocaleHelper.getLanguage(ctx)
        val locale = LocaleHelper.getLocaleForCode(lang)
        val pattern = if (lang == LocaleHelper.LANG_EN) "EEEE, MMMM d" else "EEEE, d MMMM"
        val raw = SimpleDateFormat(pattern, locale).apply {
            timeZone = kyivTimeZone()
        }.format(cal.time)
        return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }
}
