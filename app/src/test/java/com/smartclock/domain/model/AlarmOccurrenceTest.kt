package com.smartclock.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmOccurrenceTest {
    @Test
    fun `auto disabled one shot can deliver pending snooze but canceled or deleted reminders cannot`() {
        val alarm = Alarm(id = 1, userId = 0, type = AlarmType.ONCE, title = "test", enabled = false)
        val snooze = AlarmOccurrence(alarmId = 1, triggerAt = 10, source = OccurrenceSource.SNOOZE)
        assertTrue(alarm.allowsOccurrence(snooze))
        assertFalse(alarm.allowsOccurrence(snooze.copy(status = OccurrenceStatus.CANCELED)))
        assertFalse(alarm.allowsOccurrence(snooze.copy(source = OccurrenceSource.PRIMARY)))
        assertFalse(alarm.allowsOccurrence(snooze.copy(alarmId = 2)))
        assertFalse(alarm.copy(status = 1).allowsOccurrence(snooze))
        assertFalse(alarm.copy(type = AlarmType.WEEKLY).allowsOccurrence(snooze))
        assertFalse(alarm.allowsOccurrence(null))
    }
}
