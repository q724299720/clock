package com.smartclock.ui.home.calendar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarLunarHelperTest {

    @Test
    fun `metaFor formats lunar month start, festivals, and solar terms`() {
        val springFestival2026 = CalendarLunarHelper.metaFor(LocalDate.of(2026, 2, 17))
        assertEquals("春节", springFestival2026.lunarLabel)
        assertTrue(springFestival2026.isSpecialLabel)
        assertEquals("农历正月初一", springFestival2026.fullLunarDate)

        val winterSolstice2026 = CalendarLunarHelper.metaFor(LocalDate.of(2026, 12, 22))
        assertEquals("冬至", winterSolstice2026.lunarLabel)
        assertTrue(winterSolstice2026.isSpecialLabel)

        val regularDay = CalendarLunarHelper.metaFor(LocalDate.of(2026, 11, 27))
        assertEquals("十九", regularDay.lunarLabel)
        assertEquals("农历十月十九", regularDay.fullLunarDate)
    }

    @Test
    fun `metaFor maps official holiday rest and workday badges when covered`() {
        val nationalDay2025 = CalendarLunarHelper.metaFor(LocalDate.of(2025, 10, 1))
        assertEquals("国庆", nationalDay2025.lunarLabel)
        assertEquals(HolidayBadge.REST, nationalDay2025.holidayBadge)

        val ordinaryDay = CalendarLunarHelper.metaFor(LocalDate.of(2025, 11, 12))
        assertNull(ordinaryDay.holidayBadge)
    }
}
