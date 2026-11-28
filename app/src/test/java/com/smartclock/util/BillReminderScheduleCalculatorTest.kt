package com.smartclock.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class BillReminderScheduleCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun schedulesOneDayBeforeDueDateAtNineAm() {
        val now = millis(2026, 11, 28, 18, 0)
        val dueDate = LocalDate.of(2026, 12, 12)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(dueDate, now, zone)
        val expected = LocalDateTime.of(2026, 12, 11, 9, 0)
        assertEquals(expected, Instant.ofEpochMilli(trigger).atZone(zone).toLocalDateTime())
    }

    @Test
    fun fallsBackToTenMinutesLaterWhenDueTomorrowAfterNineAm() {
        val now = millis(2026, 11, 28, 18, 0)
        val dueDate = LocalDate.of(2026, 11, 29)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(dueDate, now, zone)
        val expected = LocalDateTime.of(2026, 11, 28, 18, 10)
        assertEquals(expected, Instant.ofEpochMilli(trigger).atZone(zone).toLocalDateTime())
    }

    @Test
    fun urgentNullDueDateSchedulesNextMorningIfLateNight() {
        val now = millis(2026, 11, 28, 22, 15)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(null, now, zone)
        val expected = LocalDateTime.of(2026, 11, 29, 9, 0)
        assertEquals(expected, Instant.ofEpochMilli(trigger).atZone(zone).toLocalDateTime())
    }
}
