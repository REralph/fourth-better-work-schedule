package com.fourthbetter.source

import com.fourthbetter.engine.ChangeType
import com.fourthbetter.engine.ShiftChange
import com.fourthbetter.model.Shift
import com.fourthbetter.source.NoticeText.Notice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class NoticeTextTest {
    private val zone = ZoneId.of("Europe/London")
    private val mon = LocalDate.of(2026, 12, 28)
    private fun at(time: String) = mon.atTime(LocalTime.parse(time)).atZone(zone)
    private fun shift(start: String, end: String) = Shift.of(mon, LocalTime.parse(start), LocalTime.parse(end), zone)

    @Test fun alarm_saysItsSetOnlyWhenItIs() {
        assertEquals(Notice("Alarm set 10:00 for work", "Mon 28 Dec"), NoticeText.alarmSet(at("10:00")))
        assertEquals(Notice("No alarm set for work", "Mon 28 Dec · wake up 07:55"), NoticeText.alarmOff(at("07:55")))
    }

    @Test fun noChanges() = assertEquals(Notice("No shift changes", "Checked 03:31"), NoticeText.noChanges(at("03:31")))

    @Test fun changes_areADayAndTheTimes() {
        val old = shift("14:30", "23:00")
        val new = shift("12:30", "21:00")
        assertEquals(Notice("Shift changed Mon 28 Dec", "14:30–23:00 → 12:30–21:00"), NoticeText.change(ShiftChange(mon, ChangeType.CHANGED, old, new), early = false))
        assertEquals("⚠ Earlier shift Mon 28 Dec", NoticeText.change(ShiftChange(mon, ChangeType.CHANGED, old, new), early = true).title)
        assertEquals(Notice("New shift Mon 28 Dec", "12:30–21:00"), NoticeText.change(ShiftChange(mon, ChangeType.ADDED, null, new), early = false))
        assertEquals(Notice("Shift removed Mon 28 Dec", "14:30–23:00 → OFF"), NoticeText.change(ShiftChange(mon, ChangeType.REMOVED, old, null), early = false))
    }

    @Test fun pastChangesDontCount() {
        val c = ShiftChange(mon, ChangeType.REMOVED, shift("14:30", "23:00"), null)
        assertEquals(1, NoticeText.upcoming(listOf(c), mon).size)
        assertTrue(NoticeText.upcoming(listOf(c), mon.plusDays(1)).isEmpty())
    }
}
