package com.fourthbetter.ui

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import java.time.LocalDate

// The schedule's own white neon (2026-11-20): two bars, one down each edge of the screen, standing beside the
// day the calendar's light is on — its date box and its After Work. As you scroll they flow down onto the next
// day in step with the calendar's light: the bottom end runs ahead, the top follows.

object DayBars {
    /**
     * Where a day's part of the schedule is on screen, as (top, bottom) px from the schedule's top edge, cut to
     * the screen. [visible] = each visible item as (list index, top, height). A day entirely above the screen
     * gives (0, 0) and one entirely below gives (height, height), so the bars come in from that edge.
     */
    fun span(items: IntRange, visible: List<Triple<Int, Int, Int>>, height: Float): Pair<Float, Float> {
        val parts = visible.filter { it.first in items }
        if (parts.isEmpty()) {
            val firstVisible = visible.minOfOrNull { it.first } ?: return 0f to 0f
            return if (items.last < firstVisible) 0f to 0f else height to height
        }
        val top = parts.minOf { it.second }.toFloat().coerceIn(0f, height)
        val bottom = parts.maxOf { it.second + it.third }.toFloat().coerceIn(0f, height)
        return top to bottom
    }

    /** The bars' (top, bottom) while the light flows from [from] to [to] with progress [p]. */
    fun between(from: Pair<Float, Float>, to: Pair<Float, Float>, p: Float): Pair<Float, Float> {
        val lead = lightLead(p)
        val tail = lightTail(p)
        return lerp(from.first, to.first, tail) to lerp(from.second, to.second, lead)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}

/** Draws the two bars over the schedule (this DrawScope = the schedule's area). */
fun DrawScope.drawDayBars(flow: LightFlow, dayBoxes: List<Pair<Int, LocalDate>>, sections: List<IntRange>, info: LazyListLayoutInfo, today: LocalDate) {
    // None beside today's box: today is only red neon (2026-12-13, see whiteStrength).
    val strength = flow.whiteStrength(today)
    if (strength <= 0f) return
    val k = dayBoxes.indexOfFirst { it.second == flow.from }
    if (k < 0 || k > sections.lastIndex) return
    val visible = info.visibleItemsInfo.map { Triple(it.index, it.offset - info.viewportStartOffset, it.size) }
    val h = size.height
    val from = DayBars.span(sections[k], visible, h)
    val (top, bottom) = if (flow.to == null || flow.progress <= 0f || k + 1 > sections.lastIndex) {
        from
    } else {
        DayBars.between(from, DayBars.span(sections[k + 1], visible, h), flow.progress)
    }
    // A little in from each end, so the rounded tips sit beside the cards rather than past them.
    val tip = 6.dp.toPx()
    val x = 5.dp.toPx()
    drawNeonBar(x, top + tip, bottom - tip, WhiteTube, WhiteCore, WHITE_NEON_BRIGHTNESS * strength)
    drawNeonBar(size.width - x, top + tip, bottom - tip, WhiteTube, WhiteCore, WHITE_NEON_BRIGHTNESS * strength)
}
