package com.sergey.powerwidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Описание калиброванной точки прогнозиста (только районы с живым датчиком).
 */
data class ForecastPoint(
    val queue: String,
    val sensorId: String,
    val shortTabRes: Int,
    val addrRes: Int
)

enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH
}

enum class VerdictType {
    ACTIVE_OFF,
    ACTIVE_ON_LOW,
    ACTIVE_ON_MEDIUM,
    ACTIVE_ON_HIGH,
    ACTIVE_UNKNOWN,
    LIKELY_OFF,
    MAYBE_OFF,
    UNLIKELY_OFF,
    NO_MORE_TODAY
}

data class ForecastWindow(
    val interval: String,
    val risk: RiskLevel,
    val isActiveNow: Boolean,
    val isNight: Boolean
)

data class ForecastSnapshot(
    val queue: String,
    val todayPlannedMin: Int,
    val todayPassedOffMin: Int,
    val todayLowHours: Int,
    val todayHighHours: Int,
    val todayWindows: List<ForecastWindow>,
    val hasTomorrow: Boolean,
    val tomorrowPlannedMin: Int,
    val tomorrowLowHours: Int,
    val tomorrowHighHours: Int,
    val tomorrowWindows: List<ForecastWindow>,
    val reasonKey: String, // "low_recent", "moderate_recent", "high_recent", "few_samples"
    val samplesCount: Int,
    val isFromCache: Boolean,
    val sensorPowerNow: Boolean? = null,
    val verdictType: VerdictType = VerdictType.NO_MORE_TODAY,
    val nextWindowInterval: String? = null
)

/**
 * Лёгкий локальный движок экспериментального прогнозиста (БЕТА):
 * - берёт реальную историю ON/OFF датчика из Neon PostgreSQL (/api/sensors/history);
 * - сопоставляет с актуальным графиком ЦЕК (сегодня + завтра);
 * - отдаёт честный диапазон часов (без выдуманных минут) и риск по оставшимся окнам.
 */
object ForecastEngine {

    private const val PREFS_NAME = "power_widget_prefs"
    private const val KEY_FORECASTER_ENABLED = "exp_forecaster_enabled"
    private const val KEY_HISTORY_CACHE_PREFIX = "exp_neon_hist_"
    private const val HISTORY_API_BASE = "https://pm-schedule-bot.onrender.com/api/sensors/history?sensor_id="

    val POINTS = listOf(
        ForecastPoint(
            queue = "1.2",
            sensorId = PowerRepository.SENSOR_1_2_REPEATER,
            shortTabRes = R.string.exp_tab_12,
            addrRes = R.string.exp_addr_12
        ),
        ForecastPoint(
            queue = "2.1",
            sensorId = PowerRepository.SENSOR_2_1_HRUSHEVSKOHO,
            shortTabRes = R.string.exp_tab_21,
            addrRes = R.string.exp_addr_21
        ),
        ForecastPoint(
            queue = "4.1",
            sensorId = PowerRepository.SENSOR_4_1_AVANGARDNA,
            shortTabRes = R.string.exp_tab_41,
            addrRes = R.string.exp_addr_41
        )
    )

    fun isForecasterEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FORECASTER_ENABLED, false)

    fun setForecasterEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FORECASTER_ENABLED, enabled)
            .apply()
    }

    /** Возвращает снимок прогноза (сначала пытается обновить историю из Neon, иначе читает локальный кэш). */
    fun loadForecast(context: Context, point: ForecastPoint, allowNetwork: Boolean = true): ForecastSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cacheKey = KEY_HISTORY_CACHE_PREFIX + point.sensorId
        var isFromCache = true
        var events = readCachedEvents(prefs.getString(cacheKey, null))

        if (allowNetwork && PowerRepository.isNetworkAvailable(context)) {
            fetchRemoteEvents(point.sensorId)?.let { (rawJson, parsed) ->
                events = parsed
                isFromCache = false
                prefs.edit().putString(cacheKey, rawJson).apply()
            }
        }

        val status = PowerRepository.getFreshOnlineFromCache(context, point.queue, maxAgeMs = 15 * 60_000L)
            ?: PowerRepository.getCachedStatus(context, point.queue)
        val cal = PowerRepository.kyivCalendar()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val todayIso = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )

        val activeSensorId = when (point.queue) {
            "1.2" -> PowerRepository.SENSOR_1_2_REPEATER
            "2.1" -> PowerRepository.getPreferredSensor21(context)
            "4.1" -> PowerRepository.SENSOR_4_1_AVANGARDNA
            else -> null
        }
        val sensorPowerHint = if (status != null && status.hasSensor &&
            PowerRepository.isSensorTrackingEnabled(context, point.queue) &&
            activeSensorId == point.sensorId
        ) {
            status.sensorPower
        } else {
            null
        }

        return computeForecast(
            queue = point.queue,
            todaySchedule = status?.scheduleToday.orEmpty(),
            tomorrowSchedule = status?.scheduleTomorrow.orEmpty(),
            events = events,
            nowMin = nowMin,
            todayIso = todayIso,
            isFromCache = isFromCache,
            sensorPowerOverride = sensorPowerHint
        )
    }

    private fun fetchRemoteEvents(sensorId: String): Pair<String, List<SensorHistoryItem>>? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("${HISTORY_API_BASE}${sensorId}&limit=60").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                useCaches = false
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val arr = json.optJSONArray("events") ?: return null
            val parsed = parseEventsArray(arr)
            arr.toString() to parsed
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readCachedEvents(raw: String?): List<SensorHistoryItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            parseEventsArray(JSONArray(raw))
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseEventsArray(arr: JSONArray): List<SensorHistoryItem> {
        val list = mutableListOf<SensorHistoryItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val d = obj.optString("event_date", "").trim()
            val t = obj.optString("event_time", "").trim()
            if (d.isEmpty() || t.isEmpty()) continue
            list.add(
                SensorHistoryItem(
                    isPowerOn = obj.optBoolean("is_on", true),
                    time = t,
                    date = d
                )
            )
        }
        return list
    }

    /**
     * Чистый расчёт диапазона часов и риска по оставшимся окнам ЦЕК (без привязки к Android API).
     */
    fun computeForecast(
        queue: String,
        todaySchedule: List<String>,
        tomorrowSchedule: List<String>,
        events: List<SensorHistoryItem>,
        nowMin: Int,
        todayIso: String,
        isFromCache: Boolean,
        sensorPowerOverride: Boolean? = null
    ): ForecastSnapshot {
        val todayPlannedMin = PowerRepository.totalOffMinutes(todaySchedule)
        val tomorrowPlannedMin = PowerRepository.totalOffMinutes(tomorrowSchedule)

        // Собираем реальные интервалы выключения по дням (сортируем от старых к новым)
        val sortedChrono = events
            .mapNotNull { ev ->
                val dayKey = dateToAbsDay(ev.date) ?: return@mapNotNull null
                val hm = PowerRepository.hmToMinutes(ev.time) ?: return@mapNotNull null
                Triple(dayKey * 1440L + hm, ev.date, ev.isPowerOn)
            }
            .sortedBy { it.first }

        val todayAbsDay = dateToAbsDay(todayIso) ?: 0L
        val todayStartAbs = todayAbsDay * 1440L
        val nowAbs = todayStartAbs + nowMin

        // Считаем сколько реально не было света за сегодня и по прошлым суткам
        val offMinByDay = mutableMapOf<Long, Int>()
        var lastOffStart: Long? = null
        var seenDays = sortedChrono.map { it.first / 1440L }.toSet()

        fun addSpan(fromAbs: Long, toAbs: Long) {
            if (toAbs <= fromAbs) return
            var cur = fromAbs
            while (cur < toAbs) {
                val day = cur / 1440L
                val dayEnd = (day + 1) * 1440L
                val segEnd = minOf(toAbs, dayEnd)
                val mins = (segEnd - cur).toInt()
                if (mins >= 5) {
                    offMinByDay[day] = (offMinByDay[day] ?: 0) + mins
                }
                cur = segEnd
            }
        }

        for ((absMin, _, isOn) in sortedChrono) {
            if (!isOn) {
                if (lastOffStart == null) lastOffStart = absMin
            } else {
                lastOffStart?.let { addSpan(it, absMin) }
                lastOffStart = null
            }
        }
        // Если прямо сейчас свет выключен, учитываем текущий незавершённый интервал до nowAbs
        lastOffStart?.let {
            if (it < nowAbs && nowAbs - it <= 24 * 60L) {
                addSpan(it, nowAbs)
            }
        }

        val todayPassedOffMin = (offMinByDay[todayAbsDay] ?: 0).coerceIn(0, 1440)
        // Учитываем в том числе спокойные дни с 0 отключений внутри наблюдаемого периода истории
        val pastDays = if (sortedChrono.isNotEmpty()) {
            val oldestDay = sortedChrono.first().first / 1440L
            val fromDay = maxOf(oldestDay, todayAbsDay - 6L)
            val candidateDays = mutableListOf<Long>()
            for (d in fromDay until todayAbsDay) {
                val dayStart = d * 1440L
                val lastBeforeDay = sortedChrono.lastOrNull { it.first < dayStart }
                val hasActivityOrOff = d in seenDays || (offMinByDay[d] ?: 0) > 0
                val wasOnAllDay = lastBeforeDay != null && lastBeforeDay.third
                if (hasActivityOrOff || wasOnAllDay) {
                    candidateDays.add(d)
                }
            }
            candidateDays.sortedDescending().take(6)
        } else {
            emptyList()
        }
        val pastSampleCount = pastDays.size

        // Оцениваем типичную долю реальных отключений относительно актуального плана ЦЕК
        val recentRatio = if (pastSampleCount >= 1) {
            val avgPastOffMin = pastDays.sumOf { offMinByDay[it] ?: 0 } / pastSampleCount.toDouble()
            val refPlanMin = when {
                todayPlannedMin >= 180 -> todayPlannedMin
                tomorrowPlannedMin >= 180 -> tomorrowPlannedMin
                else -> maxOf(todayPlannedMin, tomorrowPlannedMin, 6 * 60)
            }.toDouble()
            (avgPastOffMin / refPlanMin).coerceIn(0.18, 0.95)
        } else {
            0.55
        }

        val reasonKey = when {
            pastSampleCount < 2 -> "few_samples"
            recentRatio < 0.38 -> "low_recent"
            recentRatio < 0.70 -> "moderate_recent"
            else -> "high_recent"
        }

        val sensorPowerNow: Boolean? = sensorPowerOverride ?: sortedChrono.lastOrNull()?.third

        // Остаток плановых окон на сегодня (прошедшие убираем — показываем текущее и следующие часы!)
        val todayWindows = todaySchedule.mapNotNull { iv ->
            val (s, e) = PowerRepository.parseInterval(iv) ?: return@mapNotNull null
            if (e <= nowMin) return@mapNotNull null
            val active = nowMin in s until e
            val isNight = s >= 22 * 60 || e <= 6 * 60 + 30
            val elapsedMin = if (active) (nowMin - s).coerceAtLeast(0) else 0
            val leftMin = if (active) (e - nowMin).coerceAtLeast(0) else (e - s)
            ForecastWindow(
                interval = iv.replace("-", " – "),
                risk = riskForWindow(
                    recentRatio = recentRatio,
                    isNight = isNight,
                    active = active,
                    sensorPowerNow = sensorPowerNow,
                    elapsedMin = elapsedMin,
                    leftMin = leftMin
                ),
                isActiveNow = active,
                isNight = isNight
            )
        }

        val tomorrowWindows = tomorrowSchedule.mapNotNull { iv ->
            val (s, e) = PowerRepository.parseInterval(iv) ?: return@mapNotNull null
            val isNight = s >= 22 * 60 || e <= 6 * 60 + 30
            ForecastWindow(
                interval = iv.replace("-", " – "),
                risk = riskForWindow(recentRatio, isNight, active = false),
                isActiveNow = false,
                isNight = isNight
            )
        }

        // Считаем диапазон часов на сегодня = уже прошло фактически + ожидаемая доля оставшегося плана
        val remainingPlanMin = todaySchedule.sumOf { iv ->
            val (s, e) = PowerRepository.parseInterval(iv) ?: return@sumOf 0
            (e - maxOf(s, nowMin)).coerceAtLeast(0)
        }
        val expectedTodayMin = todayPassedOffMin + (remainingPlanMin * recentRatio).roundToInt()
        val (todayLowH, todayHighH) = toHonestHourRange(expectedTodayMin, todayPlannedMin, todayPassedOffMin)

        val expectedTomorrowMin = (tomorrowPlannedMin * recentRatio).roundToInt()
        val (tomLowH, tomHighH) = if (tomorrowPlannedMin > 0) {
            toHonestHourRange(expectedTomorrowMin, tomorrowPlannedMin, 0)
        } else {
            0 to 0
        }

        val primaryWindow = todayWindows.firstOrNull()
        val verdictType = when {
            primaryWindow == null -> VerdictType.NO_MORE_TODAY
            primaryWindow.isActiveNow -> when (sensorPowerNow) {
                false -> VerdictType.ACTIVE_OFF
                true -> when (primaryWindow.risk) {
                    RiskLevel.HIGH -> VerdictType.ACTIVE_ON_HIGH
                    RiskLevel.MEDIUM -> VerdictType.ACTIVE_ON_MEDIUM
                    RiskLevel.LOW -> VerdictType.ACTIVE_ON_LOW
                }
                null -> VerdictType.ACTIVE_UNKNOWN
            }
            primaryWindow.risk == RiskLevel.HIGH -> VerdictType.LIKELY_OFF
            primaryWindow.risk == RiskLevel.MEDIUM -> VerdictType.MAYBE_OFF
            else -> VerdictType.UNLIKELY_OFF
        }

        return ForecastSnapshot(
            queue = queue,
            todayPlannedMin = todayPlannedMin,
            todayPassedOffMin = todayPassedOffMin,
            todayLowHours = todayLowH,
            todayHighHours = todayHighH,
            todayWindows = todayWindows,
            hasTomorrow = tomorrowSchedule.isNotEmpty(),
            tomorrowPlannedMin = tomorrowPlannedMin,
            tomorrowLowHours = tomLowH,
            tomorrowHighHours = tomHighH,
            tomorrowWindows = tomorrowWindows,
            reasonKey = reasonKey,
            samplesCount = pastSampleCount,
            isFromCache = isFromCache,
            sensorPowerNow = sensorPowerNow,
            verdictType = verdictType,
            nextWindowInterval = primaryWindow?.interval
        )
    }

    private fun riskForWindow(
        recentRatio: Double,
        isNight: Boolean,
        active: Boolean,
        sensorPowerNow: Boolean? = null,
        elapsedMin: Int = 0,
        leftMin: Int = 180
    ): RiskLevel {
        val base = when {
            recentRatio < 0.30 -> RiskLevel.LOW
            recentRatio < 0.68 -> if (isNight) RiskLevel.LOW else RiskLevel.MEDIUM
            else -> if (isNight) RiskLevel.MEDIUM else RiskLevel.HIGH
        }
        if (!active) return base
        if (sensorPowerNow == false) return RiskLevel.HIGH
        if (sensorPowerNow == true) {
            // Если до конца текущего окна осталось <= 60 мин и свет так и не выключили — шанс отключения низкий
            if (leftMin <= 60) return RiskLevel.LOW
            // Если окно уже идёт >= 90 мин со светом — снижаем риск на ступень (при умеренном/низком recentRatio)
            if (elapsedMin >= 90) {
                return when (base) {
                    RiskLevel.HIGH -> RiskLevel.MEDIUM
                    RiskLevel.MEDIUM -> if (recentRatio < 0.48) RiskLevel.LOW else RiskLevel.MEDIUM
                    RiskLevel.LOW -> RiskLevel.LOW
                }
            }
        }
        return base
    }

    private fun toHonestHourRange(expectedMin: Int, planMin: Int, floorMin: Int): Pair<Int, Int> {
        if (planMin <= 0 && floorMin <= 0) return 0 to 0
        val expH = expectedMin / 60.0
        val planH = ceil(planMin / 60.0).toInt()
        val minFloorH = floor(floorMin / 60.0).toInt()
        val low = maxOf(minFloorH, floor(expH - 0.8).toInt()).coerceAtLeast(0)
        val high = minOf(maxOf(planH, minFloorH), maxOf(low + 1, ceil(expH + 0.8).toInt()))
        return low to maxOf(low, high)
    }

    private fun dateToAbsDay(iso: String): Long? {
        val parts = iso.split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        val cal = PowerRepository.kyivCalendar().apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis / 86_400_000L
    }
}
