package com.fourthbetter.ui

import com.fourthbetter.alarm.AlarmChoice
import org.junit.Assert.assertEquals
import org.junit.Test

class DialMathTest {
    @Test fun angle_clockwiseFromTwelve() {
        assertEquals(0f, DialMath.angle(0f, -10f), 0.01f)
        assertEquals(90f, DialMath.angle(10f, 0f), 0.01f)
        assertEquals(180f, DialMath.angle(0f, 10f), 0.01f)
        assertEquals(270f, DialMath.angle(-10f, 0f), 0.01f)
    }

    @Test fun hoursBefore_oneDegreeIsOneMinute_inFiveMinuteSteps() {
        assertEquals(120, DialMath.leadFromAngle(120f, 60, dragging = true))
        assertEquals(125, DialMath.leadFromAngle(123f, 120, dragging = true))
        assertEquals(DialMath.MIN_LEAD, DialMath.leadFromAngle(1f, 30, dragging = true))
        assertEquals(120f, DialMath.angleOf(AlarmChoice(true, 120)), 0.01f)
    }

    @Test fun hoursBefore_topIsAnEndStopWhileDragging() {
        assertEquals(360, DialMath.leadFromAngle(10f, 350, dragging = true)) // past 6h: stays at 6h
        assertEquals(DialMath.MIN_LEAD, DialMath.leadFromAngle(350f, 10, dragging = true)) // back past the start
        assertEquals(10, DialMath.leadFromAngle(10f, 300, dragging = false)) // a tap goes straight there
    }

    @Test fun setTime_twelveHourFace_keepsAmOrPm() {
        assertEquals(9 * 60, DialMath.timeFromAngle(270f, 8 * 60, dragging = false)) // 9 o'clock, morning
        assertEquals(21 * 60, DialMath.timeFromAngle(270f, 20 * 60, dragging = false)) // 9 o'clock, evening
        assertEquals(150f, DialMath.angleOf(AlarmChoice(false, 17 * 60)), 0.01f) // 17:00 sits at 5 o'clock
    }

    @Test fun setTime_overTwelveSwitchesHalfOfTheDay() {
        assertEquals(12 * 60 + 10, DialMath.timeFromAngle(5f, 11 * 60 + 50, dragging = true)) // 11:50 → 12:10
        assertEquals(10, DialMath.timeFromAngle(5f, 23 * 60 + 50, dragging = true)) // 23:50 → 00:10
        assertEquals(11 * 60 + 50, DialMath.timeFromAngle(355f, 12 * 60 + 10, dragging = true)) // 12:10 → 11:50
        assertEquals(23 * 60 + 50, DialMath.timeFromAngle(355f, 10, dragging = true)) // 00:10 → 23:50
    }

    @Test fun nudge_fiveMinutes() {
        assertEquals(AlarmChoice(true, 360), DialMath.nudge(AlarmChoice(true, 360), 5))
        assertEquals(AlarmChoice(true, DialMath.MIN_LEAD), DialMath.nudge(AlarmChoice(true, 5), -5))
        assertEquals(AlarmChoice(false, 0), DialMath.nudge(AlarmChoice(false, 23 * 60 + 55), 5))
        assertEquals(AlarmChoice(false, 23 * 60 + 55), DialMath.nudge(AlarmChoice(false, 0), -5))
        assertEquals("2h", AlarmChoice(true, 120).summary().removeSuffix(" before"))
        assertEquals("09:00", AlarmChoice(false, 540).summary())
    }
}
