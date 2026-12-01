package com.fourthbetter.engine

import com.fourthbetter.model.Shift
import java.time.LocalDate

enum class ChangeType { ADDED, REMOVED, CHANGED }

data class ShiftChange(
    val date: LocalDate,
    val type: ChangeType,
    val old: Shift?,
    val new: Shift?,
)

object ChangeDetector {

    /**
     * Compares the previously known schedule with a new one, day by day, for the dates in
     * [dates] only (the dates the new snapshot is authoritative for and that were known before).
     * Shifts on the same day are paired in start-time order, so a day going from one shift to a
     * split shift reports one ADDED shift rather than a CHANGED + ADDED.
     */
    fun diff(old: List<Shift>, new: List<Shift>, dates: Set<LocalDate>): List<ShiftChange> {
        val oldByDate = old.groupBy { it.date }
        val newByDate = new.groupBy { it.date }
        val changes = mutableListOf<ShiftChange>()

        for (date in dates.sorted()) {
            val o = oldByDate[date].orEmpty().sortedBy { it.start.toInstant() }
            val n = newByDate[date].orEmpty().sortedBy { it.start.toInstant() }

            val unmatchedOld = o.filter { os -> n.none { it.sameTimesAs(os) } }
            val unmatchedNew = n.filter { ns -> o.none { it.sameTimesAs(ns) } }

            val paired = minOf(unmatchedOld.size, unmatchedNew.size)
            for (i in 0 until paired) {
                changes += ShiftChange(date, ChangeType.CHANGED, unmatchedOld[i], unmatchedNew[i])
            }
            unmatchedNew.drop(paired).forEach { changes += ShiftChange(date, ChangeType.ADDED, null, it) }
            unmatchedOld.drop(paired).forEach { changes += ShiftChange(date, ChangeType.REMOVED, it, null) }
        }
        return changes
    }
}
