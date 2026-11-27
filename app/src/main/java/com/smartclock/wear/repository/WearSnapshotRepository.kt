package com.smartclock.wear.repository

import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.sync.SyncState
import com.smartclock.data.sync.SyncStateStore
import com.smartclock.domain.model.Alarm
import com.smartclock.util.ReminderScheduleResolver
import com.smartclock.wear.dto.WearAlarmDetailDto
import com.smartclock.wear.dto.WearAlarmDetailPayload
import com.smartclock.wear.dto.WearAlarmSummaryDto
import com.smartclock.wear.dto.WearBootstrapPayload
import com.smartclock.wear.dto.WearRecentAlarmsPayload
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

@Singleton
class WearSnapshotRepository @Inject constructor(
    private val alarmRepository: AlarmRepository,
    private val syncStateStore: SyncStateStore
) {

    suspend fun buildBootstrap(userId: Long): WearBootstrapPayload {
        val alarms = alarmRepository.getAllAlarms(userId)
        val syncState = syncStateStore.stateFlow.first()
        return WearBootstrapPayload(
            loggedIn = true,
            st = buildSnapshotToken(userId, alarms, syncState),
            rac = alarms.size,
            pgSize = DEFAULT_PAGE_SIZE,
            lastSyncAt = syncState.lastSuccessAt,
            exactAlarmDegraded = syncState.exactAlarmDegraded
        )
    }

    suspend fun buildRecentPage(
        userId: Long,
        page: Int,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): WearRecentAlarmsPayload {
        val alarms = sortedAlarms(userId)
        val safePage = page.coerceAtLeast(0)
        val safePageSize = pageSize.coerceIn(1, MAX_PAGE_SIZE)
        val start = (safePage * safePageSize).coerceAtMost(alarms.size)
        val end = (start + safePageSize).coerceAtMost(alarms.size)
        val syncState = syncStateStore.stateFlow.first()
        return WearRecentAlarmsPayload(
            st = buildSnapshotToken(userId, alarms, syncState),
            pg = safePage,
            psz = safePageSize,
            total = alarms.size,
            hasMore = end < alarms.size,
            items = alarms.subList(start, end).map(::toSummary)
        )
    }

    suspend fun buildAlarmDetail(userId: Long, alarmId: Long): WearAlarmDetailPayload? {
        val alarm = alarmRepository.getById(alarmId) ?: return null
        if (alarm.userId != userId) return null
        val alarms = alarmRepository.getAllAlarms(userId)
        val syncState = syncStateStore.stateFlow.first()
        return WearAlarmDetailPayload(
            st = buildSnapshotToken(userId, alarms, syncState),
            alarm = toDetail(alarm)
        )
    }

    suspend fun currentSnapshotToken(userId: Long): String {
        val alarms = alarmRepository.getAllAlarms(userId)
        val syncState = syncStateStore.stateFlow.first()
        return buildSnapshotToken(userId, alarms, syncState)
    }

    private suspend fun sortedAlarms(userId: Long): List<Alarm> =
        alarmRepository.getAllAlarms(userId)
            .sortedWith(
                compareBy<Alarm> { ReminderScheduleResolver.nextTrigger(it) ?: Long.MAX_VALUE }
                    .thenBy { if (it.enabled) 0 else 1 }
                    .thenBy { it.updatedAt }
            )

    private fun buildSnapshotToken(
        userId: Long,
        alarms: List<Alarm>,
        syncState: SyncState
    ): String {
        val lastUpdatedAt = alarms.maxOfOrNull { it.updatedAt } ?: 0L
        val lastSyncAt = syncState.lastSuccessAt ?: 0L
        val pendingVersion =
            "${syncState.pendingAlarmCount}:${syncState.pendingDeleteCount}:${syncState.pendingLogCount}"
        return "$userId:$lastUpdatedAt:$lastSyncAt:$pendingVersion:${alarms.size}"
    }

    private fun toSummary(alarm: Alarm): WearAlarmSummaryDto {
        val nextTriggerAt = ReminderScheduleResolver.nextTrigger(alarm)
        return WearAlarmSummaryDto(
            aid = alarm.id,
            cu = alarm.clientUuid,
            tp = alarm.type.code,
            ti = trimText(alarm.title, TITLE_LIMIT),
            nt = nextTriggerAt?.let(::formatClock),
            ntAt = nextTriggerAt,
            en = alarm.enabled,
            ua = alarm.updatedAt,
            sn = alarm.snoozeMinutes
        )
    }

    private fun toDetail(alarm: Alarm): WearAlarmDetailDto =
        WearAlarmDetailDto(
            aid = alarm.id,
            cu = alarm.clientUuid,
            tp = alarm.type.code,
            ti = trimText(alarm.title, TITLE_LIMIT),
            note = alarm.note?.let { trimText(it, NOTE_LIMIT) },
            triggerTime = alarm.triggerTime,
            durationSec = alarm.durationSec,
            repeatWeekdays = alarm.repeatWeekdays,
            repeatMonthDays = alarm.repeatMonthDays,
            anniversaryCalendar = alarm.anniversaryCalendar.code,
            enabled = alarm.enabled,
            scheduleMode = alarm.scheduleMode.code,
            intervalMonths = alarm.intervalMonths,
            intervalYears = alarm.intervalYears,
            nextOverrideMode = alarm.nextOverrideMode.code,
            nextOverrideAnchorDate = alarm.nextOverrideAnchorDate,
            nextOverrideAnchorTriggerAt = alarm.nextOverrideAnchorTriggerAt,
            nextOverrideTriggerAt = alarm.nextOverrideTriggerAt,
            snoozeMinutes = alarm.snoozeMinutes,
            ua = alarm.updatedAt
        )

    private fun trimText(value: String, limit: Int): String =
        value.trim().let {
            if (it.length <= limit) it else it.substring(0, limit)
        }

    private fun formatClock(timestamp: Long): String =
        clockFormatter.format(Date(timestamp))

    companion object {
        const val DEFAULT_PAGE_SIZE = 5
        private const val MAX_PAGE_SIZE = 5
        private const val TITLE_LIMIT = 64
        private const val NOTE_LIMIT = 256
        private val clockFormatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    }
}
