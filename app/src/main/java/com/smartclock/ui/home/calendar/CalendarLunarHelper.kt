package com.smartclock.ui.home.calendar

import androidx.compose.runtime.Immutable
import com.nlf.calendar.Solar
import com.nlf.calendar.util.HolidayUtil
import java.time.LocalDate

internal enum class HolidayBadge {
    REST,
    WORK
}

@Immutable
internal data class CalendarDayMeta(
    val lunarLabel: String,
    val isSpecialLabel: Boolean,
    val fullLunarDate: String,
    val holidayBadge: HolidayBadge?
)

internal object CalendarLunarHelper {
    fun metaFor(date: LocalDate): CalendarDayMeta {
        val solar = Solar.fromYmd(date.year, date.monthValue, date.dayOfMonth)
        val lunar = solar.lunar
        val lunarFestival = lunar.festivals.firstOrNull()?.let(::compactFestivalName)
        val solarFestival = solar.festivals.firstOrNull()?.let(::compactFestivalName)
        val jieQi = lunar.jieQi.takeIf { it.isNotBlank() }
        val special = lunarFestival ?: solarFestival ?: jieQi
        val lunarLabel = special ?: if (lunar.day == 1) {
            "${lunar.monthInChinese}月"
        } else {
            lunar.dayInChinese
        }
        val holiday = HolidayUtil.getHoliday(date.year, date.monthValue, date.dayOfMonth)
        val badge = when {
            holiday == null -> null
            holiday.isWork -> HolidayBadge.WORK
            else -> HolidayBadge.REST
        }
        return CalendarDayMeta(
            lunarLabel = lunarLabel,
            isSpecialLabel = special != null,
            fullLunarDate = "农历${lunar.monthInChinese}月${lunar.dayInChinese}",
            holidayBadge = badge
        )
    }

    private fun compactFestivalName(name: String): String = when {
        name.contains("春节") -> "春节"
        name.contains("除夕") -> "除夕"
        name.contains("元宵") -> "元宵"
        name.contains("端午") -> "端午"
        name.contains("七夕") -> "七夕"
        name.contains("中秋") -> "中秋"
        name.contains("重阳") -> "重阳"
        name.contains("腊八") -> "腊八"
        name.contains("元旦") -> "元旦"
        name.contains("劳动") -> "劳动节"
        name.contains("国庆") -> "国庆"
        name.contains("清明") -> "清明"
        name.contains("儿童") -> "儿童节"
        name.contains("教师") -> "教师节"
        name.length <= 3 -> name
        else -> name.take(3)
    }
}
