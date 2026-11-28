package com.smartclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.smartclock.R

class NextReminderWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        WidgetPresenceCache.refresh(context)
    }

    override fun onDisabled(context: Context) {
        WidgetPresenceCache.refresh(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetPresenceCache.refresh(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetPresenceCache.refresh(context)
        WidgetUpdater.updateAll(context, force = true)
    }

    companion object {
        fun updateAll(context: Context, state: NextReminderWidgetState) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, NextReminderWidgetProvider::class.java)
            val ids = appWidgetManager.getAppWidgetIds(componentName)
            if (ids.isEmpty()) return
            ids.forEach { appWidgetId ->
                appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, state))
            }
        }

        private fun buildRemoteViews(context: Context, state: NextReminderWidgetState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_next_reminder)
            val baseLabel = context.getString(R.string.widget_next_reminder_name)
            val labelText = if (state.countdownText.isNotBlank()) {
                "$baseLabel · ${state.countdownText}"
            } else {
                baseLabel
            }
            views.setTextViewText(R.id.widget_label, labelText)
            views.setTextViewText(R.id.widget_time, state.timeText)
            views.setTextViewText(R.id.widget_title, state.titleText)
            views.setTextViewText(
                R.id.widget_toggle,
                when {
                    state.alarmId == null -> context.getString(R.string.widget_action_open)
                    state.enabled -> context.getString(R.string.widget_action_disable)
                    else -> context.getString(R.string.widget_action_enable)
                }
            )
            val openPendingIntent = state.alarmId?.let {
                WidgetDataLoader.buildOpenEditPendingIntent(context, it)
            } ?: WidgetDataLoader.buildLaunchPendingIntent(context)
            views.setOnClickPendingIntent(R.id.widget_root, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_time, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_title, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_label, openPendingIntent)
            views.setOnClickPendingIntent(
                R.id.widget_toggle,
                state.alarmId?.let {
                    WidgetDataLoader.buildTogglePendingIntent(context, it, !state.enabled)
                } ?: WidgetDataLoader.buildLaunchPendingIntent(context)
            )
            return views
        }
    }
}
