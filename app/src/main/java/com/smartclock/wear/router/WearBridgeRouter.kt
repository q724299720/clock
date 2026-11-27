package com.smartclock.wear.router

import com.smartclock.data.local.SessionStore
import com.smartclock.data.sync.SyncScheduler
import com.smartclock.data.sync.SyncStateStore
import com.smartclock.data.sync.SyncTriggerSource
import com.smartclock.wear.dto.WearActionResultPayload
import com.smartclock.wear.dto.WearAckPayload
import com.smartclock.wear.dto.WearAlarmDetailRequest
import com.smartclock.wear.dto.WearBatchActionResultsPayload
import com.smartclock.wear.dto.WearDismissAlarmPayload
import com.smartclock.wear.dto.WearJson
import com.smartclock.wear.dto.WearRecentAlarmsRequest
import com.smartclock.wear.dto.WearRpcCodes
import com.smartclock.wear.dto.WearRpcRequest
import com.smartclock.wear.dto.WearRpcResult
import com.smartclock.wear.dto.WearRpcTypes
import com.smartclock.wear.dto.WearSnoozeAlarmPayload
import com.smartclock.wear.dto.WearSyncPendingActionsPayload
import com.smartclock.wear.dto.WearSyncStatePayload
import com.smartclock.wear.dto.WearToggleAlarmPayload
import com.smartclock.wear.repository.WearSnapshotRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.JsonElement

@Singleton
class WearBridgeRouter @Inject constructor(
    private val sessionStore: SessionStore,
    private val snapshotRepository: WearSnapshotRepository,
    private val syncStateStore: SyncStateStore,
    private val syncScheduler: SyncScheduler,
    private val actionService: WearActionService
) {

    suspend fun route(request: WearRpcRequest): WearRpcResult {
        val userId = sessionStore.userIdFlow.first()
        if (request.tp == WearRpcTypes.PING) {
            return WearRpcResult(
                rid = request.rid,
                ok = true,
                cd = WearRpcCodes.OK
            )
        }
        if (userId <= 0L) {
            return WearRpcResult(
                rid = request.rid,
                ok = false,
                cd = WearRpcCodes.PHONE_NOT_LOGGED_IN,
                msg = "phone session unavailable"
            )
        }
        return when (request.tp) {
            WearRpcTypes.BOOTSTRAP -> bootstrap(request.rid, userId)
            WearRpcTypes.GET_RECENT_ALARMS -> recentAlarms(request.rid, userId, request)
            WearRpcTypes.GET_ALARM_DETAIL -> alarmDetail(request.rid, userId, request)
            WearRpcTypes.TOGGLE_ALARM -> toggleAlarm(request.rid, userId, request)
            WearRpcTypes.DISMISS_ALARM -> dismissAlarm(request.rid, userId, request)
            WearRpcTypes.SNOOZE_ALARM -> snoozeAlarm(request.rid, userId, request)
            WearRpcTypes.REQUEST_SYNC -> requestSync(request.rid)
            WearRpcTypes.GET_SYNC_STATE -> syncState(request.rid)
            WearRpcTypes.SYNC_PENDING_ACTIONS -> syncPendingActions(request.rid, userId, request)
            else -> WearRpcResult(
                rid = request.rid,
                ok = false,
                cd = WearRpcCodes.INVALID_REQUEST,
                msg = "unsupported type ${request.tp}"
            )
        }
    }

    private suspend fun bootstrap(requestId: String, userId: Long): WearRpcResult {
        val payload = snapshotRepository.buildBootstrap(userId)
        return ok(requestId, payload, payload.st)
    }

    private suspend fun recentAlarms(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearRecentAlarmsRequest>(request)
        val result = snapshotRepository.buildRecentPage(userId, payload.pg, payload.psz)
        return ok(requestId, result, result.st)
    }

    private suspend fun alarmDetail(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearAlarmDetailRequest>(request)
        val result = snapshotRepository.buildAlarmDetail(userId, payload.aid)
            ?: return WearRpcResult(
                rid = requestId,
                ok = false,
                cd = WearRpcCodes.INVALID_TARGET,
                msg = "alarm not found"
            )
        return ok(requestId, result, result.st)
    }

    private suspend fun toggleAlarm(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearToggleAlarmPayload>(request)
        val execution = actionService.toggleAlarm(userId, payload)
        val snapshotToken = snapshotRepository.currentSnapshotToken(userId)
        return fromExecution(requestId, execution, snapshotToken)
    }

    private suspend fun dismissAlarm(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearDismissAlarmPayload>(request)
        val execution = actionService.dismissAlarm(userId, payload)
        val snapshotToken = snapshotRepository.currentSnapshotToken(userId)
        return fromExecution(requestId, execution, snapshotToken)
    }

    private suspend fun snoozeAlarm(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearSnoozeAlarmPayload>(request)
        val execution = actionService.snoozeAlarm(userId, payload)
        val snapshotToken = snapshotRepository.currentSnapshotToken(userId)
        return fromExecution(requestId, execution, snapshotToken)
    }

    private fun requestSync(requestId: String): WearRpcResult {
        syncScheduler.scheduleExpeditedSync(SyncTriggerSource.WEAR_BRIDGE)
        return ok(
            requestId,
            payload = WearAckPayload(accepted = true),
            snapshotToken = null
        )
    }

    private suspend fun syncState(requestId: String): WearRpcResult {
        val state = syncStateStore.stateFlow.first()
        return ok(
            requestId,
            WearSyncStatePayload(
                lastAttemptAt = state.lastAttemptAt,
                lastSuccessAt = state.lastSuccessAt,
                lastErrorMessage = state.lastErrorMessage,
                pendingAlarmCount = state.pendingAlarmCount,
                pendingDeleteCount = state.pendingDeleteCount,
                pendingLogCount = state.pendingLogCount,
                exactAlarmDegraded = state.exactAlarmDegraded,
                lastTriggerSource = state.lastTriggerSource?.name
            ),
            snapshotToken = null
        )
    }

    private suspend fun syncPendingActions(
        requestId: String,
        userId: Long,
        request: WearRpcRequest
    ): WearRpcResult {
        val payload = decode<WearSyncPendingActionsPayload>(request)
        val results = actionService.syncPendingActions(userId, payload.actions)
        val snapshotToken = snapshotRepository.currentSnapshotToken(userId)
        return WearRpcResult(
            rid = requestId,
            ok = results.none { it.code == WearRpcCodes.FAILED },
            cd = if (results.any { it.code == WearRpcCodes.FAILED }) WearRpcCodes.FAILED else WearRpcCodes.OK,
            st = snapshotToken,
            pl = jsonElement(
                WearBatchActionResultsPayload(
                    results = results.map {
                        WearActionResultPayload(
                            aid = it.alarmId,
                            cd = normalizeActionCode(it.code),
                            aId = it.actionId,
                            msg = it.message
                        )
                    }
                )
            )
        )
    }

    private inline fun <reified T> decode(request: WearRpcRequest): T =
        WearJson.decodeFromJsonElement(request.pl)

    private fun fromExecution(
        requestId: String,
        execution: WearActionExecution,
        snapshotToken: String
    ): WearRpcResult =
        WearRpcResult(
            rid = requestId,
            ok = execution.code == WearRpcCodes.OK,
            cd = normalizeActionCode(execution.code),
            msg = execution.message,
            st = snapshotToken,
            pl = jsonElement(
                WearActionResultPayload(
                    aid = execution.alarmId,
                    cd = normalizeActionCode(execution.code),
                    aId = execution.actionId,
                    msg = execution.message
                )
            )
        )

    private fun normalizeActionCode(code: String): String = when (code) {
        WearRpcCodes.OK -> "APPLIED"
        WearRpcCodes.DUPLICATE_IGNORED -> WearRpcCodes.DUPLICATE_IGNORED
        WearRpcCodes.CONFLICT_DROPPED -> WearRpcCodes.CONFLICT_DROPPED
        WearRpcCodes.INVALID_TARGET -> WearRpcCodes.INVALID_TARGET
        else -> WearRpcCodes.FAILED
    }

    private inline fun <reified T> ok(
        requestId: String,
        payload: T,
        snapshotToken: String?
    ): WearRpcResult =
        WearRpcResult(
            rid = requestId,
            ok = true,
            cd = WearRpcCodes.OK,
            st = snapshotToken,
            pl = payload?.let { jsonElement(it) }
        )

    private inline fun <reified T> jsonElement(payload: T): JsonElement =
        WearJson.parseToJsonElement(WearJson.encodeToString(payload))
}
