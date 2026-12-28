package com.fourthbetter.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LightFlowTest {
    private val d16 = LocalDate.of(2026, 11, 16)
    private val d17 = d16.plusDays(1)
    private val d18 = d16.plusDays(2)
    private val d19 = d16.plusDays(3)
    private val h = 1000 // schedule height: the light starts 200 px down

    // Work days: day box, then its After Work box (index 0 = 16th, 1 = after work, 2 = 17th, 3 = after work, 4 = 18th).
    private val workDays = listOf(0 to d16, 2 to d17, 4 to d18)

    @Test fun boxAtTheTop_isFullyLit() {
        val f = LightFlowCalc.compute(workDays, listOf(0 to 0, 1 to 60, 2 to 400), h)!!
        assertEquals(LightFlow(d16), f)
    }

    @Test fun nextBoxStillLow_noLightYet() {
        val f = LightFlowCalc.compute(workDays, listOf(0 to -100, 1 to -40, 2 to 201), h)!!
        assertEquals(d16, f.from)
        assertNull(f.to)
    }

    @Test fun nextBoxComingUp_lightFlowsAcross() {
        val f = LightFlowCalc.compute(workDays, listOf(0 to -240, 1 to -180, 2 to 100), h)!!
        assertEquals(d16, f.from)
        assertEquals(d17, f.to)
        assertEquals(0.5f, f.progress, 0.001f)
        assertEquals(d17, f.main) // half way: the calendar already shows the new day's month
    }

    @Test fun nextBoxReachesTheTop_fullyArrived() {
        val f = LightFlowCalc.compute(workDays, listOf(1 to -340, 2 to 0, 3 to 60, 4 to 400), h)!!
        assertEquals(LightFlow(d17), f)
    }

    @Test fun currentDayScrolledOffTheTop_stillFlowsFromIt() {
        // The 16th's box is above the screen; only its After Work and the 17th are visible.
        val f = LightFlowCalc.compute(workDays, listOf(1 to -200, 2 to 40), h)!!
        assertEquals(d16, f.from)
        assertEquals(d17, f.to)
        assertEquals(0.8f, f.progress, 0.001f)
    }

    @Test fun daysOffCloseTogether_flowOneAfterAnother_withoutJumps() {
        // Days off: just day boxes, 100 px apart (inside the 200 px start), so each flow takes those 100 px.
        val off = listOf(0 to d16, 1 to d17, 2 to d18, 3 to d19)
        fun at(scroll: Int) = LightFlowCalc.compute(off, (0..3).map { it to it * 100 - scroll }, h)!!
        assertEquals(LightFlow(d16), at(0))
        assertEquals(LightFlow(d16, d17, 0.5f), at(50))
        assertEquals(0.99f, at(99).progress, 0.001f)
        assertEquals(LightFlow(d17), at(100)) // arrives, and the next flow starts from zero
        assertEquals(LightFlow(d17, d18, 0.25f), at(125))
    }

    @Test fun beforeTheFirstDay_lightsTheFirstDay() {
        // A Before Work box at the top, the first day box below it.
        val f = LightFlowCalc.compute(listOf(1 to d16, 3 to d17), listOf(0 to 0, 1 to 300), h)!!
        assertEquals(LightFlow(d16), f)
    }

    @Test fun lastDay_staysLit() {
        val f = LightFlowCalc.compute(workDays, listOf(3 to -60, 4 to 0), h)!!
        assertEquals(LightFlow(d18), f)
    }

    // Today is only red neon (2026-12-13): no white near it while the light is on it, fading in as the light moves on.
    @Test fun noWhiteWhileTheLightIsOnToday() {
        assertEquals(0f, LightFlow(d16).whiteStrength(today = d16), 0.001f)
        assertEquals(1f, LightFlow(d17).whiteStrength(today = d16), 0.001f)
        assertEquals(0.25f, LightFlow(d16, d17, 0.25f).whiteStrength(today = d16), 0.001f) // leaving today
        assertEquals(0.25f, LightFlow(d15(), d16, 0.75f).whiteStrength(today = d16), 0.001f) // arriving at today
        assertEquals(1f, LightFlow(d17, d18, 0.5f).whiteStrength(today = d16), 0.001f)
    }

    private fun d15() = d16.minusDays(1)
}
