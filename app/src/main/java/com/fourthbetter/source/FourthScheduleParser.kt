package com.fourthbetter.source

import com.fourthbetter.model.ScheduleSnapshot
import com.fourthbetter.model.Shift
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Parses the text of Fourth's "My Schedule" screen (com.fourth.marketplace 6.2.x), as exposed
 * through the accessibility tree. Verified format on the device (2026-09-23):
 *
 *   "MY SCHEDULE", "WED 23, SEPTEMBER 2026", … "All", "Open Shifts", "Unavailable", "NEXT",
 *   "THU24SEP",
 *   "Receptionist 12:30 pm  9:00 pm   Riverside Hotel London Receptionist  8h",
 *   "FRI25SEP", …
 *
 * The "All" list shows upcoming shifts only, from today onwards; days off have no card.
 * Tapping a past date in the strip adds that one day's card above the NEXT badge.
 * The "NEXT" badge only appears on that list, so it is required before anything is trusted —
 * otherwise the Open Shifts tab (shifts you could pick up) could be mistaken for your own.
 */
object FourthScheduleParser {

    sealed interface Result {
        /** Not Fourth's schedule screen at all (feed, menu, messages…). Nothing is stored. */
        data object NotSchedule : Result
        /** The schedule screen, but not a list we can trust (other tab, still loading, empty). */
        data class Unusable(val reason: String) : Result
        data class Parsed(val snapshot: ScheduleSnapshot, val cardCount: Int) : Result
    }

    private val dayHeader = Regex(
        "^(MON|TUE|WED|THU|FRI|SAT|SUN)\\s*(\\d{1,2})\\s*(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)$",
        RegexOption.IGNORE_CASE,
    )
    private val time = Regex("(\\d{1,2})[:.](\\d{2})\\s*([ap])?\\.?\\s*m?\\.?(?![a-z])", RegexOption.IGNORE_CASE)
    private val durationOnly = Regex("^\\d+h(\\s*\\d+m)?$", RegexOption.IGNORE_CASE)
    /** Fourth draws its icons with a private-use icon font; those glyphs separate the card's fields. */
    private val iconGlyphs = Regex("[\\uE000-\\uF8FF]")

    /**
     * Case-sensitive on purpose: Fourth's side menu (present, hidden, on every screen) has an item
     * "My Schedule", while only the schedule screen itself has the "MY SCHEDULE" header and the
     * "Close My Schedule" button. (Verified on the device, 2026-09-26.)
     */
    fun isScheduleScreen(texts: List<String>) = texts.any { val t = it.trim(); t == "MY SCHEDULE" || t == "Close My Schedule" }

    /** The first upcoming shift is badged "NEXT" — or "TODAY" when it is today (seen 2026-09-26). */
    private val upcomingBadges = setOf("NEXT", "TODAY", "TOMORROW", "NOW")

    fun parse(texts: List<String>, now: ZonedDateTime): Result {
        if (!isScheduleScreen(texts)) return Result.NotSchedule
        val nextIndex = texts.indexOfFirst { it.trim() in upcomingBadges }
        if (nextIndex < 0) {
            return Result.Unusable("No NEXT/TODAY badge — not the \"All\" tab, still loading, or no upcoming shifts")
        }

        // Cards above the badge are a single past day the user selected in the date strip;
        // cards below it are the complete list of upcoming shifts from today onwards.
        val shifts = mutableListOf<Shift>()
        val singleDays = mutableSetOf<LocalDate>()
        var currentDate: LocalDate? = null
        for ((i, raw) in texts.withIndex()) {
            val t = raw.trim()
            val header = dayHeader.matchEntire(t)
            if (header != null) {
                currentDate = resolveDate(header.groupValues[1], header.groupValues[2].toInt(), header.groupValues[3], now)
                if (i < nextIndex) currentDate?.let { singleDays += it }
                continue
            }
            val date = currentDate ?: continue
            parseCard(t, date, now)?.let { shifts += it }
        }

        if (shifts.isEmpty()) return Result.Unusable("Schedule screen had no readable shift cards")

        val today = now.toLocalDate()
        val upcoming = shifts.filter { it.date !in singleDays }
        val covered = singleDays.toMutableSet()
        if (upcoming.isNotEmpty()) {
            generateSequence(today) { it.plusDays(1) }.takeWhile { it <= upcoming.maxOf { s -> s.date } }.forEach { covered += it }
        }
        return Result.Parsed(
            ScheduleSnapshot(
                source = Shift.SOURCE_FOURTH_SCREEN,
                coveredDays = covered,
                shifts = shifts,
                capturedAt = now,
            ),
            cardCount = shifts.size,
        )
    }

    private fun parseCard(text: String, date: LocalDate, now: ZonedDateTime): Shift? {
        val times = time.findAll(text).toList()
        if (times.size < 2) return null
        val start = toLocalTime(times[0]) ?: return null
        val end = toLocalTime(times[1]) ?: return null

        val role = text.substring(0, times[0].range.first).replace(iconGlyphs, " ").trim().ifBlank { null }
        val location = text.substring(times[1].range.last + 1)
            .split(iconGlyphs)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !durationOnly.matches(it) }

        return Shift.of(date, start, end, now.zone, label = role, source = Shift.SOURCE_FOURTH_SCREEN, location = location)
    }

    private fun toLocalTime(m: MatchResult): LocalTime? {
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        when (m.groupValues[3].lowercase()) {
            "a" -> if (h == 12) h = 0
            "p" -> if (h != 12) h += 12
        }
        if (h !in 0..23 || min !in 0..59) return null
        return LocalTime.of(h, min)
    }

    /** Headers carry no year; pick the year whose weekday matches, nearest to today. */
    internal fun resolveDate(dow: String, day: Int, mon: String, now: ZonedDateTime): LocalDate? {
        val month = Month.entries.firstOrNull { it.name.startsWith(mon.uppercase()) } ?: return null
        val weekday = DayOfWeek.entries.firstOrNull { it.name.startsWith(dow.uppercase()) }
        val today = now.toLocalDate()
        val candidates = (today.year - 1..today.year + 1).mapNotNull { y ->
            runCatching { LocalDate.of(y, month, day) }.getOrNull()
        }
        val matching = candidates.filter { weekday == null || it.dayOfWeek == weekday }.ifEmpty { candidates }
        return matching.minByOrNull { abs(ChronoUnit.DAYS.between(today, it)) }
    }
}
