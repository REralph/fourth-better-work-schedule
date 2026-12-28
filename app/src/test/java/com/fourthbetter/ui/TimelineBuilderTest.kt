package com.fourthbetter.ui

import com.fourthbetter.engine.Planner
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TimelineBuilderTest {
    private val london = ZoneId.of("Europe/London")
    private val settings = RoutineSettings(gettingReady = java.time.Duration.ofHours(1), leastGettingReady = java.time.Duration.ofHours(1))
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalTime.parse(s)
    private fun shift(date: String, start: String, end: String) = Shift.of(d(date), t(start), t(end), london)

    private fun build(shifts: List<Shift>, covered: Set<LocalDate>, from: String, count: Int, today: String) =
        TimelineBuilder.build(Planner.days(d(from), count, shifts, covered, settings), emptyList(), settings, d(today))

    private fun shape(items: List<TimelineItem>) = items.map {
        when (it) {
            is TimelineItem.Day -> "day ${it.day.date.dayOfMonth}"
            is TimelineItem.AfterWork -> "after ${it.date.dayOfMonth}"
            is TimelineItem.BeforeWork -> "before ${it.into.shift.date.dayOfMonth}"
        }
    }

    private fun days(from: String, count: Int) = (0 until count).map { d(from).plusDays(it.toLong()) }.toSet()

    @Test fun consecutiveWorkingDays_oneAfterWorkBetweenShiftSquares() {
        val a = shift("2026-11-02", "11:30", "20:00")
        val b = shift("2026-11-03", "08:00", "16:30")
        val items = build(listOf(a, b), days("2026-11-02", 2), "2026-11-02", 2, "2026-11-03")
        assertEquals(listOf("day 2", "after 2", "day 3", "after 3"), shape(items))

        val after = items[1] as TimelineItem.AfterWork
        assertEquals(a.end, after.finish)
        assertEquals(0, after.daysOff)
        assertEquals(t("22:25"), after.into!!.rest.bedtime.toLocalTime())
    }

    @Test fun dayOff_afterWorkStillCalculatesBackFromTheNextShift() {
        val a = shift("2026-11-02", "11:30", "20:00")
        val b = shift("2026-11-04", "08:00", "16:30")
        val items = build(listOf(a, b), days("2026-11-02", 3), "2026-11-02", 3, "2026-11-03")
        assertEquals(listOf("day 2", "after 2", "day 3", "before 4", "day 4", "after 4"), shape(items))

        val after = items[1] as TimelineItem.AfterWork
        assertEquals(1, after.daysOff)
        val bed = after.into!!.rest.bedtime
        assertEquals(d("2026-11-03"), bed.toLocalDate()) // the night before the shift, not the night after work
        assertEquals(t("22:25"), bed.toLocalTime())
    }

    /** Three days off: only the last one says when to go to bed, from the same plan as the After Work box. Gone once that shift's day has passed. */
    @Test fun lastDayOff_saysWhenToGoToBedForWork() {
        val a = shift("2026-11-02", "11:30", "20:00")
        val b = shift("2026-11-06", "08:00", "16:30")
        val items = build(listOf(a, b), days("2026-11-02", 5), "2026-11-02", 5, "2026-11-03")
        assertEquals(listOf("day 2", "after 2", "day 3", "day 4", "day 5", "before 6", "day 6", "after 6"), shape(items))
        assertEquals((items[1] as TimelineItem.AfterWork).into, (items[5] as TimelineItem.BeforeWork).into)
        assertTrue(build(listOf(a, b), days("2026-11-02", 5), "2026-11-02", 5, "2026-11-07").none { it is TimelineItem.BeforeWork })
    }

    @Test fun dayLabel_startsWithTheWeekday() = assertEquals("THU 24 DEC", d("2026-12-24").dayMonth())

    @Test fun overnightShift_finishesTheNextDayAndCountsNoDayOff() {
        val a = shift("2026-11-02", "22:00", "06:00")
        val b = shift("2026-11-03", "22:00", "06:00")
        val items = build(listOf(a, b), days("2026-11-02", 2), "2026-11-02", 2, "2026-11-03")
        val after = items[1] as TimelineItem.AfterWork
        assertEquals(d("2026-11-03"), after.finish.toLocalDate())
        assertEquals(t("06:00"), after.finish.toLocalTime())
        assertEquals(0, after.daysOff)
        assertEquals(t("12:25"), after.into!!.rest.bedtime.toLocalTime())
    }

    @Test fun lastKnownShift_showsTheFinishOnly() {
        val items = build(listOf(shift("2026-11-02", "11:30", "20:00")), days("2026-11-02", 1), "2026-11-02", 2, "2026-11-03")
        val after = items[1] as TimelineItem.AfterWork
        assertNull(after.into)
        assertNull(after.nextShift)
    }

    /** A day in the gap was never captured, so it might hide a shift: nothing is claimed about the rest. */
    @Test fun unknownGap_isNotCalculated_butAnUpcomingShiftStillGetsItsMorning() {
        val a = shift("2026-11-02", "11:30", "20:00")
        val b = shift("2026-11-05", "08:00", "16:30")
        val covered = setOf(d("2026-11-02"), d("2026-11-05"))
        val items = build(listOf(a, b), covered, "2026-11-02", 4, "2026-11-04")
        assertEquals(listOf("day 2", "after 2", "day 3", "day 4", "before 5", "day 5", "after 5"), shape(items))

        val after = items[1] as TimelineItem.AfterWork
        assertNull(after.into)
        assertNotNull(after.nextShift)
        val before = items[4] as TimelineItem.BeforeWork
        assertEquals(t("06:25"), before.into.rest.wakeUp.toLocalTime())
        assertEquals(t("07:25"), before.into.rest.leaveHome.toLocalTime())
    }

    @Test fun upcomingShiftWithNoEarlierShiftKnown_getsItsMorningSquare() {
        val items = build(listOf(shift("2026-11-02", "11:30", "20:00")), days("2026-11-02", 1), "2026-11-02", 1, "2026-11-02")
        assertEquals(listOf("before 2", "day 2", "after 2"), shape(items))
    }

    @Test fun earliestShiftInHistory_getsNoBeforeWorkSquare() {
        val items = build(listOf(shift("2026-11-02", "11:30", "20:00")), days("2026-11-02", 1), "2026-11-02", 1, "2026-11-10")
        assertTrue(items.none { it is TimelineItem.BeforeWork })
    }

    @Test fun splitShift_onlyOneAfterWorkAfterTheLastShiftOfTheDay() {
        val a = shift("2026-11-02", "07:00", "11:00")
        val b = shift("2026-11-02", "17:00", "21:00")
        val items = build(listOf(a, b), days("2026-11-02", 1), "2026-11-02", 1, "2026-11-03")
        assertEquals(listOf("day 2", "after 2"), shape(items))
        assertEquals(b.end, (items[1] as TimelineItem.AfterWork).finish)
    }

    /**
     * The real rota on 2026-10-31: a day off, then an early start under 36 hours after the last
     * finish. The old layout added that shift's Sleep box twice, and the duplicate list key crashed
     * the app whenever the schedule was shown.
     */
    @Test fun dayOffBeforeAnEarlyStart_everyItemKeyIsUnique() {
        val shifts = listOf(
            shift("2026-11-03", "11:30", "20:00"),
            shift("2026-11-05", "07:00", "15:30"),
            shift("2026-11-06", "07:00", "15:30"),
        )
        val items = build(shifts, days("2026-11-03", 4), "2026-11-03", 4, "2026-11-03")
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test fun everyItemKeyIsUnique_acrossAMixedRota() {
        val shifts = listOf(
            shift("2026-11-02", "07:00", "11:00"), shift("2026-11-02", "17:00", "21:00"), // split
            shift("2026-11-03", "22:00", "06:00"), // overnight
            shift("2026-11-04", "22:00", "06:00"),
            shift("2026-11-07", "06:00", "14:00"), // after days off
        )
        val items = build(shifts, days("2026-11-02", 6), "2026-11-02", 10, "2026-11-02")
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test fun earlierStart_onlyWhenGoingBackwardsFromTheDayBefore() {
        val m = mapOf(
            d("2026-12-01") to t("14:30"),
            d("2026-12-02") to t("11:00"), // earlier than 14:30 -> "!"
            d("2026-12-03") to t("11:00"), // same time -> nothing
            d("2026-12-04") to t("14:00"), // later -> nothing
            // 5th: day off
            d("2026-12-06") to t("07:00"), // earlier than the 4th, but a day off between -> nothing
            d("2026-12-07") to t("06:59"), // a minute earlier -> "!"
        )
        assertEquals(setOf(d("2026-12-02"), d("2026-12-07")), TimelineBuilder.earlierStarts(m))
    }

    @Test fun earlierStart_carriedOnTheDayBoxes() {
        val shifts = listOf(shift("2026-11-02", "14:30", "23:00"), shift("2026-11-03", "07:00", "15:30"), shift("2026-11-04", "12:00", "20:00"))
        val items = build(shifts, days("2026-11-02", 3), "2026-11-02", 3, "2026-11-01")
        val marks = items.filterIsInstance<TimelineItem.Day>().associate { it.day.date.dayOfMonth to it.earlierStart }
        assertEquals(mapOf(2 to false, 3 to true, 4 to false), marks)
    }
}
