package com.fourthbetter.alarm

import com.fourthbetter.model.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WorkAlarmRuleTest {
    private val london = ZoneId.of("Europe/London")
    private fun shift(date: String, start: String, end: String) =
        Shift.of(LocalDate.parse(date), LocalTime.parse(start), LocalTime.parse(end), london)
    private fun alarm(start: String) = WorkAlarmRule.alarmFor(shift("2026-11-16", start, "23:00").start).toLocalTime()
    private fun t(s: String) = LocalTime.parse(s)
    private fun at(s: String) = ZonedDateTime.of(LocalDate.parse(s.substring(0, 10)), LocalTime.parse(s.substring(11)), london)

    @Test fun morningShift_ninetyMinutesBefore() {
        assertEquals(t("05:30"), alarm("07:00"))
        assertEquals(t("05:15"), alarm("06:45"))
        assertEquals(t("06:29"), alarm("07:59"))
    }

    @Test fun fromEight_twoHoursBefore() {
        assertEquals(t("06:00"), alarm("08:00"))
        assertEquals(t("08:00"), alarm("10:00"))
        assertEquals(t("09:00"), alarm("11:00"))
    }

    @Test fun laterStarts_neverAfterNine() {
        assertEquals(t("09:00"), alarm("11:30"))
        assertEquals(t("09:00"), alarm("12:00"))
        assertEquals(t("09:00"), alarm("14:30"))
    }

    @Test fun nextAlarm_skipsDaysOffAndPassedAlarms() {
        val shifts = listOf(
            shift("2026-11-16", "07:00", "15:30"),
            // 17th off
            shift("2026-11-18", "11:30", "20:00"),
        )
        val (s1, a1) = WorkAlarmRule.nextAlarm(shifts, at("2026-11-15T22:00"))!!
        assertEquals(shifts[0], s1)
        assertEquals(at("2026-11-16T05:30"), a1)

        // After Monday's alarm has rung, the next one is Wednesday's (Tuesday is a day off).
        val (s2, a2) = WorkAlarmRule.nextAlarm(shifts, at("2026-11-16T05:31"))!!
        assertEquals(shifts[1], s2)
        assertEquals(at("2026-11-18T09:00"), a2)

        assertNull(WorkAlarmRule.nextAlarm(shifts, at("2026-11-18T09:01")))
    }

    @Test fun splitShift_onlyTheFirstShiftOfTheDayGetsAnAlarm() {
        val shifts = listOf(shift("2026-11-16", "17:00", "21:00"), shift("2026-11-16", "07:00", "11:00"))
        assertEquals(at("2026-11-16T05:30"), WorkAlarmRule.nextAlarm(shifts, at("2026-11-15T22:00"))!!.second)
        assertNull(WorkAlarmRule.nextAlarm(shifts, at("2026-11-16T05:31")))
    }

    @Test fun clocksGoForward_alarmIsAtTheRealClockTime() {
        // 29 March 2026: 01:00 → 02:00. A 07:00 start still rings at 05:30 on the clock.
        val s = shift("2026-03-29", "07:00", "15:30")
        assertEquals(t("05:30"), WorkAlarmRule.alarmFor(s.start).toLocalTime())
    }
}
