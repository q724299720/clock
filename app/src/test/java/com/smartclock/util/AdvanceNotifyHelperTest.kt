package com.smartclock.util

import com.smartclock.domain.model.AlarmType
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvanceNotifyHelperTest {

    @Test
    fun `parseDays and formatDays normalize, deduplicate, and sort`() {
        assertEquals(listOf(1, 3, 7), AdvanceNotifyHelper.parseDays("7, 1, 3, 1, 0, -2, 99, abc"))
        assertEquals("1,3,7", AdvanceNotifyHelper.formatDays(listOf(7, 1, 3, 1)))
        assertNull(AdvanceNotifyHelper.formatDays(emptyList()))
        assertEquals("提前 1/3 天", AdvanceNotifyHelper.summaryText(listOf(3, 1)))
        assertEquals("不提前", AdvanceNotifyHelper.summaryText(emptyList()))
    }

    @Test
    fun `computeTriggers preserves alarm hour and minute and skips past triggers`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val mainTriggerAt = LocalDateTime.of(2026, 12, 26, 19, 30)
            .atZone(zone).toInstant().toEpochMilli()
        val now = LocalDateTime.of(2026, 12, 24, 10, 0)
            .atZone(zone).toInstant().toEpochMilli()

        val triggers = AdvanceNotifyHelper.computeTriggers(
            mainTriggerAt = mainTriggerAt,
            rawAdvanceDays = "1,3,7",
            now = now,
            zone = zone
        )

        // 7 days before (Dec 19 19:30) and 3 days before (Dec 23 19:30) are before Dec 24 10:00.
        assertEquals(1, triggers.size)
        assertEquals(1, triggers[0].daysBefore)
        val expected = LocalDateTime.of(2026, 12, 25, 19, 30)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, triggers[0].triggerAt)
    }

    @Test
    fun `supportsAdvanceNotify allows ONCE, MONTHLY, ANNIVERSARY only`() {
        assertTrue(AdvanceNotifyHelper.supportsAdvanceNotify(AlarmType.ONCE))
        assertTrue(AdvanceNotifyHelper.supportsAdvanceNotify(AlarmType.MONTHLY))
        assertTrue(AdvanceNotifyHelper.supportsAdvanceNotify(AlarmType.ANNIVERSARY))
        assertFalse(AdvanceNotifyHelper.supportsAdvanceNotify(AlarmType.WEEKLY))
        assertFalse(AdvanceNotifyHelper.supportsAdvanceNotify(AlarmType.COUNTDOWN))
    }
}
