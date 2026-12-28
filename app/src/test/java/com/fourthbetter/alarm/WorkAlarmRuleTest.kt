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
    private fun alarm(start: String, plan: AlarmPlan = AlarmPlan.DEFAULT) =
        WorkAlarmRule.alarmFor(shift("2026-12-02", start, "23:00").start, plan).toLocalTime()
    private fun t(s: String) = LocalTime.parse(s)
    private fun at(s: String) = ZonedDateTime.of(LocalDate.parse(s.substring(0, 10)), LocalTime.parse(s.substring(11)), london)

    @Test fun kinds_byStartTime() {
        assertEquals(ShiftKind.MORNING, ShiftKind.of(t("07:00")))
        assertEquals(ShiftKind.MORNING, ShiftKind.of(t("09:59")))
        assertEquals(ShiftKind.MIDDAY, ShiftKind.of(t("10:00")))
        assertEquals(ShiftKind.MIDDAY, ShiftKind.of(t("12:00")))
        assertEquals(ShiftKind.AFTERNOON, ShiftKind.of(t("13:00")))
        assertEquals(ShiftKind.AFTERNOON, ShiftKind.of(t("14:30")))
        assertEquals(ShiftKind.AFTERNOON, ShiftKind.of(t("22:00")))
    }

    /** The user's starting values, 2026-12-01: 7:00 → 2 hours before; 11:00 / 12:00 → 09:00; 14:00 / 14:30 → 10:00. */
    @Test fun defaults_theUsersExamples() {
        assertEquals(t("05:00"), alarm("07:00"))
        assertEquals(t("09:00"), alarm("11:00"))
        assertEquals(t("09:00"), alarm("12:00"))
        assertEquals(t("10:00"), alarm("14:00"))
        assertEquals(t("10:00"), alarm("14:30"))
    }

    @Test fun setTime_neverLaterThanAnHourBeforeTheShift() {
        assertEquals(t("09:00"), alarm("10:00")) // exactly an hour: fine
        val late = AlarmPlan.DEFAULT.with(ShiftKind.MIDDAY, AlarmChoice(beforeShift = false, minutes = 11 * 60 + 30))
        assertEquals(t("10:00"), alarm("11:00", late))
        assertEquals(t("11:00"), alarm("12:00", late))
    }

    @Test fun eachKindUsesItsOwnChoice() {
        val plan = AlarmPlan(
            morning = AlarmChoice(true, 90),
            midday = AlarmChoice(true, 150),
            afternoon = AlarmChoice(false, 8 * 60 + 45),
        )
        assertEquals(t("05:30"), alarm("07:00", plan))
        assertEquals(t("08:30"), alarm("11:00", plan))
        assertEquals(t("08:45"), alarm("14:30", plan))
    }

    @Test fun nextAlarm_skipsDaysOffAndPassedAlarms() {
        val shifts = listOf(
            shift("2026-12-02", "07:00", "15:30"),
            // 3rd off
            shift("2026-12-04", "11:30", "20:00"),
            shift("2026-12-05", "14:30", "23:00"),
        )
        val (s1, a1) = WorkAlarmRule.nextAlarm(shifts, at("2026-12-01T22:00"))!!
        assertEquals(shifts[0], s1)
        assertEquals(at("2026-12-02T05:00"), a1)

        // After Wednesday's alarm has rung, the next one is Friday's (Thursday is a day off).
        val (s2, a2) = WorkAlarmRule.nextAlarm(shifts, at("2026-12-02T05:01"))!!
        assertEquals(shifts[1], s2)
        assertEquals(at("2026-12-04T09:00"), a2)

        assertEquals(listOf(at("2026-12-04T09:00"), at("2026-12-05T10:00")), WorkAlarmRule.upcoming(shifts, at("2026-12-02T05:01")).map { it.second })
        assertNull(WorkAlarmRule.nextAlarm(shifts, at("2026-12-05T10:01")))
    }

    @Test fun splitShift_onlyTheFirstShiftOfTheDayGetsAnAlarm() {
        val shifts = listOf(shift("2026-12-02", "17:00", "21:00"), shift("2026-12-02", "07:00", "11:00"))
        assertEquals(at("2026-12-02T05:00"), WorkAlarmRule.nextAlarm(shifts, at("2026-12-01T22:00"))!!.second)
        assertNull(WorkAlarmRule.nextAlarm(shifts, at("2026-12-02T05:01")))
    }

    @Test fun clocksGoForward_alarmIsAtTheRealClockTime() {
        // 29 March 2026: 01:00 → 02:00. A 07:00 start still rings at 05:00 on the clock.
        val s = shift("2026-03-29", "07:00", "15:30")
        assertEquals(t("05:00"), WorkAlarmRule.alarmFor(s.start).toLocalTime())
    }
}
