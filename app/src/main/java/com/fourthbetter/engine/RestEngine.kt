package com.fourthbetter.engine

import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import java.time.Duration
import java.time.ZonedDateTime

enum class RestStatus {
    /** Full sleep target and at least the minimum personal time. */
    OK,
    /** Full sleep but little personal time, or sleep short by no more than the severe threshold. */
    WARNING,
    /** Sleep short by more than the severe threshold (or shifts overlap). */
    CONFLICT,
    /** A short same-day break inside a split shift — not a night's rest. */
    BREAK,
    /** No earlier shift is on record, so the rest before this shift is unknown. */
    NO_PREVIOUS,
}

/**
 * Everything between finishing one shift and starting the next, in time order:
 * finish → travel home → personal time → sleep → wake → get ready → leave → travel → start.
 * All times are on the absolute timeline, so DST changes inside the gap are accounted for.
 */
data class RestPlan(
    val previousShiftEnd: ZonedDateTime?,
    val arriveHome: ZonedDateTime?,
    /** Free time from getting home until bed. Zero when there isn't even room for full sleep. */
    val personalTime: Duration?,
    val bedtime: ZonedDateTime,
    val wakeUp: ZonedDateTime,
    val leaveHome: ZonedDateTime,
    val nextShiftStart: ZonedDateTime,
    /** Finish of previous shift → start of next shift. Null when there is no previous shift. */
    val totalGap: Duration?,
    /** Sleep actually possible: the target, or less if the gap is too short. */
    val sleep: Duration,
    /** Home → wake-up minus the sleep target: negative = sleep deficit. */
    val balance: Duration?,
    val status: RestStatus,
    val meetsStatutoryRest: Boolean?,
) {
    val deficit: Duration get() = balance?.takeIf { it.isNegative }?.negated() ?: Duration.ZERO
    val sleepShort: Boolean get() = deficit > Duration.ZERO
}

object RestEngine {

    /**
     * Works backwards from the next shift: start − travel = leave home, − getting ready = wake up,
     * − required sleep = bed. Whatever is left between getting home and bedtime is personal time.
     * If there isn't room for full sleep, personal time is zero and you go to bed as soon as you
     * get home.
     *
     * A later start doesn't mean staying up later: when that bedtime is past
     * [RoutineSettings.latestBedtime], bed moves back to it and wake-up moves with it, so sleep stays
     * at the target and the spare time becomes a longer morning before leaving home.
     */
    fun plan(previousShiftEnd: ZonedDateTime?, nextShiftStart: ZonedDateTime, s: RoutineSettings): RestPlan {
        val leaveHome = nextShiftStart.minus(s.travelToWork)
        val latestWake = leaveHome.minus(s.gettingReady)
        val fullSleepBed = latestWake.minus(s.targetSleep)

        if (previousShiftEnd == null) {
            val bed = earlierBedtime(fullSleepBed, null, s) ?: fullSleepBed
            return RestPlan(
                previousShiftEnd = null, arriveHome = null, personalTime = null,
                bedtime = bed, wakeUp = bed.plus(s.targetSleep), leaveHome = leaveHome,
                nextShiftStart = nextShiftStart, totalGap = null, sleep = s.targetSleep,
                balance = null, status = RestStatus.NO_PREVIOUS, meetsStatutoryRest = null,
            )
        }

        val gap = Duration.between(previousShiftEnd, nextShiftStart)
        val arriveHome = previousShiftEnd.plus(s.travelHome)
        val homeToWake = Duration.between(arriveHome, latestWake)
        val balance = homeToWake.minus(s.targetSleep)
        val fullSleep = !balance.isNegative

        val bedtime = when {
            fullSleep -> earlierBedtime(fullSleepBed, arriveHome, s) ?: fullSleepBed
            else -> arriveHome
        }
        val wakeUp = if (fullSleep) bedtime.plus(s.targetSleep) else latestWake
        val sleep = when {
            fullSleep -> s.targetSleep
            homeToWake.isNegative -> Duration.ZERO
            else -> homeToWake
        }
        val personal = if (fullSleep) Duration.between(arriveHome, bedtime) else Duration.ZERO

        val sameDay = previousShiftEnd.toLocalDate() == nextShiftStart.toLocalDate()
        val status = when {
            gap.isNegative -> RestStatus.CONFLICT // overlapping shifts
            sameDay && gap < s.splitShiftBreak -> RestStatus.BREAK
            fullSleep && personal >= s.minPersonalTime -> RestStatus.OK
            fullSleep -> RestStatus.WARNING
            balance.negated() <= s.severeDeficit -> RestStatus.WARNING
            else -> RestStatus.CONFLICT
        }

        return RestPlan(
            previousShiftEnd = previousShiftEnd, arriveHome = arriveHome, personalTime = personal,
            bedtime = bedtime, wakeUp = wakeUp, leaveHome = leaveHome,
            nextShiftStart = nextShiftStart, totalGap = gap, sleep = sleep, balance = balance,
            status = status,
            meetsStatutoryRest = if (status == RestStatus.BREAK) null else gap >= s.statutoryRest,
        )
    }

    /**
     * The latest-bedtime clock time in force for a night whose calculated bedtime is [bed], or null if
     * it doesn't apply. Only the same night counts, so an ordinary evening before an early start
     * (hours after that night's 01:00) is left alone, and it must still be ahead of you when you get
     * home, so sleeping after a night shift is left alone too.
     */
    private fun earlierBedtime(bed: ZonedDateTime, home: ZonedDateTime?, s: RoutineSettings): ZonedDateTime? {
        val onDay = bed.with(s.latestBedtime)
        val latest = if (onDay.isAfter(bed)) onDay.minusDays(1) else onDay
        if (Duration.between(latest, bed) >= SAME_NIGHT) return null
        if (home != null && home.isAfter(latest)) return null
        return latest.takeIf { it.isBefore(bed) }
    }

    private val SAME_NIGHT: Duration = Duration.ofHours(12)

    /** Rest plan before each shift, paired with the shift. [shifts] may be in any order. */
    fun planAll(shifts: List<Shift>, s: RoutineSettings): List<Pair<Shift, RestPlan>> {
        val sorted = shifts.sortedBy { it.start.toInstant() }
        return sorted.mapIndexed { i, shift ->
            shift to plan(sorted.getOrNull(i - 1)?.end, shift.start, s)
        }
    }
}

/** The worse of two statuses, for summarising a day with several shifts. */
fun RestStatus.severity(): Int = when (this) {
    RestStatus.CONFLICT -> 3
    RestStatus.WARNING -> 2
    RestStatus.OK -> 1
    RestStatus.NO_PREVIOUS, RestStatus.BREAK -> 0
}
