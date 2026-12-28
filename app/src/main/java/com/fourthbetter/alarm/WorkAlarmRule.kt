package com.fourthbetter.alarm

import com.fourthbetter.model.Shift
import com.fourthbetter.source.WorkApp
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * The three kinds of shift, by when they start (the user's rota, 2026-12-01): morning shifts start about 07:00,
 * midday shifts about 11:00–12:00, afternoon / evening shifts about 14:00–14:30. Each kind has its own alarm.
 */
enum class ShiftKind(val title: String, val emoji: String, val startsFrom: LocalTime) {
    MORNING("Morning", "🌅", LocalTime.MIDNIGHT),
    MIDDAY("Midday", "☀️", LocalTime.of(10, 0)),
    AFTERNOON("Afternoon", "🌇", LocalTime.of(13, 0));

    /** "Morning alarm" — what the ringing screen says. */
    val alarmName: String get() = "$title alarm"

    val startsText: String
        get() = when (this) {
            MORNING -> "Shifts starting before 10:00"
            MIDDAY -> "Shifts starting 10:00–12:59"
            AFTERNOON -> "Shifts starting 13:00 or later"
        }

    companion object {
        fun of(start: LocalTime): ShiftKind = entries.last { start >= it.startsFrom }
    }
}

/**
 * One kind's alarm: either [minutes] before the shift starts ([beforeShift]), or at a set clock time, [minutes] after midnight.
 */
data class AlarmChoice(val beforeShift: Boolean, val minutes: Int) {
    val time: LocalTime get() = LocalTime.of((minutes / 60) % 24, minutes % 60)
}

/** The auto alarm's settings: one [AlarmChoice] per [ShiftKind]. */
data class AlarmPlan(val morning: AlarmChoice, val midday: AlarmChoice, val afternoon: AlarmChoice) {
    operator fun get(kind: ShiftKind): AlarmChoice = when (kind) {
        ShiftKind.MORNING -> morning
        ShiftKind.MIDDAY -> midday
        ShiftKind.AFTERNOON -> afternoon
    }

    fun with(kind: ShiftKind, choice: AlarmChoice): AlarmPlan = when (kind) {
        ShiftKind.MORNING -> copy(morning = choice)
        ShiftKind.MIDDAY -> copy(midday = choice)
        ShiftKind.AFTERNOON -> copy(afternoon = choice)
    }

    companion object {
        /**
         * The user's starting values (2026-12-01, "for now, I can always adjust it"): morning shifts 2 hours before the start
         * (07:00 → 05:00), midday shifts at 09:00, afternoon / evening shifts at 10:00.
         */
        val DEFAULT = AlarmPlan(
            morning = AlarmChoice(beforeShift = true, minutes = 120),
            midday = AlarmChoice(beforeShift = false, minutes = 9 * 60),
            afternoon = AlarmChoice(beforeShift = false, minutes = 10 * 60),
        )
    }
}

/** When the work alarm rings for a shift: the [AlarmPlan] choice for the shift's kind. */
object WorkAlarmRule {
    /** A set clock time never rings later than this long before the shift (a 09:00 alarm for an 08:30 start would be useless). */
    const val SET_TIME_LATEST_BEFORE_MIN = 60

    /**
     * Whether the alarm should be set at all: the switch is on AND a work app has been chosen (the alarm follows that app's schedule — without one there is
     * no rota to follow, so a new user who has not connected anything is not woken by a leftover).
     */
    fun isActive(switchedOn: Boolean, workApp: WorkApp?): Boolean = switchedOn && workApp != null

    fun alarmFor(start: ZonedDateTime, plan: AlarmPlan = AlarmPlan.DEFAULT): ZonedDateTime {
        val choice = plan[ShiftKind.of(start.toLocalTime())]
        if (choice.beforeShift) return start.minusMinutes(choice.minutes.toLong())
        val set = start.with(choice.time)
        val latest = start.minusMinutes(SET_TIME_LATEST_BEFORE_MIN.toLong())
        return if (set.isAfter(latest)) latest else set
    }

    /**
     * The alarms still ahead of [now], soonest first: one per working day, for that day's first shift. Days off have no
     * shift, so they get no alarm.
     */
    fun upcoming(shifts: List<Shift>, now: ZonedDateTime, plan: AlarmPlan = AlarmPlan.DEFAULT): List<Pair<Shift, ZonedDateTime>> =
        shifts.groupBy { it.date }
            .mapNotNull { (_, day) -> day.minByOrNull { it.start.toInstant() } }
            .map { it to alarmFor(it.start, plan) }
            .filter { (_, at) -> at.isAfter(now) }
            .sortedBy { (_, at) -> at.toInstant() }

    /** The next alarm still ahead of [now] (see [upcoming]). */
    fun nextAlarm(shifts: List<Shift>, now: ZonedDateTime, plan: AlarmPlan = AlarmPlan.DEFAULT): Pair<Shift, ZonedDateTime>? =
        upcoming(shifts, now, plan).firstOrNull()
}
