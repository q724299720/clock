package com.smartclock.util

import com.nlf.calendar.util.HolidayUtil
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkdayCoverageTest {
    @Test
    fun `missing holiday year explicitly explains weekday fallback`() {
        val missingYear = (2026..2100).first { HolidayUtil.getHolidays(it).isEmpty() }
        assertTrue(WorkdayCoverage.notice(missingYear).contains("尚未收录"))
        assertTrue(WorkdayCoverage.notice(missingYear).contains("周一至周五"))
        assertTrue(WorkdayCoverage.notice(2025).contains("按已收录"))
    }
}
