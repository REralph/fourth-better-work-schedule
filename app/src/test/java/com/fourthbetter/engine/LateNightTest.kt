package com.fourthbetter.engine

import com.fourthbetter.data.LateNightStore
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class LateNightTest {
    private val london = ZoneId.of("Europe/London")
    private val s = RoutineSettings()
    private val sun = LocalDate.parse("2026-11-01")
    private val mon = sun.plusDays(1)
    private fun shift(d: LocalDate, start: String, end: String) = Shift.of(d, LocalTime.parse(start), LocalTime.parse(end), london)
    private fun at(d: LocalDate, t: String): ZonedDateTime = d.atTime(LocalTime.parse(t)).atZone(london)
    private fun hm(h: Long, m: Long = 0) = Duration.ofHours(h).plusMinutes(m)
    private fun RestPlan.times() = listOf(bedtime, wakeUp, leaveHome).joinToString(" ") { it.toLocalTime().toString() }

    private val late = shift(sun, "11:30", "20:00")
    // Leave 10:55, so normally up by 09:25; the latest bedtime makes it bed 01:00, up 09:00.
    private val midday = shift(mon, "11:30", "20:00")
    // Leave 07:25: bed 21:55, up 05:55.
    private val morning = shift(mon, "08:00", "16:30")

    private fun plan(next: Shift, up: ZonedDateTime?) = RestEngine.plan(late.end, next.start, s, up)

    @Test fun inBedOnTime_nothingMoves() {
        assertEquals("01:00 09:00 10:55", plan(midday, null).times())
        assertEquals("01:00 09:00 10:55", plan(midday, at(mon, "00:30")).times())
        assertFalse(plan(midday, at(mon, "00:30")).stayedUp)
        assertEquals("21:55 05:55 07:25", plan(morning, null).times()) // 1h30 morning
    }

    @Test fun upALittleLate_fullSleepAndTheMorningGivesWay() {
        val p = plan(midday, at(mon, "02:00"))
        assertEquals("02:00 10:00 10:55", p.times())
        assertEquals(s.targetSleep, p.sleep)
        assertEquals(hm(5, 30), p.personalTime) // 20:30 → 02:00
        assertTrue(p.stayedUp)
        assertFalse(p.sleepShort)
    }

    @Test fun upVeryLate_45MinutesAreKeptAndSleepGetsShorter() {
        val p = plan(midday, at(mon, "03:30"))
        assertEquals("03:30 10:10 10:55", p.times())
        assertEquals(hm(6, 40), p.sleep)
        assertEquals(hm(1, 20), p.deficit)
        assertEquals(RestStatus.CONFLICT, p.status)
    }

    @Test fun eachOpeningMovesItOn() {
        val beds = mapOf(LateNight.key(midday) to at(mon, "02:00").toInstant().toEpochMilli())
        val days = Planner.days(sun, 2, listOf(late, midday), setOf(sun, mon), s, beds)
        assertEquals("02:00 10:00 10:55", days[1].shifts.single().rest.times())
        assertEquals(midday, LateNight.shiftStayedUpFor(at(mon, "02:40"), listOf(late, midday), setOf(sun, mon), s, beds))
    }

    @Test fun shortNight_theMorningShrinksBeforeSleepDoes() {
        val p = RestEngine.plan(shift(sun, "13:30", "22:00").end, morning.start, s) // home 22:30, leave 07:25
        assertEquals("22:30 06:30 07:25", p.times())
        assertFalse(p.sleepShort)
        assertFalse(p.stayedUp)
        val tighter = RestEngine.plan(shift(sun, "15:00", "23:30").end, morning.start, s) // home 00:00
        assertEquals("00:00 06:40 07:25", tighter.times())
        assertEquals(hm(1, 20), tighter.deficit)
    }

    private fun opened(now: ZonedDateTime, next: Shift, beds: Map<Long, Long> = emptyMap(), covered: Set<LocalDate> = setOf(sun, mon)) =
        LateNight.shiftStayedUpFor(now, listOf(late, next), covered, s, beds)

    @Test fun openingBeforeBedtimeOrAfterWakingUp_changesNothing() {
        assertNull(opened(at(sun, "23:00"), midday))
        assertEquals(midday, opened(at(mon, "01:20"), midday))
        assertNull(opened(at(mon, "08:15"), midday)) // woke a bit early
        assertNull(opened(at(mon, "09:05"), midday)) // past the planned wake-up
        assertNull(opened(at(mon, "08:15"), midday, mapOf(LateNight.key(midday) to at(mon, "02:00").toInstant().toEpochMilli())))
    }

    @Test fun earlyPlannedBedtime_stillUpHoursLaterCounts() =
        assertEquals(morning, opened(at(mon, "01:55"), morning)) // planned 21:55, app first opened four hours later

    @Test fun nightBeforeADayOff_isLeftAlone() {
        val tue = shift(mon.plusDays(1), "11:30", "20:00")
        assertNull(opened(at(mon, "03:00"), tue, covered = setOf(sun, mon, mon.plusDays(1))))
    }

    @Test fun storedNightsReadBack() {
        val beds = mapOf(5L to 7L, 9L to 11L)
        assertEquals(beds, LateNightStore.decode(LateNightStore.encode(beds)))
        assertEquals(emptyMap<Long, Long>(), LateNightStore.decode(null))
        assertEquals(mapOf(1L to 2L), LateNightStore.decode("1=2,x=3,4"))
    }
}
