package com.smartclock.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartclock.MainActivity
import com.smartclock.R
import com.smartclock.SmartClockApp
import com.smartclock.data.local.CountdownRuntimeStore
import com.smartclock.data.repository.AlarmOccurrenceRepository
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.domain.model.AlertPolicy
import com.smartclock.domain.model.AlarmType
import com.smartclock.domain.model.OccurrenceSource
import com.smartclock.domain.model.OccurrenceStatus
import com.smartclock.domain.model.allowsOccurrence
import com.smartclock.util.AdvanceNotifyHelper
import com.smartclock.util.ReminderScheduleResolver
import com.smartclock.util.TimeFormat
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: AlarmRepository
    @Inject lateinit var occurrenceRepository: AlarmOccurrenceRepository
    @Inject lateinit var scheduler: AlarmScheduler
    @Inject lateinit var countdownStore: CountdownRuntimeStore
    @Inject lateinit var actionLogger: AlarmActionLogger

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_FIRE -> handleFire(context, intent)
                    ACTION_ADVANCE_FIRE -> handleAdvanceFire(context, intent)
                    ACTION_DISMISS_NOTIFICATION -> handleDismissNotification(context, intent)
                    ACTION_DISMISS_ADVANCE_NOTIFICATION -> handleDismissAdvanceNotification(context, intent)
                    ACTION_SNOOZE_NOTIFICATION -> handleSnoozeNotification(context, intent)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleFire(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        if (alarmId == 0L) {
            Log.w(TAG, "Ignoring fire without alarm id")
            return
        }

        val occurrenceId = intent.getLongExtra(EXTRA_OCCURRENCE_ID, 0L)
        val firedTriggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L)
        val source = OccurrenceSource.fromCode(intent.getIntExtra(EXTRA_OCCURRENCE_SOURCE, 0))
        val originTriggerAt = intent.getLongExtra(EXTRA_ORIGIN_TRIGGER_AT, 0L)
        val occurrence = occurrenceRepository.get(occurrenceId)
        var alarm = repository.getById(alarmId)
        if (alarm == null) {
            Log.w(TAG, "Ignoring fire for missing alarmId=$alarmId")
            return
        }
        if (!alarm.allowsOccurrence(occurrence)) {
            Log.i(TAG, "Ignoring fire for disabled alarmId=$alarmId")
            if (occurrence?.status == OccurrenceStatus.PENDING) {
                occurrenceRepository.markCanceled(occurrence.id)
                scheduler.cancelOccurrence(alarmId, occurrence)
            } else {
                scheduler.cancelScheduled(alarmId)
            }
            return
        }
        if (occurrenceId > 0L) {
            if (occurrence == null || occurrence.status != OccurrenceStatus.PENDING) return
            if (
                source == OccurrenceSource.SNOOZE &&
                occurrence.expiresAt != null &&
                occurrence.expiresAt < System.currentTimeMillis()
            ) {
                occurrenceRepository.markExpired(occurrence.id)
                scheduler.cancelOccurrence(alarmId, occurrence)
                return
            }
            occurrenceRepository.markConsumed(occurrence.id)
        }

        val title = alarm.title.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE
        val effectiveFiredAt = occurrence?.originTriggerAt
            ?: originTriggerAt.takeIf { it > 0L }
            ?: firedTriggerAt.takeIf { it > 0L }
            ?: occurrence?.triggerAt
            ?: System.currentTimeMillis()

        if (ReminderScheduleResolver.shouldClearAfterTrigger(alarm, effectiveFiredAt)) {
            repository.clearNextOverride(alarm.id)
            alarm = repository.getById(alarm.id) ?: alarm
        }

        when (alarm.alertPolicy) {
            AlertPolicy.WAKE_ALARM -> {
                Log.i(TAG, "Starting wake alert alarmId=$alarmId")
                showWakeNotification(context, alarmId, title, alarm.note, alarm.snoozeMinutes)
                AlarmAlertService.start(
                    context = context,
                    alarmId = alarmId,
                    title = title,
                    originTriggerAt = effectiveFiredAt,
                    vibrate = alarm.vibrate,
                    snoozeMinutes = alarm.snoozeMinutes,
                    ringtone = alarm.ringtone,
                    note = alarm.note,
                    volumeFade = alarm.volumeFade
                )
            }
            AlertPolicy.QUIET_REMINDER -> {
                Log.i(TAG, "Posting quiet reminder alarmId=$alarmId")
                showHeadsUpNotification(
                    context = context,
                    alarmId = alarmId,
                    title = title,
                    note = alarm.note,
                    originTriggerAt = effectiveFiredAt,
                    snoozeMinutes = alarm.snoozeMinutes
                )
            }
        }

        if (alarm.enabled) {
            when (alarm.type) {
                AlarmType.ONCE -> repository.setEnabled(alarm.id, false)
                AlarmType.COUNTDOWN -> {
                    repository.setEnabled(alarm.id, false)
                    scheduler.stopCountdown()
                    countdownStore.clearIfMatches(alarm.id)
                }
                else -> scheduler.schedule(alarm)
            }
        }
        WidgetUpdater.updateAll(context.applicationContext)
    }

    private suspend fun handleAdvanceFire(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val daysBefore = intent.getIntExtra(EXTRA_ADVANCE_DAYS, 0)
        val mainTriggerAt = intent.getLongExtra(EXTRA_ORIGIN_TRIGGER_AT, 0L)
        if (alarmId == 0L || daysBefore <= 0) return

        val alarm = repository.getById(alarmId) ?: return
        if (!alarm.enabled || !AdvanceNotifyHelper.supportsAdvanceNotify(alarm.type)) return
        if (daysBefore !in AdvanceNotifyHelper.parseDays(alarm.advanceNotifyDays)) return

        val effectiveMainTriggerAt = mainTriggerAt.takeIf { it > 0L }
            ?: ReminderScheduleResolver.nextTrigger(alarm)
            ?: alarm.triggerTime
            ?: return
        val title = alarm.title.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE
        Log.i(TAG, "Posting advance reminder alarmId=$alarmId daysBefore=$daysBefore")
        showAdvanceNotification(
            context = context,
            alarmId = alarmId,
            title = title,
            daysBefore = daysBefore,
            mainTriggerAt = effectiveMainTriggerAt
        )
    }

    private fun handleDismissAdvanceNotification(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val daysBefore = intent.getIntExtra(EXTRA_ADVANCE_DAYS, 0)
        if (alarmId == 0L || daysBefore <= 0) return
        notificationManager(context).cancel(advanceNotificationId(alarmId, daysBefore))
    }

    private suspend fun handleDismissNotification(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        if (alarmId == 0L) return
        actionLogger.recordDismiss(alarmId)
        dismissNotification(context, alarmId)
        WidgetUpdater.updateAll(context.applicationContext)
    }

    private suspend fun handleSnoozeNotification(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val originTriggerAt = intent.getLongExtra(EXTRA_ORIGIN_TRIGGER_AT, 0L)
        val minutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
        if (alarmId == 0L || originTriggerAt <= 0L) return
        if (scheduler.scheduleSnooze(alarmId, originTriggerAt, minutes) == null) return
        actionLogger.recordSnooze(alarmId)
        dismissNotification(context, alarmId)
        WidgetUpdater.updateAll(context.applicationContext)
    }

    private fun showWakeNotification(
        context: Context,
        alarmId: Long,
        title: String,
        note: String?,
        snoozeMinutes: Int
    ) {
        val screenIntent = Intent(context, FullScreenAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("smartclock://wake-screen/$alarmId")
            putExtra(AlarmAlertService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmAlertService.EXTRA_TITLE, title)
            note?.takeIf { it.isNotBlank() }?.let { putExtra(AlarmAlertService.EXTRA_NOTE, it) }
            putExtra(AlarmAlertService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
        }
        val screenPendingIntent = PendingIntent.getActivity(
            context,
            (alarmId.hashCode() and 0x0FFFFFFF) xor 0x10000000,
            screenIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, SmartClockApp.CHANNEL_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(note?.takeIf { it.isNotBlank() } ?: "闹钟时间到")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(screenPendingIntent)
            .setFullScreenIntent(screenPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        notificationManager(context).notify(alarmId.toInt(), notification)
    }

    private fun showHeadsUpNotification(
        context: Context,
        alarmId: Long,
        title: String,
        note: String?,
        originTriggerAt: Long,
        snoozeMinutes: Int
    ) {
        val contentIntent = PendingIntent.getActivity(
            context,
            alarmId.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissIntent = buildActionPendingIntent(
            context = context,
            action = ACTION_DISMISS_NOTIFICATION,
            requestCode = (alarmId.hashCode() and 0x0FFFFFFF) xor 0x20000000,
            alarmId = alarmId,
            originTriggerAt = originTriggerAt
        )
        val notification = NotificationCompat.Builder(context, SmartClockApp.CHANNEL_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(note?.takeIf { it.isNotBlank() } ?: "生活提醒")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent)
            .setAutoCancel(false)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭", dismissIntent)
        if (snoozeMinutes > 0) {
            val snoozeIntent = buildActionPendingIntent(
                context = context,
                action = ACTION_SNOOZE_NOTIFICATION,
                requestCode = (alarmId.hashCode() and 0x0FFFFFFF) xor 0x30000000,
                alarmId = alarmId,
                originTriggerAt = originTriggerAt,
                minutes = snoozeMinutes
            )
            notification.addAction(
                android.R.drawable.ic_popup_reminder,
                "稍后 $snoozeMinutes 分钟",
                snoozeIntent
            )
        }

        notificationManager(context).notify(alarmId.toInt(), notification.build())
    }

    private fun buildActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
        alarmId: Long,
        originTriggerAt: Long,
        minutes: Int? = null
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("smartclock://reminder-action/$alarmId/$action")
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_ORIGIN_TRIGGER_AT, originTriggerAt)
            minutes?.let { putExtra(EXTRA_SNOOZE_MINUTES, it) }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun showAdvanceNotification(
        context: Context,
        alarmId: Long,
        title: String,
        daysBefore: Int,
        mainTriggerAt: Long
    ) {
        val notifId = advanceNotificationId(alarmId, daysBefore)
        val contentIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissIntent = PendingIntent.getBroadcast(
            context,
            notifId xor 0x01000000,
            Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_DISMISS_ADVANCE_NOTIFICATION
                data = Uri.parse("smartclock://advance-dismiss/$alarmId/$daysBefore")
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_ADVANCE_DAYS, daysBefore)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val body = if (daysBefore == 1) {
            "明天 ${TimeFormat.hhmm(mainTriggerAt)} · 提前 1 天提醒"
        } else {
            "提前 $daysBefore 天提醒 · ${TimeFormat.full(mainTriggerAt)}"
        }
        val notification = NotificationCompat.Builder(context, SmartClockApp.CHANNEL_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "知道了", dismissIntent)
            .build()

        notificationManager(context).notify(notifId, notification)
    }

    private fun advanceNotificationId(alarmId: Long, daysBefore: Int): Int =
        ((alarmId.hashCode() and 0x00FFFFFF) xor (0x50000000 or (daysBefore and 0xFF)))

    private fun dismissNotification(context: Context, alarmId: Long) {
        notificationManager(context).cancel(alarmId.toInt())
    }

    private fun notificationManager(context: Context): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val ACTION_FIRE = "com.smartclock.action.ALARM_FIRE"
        const val ACTION_ADVANCE_FIRE = "com.smartclock.action.ALARM_ADVANCE_FIRE"
        const val ACTION_DISMISS_NOTIFICATION = "com.smartclock.action.REMINDER_DISMISS"
        const val ACTION_DISMISS_ADVANCE_NOTIFICATION = "com.smartclock.action.REMINDER_ADVANCE_DISMISS"
        const val ACTION_SNOOZE_NOTIFICATION = "com.smartclock.action.REMINDER_SNOOZE"

        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_TRIGGER_AT = "trigger_at"
        const val EXTRA_OCCURRENCE_ID = "occurrence_id"
        const val EXTRA_OCCURRENCE_SOURCE = "occurrence_source"
        const val EXTRA_ORIGIN_TRIGGER_AT = "origin_trigger_at"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        const val EXTRA_ADVANCE_DAYS = "advance_days"

        private const val DEFAULT_TITLE = "闹钟"
        private const val DEFAULT_SNOOZE_MINUTES = 5
        private const val TAG = "AlarmReceiver"
    }
}
