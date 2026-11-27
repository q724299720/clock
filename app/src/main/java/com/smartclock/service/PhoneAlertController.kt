package com.smartclock.service

import android.content.Context
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface PhoneAlertController {
    fun silenceAlarmAlert(alarmId: Long)
}

@Singleton
class AndroidPhoneAlertController @Inject constructor(
    @ApplicationContext private val context: Context
) : PhoneAlertController {

    override fun silenceAlarmAlert(alarmId: Long) {
        if (alarmId == 0L) return
        AlarmAlertService.stopIfActive(context, alarmId)
        WidgetUpdater.updateAll(context)
    }
}
