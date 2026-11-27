package com.smartclock.ui.home.reminder

import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderInboxProjectionTest {

    @Test
    fun `projection keeps equal time order and places missing times last`() {
        val now = System.currentTimeMillis()
        val projection = buildReminderInboxProjection(
            alarms = listOf(
                alarm(id = 1L, triggerAt = now + 20_000L),
                alarm(id = 2L, triggerAt = now + 10_000L),
                alarm(id = 3L, triggerAt = now + 10_000L),
                alarm(id = 4L, triggerAt = now).copy(triggerTime = null)
            ),
            countdownRuntime = null,
            now = now,
            timeFilter = ReminderTimeFilter.ALL,
            typeFilter = ReminderTypeFilter.ALL,
            searchQuery = ""
        )

        assertEquals(listOf(2L, 3L, 1L, 4L), projection.filteredAlarms.map { it.id })
    }

    @Test
    fun `projection filters and sorts reminders once for the rendered list`() {
        val now = System.currentTimeMillis()
        val projection = buildReminderInboxProjection(
            alarms = listOf(
                alarm(id = 1L, triggerAt = now + 2_000L),
                alarm(id = 2L, triggerAt = now + 1_000L),
                alarm(id = 3L, triggerAt = now + 500L, enabled = false)
            ),
            countdownRuntime = null,
            now = now,
            timeFilter = ReminderTimeFilter.ALL,
            typeFilter = ReminderTypeFilter.ALL,
            searchQuery = ""
        )

        assertEquals(listOf(3L, 2L, 1L), projection.filteredAlarms.map { it.id })
        assertEquals(listOf("today"), projection.sections.map { it.key })
        assertEquals(listOf(3L, 2L, 1L), projection.sections.single().items.map { it.alarm.id })
        assertEquals("单次", projection.sections.single().items.first().typeLabel)
    }

    @Test
    fun `projection includes compact date and relative countdown hint in subtitle`() {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.of(2026, 11, 27, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val tomorrowAt14 = LocalDateTime.of(2026, 11, 28, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val fiveDaysLater = LocalDateTime.of(2026, 12, 2, 9, 0).atZone(zone).toInstant().toEpochMilli()

        val projection = buildReminderInboxProjection(
            alarms = listOf(
                alarm(id = 1L, triggerAt = tomorrowAt14),
                alarm(id = 2L, triggerAt = fiveDaysLater)
            ),
            countdownRuntime = null,
            now = now,
            timeFilter = ReminderTimeFilter.ALL,
            typeFilter = ReminderTypeFilter.ALL,
            searchQuery = ""
        )

        val rows = projection.sections.flatMap { it.items }
        assertTrue(rows[0].subtitle.contains("11月28日"))
        assertTrue(rows[0].subtitle.contains("明天"))
        assertTrue(rows[1].subtitle.contains("12月2日"))
        assertTrue(rows[1].subtitle.contains("5天后"))
    }

    private fun alarm(id: Long, triggerAt: Long, enabled: Boolean = true) = Alarm(
        id = id,
        userId = 1L,
        type = AlarmType.ONCE,
        title = "alarm-$id",
        triggerTime = triggerAt,
        enabled = enabled
    )
}
