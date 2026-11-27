package com.smartclock.util

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri

sealed interface RingtoneChoice {
    data object Default : RingtoneChoice
    data object Silent : RingtoneChoice
    data class Custom(val uriString: String) : RingtoneChoice
}

object AlarmRingtoneHelper {
    const val SILENT_VALUE = "silent"
    private const val MAX_URI_LENGTH = 255

    fun parse(raw: String?): RingtoneChoice {
        val trimmed = raw?.trim().orEmpty()
        return when {
            trimmed.isEmpty() -> RingtoneChoice.Default
            trimmed.equals(SILENT_VALUE, ignoreCase = true) -> RingtoneChoice.Silent
            else -> RingtoneChoice.Custom(trimmed)
        }
    }

    fun encodeFromPickerResult(pickedUriString: String?, defaultAlarmUriString: String?): String? {
        val picked = pickedUriString?.trim().orEmpty()
        if (picked.isEmpty()) return SILENT_VALUE
        if (!defaultAlarmUriString.isNullOrBlank() && picked == defaultAlarmUriString.trim()) {
            return null
        }
        return picked.take(MAX_URI_LENGTH)
    }

    fun resolveDisplayName(context: Context, raw: String?): String = when (val choice = parse(raw)) {
        RingtoneChoice.Default -> "系统默认"
        RingtoneChoice.Silent -> "静音（仅震动）"
        is RingtoneChoice.Custom -> {
            runCatching {
                val uri = Uri.parse(choice.uriString)
                RingtoneManager.getRingtone(context, uri)
                    ?.getTitle(context)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }.getOrNull() ?: "自定义铃声"
        }
    }
}
