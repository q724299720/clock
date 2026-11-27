package com.smartclock.util

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

fun tomorrowReminderAt(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(now).atZone(zone).plusDays(1)
        .truncatedTo(ChronoUnit.MINUTES).toInstant().toEpochMilli()

fun isTomorrowReminder(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    at > now && Instant.ofEpochMilli(at).atZone(zone).toLocalDate() ==
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
