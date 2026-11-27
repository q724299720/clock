package com.smartclock.util

import com.smartclock.domain.model.AlarmType
import java.time.Instant
import java.time.ZoneId

data class AdvanceTrigger(
    val daysBefore: Int,
    val triggerAt: Long,
    val mainTriggerAt: Long
)

object AdvanceNotifyHelper {
    val SUPPORTED_DAYS: List<Int> = listOf(1, 3, 7)
    val CANCEL_CANDIDATE_DAYS: List<Int> = listOf(1, 2, 3, 5, 7, 14, 30)

    fun supportsAdvanceNotify(type: AlarmType): Boolean =
        type == AlarmType.ONCE || type == AlarmType.MONTHLY || type == AlarmType.ANNIVERSARY

    fun parseDays(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..30 }
            .distinct()
            .sorted()
    }

    fun formatDays(days: Collection<Int>): String? {
        val normalized = days.filter { it in 1..30 }.distinct().sorted()
        return if (normalized.isEmpty()) null else normalized.joinToString(",")
    }

    fun computeTriggers(
        mainTriggerAt: Long,
        rawAdvanceDays: String?,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<AdvanceTrigger> {
        val days = parseDays(rawAdvanceDays)
        if (days.isEmpty()) return emptyList()
        val mainZdt = Instant.ofEpochMilli(mainTriggerAt).atZone(zone)
        return days.mapNotNull { dayCount ->
            val advanceAt = mainZdt.minusDays(dayCount.toLong()).toInstant().toEpochMilli()
            if (advanceAt in (now + 1) until mainTriggerAt) {
                AdvanceTrigger(
                    daysBefore = dayCount,
                    triggerAt = advanceAt,
                    mainTriggerAt = mainTriggerAt
                )
            } else {
                null
            }
        }.sortedBy { it.triggerAt }
    }

    fun summaryText(days: Collection<Int>): String {
        val normalized = days.filter { it in 1..30 }.distinct().sorted()
        return if (normalized.isEmpty()) {
            "不提前"
        } else {
            "提前 ${normalized.joinToString("/")} 天"
        }
    }
}
