package com.smartclock.util

import com.nlf.calendar.util.HolidayUtil

object WorkdayCoverage {
    // lunar 1.7.3 includes annual schedules for 2002–2025 and two dates in December 2001.
    const val DATA_DESCRIPTION = "内置调休数据：2002–2025 年（另含 2001 年末两天）"

    fun notice(year: Int): String = if (HolidayUtil.getHolidays(year).isEmpty()) {
        "$DATA_DESCRIPTION。$year 年尚未收录，暂按周一至周五提醒，不会自动识别该年的节假日与补班，请手动调整。"
    } else {
        "$DATA_DESCRIPTION。$year 年按已收录的调休记录提醒；超出覆盖年份后暂按周一至周五提醒。"
    }
}
