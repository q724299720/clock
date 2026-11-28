package com.smartclock.util

import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import com.smartclock.domain.model.CalendarType
import com.smartclock.domain.model.ScheduleMode
import com.smartclock.domain.model.defaultAlertPolicy
import com.smartclock.domain.model.defaultTimeAnchorMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedQuickReminder(
    val alarm: Alarm,
    val summary: String
)

object QuickReminderParser {
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
    private val MD_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
    private val HM_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

    private val COUNTDOWN_REGEX = Regex(
        """^(?:(\d+)\s*(?:小时|钟头|时))?\s*(?:(\d+)\s*(?:分钟|分))?\s*(?:(\d+)\s*秒)?\s*(?:后|之后)\s*(.*)$"""
    )
    private val HALF_HOUR_REGEX = Regex("""^半(?:个)?小时(?:后|之后)\s*(.*)$""")
    private val MONTHLY_REGEX = Regex("""^每月\s*(\d{1,2})\s*[号日](.*)$""")
    private val YEARLY_REGEX = Regex("""^每年\s*(农历|公历)?\s*(\d{1,2})\s*[月\-/]\s*(\d{1,2})\s*[号日]?(.*)$""")
    private val DAILY_REGEX = Regex("""^(?:每天|每日)(.*)$""")
    private val WORKDAY_REGEX = Regex("""^(?:法定工作日|工作日)(.*)$""")
    private val WEEKLY_REPEAT_REGEX = Regex("""^每(?:周|星期)([一二三四五六日天、,，\s]+)(.*)$""")
    private val SINGLE_WEEKDAY_REGEX = Regex("""^(下)?(?:周|星期)([一二三四五六日天])(.*)$""")
    private val FULL_DATE_REGEX = Regex("""^(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})[日号]?(.*)$""")
    private val MONTH_DAY_REGEX = Regex("""^(\d{1,2})[-/月](\d{1,2})[日号]?(.*)$""")
    private val RELATIVE_DAY_REGEX = Regex("""^(大后天|后天|明天|明早|明晚|今天|今晚|今早)(.*)$""")

    private val PERIOD_TIME_REGEX = Regex(
        """^\s*(凌晨|早上|早晨|上午|中午|下午|傍晚|晚上|今晚|明早|明晚)?\s*(\d{1,2})\s*(?:[:：点时]\s*(\d{1,2})?\s*分?|点半)\s*(.*)$"""
    )

    fun parse(
        input: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ParsedQuickReminder? {
        val raw = input.trim().replace("　", " ")
        if (raw.isEmpty()) return null

        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = nowZdt.toLocalDate()

        // 1. Half-hour countdown: "半小时后 喝水"
        HALF_HOUR_REGEX.matchEntire(raw)?.let { m ->
            val title = cleanTitle(m.groupValues[1], "倒计时")
            return buildCountdown(durationSec = 1800, title = title, nowMillis = nowMillis)
        }

        // 2. Relative duration countdown: "30分钟后 关火", "1小时20分后 开会"
        COUNTDOWN_REGEX.matchEntire(raw)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val sec = m.groupValues[3].toIntOrNull() ?: 0
            val totalSec = h * 3600 + min * 60 + sec
            if (totalSec > 0) {
                val title = cleanTitle(m.groupValues[4], "倒计时")
                return buildCountdown(durationSec = totalSec, title = title, nowMillis = nowMillis)
            }
        }

        // 3. Monthly: "每月27号20:00 还平安白条"
        MONTHLY_REGEX.matchEntire(raw)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            if (day !in 1..31) return null
            val (time, titleRest) = extractLeadingTime(m.groupValues[2], defaultTime = LocalTime.of(9, 0))
            val title = cleanTitle(titleRest, "每月提醒")
            val targetDate = today.withDayOfMonth(day.coerceAtMost(today.lengthOfMonth()))
            val triggerAt = targetDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
            val alarm = Alarm(
                userId = 0L,
                type = AlarmType.MONTHLY,
                title = title,
                triggerTime = triggerAt,
                repeatMonthDays = 1 shl day,
                startDate = today.atStartOfDay(zone).toInstant().toEpochMilli(),
                alertPolicy = defaultAlertPolicy(AlarmType.MONTHLY, null),
                timeAnchorMode = defaultTimeAnchorMode(AlarmType.MONTHLY)
            )
            return ParsedQuickReminder(
                alarm = alarm,
                summary = "每月 · 每月${day}日 ${time.format(HM_FMT)} · $title"
            )
        }

        // 4. Yearly / Anniversary: "每年农历11月19日 15:00 生日提醒"
        YEARLY_REGEX.matchEntire(raw)?.let { m ->
            val calWord = m.groupValues[1]
            val month = m.groupValues[2].toIntOrNull() ?: return null
            val day = m.groupValues[3].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            val (time, titleRest) = extractLeadingTime(m.groupValues[4], defaultTime = LocalTime.of(9, 0))
            val title = cleanTitle(titleRest, "纪念日")
            val isLunar = calWord == "农历"
            val safeDate = LocalDate.of(today.year, month, day.coerceAtMost(LocalDate.of(today.year, month, 1).lengthOfMonth()))
            val triggerAt = safeDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
            val alarm = Alarm(
                userId = 0L,
                type = AlarmType.ANNIVERSARY,
                title = title,
                triggerTime = triggerAt,
                anniversaryCalendar = if (isLunar) CalendarType.LUNAR else CalendarType.SOLAR,
                startDate = today.atStartOfDay(zone).toInstant().toEpochMilli(),
                alertPolicy = defaultAlertPolicy(AlarmType.ANNIVERSARY, null),
                timeAnchorMode = defaultTimeAnchorMode(AlarmType.ANNIVERSARY)
            )
            val prefix = if (isLunar) "农历" else "公历"
            return ParsedQuickReminder(
                alarm = alarm,
                summary = "每年 · $prefix${month}月${day}日 ${time.format(HM_FMT)} · $title"
            )
        }

        // 5. Workday: "工作日 8:30 打卡"
        WORKDAY_REGEX.matchEntire(raw)?.let { m ->
            val (time, titleRest) = extractLeadingTime(m.groupValues[1], defaultTime = LocalTime.of(9, 0))
            val title = cleanTitle(titleRest, "工作日提醒")
            val triggerAt = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
            val alarm = Alarm(
                userId = 0L,
                type = AlarmType.WEEKLY,
                title = title,
                triggerTime = triggerAt,
                repeatWeekdays = 0b0111110,
                scheduleMode = ScheduleMode.WORKDAY_CN,
                startDate = today.atStartOfDay(zone).toInstant().toEpochMilli(),
                alertPolicy = defaultAlertPolicy(AlarmType.WEEKLY, null),
                timeAnchorMode = defaultTimeAnchorMode(AlarmType.WEEKLY)
            )
            return ParsedQuickReminder(
                alarm = alarm,
                summary = "法定工作日 · ${time.format(HM_FMT)} · $title"
            )
        }

        // 6. Daily: "每天 7:30 起床"
        DAILY_REGEX.matchEntire(raw)?.let { m ->
            val (time, titleRest) = extractLeadingTime(m.groupValues[1], defaultTime = LocalTime.of(9, 0))
            val title = cleanTitle(titleRest, "每日提醒")
            val triggerAt = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
            val alarm = Alarm(
                userId = 0L,
                type = AlarmType.WEEKLY,
                title = title,
                triggerTime = triggerAt,
                repeatWeekdays = 0x7F,
                startDate = today.atStartOfDay(zone).toInstant().toEpochMilli(),
                alertPolicy = defaultAlertPolicy(AlarmType.WEEKLY, null),
                timeAnchorMode = defaultTimeAnchorMode(AlarmType.WEEKLY)
            )
            return ParsedQuickReminder(
                alarm = alarm,
                summary = "每天 · ${time.format(HM_FMT)} · $title"
            )
        }

        // 7. Weekly repeat: "每周一三五 14:00 开会"
        WEEKLY_REPEAT_REGEX.matchEntire(raw)?.let { m ->
            val bits = parseWeekdayBits(m.groupValues[1])
            if (bits != 0) {
                val (time, titleRest) = extractLeadingTime(m.groupValues[2], defaultTime = LocalTime.of(9, 0))
                val title = cleanTitle(titleRest, "每周提醒")
                val triggerAt = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
                val alarm = Alarm(
                    userId = 0L,
                    type = AlarmType.WEEKLY,
                    title = title,
                    triggerTime = triggerAt,
                    repeatWeekdays = bits,
                    startDate = today.atStartOfDay(zone).toInstant().toEpochMilli(),
                    alertPolicy = defaultAlertPolicy(AlarmType.WEEKLY, null),
                    timeAnchorMode = defaultTimeAnchorMode(AlarmType.WEEKLY)
                )
                return ParsedQuickReminder(
                    alarm = alarm,
                    summary = "每周 · ${TimeFormat.weekdaysText(bits)} ${time.format(HM_FMT)} · $title"
                )
            }
        }

        // 8. One-time with full date: "2026-12-26 19:30 订蛋糕"
        FULL_DATE_REGEX.matchEntire(raw)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: return null
            val (time, titleRest) = extractLeadingTime(m.groupValues[4], defaultTime = LocalTime.of(9, 0))
            return buildOnce(date, time, cleanTitle(titleRest, "提醒"), nowMillis, zone)
        }

        // 9. One-time with month-day: "12月26日 19:30 元旦订蛋糕"
        MONTH_DAY_REGEX.matchEntire(raw)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return null
            val d = m.groupValues[2].toIntOrNull() ?: return null
            if (mo !in 1..12 || d !in 1..31) return null
            val (time, titleRest) = extractLeadingTime(m.groupValues[3], defaultTime = LocalTime.of(9, 0))
            var date = runCatching { LocalDate.of(today.year, mo, d) }.getOrNull() ?: return null
            if (date.atTime(time).atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
                date = runCatching { LocalDate.of(today.year + 1, mo, d) }.getOrNull() ?: date.plusYears(1)
            }
            return buildOnce(date, time, cleanTitle(titleRest, "提醒"), nowMillis, zone)
        }

        // 10. One-time with single weekday: "周五 14:00 报销", "下周一 9点 开会"
        SINGLE_WEEKDAY_REGEX.matchEntire(raw)?.let { m ->
            val isNextWeek = m.groupValues[1] == "下"
            val dow = parseSingleDayOfWeek(m.groupValues[2].first()) ?: return null
            val (time, titleRest) = extractLeadingTime(m.groupValues[3], defaultTime = LocalTime.of(9, 0))
            val date = resolveWeekdayDate(today, dow, isNextWeek, time, nowMillis, zone)
            return buildOnce(date, time, cleanTitle(titleRest, "提醒"), nowMillis, zone)
        }

        // 11. Relative day: "明天19:30 订蛋糕", "明早8点 开会", "今晚21:00 跑步", "后天10:00 体检"
        RELATIVE_DAY_REGEX.matchEntire(raw)?.let { m ->
            val keyword = m.groupValues[1]
            val rest = m.groupValues[2]
            val dayOffset = when (keyword) {
                "今天", "今晚", "今早" -> 0L
                "明天", "明早", "明晚" -> 1L
                "后天" -> 2L
                "大后天" -> 3L
                else -> 0L
            }
            val impliedPeriod = when (keyword) {
                "今晚", "明晚" -> "晚上"
                "今早", "明早" -> "早上"
                else -> null
            }
            val defaultTime = when (keyword) {
                "今晚", "明晚" -> LocalTime.of(20, 0)
                "今早", "明早" -> LocalTime.of(8, 0)
                else -> LocalTime.of(9, 0)
            }
            val (time, titleRest) = extractLeadingTime(rest, defaultTime = defaultTime, impliedPeriod = impliedPeriod)
            var date = today.plusDays(dayOffset)
            if (dayOffset == 0L && date.atTime(time).atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
                date = date.plusDays(1)
            }
            return buildOnce(date, time, cleanTitle(titleRest, "提醒"), nowMillis, zone)
        }

        // 12. Time only: "19:30 订蛋糕", "晚上8点半 跑步"
        extractLeadingTimeStrict(raw)?.let { (time, titleRest) ->
            var date = today
            if (date.atTime(time).atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
                date = date.plusDays(1)
            }
            return buildOnce(date, time, cleanTitle(titleRest, "提醒"), nowMillis, zone)
        }

        return null
    }

    private fun buildCountdown(durationSec: Int, title: String, nowMillis: Long): ParsedQuickReminder {
        val alarm = Alarm(
            userId = 0L,
            type = AlarmType.COUNTDOWN,
            title = title,
            triggerTime = nowMillis + durationSec * 1000L,
            durationSec = durationSec,
            alertPolicy = defaultAlertPolicy(AlarmType.COUNTDOWN, null),
            timeAnchorMode = defaultTimeAnchorMode(AlarmType.COUNTDOWN)
        )
        val label = when {
            durationSec % 3600 == 0 -> "${durationSec / 3600} 小时"
            durationSec % 60 == 0 -> "${durationSec / 60} 分钟"
            else -> TimeFormat.duration(durationSec)
        }
        return ParsedQuickReminder(
            alarm = alarm,
            summary = "倒计时 · $label · $title"
        )
    }

    private fun buildOnce(
        date: LocalDate,
        time: LocalTime,
        title: String,
        nowMillis: Long,
        zone: ZoneId
    ): ParsedQuickReminder? {
        val triggerAt = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        if (triggerAt <= nowMillis) return null
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val dateText = when (date) {
            today -> "今天 ${time.format(HM_FMT)}"
            today.plusDays(1) -> "明天 ${time.format(HM_FMT)}"
            today.plusDays(2) -> "后天 ${time.format(HM_FMT)}"
            else -> if (date.year == today.year) {
                date.atTime(time).format(MD_TIME_FMT)
            } else {
                date.atTime(time).format(DATE_TIME_FMT)
            }
        }
        val alarm = Alarm(
            userId = 0L,
            type = AlarmType.ONCE,
            title = title,
            triggerTime = triggerAt,
            alertPolicy = defaultAlertPolicy(AlarmType.ONCE, null),
            timeAnchorMode = defaultTimeAnchorMode(AlarmType.ONCE)
        )
        return ParsedQuickReminder(
            alarm = alarm,
            summary = "单次 · $dateText · $title"
        )
    }

    private fun extractLeadingTime(
        text: String,
        defaultTime: LocalTime,
        impliedPeriod: String? = null
    ): Pair<LocalTime, String> {
        extractLeadingTimeStrict(text, impliedPeriod)?.let { return it }
        return defaultTime to text.trim()
    }

    private fun extractLeadingTimeStrict(
        text: String,
        impliedPeriod: String? = null
    ): Pair<LocalTime, String>? {
        val trimmed = text.trim()
        val match = PERIOD_TIME_REGEX.matchEntire(trimmed) ?: return null
        val period = match.groupValues[1].ifBlank { impliedPeriod.orEmpty() }
        val rawHour = match.groupValues[2].toIntOrNull() ?: return null
        val isHalf = trimmed.contains("${match.groupValues[2]}点半")
        val rawMinute = if (isHalf) 30 else (match.groupValues[3].toIntOrNull() ?: 0)
        if (rawHour !in 0..23 || rawMinute !in 0..59) return null
        val adjustedHour = when (period) {
            "下午", "傍晚", "晚上", "今晚", "明晚" -> if (rawHour in 1..11) rawHour + 12 else rawHour
            "中午" -> if (rawHour in 1..10) rawHour + 12 else rawHour
            "凌晨" -> if (rawHour == 12) 0 else rawHour
            else -> rawHour
        }
        if (adjustedHour !in 0..23) return null
        return LocalTime.of(adjustedHour, rawMinute) to match.groupValues[4].trim()
    }

    private fun parseWeekdayBits(chars: String): Int {
        var bits = 0
        chars.forEach { ch ->
            val bit = when (ch) {
                '日', '天' -> 0
                '一' -> 1
                '二' -> 2
                '三' -> 3
                '四' -> 4
                '五' -> 5
                '六' -> 6
                else -> -1
            }
            if (bit >= 0) bits = bits or (1 shl bit)
        }
        return bits
    }

    private fun parseSingleDayOfWeek(ch: Char): DayOfWeek? = when (ch) {
        '一' -> DayOfWeek.MONDAY
        '二' -> DayOfWeek.TUESDAY
        '三' -> DayOfWeek.WEDNESDAY
        '四' -> DayOfWeek.THURSDAY
        '五' -> DayOfWeek.FRIDAY
        '六' -> DayOfWeek.SATURDAY
        '日', '天' -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun resolveWeekdayDate(
        today: LocalDate,
        target: DayOfWeek,
        isNextWeek: Boolean,
        time: LocalTime,
        nowMillis: Long,
        zone: ZoneId
    ): LocalDate {
        if (isNextWeek) {
            val thisMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val nextMonday = thisMonday.plusWeeks(1)
            return nextMonday.plusDays((target.value - 1).toLong())
        }
        var diff = target.value - today.dayOfWeek.value
        if (diff < 0) diff += 7
        var candidate = today.plusDays(diff.toLong())
        if (candidate.atTime(time).atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
            candidate = candidate.plusWeeks(1)
        }
        return candidate
    }

    private fun cleanTitle(raw: String, fallback: String): String =
        raw.trim().trimStart('，', ',', '、', '-', '—', ':').trim().ifBlank { fallback }
}
