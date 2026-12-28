package com.fourthbetter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fourthbetter.engine.DayPlan
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * Main screen: the calendar on top and the chronological schedule underneath, each scrolling on its own.
 *
 * Only scrolling the schedule moves the white light in the calendar (DayLight.kt) and the two neon bars
 * beside the schedule (DayBars.kt); when the light moves to a day the calendar isn't showing, the calendar
 * rolls to it. The calendar itself scrolls up and down as one continuous run of weeks, rolling smoothly from
 * one month into the next (2026-11-28) and stopping wherever you leave it (2026-12-01); that never moves the light. Tapping a date scrolls the schedule to it.
 */
@Composable
fun ScheduleHome(d: AppData, backToToday: Int = 0) {
    // Whole months, from the earliest known day (history is never trimmed) to past the last known day.
    // Worked out only when the rota, settings or date change, so scrolling never redoes it.
    val model = remember(d.shifts, d.covered, d.changes, d.settings, d.today, d.lateBeds) { HomeModel.of(d) }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = model.indexOfDate[d.today] ?: 0)
    val scope = rememberCoroutineScope()

    // The white light follows the schedule as it scrolls, at the scroll's own speed.
    val flow = remember(model) {
        derivedStateOf {
            val info = listState.layoutInfo
            LightFlowCalc.compute(model.dayBoxes, info.visibleItemsInfo.map { it.index to it.offset }, info.viewportSize.height)
                ?: LightFlow(d.today)
        }
    }
    // A tapped date the schedule couldn't bring to the top (near the end of the list) keeps the light until you scroll.
    var tapped by remember { mutableStateOf<LocalDate?>(null) }

    // Held on today (2026-12-08): when the app opens, and when it comes back after being away (BackToToday.AWAY_MS), the page is
    // put on today and KEPT there until you touch it, so the rota finishing loading (or a check changing it) a moment later can't
    // leave it on an old date. Scrolling either half, tapping a date or the month arrows lets go.
    var holdToday by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(backToToday) { if (backToToday != 0) holdToday = true }
    val shown = remember(flow) { derivedStateOf { tapped?.let { LightFlow(it) } ?: flow.value } }

    // The schedule scrolls at your own pace and stops where you leave it (2026-12-01: the user didn't want it pulled back
    // to a day's top or on to the next one any more, so the old settle-on-a-day snapping is gone).
    // Scrolling the schedule by hand gives the light back to the schedule.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                tapped = null
                holdToday = false
            }
        }
    }

    // The calendar's own scroll, starting on this month.
    val calState = rememberLazyListState(initialFirstVisibleItemIndex = model.weekOf(d.today.withDayOfMonth(1)).coerceAtLeast(0))
    // When the light moves to a day the calendar isn't showing, the calendar rolls smoothly to it.
    LaunchedEffect(calState, model) {
        snapshotFlow { shown.value.main }.collectLatest { day ->
            val week = model.weekOf(day)
            val info = calState.layoutInfo
            if (info.visibleItemsInfo.any { it.index == week && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }) return@collectLatest
            val monthStart = model.weekOf(day.withDayOfMonth(1))
            val target = (if (week - monthStart in 0 until VISIBLE_WEEKS) monthStart else week - 2).coerceIn(0, model.weekCount - 1)
            try {
                calState.animateScrollToItem(target)
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e // otherwise you took hold of the calendar
            }
        }
    }

    LaunchedEffect(calState) {
        calState.interactionSource.interactions.collect { if (it is DragInteraction.Start) holdToday = false }
    }

    // While held: today's box at the top of the schedule and this month in the calendar, straight there with no animation, again
    // each time the rota (and so the list) changes. LocalDate.now(), so it's right just after midnight too.
    LaunchedEffect(model, holdToday) {
        if (!holdToday) return@LaunchedEffect
        val today = LocalDate.now()
        tapped = null
        model.indexOfDate[today]?.let { listState.scrollToItem(it) }
        calState.scrollToItem(model.weekOf(today.withDayOfMonth(1)).coerceIn(0, model.weekCount - 1))
    }

    fun jumpTo(date: LocalDate) {
        val target = date.coerceIn(model.first, model.last)
        tapped = null
        holdToday = false
        val index = model.indexOfDate[target] ?: return
        scope.launch {
            listState.animateScrollToItem(index) // the light sweeps along with this scroll
            if (flow.value.main != target) tapped = target
        }
    }

    fun showMonth(ym: YearMonth) {
        holdToday = false
        scope.launch { calState.animateScrollToItem(model.weekOf(ym.atDay(1)).coerceIn(0, model.weekCount - 1)) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Roughly 44% of the screen for the calendar, within sensible limits for small and large phones.
        val calendarHeight = (maxHeight * 0.46f).coerceIn(260.dp, 440.dp)
        Column(Modifier.fillMaxSize()) {
            ScrollingCalendar(
                model = model,
                state = calState,
                height = calendarHeight,
                today = d.today,
                light = { shown.value },
                onMonth = ::showMonth,
                onToday = {
                    showMonth(YearMonth.from(d.today))
                    jumpTo(d.today)
                },
                onPick = ::jumpTo,
            )
            HorizontalDivider(color = Palette.cardHi, thickness = 1.dp)
            Box(Modifier.weight(1f)) {
                ScheduleList(d, model.items, listState, Modifier.fillMaxSize())
                // White neon bars down both edges, framing the day the light is on and flowing to the next (DayBars.kt).
                // Drawn over the list but take no touches, so scrolling is unaffected.
                Spacer(
                    Modifier.matchParentSize().graphicsLayer {}.drawBehind {
                        drawDayBars(shown.value, model.dayBoxes, model.sections, listState.layoutInfo, d.today)
                    },
                )
            }
        }
    }
}

/** How many week rows the calendar shows at once (a whole month, like the old month grid). */
private const val VISIBLE_WEEKS = 6

/**
 * The calendar: the month header, the weekday names, and every week from the first known month to the last
 * as one list that scrolls up and down at your own pace, stopping wherever you leave it (no settling on a row
 * or a month, 2026-12-01). The month in the middle
 * of it names the header; every month is equally bright (2026-12-26: the user didn't want the other months faded).
 */
@Composable
private fun ScrollingCalendar(
    model: HomeModel,
    state: LazyListState,
    height: Dp,
    today: LocalDate,
    light: () -> LightFlow,
    onMonth: (YearMonth) -> Unit,
    onToday: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val headerHeight = 36.dp
    val weekdayHeight = 16.dp
    val gridHeight = height - headerHeight - weekdayHeight - 6.dp
    val rowHeight = gridHeight / VISIBLE_WEEKS
    val month by remember(model, state) { derivedStateOf { model.monthAt(state.layoutInfo) ?: YearMonth.from(today) } }
    val canGoBack = month > YearMonth.from(model.first)
    val canGoForward = month < YearMonth.from(model.last)

    Column(Modifier.devRef("CAL-001", Alignment.BottomEnd).fillMaxWidth().height(height).background(Palette.bg).padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth().height(headerHeight), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMonth(month.minusMonths(1)) }, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", tint = if (canGoBack) Palette.text else Palette.cardHi)
            }
            Text(
                "${month.month.getDisplayName(TextStyle.FULL, Locale.UK).uppercase()} ${month.year}",
                color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
            )
            if (month != YearMonth.from(today)) {
                Text(
                    "Today", color = Palette.work, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onToday).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            IconButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", tint = if (canGoForward) Palette.text else Palette.cardHi)
            }
        }
        Row(Modifier.fillMaxWidth().height(weekdayHeight)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
                Text(it, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            }
        }
        // The weeks, with the white light drawn over them in their own layer (read while drawing, so the
        // schedule's scrolling only redraws the light).
        Box(
            Modifier.fillMaxWidth().height(gridHeight).graphicsLayer {}.drawWithContent {
                drawContent()
                val rows = state.layoutInfo.visibleItemsInfo
                val top = rows.firstOrNull() ?: return@drawWithContent
                val reach = 40.dp.toPx()
                clipRect(-reach, 0f, size.width + reach, size.height) {
                    translate(top = top.offset.toFloat()) {
                        drawDayLight(light(), model.weekStart(top.index), rows.size + 1, today, rowHeight.toPx())
                    }
                }
            },
        ) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                items(model.weekCount, key = { model.weekStart(it).toEpochDay() }) { w ->
                    val start = model.weekStart(w)
                    Row(Modifier.fillMaxWidth().height(rowHeight)) {
                        for (dow in 0 until 7) {
                            val date = start.plusDays(dow.toLong())
                            DayCell(
                                date = date,
                                isToday = date == today,
                                day = model.dayByDate[date],
                                changed = date in model.changedDates && !date.isBefore(today),
                                earlier = date in model.earlierDates && !date.isBefore(today),
                                onClick = { onPick(date) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    day: DayPlan?,
    changed: Boolean,
    earlier: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .padding(1.5.dp)
            .fillMaxSize()
            // Today wears Mimi's red neon frame; the glow spills a little outside, so it's drawn before the clip.
            .neonGlow(8.dp, enabled = isToday)
            .clip(shape)
            .background(if (day?.shifts?.isNotEmpty() == true) Palette.card else Color.Transparent)
            .neonLine(8.dp, enabled = isToday)
            .clickable(enabled = day != null, onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxSize().padding(top = 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Text(
                date.dayOfMonth.toString(),
                color = if (isToday) Palette.work else Palette.text,
                fontSize = 13.sp, fontWeight = if (isToday) FontWeight.Black else FontWeight.SemiBold, lineHeight = 14.sp,
            )
            when {
                day == null -> {}
                day.shifts.isNotEmpty() -> {
                    val s = day.shifts.first().shift
                    Text(fmtTime(s.start), color = Palette.work, fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.SemiBold)
                    Text(fmtTime(s.end), color = Palette.dim, fontSize = 10.sp, lineHeight = 10.sp)
                }
                day.isOff -> Text("OFF", color = Palette.off.copy(alpha = 0.8f), fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        // Upcoming days: the same red neon marks as the day's box in the schedule, with nothing behind them (2026-12-13): "!" in the
        // top-LEFT corner, the side of the day before (it's about starting earlier than that day), "C" in the top-right.
        NeonMarks(changed = false, earlier = earlier, size = 10.dp, modifier = Modifier.align(Alignment.TopStart).padding(top = 3.dp, start = 3.dp))
        NeonMarks(changed = changed, earlier = false, size = 10.dp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 2.dp))
    }
}

/** Everything the main screen derives from the rota, worked out once per change of rota/settings/date. */
private class HomeModel(
    val first: LocalDate,
    val last: LocalDate,
    val items: List<TimelineItem>,
    val dayByDate: Map<LocalDate, DayPlan>,
    val changedDates: Set<LocalDate>,
    /** Days whose shift starts earlier than the day before's (the "!"). */
    val earlierDates: Set<LocalDate>,
    val indexOfDate: Map<LocalDate, Int>,
    val dayBoxes: List<Pair<Int, LocalDate>>,
    /** For each day box, the list items that make up that day: its box and, if it has one, its After Work. */
    val sections: List<IntRange>,
    /** The calendar's first row starts on this Monday (on or before [first])… */
    val gridStart: LocalDate,
    /** …and it has this many week rows, through the Sunday on or after [last]. */
    val weekCount: Int,
) {
    fun weekStart(row: Int): LocalDate = gridStart.plusWeeks(row.toLong())
    fun weekOf(date: LocalDate): Int = Math.floorDiv(date.toEpochDay() - gridStart.toEpochDay(), 7L).toInt()

    /** The month of the week row across the middle of the calendar (its Thursday decides, as in ISO weeks). */
    fun monthAt(info: LazyListLayoutInfo): YearMonth? {
        val middle = info.viewportSize.height / 2
        val row = info.visibleItemsInfo.firstOrNull { it.offset <= middle && it.offset + it.size > middle }
            ?: info.visibleItemsInfo.firstOrNull() ?: return null
        return YearMonth.from(weekStart(row.index).plusDays(3))
    }

    companion object {
        fun of(d: AppData): HomeModel {
            val known = d.shifts.map { it.date } + d.covered
            val first = (known.minOrNull() ?: d.today).coerceAtMost(d.today.minusDays(3)).withDayOfMonth(1)
            val last = (known.maxOrNull() ?: d.today).coerceAtLeast(d.today).plusDays(14).with(TemporalAdjusters.lastDayOfMonth())
            val days = d.days(first, (last.toEpochDay() - first.toEpochDay() + 1).toInt())
            val items = TimelineBuilder.build(days, d.changes, d.settings, d.today)
            val dayBoxes = items.withIndex().mapNotNull { (i, it) -> (it as? TimelineItem.Day)?.let { day -> i to day.day.date } }
            val gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val gridEnd = last.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            return HomeModel(
                first = first,
                last = last,
                items = items,
                dayByDate = days.associateBy { it.date },
                changedDates = d.changes.filter { it.oldStartUtc != null }.map { LocalDate.ofEpochDay(it.day) }.toSet(),
                earlierDates = items.mapNotNull { (it as? TimelineItem.Day)?.takeIf { day -> day.earlierStart }?.day?.date }.toSet(),
                indexOfDate = dayBoxes.associate { (i, date) -> date to i },
                dayBoxes = dayBoxes,
                sections = dayBoxes.map { (i, _) -> i..(if (items.getOrNull(i + 1).let { it is TimelineItem.AfterWork || it is TimelineItem.BeforeWork }) i + 1 else i) },
                gridStart = gridStart,
                weekCount = ((gridEnd.toEpochDay() - gridStart.toEpochDay() + 1) / 7).toInt(),
            )
        }
    }
}
