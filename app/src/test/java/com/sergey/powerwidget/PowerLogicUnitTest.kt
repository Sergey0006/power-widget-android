package com.sergey.powerwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Модульные тесты ключевой бизнес-логики без зависимости от Android-фреймворка:
 * - сортировка очередей;
 * - точная фильтрация уведомлений/аварий по очереди;
 * - математика интервалов, таймеров и полуночи.
 */
class PowerLogicUnitTest {

    @Test
    fun sortQueues_ordersAscendingAndDeduplicates() {
        val raw = listOf(" 6.2 ", "1.2", "9.9", "4.1", "2.1", "1.2", "", "1.1")
        assertEquals(listOf("1.1", "1.2", "2.1", "4.1", "6.2"), QueuePrefs.sortQueues(raw))
    }

    @Test
    fun sortQueues_reversesFullListBackToCanonicalOrder() {
        val reversed = QueuePrefs.ALL_QUEUES.reversed()
        assertEquals(QueuePrefs.ALL_QUEUES, QueuePrefs.sortQueues(reversed))
    }

    @Test
    fun isTextRelevantToQueue_filtersSpecificSubQueues() {
        val note = "ЦЕК: для черги 4.1 додатково відключено 14:00-16:00"
        assertTrue(PowerRepository.isTextRelevantToQueue(note, "4.1"))
        assertFalse(PowerRepository.isTextRelevantToQueue(note, "4.2"))
        assertFalse(PowerRepository.isTextRelevantToQueue(note, "2.1"))
        assertFalse(PowerRepository.isTextRelevantToQueue(note, "1.2"))
    }

    @Test
    fun isTextRelevantToQueue_handlesMultipleQueuesAndGroups() {
        val multi = "Обновление графика очередей 1.2 и 6.1 с 18:00"
        assertTrue(PowerRepository.isTextRelevantToQueue(multi, "1.2"))
        assertTrue(PowerRepository.isTextRelevantToQueue(multi, "6.1"))
        assertFalse(PowerRepository.isTextRelevantToQueue(multi, "1.1"))
        assertFalse(PowerRepository.isTextRelevantToQueue(multi, "6.2"))

        val groupRu = "Аварийное отключение: очередь № 3"
        assertTrue(PowerRepository.isTextRelevantToQueue(groupRu, "3.1"))
        assertTrue(PowerRepository.isTextRelevantToQueue(groupRu, "3.2"))
        assertFalse(PowerRepository.isTextRelevantToQueue(groupRu, "2.1"))

        val groupUk = "Зміни стосуються 5 черги до кінця доби"
        assertTrue(PowerRepository.isTextRelevantToQueue(groupUk, "5.1"))
        assertTrue(PowerRepository.isTextRelevantToQueue(groupUk, "5.2"))
        assertFalse(PowerRepository.isTextRelevantToQueue(groupUk, "4.1"))

        val groupOrdinal = "Для 2-ї підчерги та 4-й очереди"
        assertTrue(PowerRepository.isTextRelevantToQueue(groupOrdinal, "2.1"))
        assertTrue(PowerRepository.isTextRelevantToQueue(groupOrdinal, "4.2"))
        assertFalse(PowerRepository.isTextRelevantToQueue(groupOrdinal, "1.1"))
    }

    @Test
    fun isTextRelevantToQueue_passesGeneralCityAndAreaMessages() {
        val general = "За командою НЕК Укренерго застосовані графіки аварійних відключень (ГАВ)"
        for (q in QueuePrefs.ALL_QUEUES) {
            assertTrue("Очередь $q должна видеть общее ГАВ-сообщение", PowerRepository.isTextRelevantToQueue(general, q))
        }
        assertFalse(PowerRepository.isTextRelevantToQueue("   ", "2.1"))
    }

    @Test
    fun isTextRelevantToQueue_doesNotFalseMatchDatesOrTimes() {
        val dateMsg = "График актуален на 12.09 с 14:30 до 21:00"
        assertTrue(PowerRepository.isTextRelevantToQueue(dateMsg, "2.1"))
        assertTrue(PowerRepository.isTextRelevantToQueue(dateMsg, "6.2"))
    }

    @Test
    fun hmToMinutes_parsesValidAndRejectsInvalid() {
        assertEquals(0, PowerRepository.hmToMinutes("00:00"))
        assertEquals(90, PowerRepository.hmToMinutes("01:30"))
        assertEquals(1439, PowerRepository.hmToMinutes("23:59"))
        assertEquals(1440, PowerRepository.hmToMinutes("24:00"))

        assertNull(PowerRepository.hmToMinutes(""))
        assertNull(PowerRepository.hmToMinutes("25:00"))
        assertNull(PowerRepository.hmToMinutes("12:60"))
        assertNull(PowerRepository.hmToMinutes("-01:00"))
        assertNull(PowerRepository.hmToMinutes("invalid"))
    }

    @Test
    fun remainingMinutes_handlesSameDayAndMidnightCross() {
        assertEquals(90, PowerRepository.remainingMinutes("10:00", "11:30", isTomorrow = false))
        assertEquals(60, PowerRepository.remainingMinutes("23:00", "24:00", isTomorrow = false))
        assertEquals(30, PowerRepository.remainingMinutes("23:45", "00:15", isTomorrow = true))
        assertEquals(810, PowerRepository.remainingMinutes("12:00", "01:30", isTomorrow = true))
        assertNull(PowerRepository.remainingMinutes("12:00", "", isTomorrow = false))
    }

    @Test
    fun totalOffMinutes_andTimers_workWithEdgeIntervals() {
        val intervals = listOf("01:30-08:30", "12:00-19:00", "22:30-24:00")
        assertEquals(930, PowerRepository.totalOffMinutes(intervals))
        assertEquals(0, PowerRepository.totalOffMinutes(emptyList()))
        assertEquals(0, PowerRepository.totalOffMinutes(listOf("18:00-12:00", "bad")))

        assertEquals("01:08", PowerRepository.formatRemainingTimer("00:22", "01:30"))
        assertEquals("00:00", PowerRepository.formatRemainingTimer("12:00", "12:00"))
        assertEquals("--:--", PowerRepository.formatRemainingTimer("12:00", ""))

        val prog = PowerRepository.segmentProgress(intervals, "05:00")!!
        assertEquals(0.5f, prog, 0.01f)
    }

    @Test
    fun computeEffectiveSchedule_dynamicallyAdvancesPastWhileKeepingFuturePlan() {
        val planned = listOf("16:00-19:00")
        val today = "2026-12-11"
        val history = listOf(SensorHistoryItem(isPowerOn = true, time = "12:44", date = today))

        // В 16:01 свет ещё есть по датчику: съедена только 16:00-16:01, остаток плана 16:01-19:00 сохраняется
        val at1601 = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = planned,
            nowMin = 16 * 60 + 1,
            history = history,
            todayIso = today,
            sensorPower = true,
            sensorSince = "12:44"
        )
        assertEquals(listOf("16:01-19:00"), at1601)

        // В 17:30 свет всё ещё есть: волна перевелась вперёд до 17:30, остаток 17:30-19:00 виден как риск
        val at1730 = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = planned,
            nowMin = 17 * 60 + 30,
            history = history,
            todayIso = today,
            sensorPower = true,
            sensorSince = "12:44"
        )
        assertEquals(listOf("17:30-19:00"), at1730)

        // После 19:00 если так и не отключали -> горб полностью съеден
        val at1905 = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = planned,
            nowMin = 19 * 60 + 5,
            history = history,
            todayIso = today,
            sensorPower = true,
            sensorSince = "12:44"
        )
        assertEquals(emptyList<String>(), at1905)
    }

    @Test
    fun computeEffectiveSchedule_handlesEarlyRestoreAndDelayedRestore() {
        val planned = listOf("16:00-19:00")
        val today = "2026-12-11"

        // Отключили в 16:05, включили раньше в 18:20, сейчас 18:35
        val earlyHistory = listOf(
            SensorHistoryItem(isPowerOn = true, time = "18:20", date = today),
            SensorHistoryItem(isPowerOn = false, time = "16:05", date = today),
            SensorHistoryItem(isPowerOn = true, time = "12:44", date = today)
        )
        val resEarly = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = planned,
            nowMin = 18 * 60 + 35,
            history = earlyHistory,
            todayIso = today,
            sensorPower = true,
            sensorSince = "18:20"
        )
        assertEquals(listOf("16:05-18:20", "18:35-19:00"), resEarly)

        // Отключение затянулось за 19:00 -> в 19:20 света всё ещё нет
        val delayedHistory = listOf(
            SensorHistoryItem(isPowerOn = false, time = "16:00", date = today),
            SensorHistoryItem(isPowerOn = true, time = "12:44", date = today)
        )
        val resDelayed = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = planned,
            nowMin = 19 * 60 + 20,
            history = delayedHistory,
            todayIso = today,
            sensorPower = false,
            sensorSince = "16:00"
        )
        assertEquals(listOf("16:00-19:20"), resDelayed)
    }

    @Test
    fun waveWindowRange_centersWhenPossibleAndClampsAtDayEdges() {
        // 24ч — всегда полные сутки
        assertEquals(0 to 1440, DayWaveView.computeWindowRange(1030, 24, hasTomorrow = true))

        // 6ч днём (17:15 = 1035): 14:15..20:15, текущее время строго по центру
        assertEquals(855 to 1215, DayWaveView.computeWindowRange(1035, 6, hasTomorrow = false))

        // 12ч ночью (02:00 = 120): прижимается к 00:00..12:00
        assertEquals(0 to 720, DayWaveView.computeWindowRange(120, 12, hasTomorrow = true))

        // 6ч поздно вечером (22:30 = 1350) БЕЗ завтра: прижимается к 18:00..24:00
        assertEquals(1080 to 1440, DayWaveView.computeWindowRange(1350, 6, hasTomorrow = false))

        // 6ч поздно вечером (22:30 = 1350) С завтра: уходит в завтра 19:30..01:30 по центру
        assertEquals(1170 to 1530, DayWaveView.computeWindowRange(1350, 6, hasTomorrow = true))
    }

    @Test
    fun citySummary_countsPowerOnAndAverageOutageMinutes() {
        fun stub(q: String, on: Boolean, today: List<String>) = PowerStatusData(
            queue = q,
            isPowerOn = on,
            nowTime = "17:30",
            dayRu = "Пятница",
            nextEventTime = "20:00",
            nextEventType = if (on) "off" else "on",
            nextEventText = "",
            scheduleToday = today,
            scheduleTomorrow = emptyList(),
            totalOffToday = "",
            hasSensor = false,
            sensorText = "",
            isFromCache = false
        )
        val list = listOf(
            stub("1.1", true, listOf("00:00-06:00")), // 360 мин
            stub("1.2", false, listOf("00:00-06:00", "12:00-18:00")), // 720 мин
            stub("2.1", true, emptyList()) // 0 мин
        )
        val summary = PowerRepository.buildCitySummaryFromStatuses(list, "17:30", isFromCache = false)
        assertEquals(2, summary.powerOnCount)
        assertEquals(360, summary.avgOffMinutes)
        assertEquals("17:30", summary.updatedHm)

        val emptySummary = PowerRepository.buildCitySummaryFromStatuses(emptyList(), "17:30", isFromCache = true)
        assertEquals(0, emptySummary.powerOnCount)
        assertEquals(0, emptySummary.avgOffMinutes)
    }

    @Test
    fun dayBreakdown_computesPassedRemainingAndPercent() {
        // Интервалы: 00:00-02:30 (150м), 06:00-13:00 (420м), 16:30-23:00 (390м) -> всего 960м без, 480м со светом (33%)
        val stats = PowerRepository.computeDayBreakdown(
            listOf("00:00-02:30", "06:00-13:00", "16:30-23:00"),
            nowMin = 18 * 60 // 18:00 (1080м)
        )
        assertEquals(960, stats.offMinutes)
        assertEquals(480, stats.onMinutes)
        assertEquals(33, stats.onPercent)
        // К 18:00 прошло: 150 + 420 + (18:00-16:30=90) = 660м без света, 420м со светом
        assertEquals(660, stats.passedOffMinutes)
        assertEquals(420, stats.passedOnMinutes)
        // Осталось (18:00..24:00 = 360м): 18:00-23:00 (300м) без света, 23:00-24:00 (60м) со светом
        assertEquals(300, stats.remainingOffMinutes)
        assertEquals(60, stats.remainingOnMinutes)
    }

    @Test
    fun queueTabFormat_adaptsToTabCountAndScreenWidth() {
        assertEquals(QueuePrefs.QueueTabFormat.FULL, QueuePrefs.chooseQueueTabFormat(1, 320f))
        assertEquals(QueuePrefs.QueueTabFormat.FULL, QueuePrefs.chooseQueueTabFormat(1, 411f))
        assertEquals(QueuePrefs.QueueTabFormat.FULL, QueuePrefs.chooseQueueTabFormat(2, 392f))
        assertEquals(QueuePrefs.QueueTabFormat.SHORT, QueuePrefs.chooseQueueTabFormat(2, 320f))
        assertEquals(QueuePrefs.QueueTabFormat.SHORT, QueuePrefs.chooseQueueTabFormat(3, 411f))
        assertEquals(QueuePrefs.QueueTabFormat.NUMBER, QueuePrefs.chooseQueueTabFormat(4, 411f))
    }

    @Test
    fun normalizeHm_padsHourAndRejectsGarbage() {
        assertEquals("09:05", PowerRepository.normalizeHm("9:05"))
        assertEquals("23:30", PowerRepository.normalizeHm("23:30"))
        assertEquals("24:00", PowerRepository.normalizeHm("24:00"))
        assertNull(PowerRepository.normalizeHm("25:00"))
        assertNull(PowerRepository.normalizeHm("soon"))
    }

    @Test
    fun parseInterval_staysWithinDay() {
        assertEquals(1080 to 1440, PowerRepository.parseInterval("18:00-00:00"))
        assertEquals(60 to 120, PowerRepository.parseInterval("01:00-02:00"))
        assertNull(PowerRepository.parseInterval("22:00-02:00"))
        assertNull(PowerRepository.parseInterval("10:00-10:00"))
        assertNull(PowerRepository.parseInterval("bad"))
    }

    @Test
    fun parseIntervalAcrossMidnight_givesAbsoluteEndForNotifications() {
        assertEquals(1320 to 1560, PowerRepository.parseIntervalAcrossMidnight("22:00-02:00"))
        assertEquals(1080 to 1440, PowerRepository.parseIntervalAcrossMidnight("18:00-00:00"))
    }

    @Test
    fun wordPrefixMatches_allowsEndingsButNotLongerStreetNames() {
        assertTrue(AddressMatcher.wordPrefixMatches("ленина", "ленин"))
        assertFalse(AddressMatcher.wordPrefixMatches("ленинградская", "ленин"))
        assertTrue(AddressMatcher.wordPrefixMatches("шевченко", "шевченк"))
    }

    @Test
    fun computeScheduleEvent_handlesActiveOffMidnightMergeAndNextDay() {
        // 17:17 внутри окна 15:00-22:00 -> света нет, включение в 22:00
        val inOff = PowerRepository.computeScheduleEvent(
            nowMin = 17 * 60 + 17,
            todayList = listOf("00:00-01:00", "04:30-11:30", "15:00-22:00"),
            tomorrowList = emptyList()
        )
        assertFalse(inOff.isPowerOn)
        assertEquals("on", inOff.nextEventType)
        assertEquals("22:00", inOff.nextEventTime)
        assertFalse(inOff.isTomorrow)

        // Стык через полночь: сегодня 22:00-24:00, завтра 00:00-02:30 -> в 23:00 включение в 02:30
        val acrossMidnight = PowerRepository.computeScheduleEvent(
            nowMin = 23 * 60,
            todayList = listOf("22:00-24:00"),
            tomorrowList = listOf("00:00-02:30")
        )
        assertFalse(acrossMidnight.isPowerOn)
        assertEquals("on", acrossMidnight.nextEventType)
        assertEquals("02:30", acrossMidnight.nextEventTime)

        // После всех окон сегодня, но завтра есть 01:00-04:00 -> свет есть, отключение завтра в 01:00
        val nextDayOff = PowerRepository.computeScheduleEvent(
            nowMin = 23 * 60,
            todayList = listOf("15:00-22:00"),
            tomorrowList = listOf("01:00-04:00")
        )
        assertTrue(nextDayOff.isPowerOn)
        assertEquals("off", nextDayOff.nextEventType)
        assertEquals("01:00", nextDayOff.nextEventTime)
        assertTrue(nextDayOff.isTomorrow)
    }

    @Test
    fun syncNextEventWithPowerState_preventsContradictoryTimerWhenSensorDiffers() {
        // Датчик говорит «свет есть», а график внутри 15:00-22:00 говорил «включение в 22:00» -> сбрасываем в «изменений не ожидается»
        val synced = PowerRepository.syncNextEventWithPowerState(
            actualPowerOn = true,
            nowMin = 17 * 60 + 17,
            todayList = listOf("15:00-22:00"),
            tomorrowList = emptyList(),
            nextEventType = "on",
            nextEventTime = "22:00",
            isTomorrowEvent = false
        )
        assertEquals("", synced.nextEventType)
        assertEquals("", synced.nextEventTime)

        // А если завтра есть 02:00-06:00 -> переключается на ближайшее отключение завтра в 02:00
        val syncedTom = PowerRepository.syncNextEventWithPowerState(
            actualPowerOn = true,
            nowMin = 17 * 60 + 17,
            todayList = listOf("15:00-22:00"),
            tomorrowList = listOf("02:00-06:00"),
            nextEventType = "on",
            nextEventTime = "22:00",
            isTomorrowEvent = false
        )
        assertEquals("off", syncedTom.nextEventType)
        assertEquals("02:00", syncedTom.nextEventTime)
        assertTrue(syncedTom.isTomorrow)
    }

    @Test
    fun extractLocalizedNotes_picksRequestedLanguageBlock() {
        val raw = """
            <!-- lang:ru -->
            Русский текст
            <!-- lang:uk -->
            Український текст
            <!-- lang:en -->
            English text
        """.trimIndent()
        assertEquals("Русский текст", AppUpdater.extractLocalizedNotes(raw, "ru"))
        assertEquals("Український текст", AppUpdater.extractLocalizedNotes(raw, "uk"))
        assertEquals("English text", AppUpdater.extractLocalizedNotes(raw, "en"))
        // Если маркеров нет — отдаёт текст целиком
        assertEquals("Plain release notes", AppUpdater.extractLocalizedNotes("Plain release notes", "uk"))
    }

    @Test
    fun forecastEngine_mildScheduleUsesActualPlanInsteadOfHardcoded12Hours() {
        // График стал мягким: 4 часа в сутки (14:00-18:00), но все прошлые 3 дня реально отключали по 4 часа
        val events = listOf(
            SensorHistoryItem(isPowerOn = false, time = "14:00", date = "2026-12-21"),
            SensorHistoryItem(isPowerOn = true, time = "18:00", date = "2026-12-21"),
            SensorHistoryItem(isPowerOn = false, time = "14:00", date = "2026-12-22"),
            SensorHistoryItem(isPowerOn = true, time = "18:00", date = "2026-12-22"),
            SensorHistoryItem(isPowerOn = false, time = "14:00", date = "2026-12-23"),
            SensorHistoryItem(isPowerOn = true, time = "18:00", date = "2026-12-23")
        )
        val snap = ForecastEngine.computeForecast(
            queue = "2.1",
            todaySchedule = listOf("14:00-18:00"),
            tomorrowSchedule = emptyList(),
            events = events,
            nowMin = 10 * 60,
            todayIso = "2026-12-24",
            isFromCache = false,
            sensorPowerOverride = true
        )
        assertEquals(3, snap.samplesCount)
        assertEquals(VerdictType.LIKELY_OFF, snap.verdictType)
        assertEquals(RiskLevel.HIGH, snap.todayWindows.first().risk)
    }

    @Test
    fun forecastEngine_countsQuietDaysWithZeroOutagesInAverage() {
        // 20-го отключали 10 ч и включили свет; 21, 22, 23 декабря свет был все сутки (0 событий, 0 мин отключений)
        val events = listOf(
            SensorHistoryItem(isPowerOn = false, time = "08:00", date = "2026-12-20"),
            SensorHistoryItem(isPowerOn = true, time = "18:00", date = "2026-12-20")
        )
        val snap = ForecastEngine.computeForecast(
            queue = "1.2",
            todaySchedule = listOf("10:00-20:00"),
            tomorrowSchedule = emptyList(),
            events = events,
            nowMin = 8 * 60,
            todayIso = "2026-12-24",
            isFromCache = false,
            sensorPowerOverride = true
        )
        // Должно учитываться 4 дня (20..23), а не только один «плохой» день 20.12
        assertEquals(4, snap.samplesCount)
        assertEquals("low_recent", snap.reasonKey)
        assertEquals(VerdictType.UNLIKELY_OFF, snap.verdictType)
    }

    @Test
    fun forecastEngine_activeWindowWithPowerOnReflectsRemainingTimeAndRisk() {
        val heavyEvents = listOf(
            SensorHistoryItem(isPowerOn = false, time = "08:00", date = "2026-12-22"),
            SensorHistoryItem(isPowerOn = true, time = "20:00", date = "2026-12-22"),
            SensorHistoryItem(isPowerOn = false, time = "08:00", date = "2026-12-23"),
            SensorHistoryItem(isPowerOn = true, time = "20:00", date = "2026-12-23")
        )
        // Начало активного окна 14:00-18:00 (14:15, осталось > 60 мин, свет пока есть) -> ACTIVE_ON_HIGH
        val startSnap = ForecastEngine.computeForecast(
            queue = "4.1",
            todaySchedule = listOf("14:00-18:00"),
            tomorrowSchedule = emptyList(),
            events = heavyEvents,
            nowMin = 14 * 60 + 15,
            todayIso = "2026-12-24",
            isFromCache = false,
            sensorPowerOverride = true
        )
        assertEquals(VerdictType.ACTIVE_ON_HIGH, startSnap.verdictType)
        assertEquals(RiskLevel.HIGH, startSnap.todayWindows.first().risk)

        // Конец активного окна 14:00-18:00 (17:20, осталось <= 60 мин, свет есть) -> ACTIVE_ON_LOW
        val endSnap = ForecastEngine.computeForecast(
            queue = "4.1",
            todaySchedule = listOf("14:00-18:00"),
            tomorrowSchedule = emptyList(),
            events = heavyEvents,
            nowMin = 17 * 60 + 20,
            todayIso = "2026-12-24",
            isFromCache = false,
            sensorPowerOverride = true
        )
        assertEquals(VerdictType.ACTIVE_ON_LOW, endSnap.verdictType)
        assertEquals(RiskLevel.LOW, endSnap.todayWindows.first().risk)
    }

    @Test
    fun bugB1_recomputeEventForLiveTime_recoversWhenCachedOnlineCrossesWindowBoundary() {
        // Кэш сохранён в 15:58: свет есть, отключение в 16:00. Сейчас уже 16:01!
        val staleOnline = PowerStatusData(
            queue = "2.1",
            isPowerOn = true,
            nowTime = "15:58",
            dayRu = "Четвер, 24 грудня",
            nextEventTime = "16:00",
            nextEventType = "off",
            nextEventText = "Вимкнення о 16:00 (через 0 год. 2 хв.)",
            scheduleToday = listOf("16:00-19:00"),
            scheduleTomorrow = emptyList(),
            totalOffToday = "3 год. 0 хв.",
            hasSensor = false,
            sensorText = "",
            isFromCache = false,
            isNextEventTomorrow = false
        )
        val fixed = PowerRepository.recomputeEventForLiveTime(staleOnline, "16:01")
        assertFalse(fixed.isPowerOn)
        assertEquals("on", fixed.nextEventType)
        assertEquals("19:00", fixed.nextEventTime)
        assertEquals(179, PowerRepository.remainingMinutes("16:01", fixed.nextEventTime, fixed.isNextEventTomorrow))

        // Edge case: конец сегодняшнего окна "00:00" в 23:55 НЕ считается прошедшим
        val midnightEnd = staleOnline.copy(
            isPowerOn = false,
            nowTime = "23:50",
            nextEventType = "on",
            nextEventTime = "00:00",
            scheduleToday = listOf("20:00-24:00"),
            isNextEventTomorrow = false
        )
        val unchanged = PowerRepository.recomputeEventForLiveTime(midnightEnd, "23:55")
        assertFalse(unchanged.isPowerOn)
        assertEquals("on", unchanged.nextEventType)
        assertEquals("00:00", unchanged.nextEventTime)
        assertEquals(5, PowerRepository.remainingMinutes("23:55", unchanged.nextEventTime, unchanged.isNextEventTomorrow))
    }

    @Test
    fun bugB2_remainingMinutes_andAlarmMillis_respectKyivDstTransitions() {
        val springDst = java.time.LocalDate.of(2026, 3, 29) // Europe/Kiev: 03:00 -> 04:00 (23 ч)
        val autumnDst = java.time.LocalDate.of(2026, 10, 25) // Europe/Kiev: 04:00 -> 03:00 (25 ч)

        assertEquals(180, PowerRepository.remainingMinutes("01:00", "05:00", isTomorrow = false, baseDate = springDst))
        assertEquals(300, PowerRepository.remainingMinutes("01:00", "05:00", isTomorrow = false, baseDate = autumnDst))

        // Переход через полночь на сутки весеннего перевода: 23:00 (28.03) -> 05:00 (29.03) = 5 ч (300 мин)
        assertEquals(
            300,
            PowerRepository.remainingMinutes("23:00", "05:00", isTomorrow = true, baseDate = springDst.minusDays(1))
        )

        // Осенний повтор часа 03:30: будильник должен выбрать первое (летнее, UTC+3) 03:30
        val kyiv = java.time.ZoneId.of(PowerRepository.KYIV_TZ_ID)
        val expectedFirst0330 = java.time.ZonedDateTime.of(2026, 10, 25, 3, 30, 0, 0, kyiv)
            .withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(expectedFirst0330, NotificationScheduler.absMinToKyivMillis(autumnDst, 3 * 60 + 30, kyiv))
    }

    @Test
    fun bugB3_midnightMergedOutage_setsIsTomorrowAndWorksInSyncNextEvent() {
        // 1) Длинное отключение через полночь: сегодня 18:00-24:00, завтра 00:00-19:00, сейчас 18:30
        val longMerge = PowerRepository.computeScheduleEvent(
            nowMin = 18 * 60 + 30,
            todayList = listOf("18:00-24:00"),
            tomorrowList = listOf("00:00-19:00")
        )
        assertEquals("19:00", longMerge.nextEventTime)
        assertTrue(longMerge.isTomorrow)
        assertEquals(1470, PowerRepository.remainingMinutes("18:30", longMerge.nextEventTime, longMerge.isTomorrow))

        // 2) Полный стык до конца завтрашнего дня: 22:00-24:00 + 00:00-24:00 -> "24:00" и isTomorrow=true
        val fullTomorrowMerge = PowerRepository.computeScheduleEvent(
            nowMin = 23 * 60,
            todayList = listOf("22:00-24:00"),
            tomorrowList = listOf("00:00-24:00")
        )
        assertEquals("24:00", fullTomorrowMerge.nextEventTime)
        assertTrue(fullTomorrowMerge.isTomorrow)
        assertEquals(1500, PowerRepository.remainingMinutes("23:00", fullTomorrowMerge.nextEventTime, fullTomorrowMerge.isTomorrow))

        // 3) syncNextEventWithPowerState при !actualPowerOn и стыке через полночь
        val synced = PowerRepository.syncNextEventWithPowerState(
            actualPowerOn = false,
            nowMin = 23 * 60,
            todayList = listOf("22:00-24:00"),
            tomorrowList = listOf("00:00-04:00"),
            nextEventType = "off",
            nextEventTime = "00:00",
            isTomorrowEvent = false
        )
        assertEquals("04:00", synced.nextEventTime)
        assertTrue(synced.isTomorrow)
    }

    @Test
    fun bugB4_midnightSvitlobotPostDate_andYesterdaySensorSince() {
        // 1) Пост "🔴 23:59" опубликован Telegram в 00:00:04 следующего дня
        val resolvedDate = PowerRepository.resolvePostDateForTime("2026-12-25T00:00:04+02:00", "23:59")
        assertEquals("2026-12-24", resolvedDate)

        // 2) Утром 08:30 свет горит со вчерашних 23:10, история пуста, план 06:00-09:00
        val effective = PowerRepository.computeEffectiveScheduleIntervals(
            plannedIntervals = listOf("06:00-09:00"),
            nowMin = 8 * 60 + 30,
            history = emptyList(),
            todayIso = "2026-12-24",
            sensorPower = true,
            sensorSince = "23:10"
        )
        assertEquals(listOf("08:30-09:00"), effective)
    }

    @Test
    fun bugB5_compactRemainingFormat_neverDuplicatesNextEventShort() {
        val remMin = PowerRepository.remainingMinutes("13:10", "15:00", isTomorrow = false)
        assertEquals("1г 50хв", WidgetLayoutHelper.formatCompactRemaining(remMin, "г", "хв"))
        assertEquals("45хв", WidgetLayoutHelper.formatCompactRemaining(45, "г", "хв"))
        assertEquals("2г", WidgetLayoutHelper.formatCompactRemaining(120, "г", "хв"))
        val tomMin = PowerRepository.remainingMinutes("23:00", "01:30", isTomorrow = true)
        assertEquals("2г 30хв", WidgetLayoutHelper.formatCompactRemaining(tomMin, "г", "хв"))
    }
}
