package com.fourthbetter.source

import com.fourthbetter.engine.ChangeType
import com.fourthbetter.engine.ShiftChange
import com.fourthbetter.ui.fmtDay
import com.fourthbetter.ui.fmtRange
import com.fourthbetter.ui.fmtTime
import java.time.LocalDate
import java.time.ZonedDateTime

/** The words of Fourth Better's notifications (2026-12-26, the user: "short and simple, not too much text"): a title and one short line. */
object NoticeText {
    data class Notice(val title: String, val text: String)

    /** Fourth Better's own alarm really is set for [at]. */
    fun alarmSet(at: ZonedDateTime) = Notice("Alarm set ${fmtTime(at)} for work", fmtDay(at.toLocalDate()))

    /** Fourth Better's alarm is switched off, so nothing is set: it must never read like [alarmSet]. */
    fun alarmOff(wake: ZonedDateTime) = Notice("No alarm set for work", "${fmtDay(wake.toLocalDate())} · wake up ${fmtTime(wake)}")

    fun dayOff(date: LocalDate) = Notice("No work ${fmtDay(date)}", "Switch your alarm off")

    /** Fourth sent something about the schedule. What changed isn't known until the schedule is read. */
    val fourthUpdate = Notice("Fourth sent an update", "Tap to check for changes")

    fun noChanges(checkedAt: ZonedDateTime) = Notice("No shift changes", "Checked ${fmtTime(checkedAt)}")

    fun change(c: ShiftChange, early: Boolean): Notice {
        val day = fmtDay(c.date)
        return when (c.type) {
            ChangeType.CHANGED -> Notice((if (early) "⚠ Earlier shift " else "Shift changed ") + day, "${fmtRange(c.old!!)} → ${fmtRange(c.new!!)}")
            ChangeType.ADDED -> Notice("New shift $day", fmtRange(c.new!!))
            ChangeType.REMOVED -> Notice("Shift removed $day", "${fmtRange(c.old!!)} → OFF")
        }
    }

    /** The changes worth telling: today's and later. */
    fun upcoming(changes: List<ShiftChange>, today: LocalDate) = changes.filter { !it.date.isBefore(today) }
}
