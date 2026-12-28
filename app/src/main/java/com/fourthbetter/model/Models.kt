package com.fourthbetter.model

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One working shift. Start and end are absolute zoned instants, so an overnight
 * shift (22:00–06:00) is a single shift whose end falls on the next calendar day,
 * and durations across clock changes are real elapsed time.
 */
data class Shift(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val label: String? = null,
    val source: String = SOURCE_MANUAL,
    val location: String? = null,
) {
    init {
        require(end.isAfter(start)) { "Shift must end after it starts: $start – $end" }
    }

    /** The calendar day a shift belongs to is the day it starts. */
    val date: LocalDate get() = start.toLocalDate()
    val length: Duration get() = Duration.between(start, end)

    /** Same working times (label/source ignored) — used for change detection. */
    fun sameTimesAs(other: Shift) =
        start.toInstant() == other.start.toInstant() && end.toInstant() == other.end.toInstant()

    companion object {
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_FOURTH_SCREEN = "fourth-screen"

        /**
         * Builds a shift from wall-clock times as a rota shows them. If the end time is
         * not after the start time the shift crosses midnight and ends the next day.
         */
        fun of(
            date: LocalDate,
            startTime: LocalTime,
            endTime: LocalTime,
            zone: ZoneId,
            label: String? = null,
            source: String = SOURCE_MANUAL,
            location: String? = null,
        ): Shift {
            val start = ZonedDateTime.of(date, startTime, zone)
            val endDate = if (endTime.isAfter(startTime)) date else date.plusDays(1)
            return Shift(start, ZonedDateTime.of(endDate, endTime, zone), label, source, location)
        }
    }
}

/** The user's configurable daily routine. All values are editable in Settings. */
data class RoutineSettings(
    val targetSleep: Duration = Duration.ofHours(8),
    /** Wake-up until leaving home. This is the whole morning: there's no separate breakfast allowance. */
    val gettingReady: Duration = Duration.ofMinutes(90),
    /** The least morning needed to get ready (2026-12-26): when the night is short the morning gives way down to this before any sleep does. */
    val leastGettingReady: Duration = Duration.ofMinutes(45),
    val travelToWork: Duration = Duration.ofMinutes(35),
    val travelHome: Duration = Duration.ofMinutes(30),
    /** Be in bed by this time when the next shift would otherwise allow staying up later. */
    val latestBedtime: LocalTime = LocalTime.of(1, 0),
    /** Less free time than this between getting home and going to bed is flagged. */
    val minPersonalTime: Duration = Duration.ofMinutes(60),
    /** A sleep deficit larger than this is a severe conflict rather than a warning. */
    val severeDeficit: Duration = Duration.ofMinutes(60),
    /** Two shifts on the same day closer than this are one split working day, not a night's rest. */
    val splitShiftBreak: Duration = Duration.ofHours(4),
    /** Legal minimum daily rest between working days (UK Working Time Regulations: 11h). */
    val statutoryRest: Duration = Duration.ofHours(11),
) {
    /** How long before a shift starts you wake up. */
    val wakeBeforeShift: Duration get() = gettingReady + travelToWork
    /** Finish → start gap needed for the full sleep target plus the minimum personal time. */
    val minimumGapForTarget: Duration get() = travelHome + minPersonalTime + targetSleep + wakeBeforeShift
}

/**
 * A schedule read from a data source. It is authoritative for exactly [coveredDays]: those days
 * without shifts are days off. Every other day is left untouched.
 */
data class ScheduleSnapshot(
    val source: String,
    val coveredDays: Set<LocalDate>,
    val shifts: List<Shift>,
    val capturedAt: ZonedDateTime,
)
