package com.fourthbetter.ui

import com.fourthbetter.model.Shift
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val time = DateTimeFormatter.ofPattern("HH:mm")
private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)
private val stamp = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK)
private val dayTime = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.UK)

fun fmtTime(z: ZonedDateTime): String = z.format(time)
fun fmtDayTime(z: ZonedDateTime): String = z.format(dayTime)
fun fmtDay(d: LocalDate): String = d.format(day)
fun fmtLongDay(d: LocalDate): String = d.format(longDay)

/** "14:00–22:30", with "(+1)" when the shift ends on the next day. */
fun fmtRange(s: Shift): String =
    "${fmtTime(s.start)}–${fmtTime(s.end)}" + if (s.end.toLocalDate() != s.start.toLocalDate()) " (+1)" else ""

fun fmtRange(startUtc: Long, endUtc: Long, zone: String): String {
    val z = ZoneId.of(zone)
    val s = Instant.ofEpochMilli(startUtc).atZone(z)
    val e = Instant.ofEpochMilli(endUtc).atZone(z)
    return "${fmtTime(s)}–${fmtTime(e)}" + if (e.toLocalDate() != s.toLocalDate()) " (+1)" else ""
}

/** "8h 15m", "40m", "8h"; negative values get a minus sign. */
fun fmtDur(d: Duration): String {
    val total = abs(d.toMinutes())
    val h = total / 60
    val m = total % 60
    val s = when {
        h == 0L -> "${m}m"
        m == 0L -> "${h}h"
        else -> "${h}h ${m}m"
    }
    return if (d.isNegative) "−$s" else s
}

fun fmtStamp(epochMs: Long): String = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(stamp)

fun fmtAgo(epochMs: Long, now: ZonedDateTime): String {
    val mins = Duration.between(Instant.ofEpochMilli(epochMs), now.toInstant()).toMinutes()
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 24 * 60 -> "${mins / 60}h ${mins % 60}m ago"
        else -> "${mins / (24 * 60)} days ago"
    }
}
