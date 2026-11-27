package com.smartclock.ui.home.reminder

import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import org.junit.Assert.assertEquals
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

    private fun alarm(id: Long, triggerAt: Long, enabled: Boolean = true) = Alarm(
        id = id,
        userId = 1L,
        type = AlarmType.ONCE,
        title = "alarm-$id",
        triggerTime = triggerAt,
        enabled = enabled
    )
}
