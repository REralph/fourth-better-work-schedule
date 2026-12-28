package com.fourthbetter.engine

import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import java.time.Instant
import java.time.LocalDate

data class ShiftPlan(
    val shift: Shift,
    val rest: RestPlan,
)

data class DayPlan(
    val date: LocalDate,
    /** A trusted snapshot has confirmed what this day holds. */
    val known: Boolean,
    val shifts: List<ShiftPlan>,
) {
    val isOff: Boolean get() = known && shifts.isEmpty()
    val worst: RestStatus? get() = shifts.map { it.rest.status }.maxByOrNull { it.severity() }
}

object Planner {

    /**
     * Builds per-day plans. The rest before a shift is only calculated from an earlier shift when
     * every day in between is known — otherwise an uncaptured day could hide a shift and the
     * result would look better than reality, so the plan is marked NO_PREVIOUS instead.
     */
    fun days(
        from: LocalDate,
        count: Int,
        allShifts: List<Shift>,
        coveredDays: Set<LocalDate>,
        settings: RoutineSettings,
        /** Nights you stayed up past the plan ([LateNight]): start of the next shift → when you were last up (epoch ms). */
        lateBeds: Map<Long, Long> = emptyMap(),
    ): List<DayPlan> {
        val sorted = allShifts.sortedBy { it.start.toInstant() }
        val datesWithShifts = sorted.map { it.date }.toSet()
        fun isKnown(d: LocalDate) = d in coveredDays || d in datesWithShifts

        val plans = sorted.mapIndexed { i, shift ->
            val prev = sorted.getOrNull(i - 1)
            val gapKnown = prev != null && generateSequence(prev.date.plusDays(1)) { it.plusDays(1) }
                .takeWhile { it < shift.date }
                .all { isKnown(it) }
            val stillUpAt = lateBeds[LateNight.key(shift)]?.let { Instant.ofEpochMilli(it).atZone(shift.start.zone) }
            ShiftPlan(shift, RestEngine.plan(if (gapKnown) prev!!.end else null, shift.start, settings, stillUpAt))
        }.groupBy { it.shift.date }

        return (0 until count).map { i ->
            val d = from.plusDays(i.toLong())
            DayPlan(d, isKnown(d), plans[d].orEmpty())
        }
    }
}
