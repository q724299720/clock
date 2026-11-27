package com.smartclock.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmRingtoneHelperTest {

    @Test
    fun `parse distinguishes default, silent, and custom URI`() {
        assertEquals(RingtoneChoice.Default, AlarmRingtoneHelper.parse(null))
        assertEquals(RingtoneChoice.Default, AlarmRingtoneHelper.parse("   "))
        assertEquals(RingtoneChoice.Silent, AlarmRingtoneHelper.parse("silent"))
        assertEquals(RingtoneChoice.Silent, AlarmRingtoneHelper.parse("SILENT"))
        assertEquals(
            RingtoneChoice.Custom("content://media/internal/audio/media/42"),
            AlarmRingtoneHelper.parse("content://media/internal/audio/media/42")
        )
    }

    @Test
    fun `encodeFromPickerResult maps null to silent and default URI to null`() {
        val defaultUri = "content://settings/system/alarm_alert"
        assertEquals(
            AlarmRingtoneHelper.SILENT_VALUE,
            AlarmRingtoneHelper.encodeFromPickerResult(null, defaultUri)
        )
        assertNull(
            AlarmRingtoneHelper.encodeFromPickerResult(defaultUri, defaultUri)
        )
        assertEquals(
            "content://media/internal/audio/media/99",
            AlarmRingtoneHelper.encodeFromPickerResult("content://media/internal/audio/media/99", defaultUri)
        )
    }
}
