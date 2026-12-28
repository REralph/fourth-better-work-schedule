package com.fourthbetter.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.min

// The white light in the calendar that follows the schedule (2026-11-16). Scrolling the schedule moves it:
// as the next day's box comes up towards the top, a faint light appears in that day's square and the
// white neon stretches across into it, its tail following; by the time the box reaches the top the light
// has fully arrived. It is tied to the scroll position, not a timer, so it moves exactly as fast as you scroll.

/** Where the white light is: fully on [from], or [progress] (0–1) of the way to [to], the next day. */
data class LightFlow(val from: LocalDate, val to: LocalDate? = null, val progress: Float = 0f) {
    /** The day most lit; the calendar shows its month. */
    val main: LocalDate get() = if (to != null && progress >= 0.5f) to else from
}

object LightFlowCalc {
    /** The next day's light starts when its box is this far down the schedule (fraction of the schedule's height)… */
    const val START = 0.20f // was 0.35 — made quicker on 2026-11-17 ("a bit faster")
    // …and is full when the box reaches the top (where a tapped date's box lands).

    /**
     * @param days every day box in the schedule as (list index, date), in list order
     * @param visible each visible list item as (list index, top), top in px from where a box sits when it's
     *   scrolled to the top (negative = partly scrolled off)
     * @param viewportHeight the schedule's height in px
     */
    fun compute(days: List<Pair<Int, LocalDate>>, visible: List<Pair<Int, Int>>, viewportHeight: Int): LightFlow? {
        if (days.isEmpty()) return null
        if (visible.isEmpty()) return LightFlow(days.first().second)
        val top = visible.toMap()
        val firstVisible = visible.minOf { it.first }
        // The current day: the last day box at or above the top.
        val k = days.indexOfLast { (i, _) -> i < firstVisible || (top[i] ?: Int.MAX_VALUE) <= 0 }
        if (k < 0) return LightFlow(days.first().second)
        val (curIndex, cur) = days[k]
        val (nextIndex, next) = days.getOrNull(k + 1) ?: return LightFlow(cur)
        val yNext = top[nextIndex] ?: return LightFlow(cur) // still below the screen
        // Where the light starts: 20% down, or nearer when the boxes are close together (days off), so it
        // never starts before the current day's light has finished arriving.
        val gap = top[curIndex]?.let { yNext - it } ?: Int.MAX_VALUE
        val start = min(viewportHeight * START, gap.toFloat())
        if (start <= 0f) return LightFlow(cur)
        val p = ((start - yNext) / start).coerceIn(0f, 1f)
        return if (p <= 0f) LightFlow(cur) else LightFlow(cur, next, p)
    }
}

/** The white neon: half as bright as today's red neon. */
const val WHITE_NEON_BRIGHTNESS = NEON_BRIGHTNESS * 0.5f
val WhiteTube = Color(0xFFEAF2FF)
val WhiteCore = Color.White

/** The faint white light inside the lit square. */
private const val WASH_ALPHA = 0.06f

/**
 * Today is only ever red neon (2026-12-13, the user: "there's like a white glow near the red neon ... just have it a red neon"):
 * while the light is on today no white is drawn near it at all — no white frame glowing round today's square (it used to be cut
 * out of the square only, so its glow still showed all round it) and no white bars beside today's box in the schedule. The white
 * fades in as the light moves on to another day. Today's red also no longer gets 25% brighter when the light is on it ("not too
 * bright, but just enough"). Returns how strong the white is: 1 = full, 0 = none.
 */
fun LightFlow.whiteStrength(today: LocalDate): Float = 1f - weightOn(today)

/** How the moving light's front runs ahead and its tail follows, from progress 0–1 (shared with the schedule's bars). */
fun lightLead(p: Float) = FastOutSlowInEasing.transform((p / 0.7f).coerceIn(0f, 1f))
fun lightTail(p: Float) = FastOutSlowInEasing.transform(((p - 0.3f) / 0.7f).coerceIn(0f, 1f))

/** How much the light is on [day]: 1 = fully, 0 = not at all. */
fun LightFlow.weightOn(day: LocalDate): Float {
    val p = if (to == null) 0f else progress
    return (if (from == day) 1f - p else 0f) + (if (to == day) p else 0f)
}

/**
 * Draws the light over the calendar's week rows: 7 columns × [weeks] rows of [rowHeight] px (default: the
 * DrawScope's height shared out), the first row starting on [gridStart]. Squares not in those rows are simply
 * not lit. [today]'s square never gets the white, nor any white glow round it ([whiteStrength]).
 */
fun DrawScope.drawDayLight(flow: LightFlow, gridStart: LocalDate, weeks: Int, today: LocalDate, rowHeight: Float? = null) {
    val cellW = size.width / 7f
    val rowH = rowHeight ?: (size.height / weeks)
    val inset = 1.5.dp.toPx()
    val corner = 8.dp

    fun cellIndex(date: LocalDate) = (date.toEpochDay() - gridStart.toEpochDay()).toInt()
    fun rowOf(i: Int) = Math.floorDiv(i, 7)
    fun colOf(i: Int) = Math.floorMod(i, 7)
    fun rect(row: Int, fromCol: Float, toCol: Float) =
        Rect(fromCol * cellW + inset, row * rowH + inset, toCol * cellW - inset, (row + 1) * rowH - inset)

    val t = cellIndex(today)
    val todayShown = rowOf(t) in 0 until weeks

    fun wash(i: Int, strength: Float) {
        if (strength <= 0f || i == t || rowOf(i) !in 0 until weeks) return
        val r = rect(rowOf(i), colOf(i).toFloat(), colOf(i) + 1f)
        drawRoundRect(WhiteCore.copy(alpha = WASH_ALPHA * strength), r.topLeft, r.size, CornerRadius(corner.toPx()))
    }

    val a = cellIndex(flow.from)
    val to = flow.to
    val p = if (to == null) 0f else flow.progress

    // The faint light: fading out of the current square while it fades into the next.
    wash(a, 1f - p)
    if (to != null) wash(cellIndex(to), p)

    // The neon frame. Seen as one long strip of days, it stretches from this square into the next (its front
    // runs ahead, its tail follows), so from Sunday it slides off the end of the row into Monday's. Today's
    // square is cut out of it, so the white never sits on the red.
    val strength = flow.whiteStrength(today)
    if (strength <= 0f) return
    val lead = lightLead(p)
    val tail = lightTail(p)
    val startCol = colOf(a) + tail
    val endCol = colOf(a) + 1f + lead
    fun drawWhite(frame: Rect, cutAtEdges: Boolean) {
        val white = { drawNeonFrame(frame, corner, WhiteTube, WhiteCore, WHITE_NEON_BRIGHTNESS * strength) }
        val edged = {
            if (cutAtEdges) clipRect(left = 0f, top = -size.height, right = size.width, bottom = size.height * 2) { white() } else white()
        }
        if (todayShown) {
            clipRect(colOf(t) * cellW, rowOf(t) * rowH, (colOf(t) + 1) * cellW, (rowOf(t) + 1) * rowH, ClipOp.Difference) { edged() }
        } else {
            edged()
        }
    }
    for (wrap in 0..1) {
        val row = rowOf(a) + wrap
        val from = startCol - 7f * wrap
        val until = endCol - 7f * wrap
        if (row !in 0 until weeks || until <= 0f || from >= 7f) continue
        drawWhite(rect(row, from, until), cutAtEdges = from < 0f || until > 7f)
    }
}
