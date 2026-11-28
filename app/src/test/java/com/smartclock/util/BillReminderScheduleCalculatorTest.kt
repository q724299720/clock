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
    fun schedulesOneDayBeforeDueDateAtSevenPmByDefault() {
        val now = millis(2026, 11, 28, 18, 0)
        val dueDate = LocalDate.of(2026, 12, 12)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(dueDate, now, zone)
        val expected = LocalDateTime.of(2026, 12, 11, 19, 0)
        assertEquals(expected, Instant.ofEpochMilli(trigger).atZone(zone).toLocalDateTime())
    }

    @Test
    fun schedulesTodayAtSevenPmWhenDueTomorrowBeforeSevenPm() {
        val now = millis(2026, 11, 28, 10, 0)
        val dueDate = LocalDate.of(2026, 11, 29)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(dueDate, now, zone)
        val expected = LocalDateTime.of(2026, 11, 28, 19, 0)
        assertEquals(expected, Instant.ofEpochMilli(trigger).atZone(zone).toLocalDateTime())
    }

    @Test
    fun fallsBackToTenMinutesLaterWhenDueTomorrowAfterSevenPm() {
        val now = millis(2026, 11, 28, 19, 30)
        val dueDate = LocalDate.of(2026, 11, 29)
        val trigger = BillReminderScheduleCalculator.computeReminderTimeMillis(dueDate, now, zone)
        val expected = LocalDateTime.of(2026, 11, 28, 19, 40)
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
