package com.smartclock.data.sync

enum class SyncTriggerSource {
    APP_START,
    USER_ACTION,
    WEAR_BRIDGE,
    LOGIN,
    REGISTER,
    MANUAL,
    PERIODIC,
    WORKER
}

enum class SyncResultStatus {
    SUCCESS,
    PARTIAL,
    FAILURE
}

data class AlarmSyncDelta(
    val affectedAlarmIds: Set<Long> = emptySet(),
    val itemCount: Int = 0
)

data class SyncReport(
    val userId: Long,
    val triggerSource: SyncTriggerSource,
    val lastAttemptAt: Long,
    val lastSuccessAt: Long?,
    val lastErrorMessage: String?,
    val resultStatus: SyncResultStatus,
    val pushedAlarmCount: Int,
    val pulledAlarmCount: Int,
    val pushedLogCount: Int,
    val pendingAlarmCount: Int,
    val pendingDeleteCount: Int,
    val pendingLogCount: Int,
    val exactAlarmDegraded: Boolean,
    val authenticationRequired: Boolean = false
)

data class SyncExecutionResult(
    val report: SyncReport,
    val affectedAlarmIds: Set<Long> = emptySet(),
    val requiresFullRestore: Boolean = false,
    val requiresWidgetRefresh: Boolean = false,
    val shouldRetry: Boolean = false
)

data class SyncState(
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastFullRestoreAt: Long? = null,
    val lastErrorMessage: String? = null,
    val lastResultStatus: SyncResultStatus? = null,
    val lastTriggerSource: SyncTriggerSource? = null,
    val pushedAlarmCount: Int = 0,
    val pulledAlarmCount: Int = 0,
    val pushedLogCount: Int = 0,
    val pendingAlarmCount: Int = 0,
    val pendingDeleteCount: Int = 0,
    val pendingLogCount: Int = 0,
    val exactAlarmDegraded: Boolean = false,
    val authenticationRequired: Boolean = false
)
