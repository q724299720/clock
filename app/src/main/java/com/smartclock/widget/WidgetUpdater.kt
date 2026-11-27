package com.smartclock.widget

import android.content.Context
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

@Singleton
object WidgetUpdater {
    private const val DEBOUNCE_MS = 250L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var pendingJob: Job? = null
    @Volatile private var lastSignature: Int? = null

    fun updateAll(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        if (force) {
            synchronized(lock) {
                pendingJob?.cancel()
                pendingJob = null
            }
            scope.launch { performUpdate(appContext, force = true) }
            return
        }

        synchronized(lock) {
            if (pendingJob?.isActive == true) return
            pendingJob = scope.launch {
                delay(DEBOUNCE_MS)
                performUpdate(appContext, force = false)
                synchronized(lock) {
                    pendingJob = null
                }
            }
        }
    }

    private fun performUpdate(context: Context, force: Boolean) {
        if (!WidgetPresenceCache.hasAnyWidgets(context)) return
        val renderState = WidgetDataLoader.loadRenderState(context)
        val signature = renderState.signature()
        if (!force && lastSignature == signature) return
        lastSignature = signature
        NextReminderWidgetProvider.updateAll(context, renderState.nextReminder)
        TodayReminderWidgetProvider.updateAll(context, renderState.todayLines)
    }
}
