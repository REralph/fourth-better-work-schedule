package com.fourthbetter.data

import androidx.room.withTransaction
import com.fourthbetter.engine.ChangeDetector
import com.fourthbetter.engine.ShiftChange
import com.fourthbetter.model.ScheduleSnapshot
import com.fourthbetter.model.Shift
import com.fourthbetter.source.FourthScheduleParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

class ScheduleRepository(private val db: AppDatabase) {
    private val dao = db.dao()

    val shifts: Flow<List<Shift>> = dao.observeShifts().map { list -> list.map { it.toShift() } }
    val changes: Flow<List<ChangeEntity>> = dao.observeChanges()
    val coveredDays: Flow<Set<LocalDate>> = dao.observeCovered().map { l -> l.map { LocalDate.ofEpochDay(it.day) }.toSet() }
    val statuses: Flow<List<SourceStatusEntity>> = dao.observeStatus()
    val notifications: Flow<List<FourthNotificationEntity>> = dao.observeNotifications()
    val rawCaptures: Flow<List<RawCaptureEntity>> = dao.observeRawCaptures()

    /**
     * Handles one read of Fourth's screen. Screens other than My Schedule are dropped without
     * being stored (the feed, messages etc. are none of our business).
     * Returns the detected changes, or null if nothing was applied.
     */
    suspend fun ingestFourthScreen(texts: List<String>, now: ZonedDateTime): List<ShiftChange>? {
        val result = FourthScheduleParser.parse(texts, now)
        if (result is FourthScheduleParser.Result.NotSchedule) return null

        val source = Shift.SOURCE_FOURTH_SCREEN
        val stamp = now.toInstant().toEpochMilli()
        // Keep only the list part of the screen (skip the long calendar strip of bare numbers).
        val listText = texts.dropWhile { it.trim() != "All" }.ifEmpty { texts }.joinToString("\n")

        return when (result) {
            is FourthScheduleParser.Result.Unusable -> {
                dao.insertRawCapture(RawCaptureEntity(capturedAt = stamp, text = listText, result = result.reason))
                dao.trimRawCaptures()
                val st = dao.status(source) ?: SourceStatusEntity(source)
                dao.upsertStatus(st.copy(lastAttemptAt = stamp))
                null
            }
            is FourthScheduleParser.Result.Parsed -> {
                val changes = applySnapshot(result.snapshot)
                dao.insertRawCapture(
                    RawCaptureEntity(
                        capturedAt = stamp, text = listText,
                        result = "Read ${result.cardCount} shift(s) covering ${result.snapshot.coveredDays.size} day(s); ${changes.size} change(s)",
                    ),
                )
                dao.trimRawCaptures()
                changes
            }
            FourthScheduleParser.Result.NotSchedule -> null
        }
    }

    /**
     * Makes [snap] the truth for its covered days and records every difference in the append-only
     * change history. Shifts that had already started when the snapshot was taken are left alone,
     * because Fourth's list only shows upcoming shifts — a finished shift missing from it is not a
     * cancellation. Differences are only recorded for days that had been captured before, so the
     * first ever sync doesn't report the whole schedule as "added".
     */
    suspend fun applySnapshot(snap: ScheduleSnapshot): List<ShiftChange> = db.withTransaction {
        val zone = snap.capturedAt.zone
        val capturedAt = snap.capturedAt.toInstant()
        val dates = snap.coveredDays.sorted()
        if (dates.isEmpty()) return@withTransaction emptyList()
        val fromUtc = dates.first().atStartOfDay(zone).toInstant().toEpochMilli()
        val toUtc = dates.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val existing = dao.shiftsStartingBetween(fromUtc, toUtc).filter { it.toShift().date in snap.coveredDays }
        val (frozen, replaceable) = existing.partition { Instant.ofEpochMilli(it.startUtc) <= capturedAt }
        val frozenShifts = frozen.map { it.toShift() }
        val incoming = snap.shifts.filter { n -> n.date in snap.coveredDays && frozenShifts.none { it.sameTimesAs(n) } }

        val previouslyCovered = dao.coveredAmong(dates.map { it.toEpochDay() }).map { LocalDate.ofEpochDay(it) }.toSet()

        val changes = ChangeDetector.diff(
            old = replaceable.map { it.toShift() },
            new = incoming.filter { it.start.toInstant() > capturedAt },
            dates = previouslyCovered,
        )

        val stamp = capturedAt.toEpochMilli()
        dao.deleteShifts(replaceable.map { it.id })
        dao.insertShifts(incoming.map { it.toEntity(stamp) })
        if (changes.isNotEmpty()) {
            dao.insertChanges(changes.map { c ->
                ChangeEntity(
                    detectedAt = stamp,
                    day = c.date.toEpochDay(),
                    type = c.type.name,
                    oldStartUtc = c.old?.start?.toInstant()?.toEpochMilli(),
                    oldEndUtc = c.old?.end?.toInstant()?.toEpochMilli(),
                    newStartUtc = c.new?.start?.toInstant()?.toEpochMilli(),
                    newEndUtc = c.new?.end?.toInstant()?.toEpochMilli(),
                    zone = zone.id,
                    source = snap.source,
                )
            })
        }
        dao.upsertCovered(dates.map { CoveredDayEntity(it.toEpochDay(), stamp) })
        val st = dao.status(snap.source) ?: SourceStatusEntity(snap.source)
        dao.upsertStatus(st.copy(lastAttemptAt = stamp, lastSuccessAt = stamp, lastError = null))
        changes
    }

    suspend fun recordFourthNotification(postedAt: Long, title: String?, text: String?, looksLikeChange: Boolean) {
        dao.insertNotification(FourthNotificationEntity(postedAt = postedAt, title = title, text = text, looksLikeScheduleChange = looksLikeChange))
        val src = SOURCE_NOTIFICATIONS
        val st = dao.status(src) ?: SourceStatusEntity(src)
        dao.upsertStatus(st.copy(lastEventAt = postedAt, lastEventText = listOfNotNull(title, text).joinToString(" — ")))
    }

    suspend fun recordSyncFailure(message: String, at: Long) {
        val src = Shift.SOURCE_FOURTH_SCREEN
        val st = dao.status(src) ?: SourceStatusEntity(src)
        dao.upsertStatus(st.copy(lastAttemptAt = at, lastError = message))
    }

    /** Manual fallback: one extra shift, recorded in the history as an addition. */
    suspend fun addManualShift(shift: Shift, now: Long) = db.withTransaction {
        dao.insertShifts(listOf(shift.toEntity(now)))
        dao.insertChanges(listOf(ChangeEntity(
            detectedAt = now, day = shift.date.toEpochDay(), type = "ADDED",
            oldStartUtc = null, oldEndUtc = null,
            newStartUtc = shift.start.toInstant().toEpochMilli(), newEndUtc = shift.end.toInstant().toEpochMilli(),
            zone = shift.start.zone.id, source = Shift.SOURCE_MANUAL,
        )))
    }

    private fun Shift.toEntity(capturedAt: Long) = ShiftEntity(
        startUtc = start.toInstant().toEpochMilli(),
        endUtc = end.toInstant().toEpochMilli(),
        zone = start.zone.id,
        label = label,
        location = location,
        source = source,
        capturedAt = capturedAt,
    )

    /** Debug/testing only. */
    suspend fun purgeTestDataSince(since: Long) {
        dao.deleteChangesSince(since)
        dao.deleteNotificationsSince(since)
    }

    companion object {
        const val SOURCE_NOTIFICATIONS = "fourth-notifications"
    }
}
