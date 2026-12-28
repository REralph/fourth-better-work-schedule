package com.fourthbetter.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackToTodayTest {
    private val minute = 60_000L

    @Test
    fun fiveMinutesAwayOrMore_goesBackToToday() {
        assertTrue(BackToToday.due(stoppedAt = 1_000L, now = 1_000L + 5 * minute))
        assertTrue(BackToToday.due(stoppedAt = 1_000L, now = 1_000L + 3 * 60 * minute))
    }

    @Test
    fun lessThanFiveMinutes_staysWhereItWas() {
        assertFalse(BackToToday.due(stoppedAt = 1_000L, now = 1_000L + 5 * minute - 1))
        assertFalse(BackToToday.due(stoppedAt = 1_000L, now = 1_000L))
    }

    @Test
    fun neverPutAway_orClockOddities_doNothing() {
        assertFalse(BackToToday.due(stoppedAt = 0L, now = 60 * minute)) // first start: the page opens on today anyway
        assertFalse(BackToToday.due(stoppedAt = 60 * minute, now = 1_000L)) // a time from before a restart
    }
}
