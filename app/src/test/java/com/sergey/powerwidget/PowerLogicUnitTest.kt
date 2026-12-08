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
}
