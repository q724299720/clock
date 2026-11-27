package com.smartclock.wear.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

object WearRpcTypes {
    const val PING = "ping"
    const val BOOTSTRAP = "bootstrap"
    const val GET_RECENT_ALARMS = "get_recent_alarms"
    const val GET_ALARM_DETAIL = "get_alarm_detail"
    const val TOGGLE_ALARM = "toggle_alarm"
    const val DISMISS_ALARM = "dismiss_alarm"
    const val SNOOZE_ALARM = "snooze_alarm"
    const val REQUEST_SYNC = "request_sync"
    const val GET_SYNC_STATE = "get_sync_state"
    const val SYNC_PENDING_ACTIONS = "sync_pending_actions"
}

object WearRpcCodes {
    const val ACK = "ACK"
    const val OK = "OK"
    const val INVALID_REQUEST = "INVALID_REQUEST"
    const val PHONE_NOT_LOGGED_IN = "PHONE_NOT_LOGGED_IN"
    const val INVALID_TARGET = "INVALID_TARGET"
    const val CONFLICT_DROPPED = "CONFLICT_DROPPED"
    const val DUPLICATE_IGNORED = "DUPLICATE_IGNORED"
    const val FAILED = "FAILED"
}

@Serializable
data class WearRpcRequest(
    val rid: String,
    val tp: String,
    val ts: Long = 0L,
    val pl: JsonObject = buildJsonObject { }
)

@Serializable
data class WearRpcAck(
    val rid: String,
    val ok: Boolean = true,
    val cd: String = WearRpcCodes.ACK,
    val pl: WearAckPayload = WearAckPayload()
)

@Serializable
data class WearAckPayload(
    val accepted: Boolean = true
)

@Serializable
data class WearRpcResult(
    val rid: String,
    val ok: Boolean,
    val cd: String,
    val msg: String = "",
    val st: String? = null,
    val pl: JsonElement? = null
)

@Serializable
data class WearToggleAlarmPayload(
    val aid: Long,
    val en: Boolean,
    val wu: Long? = null,
    val aId: String? = null,
    val at: Long? = null
)

@Serializable
data class WearDismissAlarmPayload(
    val aid: Long,
    val at: Long,
    val firedAt: Long? = null,
    val aId: String? = null,
    val wu: Long? = null
)

@Serializable
data class WearSnoozeAlarmPayload(
    val aid: Long,
    val minutes: Int,
    val firedAt: Long,
    val wu: Long? = null,
    val aId: String? = null,
    val at: Long? = null
)

@Serializable
data class WearRecentAlarmsRequest(
    val pg: Int = 0,
    val psz: Int = 5
)

@Serializable
data class WearAlarmDetailRequest(
    val aid: Long
)

@Serializable
data class WearSyncPendingActionsPayload(
    val actions: List<WearPendingActionDto> = emptyList()
)

@Serializable
data class WearPendingActionDto(
    @SerialName("aId")
    val actionId: String,
    val t: String,
    val aid: Long,
    val at: Long,
    val wu: Long? = null,
    val p: JsonObject = buildJsonObject { }
)

@Serializable
data class WearBootstrapPayload(
    val loggedIn: Boolean,
    val st: String,
    val rac: Int,
    val pgSize: Int,
    val lastSyncAt: Long? = null,
    val exactAlarmDegraded: Boolean = false
)

@Serializable
data class WearRecentAlarmsPayload(
    val st: String,
    val pg: Int,
    val psz: Int,
    val total: Int,
    val hasMore: Boolean,
    val items: List<WearAlarmSummaryDto>
)

@Serializable
data class WearAlarmSummaryDto(
    val aid: Long,
    val cu: String,
    val tp: Int,
    val ti: String,
    val nt: String? = null,
    val ntAt: Long? = null,
    val en: Boolean,
    val ua: Long,
    val sn: Int
)

@Serializable
data class WearAlarmDetailPayload(
    val st: String,
    val alarm: WearAlarmDetailDto
)

@Serializable
data class WearAlarmDetailDto(
    val aid: Long,
    val cu: String,
    val tp: Int,
    val ti: String,
    val note: String? = null,
    val triggerTime: Long? = null,
    val durationSec: Int? = null,
    val repeatWeekdays: Int = 0,
    val repeatMonthDays: Int = 0,
    val anniversaryCalendar: Int = 0,
    val enabled: Boolean = true,
    val scheduleMode: Int = 0,
    val intervalMonths: Int = 1,
    val intervalYears: Int = 1,
    val nextOverrideMode: Int = 0,
    val nextOverrideAnchorDate: String? = null,
    val nextOverrideAnchorTriggerAt: Long? = null,
    val nextOverrideTriggerAt: Long? = null,
    val snoozeMinutes: Int = 5,
    val ua: Long
)

@Serializable
data class WearSyncStatePayload(
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastErrorMessage: String? = null,
    val pendingAlarmCount: Int = 0,
    val pendingDeleteCount: Int = 0,
    val pendingLogCount: Int = 0,
    val exactAlarmDegraded: Boolean = false,
    val lastTriggerSource: String? = null
)

@Serializable
data class WearActionResultPayload(
    val aid: Long,
    val cd: String,
    val aId: String? = null,
    val msg: String = ""
)

@Serializable
data class WearBatchActionResultsPayload(
    val results: List<WearActionResultPayload> = emptyList()
)
