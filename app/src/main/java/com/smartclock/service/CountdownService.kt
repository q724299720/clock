package com.smartclock.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.smartclock.R
import com.smartclock.SmartClockApp
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class CountdownService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var stopRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val endAt = intent?.getLongExtra(EXTRA_END_AT, 0L) ?: 0L
        if (endAt <= System.currentTimeMillis()) {
            stopCountdownService()
            return START_NOT_STICKY
        }

        startForegroundCompat(endAt)
        scheduleStop(endAt)
        return START_STICKY
    }

    override fun onDestroy() {
        stopRunnable?.let(handler::removeCallbacks)
        stopRunnable = null
        super.onDestroy()
    }

    private fun scheduleStop(endAt: Long) {
        stopRunnable?.let(handler::removeCallbacks)
        stopRunnable = Runnable(::stopCountdownService).also { runnable ->
            handler.postDelayed(runnable, (endAt - System.currentTimeMillis()).coerceAtLeast(0L))
        }
    }

    private fun stopCountdownService() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(endAt: Long) =
        NotificationCompat.Builder(this, SmartClockApp.CHANNEL_COUNTDOWN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("倒计时进行中")
            .setContentText("剩余时间会由系统自动更新")
            .setWhen(endAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun startForegroundCompat(endAt: Long) {
        val notification = buildNotification(endAt)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        const val EXTRA_END_AT = "end_at"
        const val EXTRA_ALARM_ID = "alarm_id"
        private const val NOTIF_ID = 9001
    }
}
