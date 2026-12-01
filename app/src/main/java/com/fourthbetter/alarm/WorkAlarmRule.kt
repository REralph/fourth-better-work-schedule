package com.fourthbetter.alarm

import com.fourthbetter.model.Shift
import com.fourthbetter.source.WorkApp
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * When the work alarm rings for a shift (user's rule, 2026-11-15):
 *  - shifts starting before 08:00: 1h 30m before the start;
 *  - shifts starting at 08:00 or later: 2 hours before, but never later than 09:00.
 */
object WorkAlarmRule {
    val EARLY_SHIFT_BEFORE: LocalTime = LocalTime.of(8, 0)
    val EARLY_LEAD: Duration = Duration.ofMinutes(90)
    val LATER_LEAD: Duration = Duration.ofHours(2)
    val LATEST_ALARM: LocalTime = LocalTime.of(9, 0)

    /**
     * Whether the alarm should be set at all: the switch is on AND a work app has been chosen (the alarm follows that app's schedule — without one there is
     * no rota to follow, so a new user who has not connected anything is not woken by a leftover).
     */
    fun isActive(switchedOn: Boolean, workApp: WorkApp?): Boolean = switchedOn && workApp != null

    fun alarmFor(start: ZonedDateTime): ZonedDateTime {
        if (start.toLocalTime() < EARLY_SHIFT_BEFORE) return start.minus(EARLY_LEAD)
        val twoHoursBefore = start.minus(LATER_LEAD)
        val latest = start.with(LATEST_ALARM)
        return if (twoHoursBefore.isAfter(latest)) latest else twoHoursBefore
    }

    /**
     * The next alarm still ahead of [now]: one per working day, for that day's first shift. Days off
     * have no shift, so they get no alarm.
     */
    fun nextAlarm(shifts: List<Shift>, now: ZonedDateTime): Pair<Shift, ZonedDateTime>? =
        shifts.groupBy { it.date }
            .mapNotNull { (_, day) -> day.minByOrNull { it.start.toInstant() } }
            .map { it to alarmFor(it.start) }
            .filter { (_, at) -> at.isAfter(now) }
            .minByOrNull { (_, at) -> at.toInstant() }
}
