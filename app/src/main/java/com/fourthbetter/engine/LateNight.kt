package com.fourthbetter.engine

import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Staying up later than planned (2026-12-26). Opening the app after the planned bedtime means you're still up, so that moment becomes
 * the bedtime and the rest of the night is worked out again from it ([RestEngine.plan]'s `stillUpAt`). Each later opening moves it on.
 *
 * Opening the app after having slept must not count. That is taken to be so when the planned wake-up has passed, or when the app
 * hasn't been opened for [ASLEEP_GAP] and less than [WOKE_EARLY] of the planned night is left.
 */
object LateNight {
    val ASLEEP_GAP: Duration = Duration.ofHours(4)
    val WOKE_EARLY: Duration = Duration.ofHours(3)

    /** The shift this night is before, if opening the app at [now] means you're up past its bedtime; null if nothing is to be moved. */
    fun shiftStayedUpFor(
        now: ZonedDateTime, shifts: List<Shift>, covered: Set<LocalDate>, s: RoutineSettings, lateBeds: Map<Long, Long>,
    ): Shift? {
        val today = now.toLocalDate()
        val next = Planner.days(today.minusDays(1), 4, shifts, covered, s).flatMap { it.shifts }
            .firstOrNull { it.shift.start.isAfter(now) } ?: return null
        val planned = next.rest
        if (planned.status == RestStatus.BREAK) return null
        if (!now.isAfter(planned.bedtime) || !now.isBefore(planned.wakeUp)) return null
        val nowMs = now.toInstant().toEpochMilli()
        val lastUp = lateBeds[key(next.shift)] ?: planned.bedtime.toInstant().toEpochMilli()
        val slept = nowMs - lastUp >= ASLEEP_GAP.toMillis() && Duration.between(now, planned.wakeUp) < WOKE_EARLY
        return next.shift.takeIf { !slept }
    }

    /** What a late bedtime is kept under: the start of the shift it's before. */
    fun key(shift: Shift): Long = shift.start.toInstant().toEpochMilli()
}
