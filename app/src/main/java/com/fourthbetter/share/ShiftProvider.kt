package com.fourthbetter.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.data.ShiftEntity
import kotlinx.coroutines.runBlocking

/**
 * What Fourth Better shares with the user's other apps (the a2 calendar): nothing but WHEN they work.
 * No role, no hotel, no notifications, no raw screen captures — just each shift's start and end
 * instants (and the zone they were read in), plus which days have been seen (so a day with no shift
 * can show as OFF). Read-only, and only to apps signed with the same key as Fourth Better
 * ([PERMISSION] is a signature permission), so nothing else on the phone can read it and it never
 * leaves the phone.
 */
object ShiftContract {
    const val AUTHORITY = "com.fourthbetter.shifts"
    const val PERMISSION = "com.fourthbetter.permission.READ_SHIFTS"

    /** One row per shift: [SHIFT_COLUMNS]. */
    val SHIFTS: Uri by lazy { Uri.parse("content://$AUTHORITY/shifts") }

    /** One row per day a schedule read has covered: [COVERED_COLUMNS]. */
    val COVERED: Uri by lazy { Uri.parse("content://$AUTHORITY/covered") }

    /** Epoch milliseconds of the start and end, and the zone id (e.g. "Europe/London") they were read in. */
    val SHIFT_COLUMNS = arrayOf("startUtc", "endUtc", "zone")

    /** LocalDate.toEpochDay() of the covered day. */
    val COVERED_COLUMNS = arrayOf("day")

    /** The shared columns of a shift, in [SHIFT_COLUMNS] order — and nothing more. */
    fun shiftRow(shift: ShiftEntity): Array<Any> = arrayOf(shift.startUtc, shift.endUtc, shift.zone)
}

class ShiftProvider : ContentProvider() {
    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(ShiftContract.AUTHORITY, "shifts", SHIFTS)
        addURI(ShiftContract.AUTHORITY, "covered", COVERED)
    }

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val app = context?.applicationContext as? FourthBetterApp ?: return null
        val dao = app.database.dao()
        val cursor = when (matcher.match(uri)) {
            SHIFTS -> MatrixCursor(ShiftContract.SHIFT_COLUMNS).also { c ->
                runBlocking { dao.shiftsOnce() }.forEach { c.addRow(ShiftContract.shiftRow(it)) }
            }
            COVERED -> MatrixCursor(ShiftContract.COVERED_COLUMNS).also { c ->
                runBlocking { dao.coveredOnce() }.forEach { c.addRow(arrayOf<Any>(it)) }
            }
            else -> return null
        }
        cursor.setNotificationUri(app.contentResolver, uri) // so a reader is told when a new schedule lands
        return cursor
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        SHIFTS -> "vnd.android.cursor.dir/vnd.fourthbetter.shift"
        COVERED -> "vnd.android.cursor.dir/vnd.fourthbetter.covered"
        else -> null
    }

    // Read-only: nothing outside Fourth Better can change the schedule.
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")

    private companion object {
        const val SHIFTS = 1
        const val COVERED = 2
    }
}
