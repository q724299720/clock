package com.smartclock

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.smartclock.data.local.SessionStore
import com.smartclock.data.repository.AlarmLogRepository
import com.smartclock.data.repository.AlarmOccurrenceRepository
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.repository.DeletedAlarmRepository
import com.smartclock.data.sync.FinanceSyncScheduler
import com.smartclock.data.sync.SyncScheduler
import com.smartclock.data.sync.SyncStateStore
import com.smartclock.data.sync.SyncTriggerSource
import com.smartclock.service.ActiveAlarmCoordinator
import com.smartclock.wear.bridge.HuaweiWearBridgeGateway
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SmartClockApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var syncScheduler: SyncScheduler
    @Inject lateinit var financeSyncScheduler: FinanceSyncScheduler
    @Inject lateinit var sessionStore: SessionStore
    @Inject lateinit var activeAlarmCoordinator: ActiveAlarmCoordinator
    @Inject lateinit var deletedAlarmRepository: DeletedAlarmRepository
    @Inject lateinit var alarmRepository: AlarmRepository
    @Inject lateinit var alarmLogRepository: AlarmLogRepository
    @Inject lateinit var alarmOccurrenceRepository: AlarmOccurrenceRepository
    @Inject lateinit var syncStateStore: SyncStateStore
    @Inject lateinit var wearBridgeGateway: HuaweiWearBridgeGateway

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        cleanupDeletedAlarms()
        initializeSyncAndRestore()
        financeSyncScheduler.ensureScheduled()
        wearBridgeGateway.start()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "闹钟触发后的强提醒通知"
            enableVibration(true)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER,
            "生活提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "生活提醒与法定工作日等非强提醒通知"
            enableVibration(true)
            setBypassDnd(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val countdownChannel = NotificationChannel(
            CHANNEL_COUNTDOWN,
            getString(R.string.channel_countdown_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "倒计时运行中的常驻通知"
            setSound(null, null)
        }

        nm.createNotificationChannels(listOf(alarmChannel, reminderChannel, countdownChannel))
    }

    private fun initializeSyncAndRestore() {
        appScope.launch {
            val userId = sessionStore.userIdFlow.first()
            if (userId > 0L) {
                syncScheduler.ensurePeriodicSync()
                if (shouldScheduleStartupSync(userId)) {
                    syncScheduler.scheduleImmediateSync(SyncTriggerSource.APP_START)
                }
            } else {
                syncScheduler.cancelAllSync()
            }

            // Always reconcile AlarmManager on cold process start so alarms cleared by
            // force-stop or aggressive ROM background policies are restored immediately.
            activeAlarmCoordinator.restoreAllForUser(userId)
            WidgetUpdater.updateAll(applicationContext, force = true)
        }
    }

    private suspend fun shouldScheduleStartupSync(userId: Long): Boolean {
        if (userId <= 0L) return false
        if (alarmRepository.countPendingUpserts(userId) > 0) return true
        if (alarmRepository.countPendingDeletes(userId) > 0) return true
        if (alarmLogRepository.countPending(userId) > 0) return true
        val lastSuccessAt = syncStateStore.stateFlow.first().lastSuccessAt ?: return true
        return System.currentTimeMillis() - lastSuccessAt >= STARTUP_SYNC_STALE_MS
    }

    private fun cleanupDeletedAlarms() {
        appScope.launch {
            deletedAlarmRepository.deleteExpired()
            alarmOccurrenceRepository.cleanupHistorical()
        }
    }

    companion object {
        const val CHANNEL_ALARM = "channel_alarm_v2"
        const val CHANNEL_REMINDER = "channel_reminder_v1"
        const val CHANNEL_COUNTDOWN = "channel_countdown"
        private const val STARTUP_SYNC_STALE_MS = 2 * 60 * 60 * 1000L
    }
}
