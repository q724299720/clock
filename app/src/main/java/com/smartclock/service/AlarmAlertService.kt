package com.smartclock.service

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.smartclock.R
import com.smartclock.SmartClockApp
import com.smartclock.util.AlarmRingtoneHelper
import com.smartclock.util.AlarmVolumeFade
import com.smartclock.util.RingtoneChoice
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

@AndroidEntryPoint
class AlarmAlertService : Service() {

    @Inject lateinit var scheduler: AlarmScheduler
    @Inject lateinit var actionLogger: AlarmActionLogger
    @Inject lateinit var overlay: AlarmAlertOverlay

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var currentAlarmId: Long = 0L
    private var currentTitle: String = DEFAULT_TITLE
    private var currentNote: String? = null
    private var currentOriginTriggerAt: Long = 0L
    private var currentVibrate: Boolean = true
    private var currentRingtone: String? = null
    private var currentVolumeFade: Boolean = false
    private var currentSnoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES
    private var alertActionInFlight: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null
    private var volumeFadeRunnable: Runnable? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat(BOOTSTRAP_NOTIFICATION_ID, buildBootstrapNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> handleStart(intent)
            ACTION_DISMISS -> dismissCurrentAlert()
            ACTION_SILENCE_EXTERNAL -> {
                val targetAlarmId = intent?.getLongExtra(EXTRA_ALARM_ID, 0L) ?: 0L
                silenceFromExternal(targetAlarmId)
            }
            ACTION_SNOOZE -> {
                val minutes = intent?.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
                    ?: DEFAULT_SNOOZE_MINUTES
                snoozeCurrentAlert(minutes, intent?.getLongExtra(EXTRA_DEFER_UNTIL, 0L)?.takeIf { it > 0L })
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cancelAutoTimeout()
        activeAlarmId.compareAndSet(currentAlarmId, 0L)
        serviceScope.cancel()
        overlay.hide()
        stopAlerting()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun handleStart(intent: Intent?) {
        val alarmId = intent?.getLongExtra(EXTRA_ALARM_ID, 0L) ?: 0L
        if (alarmId == 0L) {
            stopSelf()
            return
        }

        val title = intent?.getStringExtra(EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_TITLE
        Log.i(TAG, "Starting alert service alarmId=$alarmId")

        if (currentAlarmId != 0L && currentAlarmId != alarmId) {
            clearAlertState(stopService = false)
        }

        currentAlarmId = alarmId
        currentTitle = title
        currentNote = intent?.getStringExtra(EXTRA_NOTE)?.trim()?.takeIf { it.isNotEmpty() }
        activeAlarmId.set(alarmId)
        currentOriginTriggerAt = intent?.getLongExtra(EXTRA_ORIGIN_TRIGGER_AT, 0L)
            ?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        currentVibrate = intent?.getBooleanExtra(EXTRA_VIBRATE, true) ?: true
        currentRingtone = intent?.getStringExtra(EXTRA_RINGTONE)
        currentVolumeFade = intent?.getBooleanExtra(EXTRA_VOLUME_FADE, false) ?: false
        currentSnoozeMinutes = intent?.getIntExtra(
            EXTRA_SNOOZE_MINUTES,
            DEFAULT_SNOOZE_MINUTES
        )?.coerceAtLeast(0) ?: DEFAULT_SNOOZE_MINUTES
        alertActionInFlight = false

        acquireWakeLock()
        startForegroundCompat(alarmId.toInt(), buildNotification(alarmId, title))
        startAlerting()
        scheduleAutoTimeout(alarmId, title)
        presentAlert(alarmId, title)
    }

    private fun presentAlert(alarmId: Long, title: String) {
        overlay.hide()
        launchAlarmScreen(alarmId, title)
    }

    private fun startAlerting() {
        stopAlerting()
        val ringtoneChoice = AlarmRingtoneHelper.parse(currentRingtone)
        if (ringtoneChoice !is RingtoneChoice.Silent) {
            requestAlarmAudioFocus()
            runCatching {
                val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val targetRingtone = when (ringtoneChoice) {
                    is RingtoneChoice.Custom -> {
                        runCatching {
                            RingtoneManager.getRingtone(applicationContext, Uri.parse(ringtoneChoice.uriString))
                        }.getOrNull() ?: defaultUri?.let { RingtoneManager.getRingtone(applicationContext, it) }
                    }
                    else -> defaultUri?.let { RingtoneManager.getRingtone(applicationContext, it) }
                }
                ringtone = targetRingtone?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                        if (currentVolumeFade) {
                            volume = AlarmVolumeFade.START_VOLUME
                        }
                    }
                    play()
                    if (currentVolumeFade && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        startVolumeFade(this)
                    }
                }
            }
        }

        if (!currentVibrate) return
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 500), 0))
    }

    private fun startVolumeFade(target: Ringtone) {
        cancelVolumeFade()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        var step = 1
        val runnable = object : Runnable {
            override fun run() {
                if (ringtone !== target) return
                val nextVolume = AlarmVolumeFade.volumeAtStep(step)
                runCatching { target.volume = nextVolume }
                if (step < AlarmVolumeFade.TOTAL_STEPS) {
                    step += 1
                    mainHandler.postDelayed(this, AlarmVolumeFade.STEP_INTERVAL_MS)
                }
            }
        }
        volumeFadeRunnable = runnable
        mainHandler.postDelayed(runnable, AlarmVolumeFade.STEP_INTERVAL_MS)
    }

    private fun cancelVolumeFade() {
        volumeFadeRunnable?.let(mainHandler::removeCallbacks)
        volumeFadeRunnable = null
    }

    private fun stopAlerting() {
        cancelVolumeFade()
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
        abandonAlarmAudioFocus()
        ringtone = null
        vibrator = null
    }

    private fun requestAlarmAudioFocus() {
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .build()
            audioFocusRequest = request
            audioManager.requestAudioFocus(request)
        }
    }

    private fun abandonAlarmAudioFocus() {
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioManager.abandonAudioFocusRequest(request)
        }
    }

    private fun scheduleAutoTimeout(alarmId: Long, title: String) {
        cancelAutoTimeout()
        val runnable = Runnable {
            handleAlertTimeout(alarmId, title)
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, ALERT_TIMEOUT_MS)
    }

    private fun cancelAutoTimeout() {
        timeoutRunnable?.let(mainHandler::removeCallbacks)
        timeoutRunnable = null
    }

    private fun handleAlertTimeout(alarmId: Long, title: String) {
        if (currentAlarmId != alarmId || alertActionInFlight) return
        alertActionInFlight = true
        Log.i(TAG, "Auto-silencing unanswered alarmId=$alarmId after timeout")
        silenceUiAndFeedback(alarmId)
        postMissedNotification(alarmId, title)
        serviceScope.launch {
            try {
                actionLogger.recordMissed(alarmId)
                WidgetUpdater.updateAll(applicationContext)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Failed to record missed alarmId=$alarmId", error)
            } finally {
                withContext(Dispatchers.Main) {
                    if (currentAlarmId == alarmId) {
                        clearAlertState(stopService = true)
                    }
                }
            }
        }
    }

    private fun postMissedNotification(alarmId: Long, title: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openAppIntent = PendingIntent.getActivity(
            this,
            requestCodeFor(alarmId, REQUEST_OFFSET_MISSED),
            Intent(this, com.smartclock.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                data = Uri.parse("smartclock://missed/$alarmId")
                putExtra(com.smartclock.MainActivity.EXTRA_OPEN_ALARM_ID, alarmId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, SmartClockApp.CHANNEL_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("未接听提醒：$title")
            .setContentText("已自动静音，点击查看提醒详情")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        nm.notify(requestCodeFor(alarmId, REQUEST_OFFSET_MISSED), notification)
    }

    private fun startForegroundCompat(notificationId: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun dismissCurrentAlert() {
        val alarmId = currentAlarmId
        if (alarmId == 0L) {
            stopSelf()
            return
        }
        if (alertActionInFlight) return
        alertActionInFlight = true

        // Silence immediately so user sees zero latency, then finish logging before stopping service.
        silenceUiAndFeedback(alarmId)
        serviceScope.launch {
            try {
                actionLogger.recordDismiss(alarmId)
                WidgetUpdater.updateAll(applicationContext)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Failed to record dismiss for alarmId=$alarmId", error)
            } finally {
                withContext(Dispatchers.Main) {
                    if (currentAlarmId == alarmId) {
                        clearAlertState(stopService = true)
                    }
                }
            }
        }
    }

    private fun silenceFromExternal(targetAlarmId: Long) {
        val alarmId = currentAlarmId
        if (alarmId == 0L) {
            if (targetAlarmId != 0L) {
                dismissNotification(targetAlarmId)
                sendAlertStoppedBroadcast(targetAlarmId)
            }
            stopSelf()
            return
        }
        if (targetAlarmId != 0L && targetAlarmId != alarmId) {
            dismissNotification(targetAlarmId)
            sendAlertStoppedBroadcast(targetAlarmId)
            return
        }
        clearAlertState(stopService = true)
    }

    private fun snoozeCurrentAlert(minutes: Int, deferUntil: Long? = null) {
        val alarmId = currentAlarmId
        if (alarmId == 0L || (minutes <= 0 && deferUntil == null) || alertActionInFlight) {
            if (alarmId == 0L) stopSelf()
            return
        }
        alertActionInFlight = true

        serviceScope.launch {
            val occurrence = try {
                scheduler.scheduleSnooze(
                    alarmId = alarmId,
                    originTriggerAt = currentOriginTriggerAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    minutes = minutes,
                    deferUntil = deferUntil
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Unable to schedule reminder", error)
                null
            }
            if (occurrence == null) {
                withContext(Dispatchers.Main) {
                    alertActionInFlight = false
                    Toast.makeText(
                        applicationContext,
                        "未能安排稍后提醒，可能已达次数或时长上限，请重试或关闭本次提醒。",
                        Toast.LENGTH_LONG
                    ).show()
                }
                return@launch
            }
            actionLogger.recordSnooze(alarmId)
            WidgetUpdater.updateAll(applicationContext)
            withContext(Dispatchers.Main) {
                if (currentAlarmId == alarmId) {
                    clearAlertState(stopService = true)
                }
            }
        }
    }

    private fun silenceUiAndFeedback(alarmId: Long) {
        cancelAutoTimeout()
        overlay.hide()
        stopAlerting()
        if (alarmId != 0L) {
            dismissNotification(alarmId)
            sendAlertStoppedBroadcast(alarmId)
        }
    }

    private fun clearAlertState(stopService: Boolean = true) {
        val alarmId = currentAlarmId
        silenceUiAndFeedback(alarmId)
        activeAlarmId.compareAndSet(alarmId, 0L)
        currentAlarmId = 0L
        currentTitle = DEFAULT_TITLE
        currentNote = null
        currentOriginTriggerAt = 0L
        currentVibrate = true
        currentRingtone = null
        currentVolumeFade = false
        currentSnoozeMinutes = DEFAULT_SNOOZE_MINUTES
        alertActionInFlight = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        releaseWakeLock()
        if (stopService) stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "smartclock:alarm-alert"
        ).apply {
            setReferenceCounted(false)
            acquire(2 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun dismissNotification(alarmId: Long) {
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(alarmId.toInt())
    }

    private fun buildNotification(alarmId: Long, title: String): Notification {
        val contentIntent = buildAlarmScreenPendingIntent(alarmId, title)
        val builder = NotificationCompat.Builder(this, SmartClockApp.CHANNEL_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(currentNote ?: "\u95f9\u949f\u65f6\u95f4\u5230")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
            .setFullScreenIntent(contentIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "\u5173\u95ed",
                buildServiceActionPendingIntent(
                    action = ACTION_DISMISS,
                    requestCode = requestCodeFor(alarmId, REQUEST_OFFSET_DISMISS)
                )
            )
        if (currentSnoozeMinutes > 0) {
            builder.addAction(
                android.R.drawable.ic_popup_reminder,
                "\u7a0d\u540e $currentSnoozeMinutes \u5206\u949f",
                buildServiceActionPendingIntent(
                    action = ACTION_SNOOZE,
                    requestCode = requestCodeFor(alarmId, REQUEST_OFFSET_SNOOZE),
                    minutes = currentSnoozeMinutes
                )
            )
        }
        return builder.build()
    }

    private fun buildBootstrapNotification(): Notification =
        NotificationCompat.Builder(this, SmartClockApp.CHANNEL_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(DEFAULT_TITLE)
            .setContentText("\u6b63\u5728\u51c6\u5907\u63d0\u9192")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun buildAlarmScreenPendingIntent(alarmId: Long, title: String): PendingIntent {
        val intent = Intent(this, FullScreenAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("smartclock://alert-screen/$alarmId")
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_TITLE, title)
            currentNote?.let { putExtra(EXTRA_NOTE, it) }
            putExtra(EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes)
        }
        return PendingIntent.getActivity(
            this,
            requestCodeFor(alarmId, REQUEST_OFFSET_SCREEN),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildServiceActionPendingIntent(
        action: String,
        requestCode: Int,
        minutes: Int? = null
    ): PendingIntent {
        val intent = Intent(this, AlarmAlertService::class.java).apply {
            this.action = action
            data = Uri.parse("smartclock://alert-action/$currentAlarmId/$action")
            putExtra(EXTRA_ALARM_ID, currentAlarmId)
            putExtra(EXTRA_ORIGIN_TRIGGER_AT, currentOriginTriggerAt)
            minutes?.let { putExtra(EXTRA_SNOOZE_MINUTES, it) }
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun requestCodeFor(alarmId: Long, mask: Int): Int =
        (alarmId.hashCode() and 0x0FFFFFFF) xor mask

    private fun launchAlarmScreen(alarmId: Long, title: String) {
        val pendingIntent = buildAlarmScreenPendingIntent(alarmId, title)
        val launchAttempt = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }
                pendingIntent.send(this, 0, null, null, null, null, options.toBundle())
            } else {
                pendingIntent.send()
            }
        }
        launchAttempt.exceptionOrNull()?.let {
            Log.w(TAG, "Full-screen PendingIntent failed for alarmId=$alarmId", it)
        }
        val sent = launchAttempt.isSuccess
        Log.i(TAG, "Full-screen PendingIntent sent=$sent alarmId=$alarmId")

        if (!sent) {
            val directLaunch = runCatching {
                startActivity(
                    Intent(this, FullScreenAlarmActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra(EXTRA_ALARM_ID, alarmId)
                        putExtra(EXTRA_TITLE, title)
                        currentNote?.let { putExtra(EXTRA_NOTE, it) }
                        putExtra(EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes)
                    }
                )
            }
            directLaunch.exceptionOrNull()?.let {
                Log.w(TAG, "Direct full-screen launch failed for alarmId=$alarmId", it)
            }
        }
    }

    private fun sendAlertStoppedBroadcast(alarmId: Long) {
        sendBroadcast(
            Intent(ACTION_ALERT_STOPPED).apply {
                setPackage(packageName)
                putExtra(EXTRA_ALARM_ID, alarmId)
            }
        )
    }

    companion object {
        const val ACTION_START = "com.smartclock.action.ALERT_START"
        const val ACTION_DISMISS = "com.smartclock.action.ALERT_DISMISS"
        const val ACTION_SILENCE_EXTERNAL = "com.smartclock.action.ALERT_SILENCE_EXTERNAL"
        const val ACTION_SNOOZE = "com.smartclock.action.ALERT_SNOOZE"
        const val ACTION_ALERT_STOPPED = "com.smartclock.action.ALERT_STOPPED"

        const val EXTRA_ALARM_ID = "alert_alarm_id"
        const val EXTRA_TITLE = "alert_title"
        const val EXTRA_ORIGIN_TRIGGER_AT = "alert_origin_trigger_at"
        const val EXTRA_SNOOZE_MINUTES = "alert_snooze_minutes"
        const val EXTRA_DEFER_UNTIL = "alert_defer_until"
        const val EXTRA_VIBRATE = "alert_vibrate"
        const val EXTRA_RINGTONE = "alert_ringtone"
        const val EXTRA_NOTE = "alert_note"
        const val EXTRA_VOLUME_FADE = "alert_volume_fade"

        private const val DEFAULT_TITLE = "\u95f9\u949f"
        private const val DEFAULT_SNOOZE_MINUTES = 5
        private const val ALERT_TIMEOUT_MS = 2 * 60 * 1000L
        private const val BOOTSTRAP_NOTIFICATION_ID = 0x53434C4B
        private const val REQUEST_OFFSET_SCREEN = 0x10000000
        private const val REQUEST_OFFSET_DISMISS = 0x20000000
        private const val REQUEST_OFFSET_SNOOZE = 0x30000000
        private const val REQUEST_OFFSET_MISSED = 0x40000000
        private const val TAG = "AlarmAlertService"
        private val activeAlarmId = AtomicLong(0L)

        fun stopIfActive(context: Context, alarmId: Long) {
            if (alarmId == 0L) return
            val appContext = context.applicationContext
            val notificationManager =
                appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.cancel(alarmId.toInt())
            appContext.sendBroadcast(
                Intent(ACTION_ALERT_STOPPED).apply {
                    setPackage(appContext.packageName)
                    putExtra(EXTRA_ALARM_ID, alarmId)
                }
            )
            if (activeAlarmId.get() == alarmId) {
                runCatching {
                    appContext.startService(
                        Intent(appContext, AlarmAlertService::class.java).apply {
                            action = ACTION_SILENCE_EXTERNAL
                            putExtra(EXTRA_ALARM_ID, alarmId)
                        }
                    )
                }.onFailure { error ->
                    Log.w(TAG, "Unable to stop active alert service for alarmId=$alarmId", error)
                }
            }
        }

        fun start(
            context: Context,
            alarmId: Long,
            title: String,
            originTriggerAt: Long,
            vibrate: Boolean,
            snoozeMinutes: Int,
            ringtone: String? = null,
            note: String? = null,
            volumeFade: Boolean = false
        ) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AlarmAlertService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_ALARM_ID, alarmId)
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_ORIGIN_TRIGGER_AT, originTriggerAt)
                    putExtra(EXTRA_VIBRATE, vibrate)
                    putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes.coerceAtLeast(0))
                    ringtone?.let { putExtra(EXTRA_RINGTONE, it) }
                    note?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_NOTE, it) }
                    putExtra(EXTRA_VOLUME_FADE, volumeFade)
                }
            )
        }

        fun dismiss(context: Context, alarmId: Long) {
            context.startService(
                Intent(context, AlarmAlertService::class.java).apply {
                    action = ACTION_DISMISS
                    putExtra(EXTRA_ALARM_ID, alarmId)
                }
            )
        }

        fun snooze(context: Context, alarmId: Long, minutes: Int, deferUntil: Long? = null) {
            context.startService(
                Intent(context, AlarmAlertService::class.java).apply {
                    action = ACTION_SNOOZE
                    putExtra(EXTRA_ALARM_ID, alarmId)
                    putExtra(EXTRA_SNOOZE_MINUTES, minutes)
                    deferUntil?.let { putExtra(EXTRA_DEFER_UNTIL, it) }
                }
            )
        }
    }
}
