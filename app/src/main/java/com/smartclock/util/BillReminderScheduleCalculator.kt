package com.smartclock.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object BillReminderScheduleCalculator {

    private val DEFAULT_REMIND_TIME: LocalTime = LocalTime.of(9, 0)

    /**
     * Computes trigger millis for a bill reminder:
     * - Default: 1 day before due date at 09:00 local time.
     * - If that timestamp is already in the past (e.g. due tomorrow after 09:00, due today,
     *   overdue, or urgent low-balance with null dueDate):
     *   schedules for today 09:00 if still ahead, otherwise now + 10 minutes
     *   (or tomorrow 09:00 if late at night >= 21:30 for null dueDate).
     */
    fun computeReminderTimeMillis(
        dueDate: LocalDate?,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val minFutureMillis = nowMillis + 10L * 60_000L

        if (dueDate != null) {
            val preferred = ZonedDateTime.of(dueDate.minusDays(1), DEFAULT_REMIND_TIME, zoneId)
                .toInstant()
                .toEpochMilli()
            if (preferred >= nowMillis + 60_000L) {
                return preferred
            }
            val todayMorning = ZonedDateTime.of(today, DEFAULT_REMIND_TIME, zoneId)
                .toInstant()
                .toEpochMilli()
            if (todayMorning >= nowMillis + 60_000L) {
                return todayMorning
            }
            return minFutureMillis
        }

        // Urgent low-balance / immediate arrears without an explicit due date
        val todayMorning = ZonedDateTime.of(today, DEFAULT_REMIND_TIME, zoneId)
            .toInstant()
            .toEpochMilli()
        if (todayMorning >= nowMillis + 60_000L) {
            return todayMorning
        }
        if (nowZdt.toLocalTime().isAfter(LocalTime.of(21, 30))) {
            return ZonedDateTime.of(today.plusDays(1), DEFAULT_REMIND_TIME, zoneId)
                .toInstant()
                .toEpochMilli()
        }
        return minFutureMillis
    }
}
