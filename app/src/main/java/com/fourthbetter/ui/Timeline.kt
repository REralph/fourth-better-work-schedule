package com.fourthbetter.ui

import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.alarm.WorkAlarm
import com.fourthbetter.data.ChangeEntity
import com.fourthbetter.engine.DayPlan
import com.fourthbetter.engine.RestPlan
import com.fourthbetter.engine.RestStatus
import com.fourthbetter.engine.ShiftPlan
import com.fourthbetter.model.RoutineSettings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** The schedule is one chronological list: shift square → After Work square → next day … */
sealed interface TimelineItem {
    val key: String

    /** [earlierStart]: this day's shift starts earlier in the day than the day before's (see [TimelineBuilder.earlierStarts]). */
    data class Day(val day: DayPlan, val previous: List<ChangeEntity>, val earlierStart: Boolean = false) : TimelineItem {
        override val key get() = "day-${day.date}"
    }

    /**
     * Everything from finishing the shift on [date] to starting the next one. [into] is that next
     * shift when the whole gap is known and calculated; otherwise only [finish] can be shown.
     */
    data class AfterWork(
        val date: LocalDate,
        val finish: ZonedDateTime,
        val into: ShiftPlan?,
        val nextShift: ShiftPlan?,
    ) : TimelineItem {
        override val key get() = "after-$date"

        /** Whole days with no shift start between this shift and the next. */
        val daysOff: Int get() = into?.let { (ChronoUnit.DAYS.between(date, it.shift.date).toInt() - 1).coerceAtLeast(0) } ?: 0
    }

    /**
     * Only sleep, morning and leaving for work, before an upcoming shift: under the last day off before it (2026-12-26), so that day
     * says when to go to bed; also when the previous finish isn't known and no more than that can be shown.
     */
    data class BeforeWork(val into: ShiftPlan) : TimelineItem {
        override val key get() = "before-${into.shift.date}"
    }
}

object TimelineBuilder {

    /**
     * The days whose shift starts earlier in the day than the shift the day before (2026-12-06: going backwards means less sleep;
     * going later doesn't count). Only a day straight after a work day: after a day off there's no shortened night. The first shift
     * of each day is the one compared.
     */
    fun earlierStarts(firstStarts: Map<LocalDate, LocalTime>): Set<LocalDate> =
        firstStarts.filter { (date, start) -> firstStarts[date.minusDays(1)]?.let { start < it } == true }.keys

    fun earlierStarts(days: List<DayPlan>): Set<LocalDate> =
        earlierStarts(days.mapNotNull { day -> day.shifts.firstOrNull()?.let { day.date to it.shift.start.toLocalTime() } }.toMap())

    fun build(days: List<DayPlan>, changes: List<ChangeEntity>, s: RoutineSettings, today: LocalDate): List<TimelineItem> {
        val all = days.flatMap { it.shifts }
        val earlier = earlierStarts(days)
        val out = mutableListOf<TimelineItem>()
        for ((i, day) in days.withIndex()) {
            day.shifts.firstOrNull()?.let { first ->
                val afterDayOff = days.getOrNull(i - 1)?.shifts?.isEmpty() == true
                if ((first.rest.previousShiftEnd == null || afterDayOff) && !day.date.isBefore(today)) out += TimelineItem.BeforeWork(first)
            }

            out += TimelineItem.Day(
                day, changes.filter { it.day == day.date.toEpochDay() && it.oldStartUtc != null }.sortedBy { it.detectedAt },
                earlierStart = day.date in earlier,
            )

            val last = day.shifts.lastOrNull() ?: continue
            val next = all.firstOrNull { it.shift.start.isAfter(last.shift.end) }
            val calculated = next != null && next.rest.previousShiftEnd == last.shift.end && next.rest.status != RestStatus.BREAK
            out += TimelineItem.AfterWork(day.date, last.shift.end, next.takeIf { calculated }, next)
        }
        return out
    }
}

/** The scrolling lower half: a shift square for each day, with an After Work square after each shift. */
@Composable
fun ScheduleList(
    d: AppData,
    items: List<TimelineItem>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
) {
    val alarm by WorkAlarm.current.collectAsStateWithLifecycle()
    fun alarmFor(shift: ShiftPlan?): ZonedDateTime? =
        alarm?.takeIf { it.shiftStart == shift?.shift?.start?.toInstant()?.toEpochMilli() }?.let { Instant.ofEpochMilli(it.at).atZone(d.now.zone) }
    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        modifier = modifier.devRef("SCH-001", Alignment.TopCenter).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(items, key = { _, it -> it.key }) { _, item ->
            when (item) {
                is TimelineItem.Day -> DayBox(item, item.day.date == d.today, item.day.date.isBefore(d.today))
                is TimelineItem.AfterWork -> AfterWorkBox(
                    title = "AFTER WORK",
                    finish = item.finish,
                    plan = item.into?.rest,
                    daysOff = item.daysOff,
                    nextShift = item.nextShift,
                    s = d.settings,
                    past = (item.nextShift?.shift?.start ?: item.finish.plusDays(1)).isBefore(d.now),
                    // With days off before the shift, the alarm is shown under the last of them (the BEFORE WORK box).
                    alarm = if (item.daysOff > 0) null else alarmFor(item.into),
                )
                is TimelineItem.BeforeWork -> AfterWorkBox(
                    title = "BEFORE WORK",
                    finish = null,
                    plan = item.into.rest,
                    daysOff = 0,
                    nextShift = item.into,
                    s = d.settings,
                    past = item.into.shift.start.isBefore(d.now),
                    alarm = alarmFor(item.into),
                    showPersonal = false,
                )
            }
        }
    }
}

/** "SUN 1 NOV" */
fun LocalDate.dayMonth() = "${dayOfWeek.name.take(3)} $dayOfMonth ${month.name.take(3)}"

@Composable
private fun Panel(
    alpha: Float,
    background: Color = Palette.card,
    border: Color? = null,
    neon: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.neonGlow(12.dp, enabled = neon).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background.copy(alpha = background.alpha * (if (alpha < 1f) 0.6f else 1f)))
            .then(if (border != null) Modifier.border(1.5.dp, border, RoundedCornerShape(12.dp)) else Modifier)
            .neonLine(12.dp, enabled = neon)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { content() }
}

@Composable
private fun DayBox(item: TimelineItem.Day, isToday: Boolean, past: Boolean) {
    val day = item.day
    val a = if (past) 0.5f else 1f
    val changed = item.previous.isNotEmpty()
    Panel(a, neon = isToday) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Upcoming days: Mimi-style red neon marks, no box behind them (2026-12-06). Since 2026-12-13 "!" (starts earlier than
            // the day before, so less sleep) sits on the LEFT of the date and "C" (shift changed) on the right of it.
            val marks = !past
            if (marks && item.earlierStart) NeonMarks(changed = false, earlier = true, size = 15.dp, modifier = Modifier.padding(end = 7.dp))
            Text(day.date.dayMonth(), color = (if (isToday) Palette.work else Palette.text).copy(alpha = a), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (marks && changed) NeonMarks(changed = true, earlier = false, size = 15.dp, modifier = Modifier.padding(start = 7.dp))
            if (isToday) {
                Spacer(Modifier.width(8.dp))
                Text("TODAY", color = Palette.work, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            when {
                day.shifts.isNotEmpty() -> Column(horizontalAlignment = Alignment.End) {
                    day.shifts.forEach { sp ->
                        Text(fmtRange(sp.shift), color = Palette.text.copy(alpha = a), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }
                day.isOff -> Text("OFF", color = Palette.off.copy(alpha = a), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                else -> Text("not captured", color = Palette.dim.copy(alpha = 0.6f), fontSize = 13.sp)
            }
        }

        // Second row (2026-12-01, to save space): "Shift change" on the left and the old time on the right of the same row,
        // struck through — under the new time, which stays where it always is. Changed more than once: one old time per row.
        item.previous.forEachIndexed { i, c ->
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (i == 0) {
                    Text(
                        if (day.shifts.isEmpty()) "Shift removed" else "Shift change",
                        color = Palette.bad.copy(alpha = a), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    fmtRange(c.oldStartUtc!!, c.oldEndUtc!!, c.zone),
                    color = Palette.bad.copy(alpha = a * 0.85f), fontSize = 13.sp, textDecoration = TextDecoration.LineThrough,
                )
            }
        }
    }
}

/**
 * Finish → personal time → sleep → wake → leave, in that order. The red border comes from the
 * calculated plan (the sleep target can't be met), never from the plain gap between shifts.
 * Stayed up past the planned bedtime (2026-12-26): the times that moved, and the border, are orange instead.
 */
@Composable
private fun AfterWorkBox(
    title: String,
    finish: ZonedDateTime?,
    plan: RestPlan?,
    daysOff: Int,
    nextShift: ShiftPlan?,
    s: RoutineSettings,
    past: Boolean,
    /** When Fourth Better's alarm rings for this shift; null unless it really is set for it ([WorkAlarm.current]). */
    alarm: ZonedDateTime? = null,
    showPersonal: Boolean = true,
) {
    val a = if (past) 0.5f else 1f
    val short = plan?.sleepShort == true
    val late = plan?.stayedUp == true
    val border = when {
        late -> Palette.late.copy(alpha = 0.85f * a)
        short -> Palette.bad.copy(alpha = 0.85f * a)
        else -> Palette.cardHi
    }
    Panel(a, background = Palette.bg, border = border) {
        Text(title, color = Palette.dim.copy(alpha = a), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 3.dp))

        if (finish != null) {
            TimeRow("🏁", "Work finished", "${fmtTime(finish)}–${fmtTime(finish.plus(s.travelHome))} (${fmtDur(s.travelHome)})", a)
        }
        if (plan == null) {
            Text(
                nextShift?.let { "Next shift ${fmtDay(it.shift.date)}, ${fmtTime(it.shift.start)}" } ?: "Next shift not published yet",
                color = Palette.dim.copy(alpha = a), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp),
            )
            return@Panel
        }

        // With days off in between, the plain time alone wouldn't say which day it means.
        fun time(z: ZonedDateTime) = if (daysOff > 0) fmtDayTime(z) else fmtTime(z)

        val home = plan.arriveHome
        if (home != null && showPersonal) {
            val personal = plan.personalTime ?: Duration.ZERO
            val value = when {
                personal.isZero -> "None"
                // Not an hour total here: it would count the nights in between as personal time.
                daysOff > 0 -> "${fmtTime(home)} · $daysOff ${if (daysOff == 1) "day" else "days"} off"
                else -> "${fmtTime(home)}–${fmtTime(plan.bedtime)} (${fmtDur(personal)})"
            }
            val color = when {
                late -> if (daysOff > 0) Palette.text else Palette.late
                short -> Palette.bad
                personal < s.minPersonalTime -> Palette.warn
                else -> Palette.text
            }
            TimeRow("🛋️", "Personal time", value, a, color)
        }

        val sleep = when {
            plan.sleep.isZero -> "None (${fmtDur(plan.deficit)} short)"
            short -> "${time(plan.bedtime)}–${time(plan.wakeUp)} (${fmtDur(plan.sleep)}, ${fmtDur(plan.deficit)} short)"
            else -> "${time(plan.bedtime)}–${time(plan.wakeUp)} (${fmtDur(plan.sleep)})"
        }
        TimeRow("😴 → 🌅", null, sleep, a, if (late) Palette.late else if (short) Palette.bad else Palette.text)
        val morning = "${time(plan.wakeUp)}–${fmtTime(plan.leaveHome)}"
        val morningLength = "(${fmtDur(Duration.between(plan.wakeUp, plan.leaveHome))})"
        TimeRow(
            "🌅", "Morning time",
            // Beside the alarm there isn't room for both on one line: the length goes under the times, never split in the middle.
            if (alarm == null) "$morning $morningLength" else "${morning.unbroken()} ${morningLength.unbroken()}",
            a, if (late) Palette.late else Palette.text, alarm,
        )
        TimeRow("🚶", "Leave for work", "${time(plan.leaveHome)}–${fmtTime(plan.nextShiftStart)} (${fmtDur(s.travelToWork)})", a)
    }
}

private fun String.unbroken() = replace(' ', '\u00A0')

/** The alarm set for this shift, in the middle of the Morning time row: ⏰ with a soft red neon ring, then "Sun 09:00". */
@Composable
private fun AlarmTag(at: ZonedDateTime, alpha: Float) {
    Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).ringGlow(NeonRed, NeonCore, ALARM_GLOW_BRIGHTNESS), contentAlignment = Alignment.Center) { Text("⏰", fontSize = 11.sp) }
        Text(
            fmtDayTime(at), color = Palette.text.copy(alpha = alpha), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

/** One step of the After Work timeline. With no [label], [emoji] is the whole label (the sleep row's 😴 → 🌅). */
@Composable
private fun TimeRow(emoji: String, label: String?, value: String, alpha: Float, valueColor: Color = Palette.text, alarm: ZonedDateTime? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, color = Palette.dim.copy(alpha = alpha), fontSize = 12.sp, modifier = if (label != null) Modifier.width(22.dp) else Modifier)
        if (label != null) Text(label, color = Palette.dim.copy(alpha = alpha), fontSize = 14.sp)
        if (alarm != null) AlarmTag(alarm, alpha)
        Text(
            value, color = valueColor.copy(alpha = alpha), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
    }
}
