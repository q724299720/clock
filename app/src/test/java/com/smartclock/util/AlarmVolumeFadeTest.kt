package com.smartclock.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmVolumeFadeTest {

    @Test
    fun `volumeAtStep ramps monotonically from START_VOLUME to END_VOLUME`() {
        val start = AlarmVolumeFade.volumeAtStep(0)
        val mid = AlarmVolumeFade.volumeAtStep(AlarmVolumeFade.TOTAL_STEPS / 2)
        val end = AlarmVolumeFade.volumeAtStep(AlarmVolumeFade.TOTAL_STEPS)

        assertEquals(AlarmVolumeFade.START_VOLUME, start, 0.0001f)
        assertTrue(mid > start && mid < end)
        assertEquals(AlarmVolumeFade.END_VOLUME, end, 0.0001f)
        assertEquals(AlarmVolumeFade.START_VOLUME, AlarmVolumeFade.volumeAtStep(-5), 0.0001f)
        assertEquals(AlarmVolumeFade.END_VOLUME, AlarmVolumeFade.volumeAtStep(999), 0.0001f)
    }
}
