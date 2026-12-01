package com.fourthbetter.source

import com.fourthbetter.source.FourthScheduleParser.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class FourthScheduleParserTest {
    private val london = ZoneId.of("Europe/London")
    private val now = ZonedDateTime.of(2026, 9, 23, 9, 33, 0, 0, london)

    /** Text nodes exactly as read from the device's My Schedule screen on 2026-09-23. */
    private val deviceScreen = listOf(
        "", "MY SCHEDULE", "WED 23, SEPTEMBER 2026", "My Schedule",
        "S", "M", "T", "W", "T", "F", "S", "1MAR", "2", "3", "24", "25", "1APR",
        "All", "Open Shifts", "Unavailable", "", "NEXT",
        "THU24SEP",
        "Receptionist 12:30 pm  9:00 pm   Riverside Hotel London Receptionist  8h",
        "FRI25SEP",
        "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
        "SAT26SEP",
        "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
        "SUN27SEP",
        "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
        "", "Close My Schedule",
    )

    @Test fun parsesRealDeviceScreen() {
        val r = FourthScheduleParser.parse(deviceScreen, now) as Result.Parsed
        val s = r.snapshot
        assertEquals(4, r.cardCount)
        // today (no shift = off) through the last listed shift
        assertEquals((23..27).map { LocalDate.of(2026, 9, it) }.toSet(), s.coveredDays)

        val thu = s.shifts[0]
        assertEquals(LocalDate.of(2026, 9, 24), thu.date)
        assertEquals(LocalTime.of(12, 30), thu.start.toLocalTime())
        assertEquals(LocalTime.of(21, 0), thu.end.toLocalTime())
        assertEquals("Receptionist", thu.label)
        assertEquals("Riverside Hotel London", thu.location)

        val fri = s.shifts[1]
        assertEquals(LocalTime.of(14, 30), fri.start.toLocalTime())
        assertEquals(LocalTime.of(23, 0), fri.end.toLocalTime())
    }

    /** Captured on the device after tapping Mon 21 in the date strip (2026-09-23 21:51). */
    @Test fun selectedPastDayCoversOnlyThatDay() {
        val screen = listOf(
            "MY SCHEDULE", "All", "Open Shifts", "Unavailable", "",
            "MON21SEP", "Receptionist 8:00 am  4:30 pm  Riverside Hotel London Receptionist  8h",
            "NEXT", "THU24SEP", "Receptionist 12:30 pm  9:00 pm   Riverside Hotel London Receptionist  8h",
        )
        val s = (FourthScheduleParser.parse(screen, now) as Result.Parsed).snapshot
        assertEquals(2, s.shifts.size)
        val expected = setOf(LocalDate.of(2026, 9, 21)) + (23..24).map { LocalDate.of(2026, 9, it) }
        assertEquals(expected, s.coveredDays) // 22 Sep is NOT claimed as a day off
    }

    /** Captured on the device 2026-09-26 12:27: the first shift is today, so the badge reads TODAY. */
    @Test fun todayBadgeCountsAsUpcomingList() {
        val sat = ZonedDateTime.of(2026, 9, 26, 12, 27, 0, 0, london)
        val screen = listOf(
            "MY SCHEDULE", "All", "Open Shifts", "Unavailable", "", "TODAY",
            "SAT26SEP", "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
            "THU1OCT", "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
            "SUN4OCT", "Receptionist 2:30 pm  11:00 pm  Riverside Hotel London Receptionist  8h",
            "", "Close My Schedule",
        )
        val s = (FourthScheduleParser.parse(screen, sat) as Result.Parsed).snapshot
        assertEquals(3, s.shifts.size)
        assertEquals(LocalDate.of(2026, 10, 4), s.coveredDays.max())
        assertEquals(9, s.coveredDays.size) // 26 Sep … 4 Oct; 2–3 Oct have no card = OFF
    }

    /** The Feed, with Fourth's hidden side menu (which lists "My Schedule") — must not count as the schedule. */
    @Test fun feedWithMenuIsNotScheduleScreen() {
        val feed = listOf("Hi Ralph", "Feed", "Dashboard", "Employee Self Service", "My Schedule", "HR & Payroll", "Open menu", "Write a post...")
        assertEquals(false, FourthScheduleParser.isScheduleScreen(feed))
        assertEquals(Result.NotSchedule, FourthScheduleParser.parse(feed, now))
    }

    @Test fun otherFourthScreensAreIgnored() {
        assertEquals(Result.NotSchedule, FourthScheduleParser.parse(listOf("Feed", "Write a post...", "12:30 pm"), now))
    }

    @Test fun openShiftsOrUnavailableTabIsNotTrusted() {
        val openShiftsTab = listOf("MY SCHEDULE", "All", "Open Shifts", "Unavailable", "No Unavailabilities Found")
        assertTrue(FourthScheduleParser.parse(openShiftsTab, now) is Result.Unusable)
        val withoutNext = deviceScreen.filter { it != "NEXT" }
        assertTrue(FourthScheduleParser.parse(withoutNext, now) is Result.Unusable)
    }

    @Test fun overnightCardEndsNextDay() {
        val screen = listOf("MY SCHEDULE", "NEXT", "FRI25SEP", "Night Audit 10:00 pm  6:00 am  Hotel  8h")
        val shift = (FourthScheduleParser.parse(screen, now) as Result.Parsed).snapshot.shifts.single()
        assertEquals(LocalDate.of(2026, 9, 26), shift.end.toLocalDate())
        assertEquals(LocalTime.of(6, 0), shift.end.toLocalTime())
    }

    @Test fun twentyFourHourTimesAndNoonMidnight() {
        val screen = listOf("MY SCHEDULE", "NEXT", "FRI25SEP", "Bar 14:00  22:30", "SAT26SEP", "Bar 12:00 am  12:00 pm")
        val shifts = (FourthScheduleParser.parse(screen, now) as Result.Parsed).snapshot.shifts
        assertEquals(LocalTime.of(14, 0), shifts[0].start.toLocalTime())
        assertEquals(LocalTime.of(22, 30), shifts[0].end.toLocalTime())
        assertEquals(LocalTime.of(0, 0), shifts[1].start.toLocalTime())
        assertEquals(LocalTime.of(12, 0), shifts[1].end.toLocalTime())
    }

    @Test fun twoShiftsUnderOneDay() {
        val screen = listOf("MY SCHEDULE", "NEXT", "FRI25SEP", "Bar 7:00 am  11:00 am", "Bar 5:00 pm  9:00 pm")
        assertEquals(2, (FourthScheduleParser.parse(screen, now) as Result.Parsed).cardCount)
    }

    @Test fun yearRollsOverUsingWeekday() {
        val dec = ZonedDateTime.of(2026, 12, 30, 10, 0, 0, 0, london)
        // 2 January 2027 is a Saturday.
        assertEquals(LocalDate.of(2027, 1, 2), FourthScheduleParser.resolveDate("SAT", 2, "JAN", dec))
    }
}
