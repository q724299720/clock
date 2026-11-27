package com.smartclock.ui.home.calendar

import com.smartclock.domain.model.Alarm
import com.smartclock.util.ReminderScheduleResolver

internal data class CalendarOccurrence(
    val alarm: Alarm,
    val triggerAt: Long
)

internal object CalendarOccurrenceCalculator {
    fun expand(
        alarms: List<Alarm>,
        startInclusive: Long,
        endExclusive: Long
    ): List<CalendarOccurrence> =
        alarms.asSequence()
            .filter { it.enabled }
            .flatMap { alarm ->
                ReminderScheduleResolver.occurrencesBetween(alarm, startInclusive, endExclusive)
                    .asSequence()
                    .map { CalendarOccurrence(alarm = alarm, triggerAt = it) }
            }
            .sortedBy { it.triggerAt }
            .toList()
}
