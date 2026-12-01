package com.fourthbetter.engine

import com.fourthbetter.model.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ChangeDetectorTest {
    private val zone = ZoneId.of("Europe/London")
    private fun d(s: String) = LocalDate.parse(s)
    private fun shift(date: String, start: String, end: String) =
        Shift.of(d(date), LocalTime.parse(start), LocalTime.parse(end), zone)

    @Test fun identicalScheduleHasNoChanges() {
        val s = listOf(shift("2026-09-24", "06:00", "14:30"))
        assertTrue(ChangeDetector.diff(s, s.map { it.copy(label = "renamed") }, setOf(d("2026-09-24"))).isEmpty())
    }

    @Test fun changedTimes() {
        val old = listOf(shift("2026-09-24", "14:00", "22:30"))
        val new = listOf(shift("2026-09-24", "06:00", "14:30"))
        val c = ChangeDetector.diff(old, new, setOf(d("2026-09-24"))).single()
        assertEquals(ChangeType.CHANGED, c.type)
        assertEquals(old[0], c.old)
        assertEquals(new[0], c.new)
    }

    @Test fun addedAndRemoved() {
        val old = listOf(shift("2026-09-24", "14:00", "22:30"))
        val new = listOf(shift("2026-09-25", "06:00", "14:30"))
        val c = ChangeDetector.diff(old, new, setOf(d("2026-09-24"), d("2026-09-25")))
        assertEquals(listOf(ChangeType.REMOVED, ChangeType.ADDED), c.map { it.type })
    }

    @Test fun extraSplitShiftIsOneAddition() {
        val old = listOf(shift("2026-09-24", "07:00", "11:00"))
        val new = old + shift("2026-09-24", "17:00", "21:00")
        val c = ChangeDetector.diff(old, new, setOf(d("2026-09-24"))).single()
        assertEquals(ChangeType.ADDED, c.type)
    }

    @Test fun datesOutsideScopeAreIgnored() {
        val old = listOf(shift("2026-09-24", "14:00", "22:30"))
        assertTrue(ChangeDetector.diff(old, emptyList(), setOf(d("2026-09-25"))).isEmpty())
    }
}
