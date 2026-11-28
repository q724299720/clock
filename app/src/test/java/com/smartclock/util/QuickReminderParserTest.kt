package com.smartclock.util

import com.smartclock.domain.model.AlarmType
import com.smartclock.domain.model.CalendarType
import com.smartclock.domain.model.ScheduleMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickReminderParserTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    // 2026-11-28 17:00 (Saturday)
    private val now = LocalDateTime.of(2026, 11, 28, 17, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `parses relative day once reminder`() {
        val parsed = QuickReminderParser.parse("明天19:30 订蛋糕", now, zone)
        assertNotNull(parsed)
        assertEquals(AlarmType.ONCE, parsed!!.alarm.type)
        assertEquals("订蛋糕", parsed.alarm.title)
        val dt = Instant.ofEpochMilli(parsed.alarm.triggerTime!!).atZone(zone).toLocalDateTime()
        assertEquals(LocalDateTime.of(2026, 11, 29, 19, 30), dt)
        assertTrue(parsed.summary.contains("明天 19:30"))
    }

    @Test
    fun `parses countdown durations including half hour`() {
        val p1 = QuickReminderParser.parse("30分钟后 关火", now, zone)
        assertNotNull(p1)
        assertEquals(AlarmType.COUNTDOWN, p1!!.alarm.type)
        assertEquals(1800, p1.alarm.durationSec)
        assertEquals("关火", p1.alarm.title)

        val p2 = QuickReminderParser.parse("半小时后 喝水", now, zone)
        assertNotNull(p2)
        assertEquals(1800, p2!!.alarm.durationSec)
        assertEquals("喝水", p2.alarm.title)
    }

    @Test
    fun `parses monthly, daily, weekly, workday, and lunar yearly reminders`() {
        val monthly = QuickReminderParser.parse("每月27号20:00 还平安白条", now, zone)!!
        assertEquals(AlarmType.MONTHLY, monthly.alarm.type)
        assertEquals(1 shl 27, monthly.alarm.repeatMonthDays)
        assertEquals("还平安白条", monthly.alarm.title)

        val daily = QuickReminderParser.parse("每天早上8点半 吃药", now, zone)!!
        assertEquals(AlarmType.WEEKLY, daily.alarm.type)
        assertEquals(0x7F, daily.alarm.repeatWeekdays)
        val dailyTime = Instant.ofEpochMilli(daily.alarm.triggerTime!!).atZone(zone).toLocalTime()
        assertEquals(8, dailyTime.hour)
        assertEquals(30, dailyTime.minute)

        val weekly = QuickReminderParser.parse("每周一三五 14:00 开会", now, zone)!!
        assertEquals(AlarmType.WEEKLY, weekly.alarm.type)
        assertEquals((1 shl 1) or (1 shl 3) or (1 shl 5), weekly.alarm.repeatWeekdays)

        val workday = QuickReminderParser.parse("工作日8:30 打卡", now, zone)!!
        assertEquals(ScheduleMode.WORKDAY_CN, workday.alarm.scheduleMode)

        val lunar = QuickReminderParser.parse("每年农历11月19日 15:00 生日提醒", now, zone)!!
        assertEquals(AlarmType.ANNIVERSARY, lunar.alarm.type)
        assertEquals(CalendarType.LUNAR, lunar.alarm.anniversaryCalendar)
        assertEquals("生日提醒", lunar.alarm.title)
    }

    @Test
    fun `returns null for text without recognizable time`() {
        assertNull(QuickReminderParser.parse("随便写点没有时间的字", now, zone))
    }
}
