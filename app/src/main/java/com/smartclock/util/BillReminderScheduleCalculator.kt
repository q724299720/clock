package com.smartclock.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object BillReminderScheduleCalculator {

    const val DEFAULT_REMIND_HOUR = 19
    const val DEFAULT_REMIND_MINUTE = 0

    /**
     * Computes trigger millis for a bill reminder:
     * - Default: 1 day before due date at 19:00 local time (configurable).
     * - If that timestamp is already in the past (e.g. due tomorrow after 19:00, due today,
     *   overdue, or urgent low-balance with null dueDate):
     *   schedules for today at remindTime if still ahead, otherwise now + 10 minutes
     *   (or tomorrow 09:00 if late at night >= 21:30 for null dueDate).
     */
    fun computeReminderTimeMillis(
        dueDate: LocalDate?,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        remindHour: Int = DEFAULT_REMIND_HOUR,
        remindMinute: Int = DEFAULT_REMIND_MINUTE
    ): Long {
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val remindTime = LocalTime.of(remindHour.coerceIn(0, 23), remindMinute.coerceIn(0, 59))
        val minFutureMillis = nowMillis + 10L * 60_000L

        if (dueDate != null) {
            val preferred = ZonedDateTime.of(dueDate.minusDays(1), remindTime, zoneId)
                .toInstant()
                .toEpochMilli()
            if (preferred >= nowMillis + 60_000L) {
                return preferred
            }
            val todayAtRemindTime = ZonedDateTime.of(today, remindTime, zoneId)
                .toInstant()
                .toEpochMilli()
            if (todayAtRemindTime >= nowMillis + 60_000L) {
                return todayAtRemindTime
            }
            return minFutureMillis
        }

        // Urgent low-balance / immediate arrears without an explicit due date
        val todayAtRemindTime = ZonedDateTime.of(today, remindTime, zoneId)
            .toInstant()
            .toEpochMilli()
        if (todayAtRemindTime >= nowMillis + 60_000L) {
            return todayAtRemindTime
        }
        if (nowZdt.toLocalTime().isAfter(LocalTime.of(21, 30))) {
            return ZonedDateTime.of(today.plusDays(1), LocalTime.of(9, 0), zoneId)
                .toInstant()
                .toEpochMilli()
        }
        return minFutureMillis
    }
}
