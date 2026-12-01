package com.fourthbetter.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DaySnapTest {
    private val inf = Float.POSITIVE_INFINITY
    private val minFling = 1000f

    @Test fun slowRelease_settlesOnTheNearerDay() {
        assertEquals(-120f, DaySnap.pick(0f, above = -120f, below = 400f, minFlingVelocity = minFling))
        assertEquals(90f, DaySnap.pick(0f, above = -300f, below = 90f, minFlingVelocity = minFling))
    }

    @Test fun stillMovingFast_keepsGoingTheSameWay() {
        assertEquals(400f, DaySnap.pick(2500f, above = -20f, below = 400f, minFlingVelocity = minFling))
        assertEquals(-300f, DaySnap.pick(-2500f, above = -300f, below = 10f, minFlingVelocity = minFling))
    }

    @Test fun boxAlreadyAtTheTop_staysPut() {
        assertEquals(0f, DaySnap.pick(0f, above = 0f, below = 0f, minFlingVelocity = minFling))
    }

    @Test fun onlyOneSideKnown_usesIt() {
        assertEquals(250f, DaySnap.pick(0f, above = -inf, below = 250f, minFlingVelocity = minFling))
        assertEquals(-80f, DaySnap.pick(0f, above = -80f, below = inf, minFlingVelocity = minFling))
        assertEquals(0f, DaySnap.pick(0f, above = -inf, below = inf, minFlingVelocity = minFling))
    }
}
