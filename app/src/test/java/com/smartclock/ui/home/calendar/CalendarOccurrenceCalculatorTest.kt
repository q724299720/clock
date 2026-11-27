package com.smartclock.ui.home.calendar

import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarOccurrenceCalculatorTest {

    @Test
    fun `expansion excludes disabled alarms and orders occurrences by trigger time`() {
        val start = 1_800_000_000_000L
        val alarms = listOf(
            alarm(id = 1L, triggerAt = start + 2_000L),
            alarm(id = 2L, triggerAt = start + 1_000L),
            alarm(id = 3L, triggerAt = start + 500L, enabled = false)
        )

        val result = CalendarOccurrenceCalculator.expand(
            alarms = alarms,
            startInclusive = start,
            endExclusive = start + 10_000L
        )

        assertEquals(listOf(2L, 1L), result.map { it.alarm.id })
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
