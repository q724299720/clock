package com.smartclock.util

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnoozeTimeTest {
    @Test
    fun `tomorrow preserves local clock time across daylight saving change`() {
        val zone = ZoneId.of("America/New_York")
        val before = ZonedDateTime.of(2026, 3, 7, 8, 30, 0, 0, zone)
        val now = before.toInstant().toEpochMilli()
        val target = tomorrowReminderAt(now, zone)
        assertEquals(before.plusDays(1).toInstant().toEpochMilli(), target)
        assertEquals(23 * 60 * 60_000L, target - now)
        assertTrue(isTomorrowReminder(target, now, zone))
    }
}
