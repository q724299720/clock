package com.smartclock.data.sync

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.smartclock.data.local.SmsFinanceMetaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules the daily local SMS + IMAP Email bill/spend sync worker (default 09:30 daily).
 */
@Singleton
class FinanceSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metaStore: SmsFinanceMetaStore
) {
    fun ensureScheduled(replaceExisting: Boolean = false) {
        val meta = metaStore.meta.value
        val wm = WorkManager.getInstance(context)
        if (!meta.dailySyncEnabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }

        val initialDelayMinutes = computeInitialDelayMinutes(meta.dailySyncHour, meta.dailySyncMinute)
        val request = PeriodicWorkRequestBuilder<FinanceDailySyncWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMinutes, TimeUnit.MINUTES)
            .build()

        wm.enqueueUniquePeriodicWork(
            WORK_NAME,
            if (replaceExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun computeInitialDelayMinutes(hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val targetToday = now.with(LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
        val nextRun = if (targetToday.isAfter(now.plusMinutes(1))) {
            targetToday
        } else {
            targetToday.plusDays(1)
        }
        return Duration.between(now, nextRun).toMinutes().coerceAtLeast(1L)
    }

    companion object {
        const val WORK_NAME = "smartclock_finance_daily_sync"
    }
}
