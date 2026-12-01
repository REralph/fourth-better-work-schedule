package com.fourthbetter.ui

import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import kotlin.math.abs

/**
 * Free scrolling that settles on a day (2026-11-18, replaced "one day per press"): a flick scrolls as far as it
 * naturally goes, then eases to a stop with a day's box at the top, so the white light rests fully on one
 * day. A slow drag let go part-way settles on the nearest day. Tapping a date isn't affected.
 */
class DaySnapProvider(
    private val listState: LazyListState,
    private val dayIndices: Set<Int>,
    private val minFlingVelocity: Float,
) : SnapLayoutInfoProvider {
    /** Heights of the schedule's items seen so far (list index → px), to place a day box that's above the screen. */
    private val seenSizes = HashMap<Int, Int>()

    /** Called as the schedule scrolls: remembers the heights of the items on screen. */
    fun note(visible: List<LazyListItemInfo>) {
        visible.forEach { seenSizes[it.index] = it.size }
    }

    /** First the fling runs as far as it naturally would… */
    override fun calculateApproachOffset(velocity: Float, decayOffset: Float): Float = decayOffset

    /** …then it eases onto a day box (distance in px; positive = further down the schedule). */
    override fun calculateSnapOffset(velocity: Float): Float {
        val info = listState.layoutInfo
        note(info.visibleItemsInfo)
        var above = Float.NEGATIVE_INFINITY
        var below = Float.POSITIVE_INFINITY
        for (item in info.visibleItemsInfo) {
            if (item.index !in dayIndices) continue
            val offset = item.offset.toFloat()
            if (offset <= 0f && offset > above) above = offset
            if (offset >= 0f && offset < below) below = offset
        }
        if (above == Float.NEGATIVE_INFINITY) dayAboveScreen(info.visibleItemsInfo, info.mainAxisItemSpacing)?.let { above = it }
        return DaySnap.pick(velocity, above, below, minFlingVelocity)
    }

    /** Where the day box just above the screen starts (negative px), from heights seen earlier; null if not known. */
    private fun dayAboveScreen(visible: List<LazyListItemInfo>, spacing: Int): Float? {
        val first = visible.firstOrNull() ?: return null
        val day = dayIndices.filter { it < first.index }.maxOrNull() ?: return null
        var offset = first.offset
        for (i in first.index - 1 downTo day) offset -= (seenSizes[i] ?: return null) + spacing
        return offset.toFloat()
    }
}

object DaySnap {
    /**
     * Which day box to settle on: [above] = distance to the day box at or above the top (≤ 0), [below] = to the next
     * one below (≥ 0); infinite when there isn't one. Still moving fast → keep going the way it was going;
     * otherwise → whichever is nearer.
     */
    fun pick(velocity: Float, above: Float, below: Float, minFlingVelocity: Float): Float {
        val hasAbove = above.isFinite()
        val hasBelow = below.isFinite()
        return when {
            !hasAbove && !hasBelow -> 0f
            !hasAbove -> below
            !hasBelow -> above
            abs(velocity) >= minFlingVelocity -> if (velocity > 0f) below else above
            abs(below) <= abs(above) -> below
            else -> above
        }
    }
}
