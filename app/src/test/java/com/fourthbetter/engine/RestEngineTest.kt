package com.fourthbetter.engine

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

class RestEngineTest {
    private val london = ZoneId.of("Europe/London")
    /** A fixed 1h morning that never shrinks, so these tests are about the arithmetic; the 1h30 → 45m morning is in [LateNightTest]. */
    private val defaults = RoutineSettings(gettingReady = Duration.ofHours(1), leastGettingReady = Duration.ofHours(1))

    private fun shift(date: String, start: String, end: String) =
        Shift.of(LocalDate.parse(date), LocalTime.parse(start), LocalTime.parse(end), london)

    private fun mins(m: Long) = Duration.ofMinutes(m)
    private fun hm(h: Long, m: Long = 0) = Duration.ofHours(h).plusMinutes(m)
    private fun t(s: String) = LocalTime.parse(s)

    @Test fun defaults() {
        assertEquals(mins(90), RoutineSettings().gettingReady)
        assertEquals(mins(45), RoutineSettings().leastGettingReady)
        assertEquals(mins(35), defaults.travelToWork)
        assertEquals(hm(1), defaults.gettingReady)
        assertEquals(hm(8), defaults.targetSleep)
        assertEquals(mins(30), defaults.travelHome)
        assertEquals(t("01:00"), defaults.latestBedtime)
        assertEquals(hm(1, 35), defaults.wakeBeforeShift)
        // 30m home + 1h personal + 8h sleep + 1h35 before shift
        assertEquals(hm(11, 5), defaults.minimumGapForTarget)
    }

    /** Finish 20:00, next shift 08:00 with the default settings: every step backwards from the start. */
    @Test fun worksBackwardsFromTheNextShift() {
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "08:00", "16:30").start, defaults)
        assertEquals(t("07:25"), p.leaveHome.toLocalTime()) // 08:00 − 35m travel
        assertEquals(t("06:25"), p.wakeUp.toLocalTime()) // − 1h getting ready
        assertEquals(t("22:25"), p.bedtime.toLocalTime()) // − 8h sleep
        assertEquals(t("20:30"), p.arriveHome!!.toLocalTime()) // 20:00 + 30m travel home
        assertEquals(hm(1, 55), p.personalTime) // home → bed
        assertEquals(hm(8), p.sleep)
        assertFalse(p.sleepShort)
    }

    /** The times in the original spec's example come out of 1h travel each way and 7h sleep. */
    @Test fun changingSettingsMovesEveryTime() {
        val s = defaults.copy(travelToWork = hm(1), travelHome = hm(1), targetSleep = hm(7))
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "08:00", "16:30").start, s)
        assertEquals(t("07:00"), p.leaveHome.toLocalTime())
        assertEquals(t("06:00"), p.wakeUp.toLocalTime())
        assertEquals(t("23:00"), p.bedtime.toLocalTime())
        assertEquals(t("21:00"), p.arriveHome!!.toLocalTime())
        assertEquals(hm(2), p.personalTime)
    }

    /** Bed would be 04:25, so it moves back to 01:00 and the spare hours become a longer morning. */
    @Test fun lateThenLate_bedAtTheLatestBedtime() {
        val p = RestEngine.plan(shift("2026-09-24", "14:00", "22:30").end, shift("2026-09-25", "14:00", "22:30").start, defaults)
        assertEquals(t("23:00"), p.arriveHome!!.toLocalTime())
        assertEquals(t("01:00"), p.bedtime.toLocalTime())
        assertEquals(t("09:00"), p.wakeUp.toLocalTime())
        assertEquals(t("13:25"), p.leaveHome.toLocalTime())
        assertEquals(hm(2), p.personalTime)
        assertEquals(hm(8), p.sleep)
        assertEquals(RestStatus.OK, p.status)
    }

    @Test fun lateBedtimeOnlyJustPastTheLimit_stillMovesBack() {
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "11:30", "20:00").start, defaults)
        assertEquals(t("10:55"), p.leaveHome.toLocalTime())
        assertEquals(t("01:00"), p.bedtime.toLocalTime()) // would be 01:55
        assertEquals(t("09:00"), p.wakeUp.toLocalTime()) // would be 09:55
        assertEquals(hm(4, 30), p.personalTime)
        assertEquals(hm(8), p.sleep)
    }

    @Test fun bedtimeAlreadyAtTheLimit_isUnchanged() {
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "10:35", "19:00").start, defaults)
        assertEquals(t("01:00"), p.bedtime.toLocalTime())
        assertEquals(t("09:00"), p.wakeUp.toLocalTime())
    }

    @Test fun earlyStart_bedtimeStaysBeforeTheLimit() {
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "08:00", "16:30").start, defaults)
        assertEquals(t("22:25"), p.bedtime.toLocalTime())
        assertEquals(t("06:25"), p.wakeUp.toLocalTime())
    }

    @Test fun latestBedtimeIsAdjustable() {
        val s = defaults.copy(latestBedtime = t("23:00"))
        val p = RestEngine.plan(shift("2026-11-01", "11:30", "20:00").end, shift("2026-11-02", "11:30", "20:00").start, s)
        assertEquals(LocalDate.parse("2026-11-01"), p.bedtime.toLocalDate())
        assertEquals(t("23:00"), p.bedtime.toLocalTime())
        assertEquals(t("07:00"), p.wakeUp.toLocalTime())
        assertEquals(hm(2, 30), p.personalTime)
    }

    @Test fun dayOffThenLateStart_appliesToTheNightBeforeTheShift() {
        val p = RestEngine.plan(shift("2026-11-03", "11:30", "20:00").end, shift("2026-11-05", "14:30", "23:00").start, defaults)
        assertEquals(LocalDate.parse("2026-11-05"), p.bedtime.toLocalDate())
        assertEquals(t("01:00"), p.bedtime.toLocalTime())
        assertEquals(t("09:00"), p.wakeUp.toLocalTime())
    }

    /** That day's 01:00 falls in the gap, but bed the evening before an early start isn't "too late". */
    @Test fun dayOffThenEarlyStart_isNotPulledBackToTheNightBefore() {
        val p = RestEngine.plan(shift("2026-11-03", "11:30", "20:00").end, shift("2026-11-05", "07:00", "15:30").start, defaults)
        assertEquals(LocalDate.parse("2026-11-04"), p.bedtime.toLocalDate())
        assertEquals(t("21:25"), p.bedtime.toLocalTime())
        assertEquals(t("05:25"), p.wakeUp.toLocalTime())
    }

    @Test fun shortRest_ignoresTheLatestBedtime() {
        val p = RestEngine.plan(shift("2026-11-01", "15:00", "23:30").end, shift("2026-11-02", "07:00", "15:30").start, defaults)
        assertTrue(p.sleepShort)
        assertEquals(t("00:00"), p.bedtime.toLocalTime()) // straight to bed
        assertEquals(t("05:25"), p.wakeUp.toLocalTime())
    }

    @Test fun noPreviousShift_stillUsesTheLatestBedtime() {
        val p = RestEngine.plan(null, shift("2026-11-05", "14:30", "23:00").start, defaults)
        assertEquals(t("01:00"), p.bedtime.toLocalTime())
        assertEquals(t("09:00"), p.wakeUp.toLocalTime())
    }

    @Test fun lateThenEarly_sleepShortNoPersonalTime() {
        val p = RestEngine.plan(shift("2026-09-24", "14:00", "22:30").end, shift("2026-09-25", "06:00", "14:30").start, defaults)
        assertEquals(t("23:00"), p.arriveHome!!.toLocalTime())
        assertEquals(t("23:00"), p.bedtime.toLocalTime()) // straight to bed
        assertEquals(t("04:25"), p.wakeUp.toLocalTime())
        assertEquals(t("05:25"), p.leaveHome.toLocalTime())
        assertEquals(Duration.ZERO, p.personalTime)
        assertEquals(hm(5, 25), p.sleep)
        assertEquals(hm(2, 35), p.deficit)
        assertTrue(p.sleepShort)
        assertEquals(hm(7, 30), p.totalGap)
        assertEquals(RestStatus.CONFLICT, p.status)
        assertEquals(false, p.meetsStatutoryRest)
    }

    @Test fun fullSleepButLittlePersonalTime_isWarningNotSleepShort() {
        val end = shift("2026-09-24", "12:00", "20:00").end
        val tight = RestEngine.plan(end, end.plus(hm(10, 35)), defaults) // 30m personal
        assertEquals(mins(30), tight.personalTime)
        assertEquals(hm(8), tight.sleep)
        assertFalse(tight.sleepShort)
        assertEquals(RestStatus.WARNING, tight.status)

        val enough = RestEngine.plan(end, end.plus(hm(11, 5)), defaults) // exactly 1h
        assertEquals(hm(1), enough.personalTime)
        assertEquals(RestStatus.OK, enough.status)
    }

    @Test fun exactlyEnoughTime_isNotSleepShort() {
        val end = shift("2026-09-24", "12:00", "20:00").end
        val p = RestEngine.plan(end, end.plus(hm(10, 5)), defaults) // 30m + 8h + 1h35
        assertEquals(hm(8), p.sleep)
        assertEquals(Duration.ZERO, p.personalTime)
        assertFalse(p.sleepShort)
    }

    @Test fun smallSleepDeficit_isWarning_largeIsConflict() {
        val end = shift("2026-09-24", "12:00", "20:00").end
        val warn = RestEngine.plan(end, end.plus(hm(9, 25)), defaults)
        assertEquals(mins(40), warn.deficit)
        assertEquals(hm(7, 20), warn.sleep)
        assertEquals(RestStatus.WARNING, warn.status)

        val conflict = RestEngine.plan(end, end.plus(hm(9, 4)), defaults)
        assertEquals(mins(61), conflict.deficit)
        assertEquals(RestStatus.CONFLICT, conflict.status)
    }

    @Test fun overnightShift_isOneShiftEndingNextDay() {
        val night = shift("2026-09-24", "22:00", "06:00")
        assertEquals(LocalDate.parse("2026-09-24"), night.date)
        assertEquals(LocalDate.parse("2026-09-25"), night.end.toLocalDate())
        assertEquals(hm(8), night.length)
    }

    @Test fun nightShiftFollowedByNightShift() {
        val a = shift("2026-09-24", "22:00", "06:00")
        val b = shift("2026-09-25", "22:00", "06:00")
        val p = RestEngine.plan(a.end, b.start, defaults)
        assertEquals(hm(16), p.totalGap)
        assertEquals(t("06:30"), p.arriveHome!!.toLocalTime())
        assertEquals(t("12:25"), p.bedtime.toLocalTime())
        assertEquals(t("20:25"), p.wakeUp.toLocalTime())
        assertEquals(hm(5, 55), p.personalTime)
        assertEquals(RestStatus.OK, p.status)
    }

    @Test fun dayOffBetweenShifts_isCalculatedAcrossTheWholeGap() {
        val all = listOf(shift("2026-09-24", "14:00", "22:30"), shift("2026-09-26", "06:00", "14:30"))
        val plans = RestEngine.planAll(all, defaults)
        assertEquals(RestStatus.NO_PREVIOUS, plans[0].second.status)
        val p = plans[1].second
        assertEquals(hm(31, 30), p.totalGap)
        assertEquals(RestStatus.OK, p.status)
        assertEquals(t("04:25"), p.wakeUp.toLocalTime())
        assertEquals(t("20:25"), p.bedtime.toLocalTime())
        assertEquals(LocalDate.parse("2026-09-25"), p.bedtime.toLocalDate())
    }

    @Test fun planAll_sortsInput() {
        val a = shift("2026-09-24", "06:00", "14:30")
        val b = shift("2026-09-25", "06:00", "14:30")
        val plans = RestEngine.planAll(listOf(b, a), defaults)
        assertEquals(a, plans[0].first)
        assertEquals(a.end, plans[1].second.previousShiftEnd)
    }

    @Test fun splitShiftSameDay_isBreakNotSleep() {
        val p = RestEngine.plan(shift("2026-09-24", "07:00", "11:00").end, shift("2026-09-24", "13:00", "17:00").start, defaults)
        assertEquals(RestStatus.BREAK, p.status)
        assertNull(p.meetsStatutoryRest)
    }

    @Test fun overlappingShifts_areConflict() {
        val p = RestEngine.plan(shift("2026-09-24", "14:00", "22:30").end, shift("2026-09-24", "22:00", "23:00").start, defaults)
        assertEquals(RestStatus.CONFLICT, p.status)
        assertEquals(Duration.ZERO, p.sleep)
    }

    @Test fun clocksGoForward_loseAnHour() {
        // UK clocks go forward 01:00 -> 02:00 on 29 March 2026.
        val p = RestEngine.plan(shift("2026-03-28", "14:00", "22:30").end, shift("2026-03-29", "10:00", "18:00").start, defaults)
        assertEquals(hm(10, 30), p.totalGap) // wall clock says 11h30
        assertEquals(t("08:25"), p.wakeUp.toLocalTime())
        assertEquals(hm(8), p.sleep)
        assertEquals(mins(25), p.personalTime)
        assertEquals(RestStatus.WARNING, p.status)
    }

    @Test fun clocksGoBack_gainAnHour() {
        // UK clocks go back 02:00 -> 01:00 on 25 October 2026.
        val p = RestEngine.plan(shift("2026-10-24", "14:00", "22:30").end, shift("2026-10-25", "10:00", "18:00").start, defaults)
        assertEquals(hm(12, 30), p.totalGap)
        assertEquals(t("01:00"), p.bedtime.toLocalTime()) // calculated bed was 01:25 BST
        assertEquals(hm(2), p.personalTime)
        assertEquals(RestStatus.OK, p.status)
    }

    @Test fun overnightShiftAcrossDstChange_hasRealLength() {
        assertEquals(hm(9), shift("2026-10-24", "22:00", "06:00").length)
    }

    @Test fun crossesMonthAndYear() {
        val prev = shift("2026-12-31", "16:00", "00:30")
        val next = shift("2027-01-01", "14:00", "22:30")
        assertEquals(LocalDate.parse("2027-01-01"), prev.end.toLocalDate())
        val p = RestEngine.plan(prev.end, next.start, defaults)
        assertEquals(hm(13, 30), p.totalGap)
        // Home at exactly 01:00, the latest bedtime: straight to bed, with the rest of the time free in the morning.
        assertEquals(Duration.ZERO, p.personalTime)
        assertEquals(t("09:00"), p.wakeUp.toLocalTime())
        assertEquals(RestStatus.WARNING, p.status)
    }

    @Test fun settingsChangeRecalculates() {
        val prev = shift("2026-09-24", "14:00", "22:30").end
        val next = shift("2026-09-25", "09:00", "17:00").start // 10h30 gap
        assertEquals(RestStatus.WARNING, RestEngine.plan(prev, next, defaults).status) // only 25m personal
        assertEquals(RestStatus.OK, RestEngine.plan(prev, next, defaults.copy(minPersonalTime = Duration.ZERO)).status)
        val slowerHome = RestEngine.plan(prev, next, defaults.copy(travelHome = mins(60)))
        assertEquals(mins(5), slowerHome.deficit)
    }

    @Test fun statutoryRestFlag() {
        val p = RestEngine.plan(shift("2026-09-24", "06:00", "14:30").end, shift("2026-09-25", "01:00", "09:00").start, defaults)
        assertFalse(p.meetsStatutoryRest!!) // 10h30m < 11h
    }
}
