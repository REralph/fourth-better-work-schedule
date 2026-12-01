package com.fourthbetter.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class DayBarsTest {
    private val h = 1000f

    @Test fun dayOnScreen_barsSpanItsBoxAndAfterWork() {
        // Day box (index 4) at 100 px, 120 tall; its After Work (5) at 236, 500 tall.
        val visible = listOf(Triple(3, -50, 120), Triple(4, 100, 120), Triple(5, 236, 500), Triple(6, 752, 120))
        assertEquals(100f to 736f, DayBars.span(4..5, visible, h))
    }

    @Test fun partlyScrolledOff_isCutAtTheTop() {
        val visible = listOf(Triple(5, -300, 500), Triple(6, 216, 120))
        assertEquals(0f to 200f, DayBars.span(4..5, visible, h))
    }

    @Test fun offScreen_comesInFromThatEdge() {
        val visible = listOf(Triple(5, 0, 500), Triple(6, 516, 120))
        assertEquals(0f to 0f, DayBars.span(2..3, visible, h))
        assertEquals(h to h, DayBars.span(9..9, visible, h))
    }

    @Test fun flowing_bottomRunsAheadThenTopFollows() {
        val from = 0f to 200f
        val to = 216f to 900f
        assertEquals(from, DayBars.between(from, to, 0f))
        assertEquals(to, DayBars.between(from, to, 1f))
        val early = DayBars.between(from, to, 0.25f)
        assertEquals(0f, early.first, 0.001f) // the top hasn't moved yet
        assertEquals(true, early.second > 200f) // the bottom is already on its way down
    }

    @Test fun weightOnToday_fadesAsTheLightMovesOn() {
        val today = LocalDate.of(2026, 11, 20)
        assertEquals(1f, LightFlow(today).weightOn(today), 0.001f)
        assertEquals(0.7f, LightFlow(today, today.plusDays(1), 0.3f).weightOn(today), 0.001f)
        assertEquals(0.3f, LightFlow(today.minusDays(1), today, 0.3f).weightOn(today), 0.001f)
        assertEquals(0f, LightFlow(today.plusDays(2)).weightOn(today), 0.001f)
    }
}
