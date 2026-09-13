package com.smartclock.data.sync

import android.util.Log
import com.smartclock.data.local.SessionStore
import com.smartclock.data.remote.api.AuthenticationRequiredException
import com.smartclock.data.repository.AlarmLogRepository
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.service.ExactAlarmCapability
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class SyncCoordinator @Inject constructor(
    private val alarmRepository: AlarmRepository,
    private val alarmLogRepository: AlarmLogRepository,
    private val session: SessionStore,
    private val syncStateStore: SyncStateStore,
    private val exactAlarmCapability: ExactAlarmCapability
) {
    private val syncMutex = Mutex()

    suspend fun syncNow(triggerSource: SyncTriggerSource = SyncTriggerSource.WORKER): SyncExecutionResult? {
        return syncMutex.withLock { syncNowLocked(triggerSource) }
    }

    private suspend fun syncNowLocked(triggerSource: SyncTriggerSource): SyncExecutionResult? {
        val userId = session.userIdFlow.first()
        if (userId <= 0L) return null
        val attemptedAt = System.currentTimeMillis()
        val failureMessages = mutableListOf<String>()
        var completedNetworkStage = false

        var pushedAlarmDelta = AlarmSyncDelta()
        var authenticationRequired = false
        runCatching { alarmRepository.pushPending(userId) }
            .onSuccess {
                pushedAlarmDelta = it
                completedNetworkStage = true
            }
            .onFailure {
                authenticationRequired = authenticationRequired || it.isAuthenticationRequired()
                failureMessages += "提醒上传失败"
                Log.w("SyncCoordinator", "push pending alarms failed", it)
            }

        var pulledAlarmDelta = AlarmSyncDelta()
        runCatching { alarmRepository.pullRemote(userId) }
            .onSuccess {
                pulledAlarmDelta = it
                completedNetworkStage = true
            }
            .onFailure {
                authenticationRequired = authenticationRequired || it.isAuthenticationRequired()
                failureMessages += "云端数据拉取失败"
                Log.w("SyncCoordinator", "pull remote alarms failed", it)
            }

        var pushedLogCount = 0
        runCatching { alarmLogRepository.pushPending(userId) }
            .onSuccess {
                pushedLogCount = it
                completedNetworkStage = true
            }
            .onFailure {
                authenticationRequired = authenticationRequired || it.isAuthenticationRequired()
                failureMessages += "提醒日志上传失败"
                Log.w("SyncCoordinator", "push pending alarm logs failed", it)
            }

        val pendingAlarmCount = alarmRepository.countPendingUpserts(userId)
        val pendingDeleteCount = alarmRepository.countPendingDeletes(userId)
        val pendingLogCount = alarmLogRepository.countPending(userId)
        val hasPendingWork = pendingAlarmCount > 0 || pendingDeleteCount > 0 || pendingLogCount > 0
        val resultStatus = when {
            failureMessages.isEmpty() && !hasPendingWork -> SyncResultStatus.SUCCESS
            !completedNetworkStage -> SyncResultStatus.FAILURE
            else -> SyncResultStatus.PARTIAL
        }
        val errorMessage = failureMessages.joinToString("；").ifBlank {
            if (hasPendingWork) "部分数据仍在等待同步" else ""
        }.ifBlank { null }

        val report = SyncReport(
            userId = userId,
            triggerSource = triggerSource,
            lastAttemptAt = attemptedAt,
            lastSuccessAt = System.currentTimeMillis().takeIf { resultStatus == SyncResultStatus.SUCCESS },
            lastErrorMessage = errorMessage,
            resultStatus = resultStatus,
            pushedAlarmCount = pushedAlarmDelta.itemCount,
            pulledAlarmCount = pulledAlarmDelta.itemCount,
            pushedLogCount = pushedLogCount,
            pendingAlarmCount = pendingAlarmCount,
            pendingDeleteCount = pendingDeleteCount,
            pendingLogCount = pendingLogCount,
            exactAlarmDegraded = !exactAlarmCapability.canScheduleExactAlarms(),
            authenticationRequired = authenticationRequired
        )
        syncStateStore.record(report)
        val affectedAlarmIds = linkedSetOf<Long>().apply {
            addAll(pushedAlarmDelta.affectedAlarmIds)
            addAll(pulledAlarmDelta.affectedAlarmIds)
        }
        return SyncExecutionResult(
            report = report,
            affectedAlarmIds = affectedAlarmIds,
            requiresFullRestore = false,
            requiresWidgetRefresh = affectedAlarmIds.isNotEmpty(),
            shouldRetry = resultStatus != SyncResultStatus.SUCCESS && !authenticationRequired
        )
    }

    suspend fun recordFailure(triggerSource: SyncTriggerSource, throwable: Throwable) {
        val userId = session.userIdFlow.first().takeIf { it > 0L } ?: 0L
        syncStateStore.record(
            SyncReport(
                userId = userId,
                triggerSource = triggerSource,
                lastAttemptAt = System.currentTimeMillis(),
                lastSuccessAt = null,
                lastErrorMessage = throwable.message ?: "同步失败",
                resultStatus = SyncResultStatus.FAILURE,
                pushedAlarmCount = 0,
                pulledAlarmCount = 0,
                pushedLogCount = 0,
                pendingAlarmCount = if (userId > 0L) alarmRepository.countPendingUpserts(userId) else 0,
                pendingDeleteCount = if (userId > 0L) alarmRepository.countPendingDeletes(userId) else 0,
                pendingLogCount = if (userId > 0L) alarmLogRepository.countPending(userId) else 0,
                exactAlarmDegraded = !exactAlarmCapability.canScheduleExactAlarms(),
                authenticationRequired = throwable.isAuthenticationRequired()
            )
        )
    }

    private fun Throwable.isAuthenticationRequired(): Boolean =
        generateSequence(this) { it.cause }.any { it is AuthenticationRequiredException }
}
