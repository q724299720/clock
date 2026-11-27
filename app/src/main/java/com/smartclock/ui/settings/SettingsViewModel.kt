package com.smartclock.ui.settings

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartclock.data.local.SessionStore
import com.smartclock.data.remote.api.AuthenticationRequiredException
import com.smartclock.data.repository.AlarmLogRepository
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.repository.UserRepository
import com.smartclock.data.sync.SyncCoordinator
import com.smartclock.data.sync.SyncExecutionResult
import com.smartclock.data.sync.SyncResultStatus
import com.smartclock.data.sync.SyncState
import com.smartclock.data.sync.SyncStateStore
import com.smartclock.data.sync.SyncTriggerSource
import com.smartclock.domain.model.AlarmLog
import com.smartclock.service.ActiveAlarmCoordinator
import com.smartclock.util.LegacyTextSanitizer
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PermissionCheck(
    val title: String,
    val granted: Boolean
)

data class SettingsUiState(
    val loggedIn: Boolean = false,
    val syncing: Boolean = false,
    val pendingChangeCount: Int? = null,
    val requiresLogin: Boolean = false,
    val syncMessage: String? = null,
    val syncMessageIsError: Boolean = false,
    val syncState: SyncState = SyncState(),
    val permissionChecksLoading: Boolean = true,
    val exactAlarm: PermissionCheck = PermissionCheck("精准闹钟权限", true),
    val fullScreenIntent: PermissionCheck = PermissionCheck("全屏提醒权限", true),
    val notifications: PermissionCheck = PermissionCheck("通知权限", true),
    val overlay: PermissionCheck = PermissionCheck("悬浮窗权限", true),
    val batteryOptimization: PermissionCheck = PermissionCheck("电池优化白名单", true),
    val recentLogs: List<AlarmLog> = emptyList(),
    val alarmTitlesById: Map<Long, String> = emptyMap()
) {
    val missingChecks: List<PermissionCheck>
        get() = listOf(
            exactAlarm,
            fullScreenIntent,
            notifications,
            overlay,
            batteryOptimization
        ).filterNot { it.granted }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userRepo: UserRepository,
    private val sessionStore: SessionStore,
    private val alarmLogRepository: AlarmLogRepository,
    private val alarmRepository: AlarmRepository,
    private val syncCoordinator: SyncCoordinator,
    private val syncStateStore: SyncStateStore,
    private val activeAlarmCoordinator: ActiveAlarmCoordinator,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshPermissionChecks()
        observeSessionState()
        observeRecentLogs()
        observeSyncState()
        viewModelScope.launch {
            sessionStore.userIdFlow
                .flatMapLatest { userId ->
                    _uiState.update { it.copy(pendingChangeCount = null) }
                    alarmRepository.observePendingChangeCount(userId)
                }
                .collect { count -> _uiState.update { it.copy(pendingChangeCount = count) } }
        }
    }

    fun refreshPermissionChecks() {
        _uiState.update { it.copy(permissionChecksLoading = true) }
        viewModelScope.launch(Dispatchers.Default) {
            val exactAlarm = PermissionCheck("精准闹钟权限", canScheduleExactAlarms())
            val fullScreenIntent = PermissionCheck("全屏提醒权限", canUseFullScreenIntent())
            val notifications = PermissionCheck(
                "通知权限",
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            )
            val overlay = PermissionCheck("悬浮窗权限", Settings.canDrawOverlays(context))
            val batteryOptimization = PermissionCheck(
                "电池优化白名单",
                isIgnoringBatteryOptimizations()
            )
            _uiState.update {
                it.copy(
                    permissionChecksLoading = false,
                    exactAlarm = exactAlarm,
                    fullScreenIntent = fullScreenIntent,
                    notifications = notifications,
                    overlay = overlay,
                    batteryOptimization = batteryOptimization
                )
            }
        }
    }

    fun completePermissionGuide(onDone: () -> Unit) {
        viewModelScope.launch {
            sessionStore.markPermissionGuideCompleted()
            onDone()
        }
    }

    fun switchToLocalMode(onDone: () -> Unit) {
        viewModelScope.launch {
            val userId = sessionStore.userIdFlow.first()
            activeAlarmCoordinator.clearForUser(userId)
            userRepo.logout()
            activeAlarmCoordinator.restoreAllForUser(0L)
            WidgetUpdater.updateAll(context, force = true)
            onDone()
        }
    }

    fun syncNow() {
        if (_uiState.value.syncing) return
        _uiState.update {
            it.copy(
                syncing = true,
                syncMessage = null,
                syncMessageIsError = false
            )
        }
        viewModelScope.launch {
            val currentUserId = sessionStore.userIdFlow.first()
            if (currentUserId <= 0L) {
                _uiState.update {
                    it.copy(
                        syncing = false,
                        requiresLogin = false,
                        syncMessage = "请先登录后再同步",
                        syncMessageIsError = true
                    )
                }
                return@launch
            }

            runCatching {
                val outcome = syncCoordinator.syncNow(SyncTriggerSource.MANUAL)
                    ?: error("同步失败")
                applySyncOutcome(outcome)
                outcome
            }.onSuccess { outcome ->
                _uiState.update {
                    it.copy(
                        syncing = false,
                        syncMessage = syncMessageFor(outcome),
                        syncMessageIsError = outcome.report.resultStatus != SyncResultStatus.SUCCESS,
                        requiresLogin = outcome.report.authenticationRequired
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        syncing = false,
                        syncMessage = if (error is AuthenticationRequiredException) {
                            authenticationRequiredMessage()
                        } else {
                            LegacyTextSanitizer.sanitize(error.message) ?: "同步失败"
                        },
                        syncMessageIsError = true,
                        requiresLogin = error is AuthenticationRequiredException
                    )
                }
            }
        }
    }

    private fun observeSessionState() {
        viewModelScope.launch {
            sessionStore.userIdFlow.collect { userId ->
                _uiState.update {
                    it.copy(
                        loggedIn = userId > 0,
                        syncing = false,
                        requiresLogin = userId > 0 && it.syncState.authenticationRequired,
                        syncMessage = if (userId > 0 && it.syncState.authenticationRequired) {
                            authenticationRequiredMessage()
                        } else {
                            null
                        },
                        syncMessageIsError = userId > 0 && it.syncState.authenticationRequired
                    )
                }
            }
        }
    }

    private fun observeRecentLogs() {
        viewModelScope.launch {
            sessionStore.userIdFlow
                .flatMapLatest { userId ->
                    combine(
                        alarmLogRepository.observeRecentLogs(userId),
                        alarmRepository.observeAlarms(userId)
                    ) { logs, alarms ->
                        val titles = alarms.associate { it.id to it.title }
                        logs to titles
                    }
                }
                .collect { (logs, titles) ->
                    _uiState.update { it.copy(recentLogs = logs, alarmTitlesById = titles) }
                }
        }
    }

    private fun observeSyncState() {
        viewModelScope.launch {
            syncStateStore.stateFlow.collect { syncState ->
                _uiState.update {
                    val authenticationRequired = syncState.authenticationRequired && it.loggedIn
                    val message = when {
                        authenticationRequired -> authenticationRequiredMessage()
                        syncState.lastResultStatus == SyncResultStatus.SUCCESS -> null
                        else -> syncState.lastErrorMessage
                    }
                    it.copy(
                        syncState = syncState,
                        requiresLogin = authenticationRequired,
                        syncMessage = message,
                        syncMessageIsError = authenticationRequired ||
                            (syncState.lastResultStatus != null &&
                                syncState.lastResultStatus != SyncResultStatus.SUCCESS)
                    )
                }
            }
        }
    }

    private suspend fun applySyncOutcome(outcome: SyncExecutionResult) {
        if (outcome.requiresFullRestore) {
            activeAlarmCoordinator.restoreAllForUser(outcome.report.userId)
        } else {
            activeAlarmCoordinator.restoreAffectedAlarms(
                userId = outcome.report.userId,
                alarmIds = outcome.affectedAlarmIds
            )
        }
        if (outcome.requiresWidgetRefresh) {
            WidgetUpdater.updateAll(context, force = true)
        }
    }

    private fun syncMessageFor(outcome: SyncExecutionResult): String =
        if (outcome.report.authenticationRequired) {
            authenticationRequiredMessage()
        } else {
            when (outcome.report.resultStatus) {
                SyncResultStatus.SUCCESS -> "已同步云端数据"
                SyncResultStatus.PARTIAL -> "部分同步完成：${outcome.report.lastErrorMessage ?: "仍有数据等待重试"}"
                SyncResultStatus.FAILURE -> outcome.report.lastErrorMessage ?: "同步失败，请稍后重试"
            }
        }

    private fun authenticationRequiredMessage(): String =
        "登录已过期，请重新登录；未同步的本地提醒会保留"

    private fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    private fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return notificationManager.canUseFullScreenIntent()
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }
}
