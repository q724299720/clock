package com.smartclock.wear.router

import com.smartclock.data.repository.AlarmLogRepository
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.sync.SyncScheduler
import com.smartclock.data.sync.SyncTriggerSource
import com.smartclock.service.ActiveAlarmCoordinator
import com.smartclock.service.AlarmScheduler
import com.smartclock.service.PhoneAlertController
import com.smartclock.wear.dto.WearDismissAlarmPayload
import com.smartclock.wear.dto.WearPendingActionDto
import com.smartclock.wear.dto.WearRpcCodes
import com.smartclock.wear.dto.WearSnoozeAlarmPayload
import com.smartclock.wear.dto.WearToggleAlarmPayload
import com.smartclock.wear.idempotency.WearActionIdempotencyStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@Singleton
class WearActionService @Inject constructor(
    private val alarmRepository: AlarmRepository,
    private val alarmLogRepository: AlarmLogRepository,
    private val alarmScheduler: AlarmScheduler,
    private val activeAlarmCoordinator: ActiveAlarmCoordinator,
    private val syncScheduler: SyncScheduler,
    private val idempotencyStore: WearActionIdempotencyStore,
    private val phoneAlertController: PhoneAlertController
) {

    suspend fun toggleAlarm(userId: Long, payload: WearToggleAlarmPayload): WearActionExecution {
        payload.aId?.let { actionId ->
            if (idempotencyStore.contains(actionId)) {
                return WearActionExecution(payload.aid, WearRpcCodes.DUPLICATE_IGNORED, actionId)
            }
        }

        val current = alarmRepository.getById(payload.aid)
            ?.takeIf { it.userId == userId }
            ?: return terminalResult(payload.aId, payload.aid, WearRpcCodes.INVALID_TARGET)

        if (payload.wu != null && current.updatedAt > payload.wu) {
            return terminalResult(payload.aId, payload.aid, WearRpcCodes.CONFLICT_DROPPED)
        }

        alarmRepository.setEnabled(current.id, payload.en)
        activeAlarmCoordinator.restoreAffectedAlarms(userId, setOf(current.id))
        syncScheduler.scheduleDebouncedSync(SyncTriggerSource.WEAR_BRIDGE)
        return terminalResult(payload.aId, payload.aid, WearRpcCodes.OK)
    }

    suspend fun dismissAlarm(userId: Long, payload: WearDismissAlarmPayload): WearActionExecution {
        payload.aId?.let { actionId ->
            if (idempotencyStore.contains(actionId)) {
                return WearActionExecution(payload.aid, WearRpcCodes.DUPLICATE_IGNORED, actionId)
            }
        }

        val current = alarmRepository.getById(payload.aid)
            ?.takeIf { it.userId == userId }
            ?: return terminalResult(payload.aId, payload.aid, WearRpcCodes.INVALID_TARGET)

        alarmLogRepository.record(
            alarmId = current.id,
            userId = userId,
            action = com.smartclock.domain.model.AlarmLogAction.DISMISS,
            firedAt = payload.firedAt ?: payload.at,
            deviceId = WATCH_DEVICE_ID
        )
        phoneAlertController.silenceAlarmAlert(current.id)
        syncScheduler.scheduleDebouncedSync(SyncTriggerSource.WEAR_BRIDGE)
        return terminalResult(payload.aId, payload.aid, WearRpcCodes.OK)
    }

    suspend fun snoozeAlarm(userId: Long, payload: WearSnoozeAlarmPayload): WearActionExecution {
        payload.aId?.let { actionId ->
            if (idempotencyStore.contains(actionId)) {
                return WearActionExecution(payload.aid, WearRpcCodes.DUPLICATE_IGNORED, actionId)
            }
        }

        val current = alarmRepository.getById(payload.aid)
            ?.takeIf { it.userId == userId }
            ?: return terminalResult(payload.aId, payload.aid, WearRpcCodes.INVALID_TARGET)

        if (payload.wu != null && current.updatedAt > payload.wu) {
            return terminalResult(payload.aId, payload.aid, WearRpcCodes.CONFLICT_DROPPED)
        }

        val occurrence = alarmScheduler.scheduleSnooze(
            alarmId = current.id,
            originTriggerAt = payload.firedAt,
            minutes = payload.minutes
        ) ?: return WearActionExecution(
            alarmId = payload.aid,
            code = WearRpcCodes.FAILED,
            actionId = payload.aId,
            message = "snooze rejected"
        )

        alarmLogRepository.record(
            alarmId = current.id,
            userId = userId,
            action = com.smartclock.domain.model.AlarmLogAction.SNOOZE,
            firedAt = occurrence.originTriggerAt,
            deviceId = WATCH_DEVICE_ID
        )
        phoneAlertController.silenceAlarmAlert(current.id)
        syncScheduler.scheduleDebouncedSync(SyncTriggerSource.WEAR_BRIDGE)
        return terminalResult(payload.aId, payload.aid, WearRpcCodes.OK)
    }

    suspend fun syncPendingActions(
        userId: Long,
        actions: List<WearPendingActionDto>
    ): List<WearActionExecution> {
        val results = ArrayList<WearActionExecution>(actions.size)
        actions.forEach { action ->
            val result = when (action.t) {
                WearActionKinds.TOGGLE -> toggleAlarm(
                    userId,
                    WearToggleAlarmPayload(
                        aid = action.aid,
                        en = action.p.bool("en"),
                        wu = action.wu,
                        aId = action.actionId,
                        at = action.at
                    )
                )

                WearActionKinds.DISMISS -> dismissAlarm(
                    userId,
                    WearDismissAlarmPayload(
                        aid = action.aid,
                        at = action.at,
                        firedAt = action.p.longOrNull("firedAt") ?: action.at,
                        aId = action.actionId,
                        wu = action.wu
                    )
                )

                WearActionKinds.SNOOZE -> snoozeAlarm(
                    userId,
                    WearSnoozeAlarmPayload(
                        aid = action.aid,
                        minutes = action.p.intOr("minutes", 5),
                        firedAt = action.p.longOrNull("firedAt") ?: action.at,
                        wu = action.wu,
                        aId = action.actionId,
                        at = action.at
                    )
                )

                else -> terminalResult(action.actionId, action.aid, WearRpcCodes.FAILED, "unsupported action")
            }
            results += result
        }
        return results
    }

    private suspend fun terminalResult(
        actionId: String?,
        alarmId: Long,
        code: String,
        message: String = ""
    ): WearActionExecution {
        if (actionId != null && code != WearRpcCodes.FAILED) {
            idempotencyStore.record(actionId)
        }
        return WearActionExecution(
            alarmId = alarmId,
            code = code,
            actionId = actionId,
            message = message
        )
    }

    private fun JsonObject.bool(key: String): Boolean =
        this[key]?.jsonPrimitive?.booleanOrNull
            ?: (this[key]?.jsonPrimitive?.contentOrNull == "true")

    private fun JsonObject.intOr(key: String, fallback: Int): Int =
        this[key]?.jsonPrimitive?.intOrNull ?: fallback

    private fun JsonObject.longOrNull(key: String): Long? =
        this[key]?.jsonPrimitive?.longOrNull

    companion object {
        private const val WATCH_DEVICE_ID = "wear-bridge-gt5"
    }
}

private object WearActionKinds {
    const val TOGGLE = "toggle_alarm"
    const val DISMISS = "dismiss_alarm"
    const val SNOOZE = "snooze_alarm"
}

data class WearActionExecution(
    val alarmId: Long,
    val code: String,
    val actionId: String? = null,
    val message: String = ""
)
