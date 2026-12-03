package com.sergey.powerwidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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
    val isFromCache: Boolean
)

/**
 * Результат сетевого запроса к серверу.
 */
data class FetchOutcome(
    val status: PowerStatusData?,
    val errorMessage: String? = null
)

/**
 * Единое хранилище данных о графиках отключений:
 * - сетевая загрузка статуса по очереди;
 * - кэширование последнего успешного JSON и даты по каждой очереди;
 * - локальный пересчёт статуса, таймера и баланса суток в офлайн-режиме.
 */
object PowerRepository {
    private const val BASE_API_URL = "https://pm-schedule-bot.onrender.com/api/status?queue="
    private const val PREFS_NAME = "power_widget_prefs"
    private const val KEY_CACHED_JSON_PREFIX = "cached_json_"
    private const val KEY_CACHED_DATE_PREFIX = "cached_date_"

    /**
     * Загружает актуальный статус с сервера и сохраняет успешный ответ в кэш.
     */
    fun fetchStatus(context: Context, queue: String): FetchOutcome {
        return try {
            val conn = URL(BASE_API_URL + queue).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000

            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                saveCache(context, queue, body)
                FetchOutcome(status = parseOnlineJson(queue, json, isFromCache = false))
            } else {
                FetchOutcome(status = null, errorMessage = "Сервер ответил кодом ${conn.responseCode}")
            }
        } catch (e: Exception) {
            FetchOutcome(status = null, errorMessage = e.localizedMessage ?: "Ошибка соединения")
        }
    }

    /**
     * Возвращает кэшированный статус для указанной очереди,
     * локально пересчитанный на текущую минуту устройства.
     */
    fun getCachedStatus(context: Context, queue: String): PowerStatusData? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_CACHED_JSON_PREFIX + queue, null) ?: return null
        val cachedDate = prefs.getString(KEY_CACHED_DATE_PREFIX + queue, null)

        return try {
            val json = JSONObject(rawJson)
            recalculateOffline(queue, json, cachedDate)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveCache(context: Context, queue: String, rawJson: String) {
        val todayIso = formatIsoDate(Calendar.getInstance())
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHED_JSON_PREFIX + queue, rawJson)
            .putString(KEY_CACHED_DATE_PREFIX + queue, todayIso)
            .apply()
    }

    private fun parseOnlineJson(queue: String, json: JSONObject, isFromCache: Boolean): PowerStatusData? {
        val activeQ = json.optJSONObject("active_queue") ?: return null
        val sensorObj = activeQ.optJSONObject("sensor")
        val hasSensor = sensorObj?.optBoolean("has_sensor", false) == true
        val sensorText = if (hasSensor) {
            sensorObj!!.optString("status_line", "")
                .replace(Regex("<[^>]*>"), "")
                .replace("📡 ", "")
        } else {
            "Для очереди $queue датчик пока не подключён"
        }

        return PowerStatusData(
            queue = queue,
            isPowerOn = activeQ.optBoolean("power", true),
            nowTime = json.optString("now", currentHm()),
            dayRu = json.optString("day_ru", ""),
            nextEventTime = activeQ.optString("next_event_time", ""),
            nextEventType = activeQ.optString("next_event_type", ""),
            nextEventText = activeQ.optString("next_event_text", ""),
            scheduleToday = jsonArrayToList(activeQ.optJSONArray("schedule_today")),
            scheduleTomorrow = jsonArrayToList(activeQ.optJSONArray("schedule_tomorrow")),
            totalOffToday = activeQ.optString("total_off_today", ""),
            hasSensor = hasSensor,
            sensorText = sensorText,
            isFromCache = isFromCache
        )
    }

    private fun recalculateOffline(queue: String, json: JSONObject, cachedDate: String?): PowerStatusData? {
        val activeQ = json.optJSONObject("active_queue") ?: return null
        val cal = Calendar.getInstance()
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
        val dayRu = formatDayRu(cal)

        val parsedToday = todayList.mapNotNull { parseInterval(it) }.sortedBy { it.first }
        val parsedTomorrow = tomorrowList.mapNotNull { parseInterval(it) }.sortedBy { it.first }

        val activeOff = parsedToday.firstOrNull { (start, end) -> nowMin in start until end }
        val isPowerOn = activeOff == null

        var nextEventTime = ""
        var nextEventType = ""
        var nextEventText = ""

        if (!isPowerOn && activeOff != null) {
            nextEventType = "on"
            var endMinTotal = activeOff.second
            // Если отключение до 24:00, а на завтра начинается с 00:00 — объединяем интервал
            if (endMinTotal == 1440 && parsedTomorrow.isNotEmpty() && parsedTomorrow.first().first == 0) {
                endMinTotal = 1440 + parsedTomorrow.first().second
            }
            val displayEndMin = endMinTotal % 1440
            val displayEndHm = if (endMinTotal == 1440 && (parsedTomorrow.isEmpty() || parsedTomorrow.first().first != 0)) {
                "00:00"
            } else {
                String.format(Locale.US, "%02d:%02d", displayEndMin / 60, displayEndMin % 60)
            }
            nextEventTime = displayEndHm
            val remaining = (endMinTotal - nowMin).coerceAtLeast(0)
            nextEventText = "Включение в $displayEndHm (через ${formatDurationRu(remaining)})"
        } else {
            val nextToday = parsedToday.firstOrNull { it.first > nowMin }
            if (nextToday != null) {
                nextEventType = "off"
                val startHm = String.format(Locale.US, "%02d:%02d", nextToday.first / 60, nextToday.first % 60)
                nextEventTime = startHm
                val remaining = nextToday.first - nowMin
                nextEventText = "Отключение в $startHm (через ${formatDurationRu(remaining)})"
            } else if (parsedTomorrow.isNotEmpty()) {
                nextEventType = "off"
                val nextTom = parsedTomorrow.first()
                val startHm = String.format(Locale.US, "%02d:%02d", nextTom.first / 60, nextTom.first % 60)
                nextEventTime = startHm
                val remaining = (1440 - nowMin) + nextTom.first
                nextEventText = "Отключение завтра в $startHm (через ${formatDurationRu(remaining)})"
            }
        }

        val offMinutes = totalOffMinutes(todayList)
        val totalOffStr = formatDurationRu(offMinutes)

        val sensorObj = activeQ.optJSONObject("sensor")
        val hasSensor = sensorObj?.optBoolean("has_sensor", false) == true
        val sensorText = if (hasSensor) {
            "Датчик недоступен офлайн • расчёт по графику из кэша"
        } else {
            "Офлайн-режим • расчёт по сохранённому графику"
        }

        return PowerStatusData(
            queue = queue,
            isPowerOn = isPowerOn,
            nowTime = nowHm,
            dayRu = dayRu,
            nextEventTime = nextEventTime,
            nextEventType = nextEventType,
            nextEventText = nextEventText,
            scheduleToday = todayList,
            scheduleTomorrow = tomorrowList,
            totalOffToday = totalOffStr,
            hasSensor = hasSensor,
            sensorText = sensorText,
            isFromCache = true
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

    fun formatRemainingTimer(nowHm: String, targetHm: String): String {
        if (targetHm.isBlank()) return "--:--"
        val nowMin = hmToMinutes(nowHm) ?: return "--:--"
        val targetMin = hmToMinutes(targetHm) ?: return "--:--"
        val diff = ((targetMin - nowMin) + 1440) % 1440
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

    fun hmToMinutes(hm: String): Int? {
        val parts = hm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h == 24 && m == 0) return 1440
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatDurationRu(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return "$h ч. $m мин."
    }

    private fun parseInterval(interval: String): Pair<Int, Int>? {
        val parts = interval.split("-")
        if (parts.size != 2) return null
        val start = hmToMinutes(parts[0]) ?: return null
        var end = hmToMinutes(parts[1]) ?: return null
        if (end == 0) end = 1440
        if (end <= start) return null
        return start to end
    }

    private fun formatIsoDate(cal: Calendar): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(cal.time)
    }

    private fun currentHm(): String {
        val cal = Calendar.getInstance()
        return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    private fun formatDayRu(cal: Calendar): String {
        val days = arrayOf("Воскресенье", "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота")
        val months = arrayOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
        val dow = days.getOrElse(cal.get(Calendar.DAY_OF_WEEK) - 1) { "" }
        val dayNum = cal.get(Calendar.DAY_OF_MONTH)
        val month = months.getOrElse(cal.get(Calendar.MONTH)) { "" }
        return "$dow, $dayNum $month"
    }
}
