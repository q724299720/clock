package com.smartclock.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

object WidgetPresenceCache {
    @Volatile
    private var cachedHasWidgets: Boolean? = null

    fun hasAnyWidgets(context: Context): Boolean {
        val cached = cachedHasWidgets
        if (cached != null) return cached
        return refresh(context)
    }

    fun refresh(context: Context): Boolean {
        val appContext = context.applicationContext
        val appWidgetManager = AppWidgetManager.getInstance(appContext)
        val hasNextWidget = appWidgetManager.getAppWidgetIds(
            ComponentName(appContext, NextReminderWidgetProvider::class.java)
        ).isNotEmpty()
        val hasTodayWidget = appWidgetManager.getAppWidgetIds(
            ComponentName(appContext, TodayReminderWidgetProvider::class.java)
        ).isNotEmpty()
        val hasWidgets = hasNextWidget || hasTodayWidget
        cachedHasWidgets = hasWidgets
        return hasWidgets
    }
}
