package com.fourthbetter.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fourthbetter.model.Shift
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

/** Current known schedule. Replaced per-day when a newer snapshot covers that day. */
@Entity(tableName = "shifts")
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startUtc: Long,
    val endUtc: Long,
    val zone: String,
    val label: String?,
    val location: String?,
    val source: String,
    val capturedAt: Long,
) {
    fun toShift(): Shift {
        val z = ZoneId.of(zone)
        return Shift(Instant.ofEpochMilli(startUtc).atZone(z), Instant.ofEpochMilli(endUtc).atZone(z), label, source, location)
    }
}

/** Append-only history of every detected change. Never overwritten. */
@Entity(tableName = "changes")
data class ChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val detectedAt: Long,
    /** LocalDate.toEpochDay() of the day that changed. */
    val day: Long,
    val type: String,
    val oldStartUtc: Long?,
    val oldEndUtc: Long?,
    val newStartUtc: Long?,
    val newEndUtc: Long?,
    val zone: String,
    val source: String,
)

/** Days a trusted snapshot has covered — so an empty day reads as OFF only once it's been seen. */
@Entity(tableName = "covered_days")
data class CoveredDayEntity(
    @PrimaryKey val day: Long,
    val lastSeenAt: Long,
)

/** Per-source sync bookkeeping. */
@Entity(tableName = "source_status")
data class SourceStatusEntity(
    @PrimaryKey val source: String,
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
    val lastEventAt: Long? = null,
    val lastEventText: String? = null,
)

/** Raw Fourth notifications, kept so change messages can be reviewed and parsing improved. */
@Entity(tableName = "fourth_notifications")
data class FourthNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val postedAt: Long,
    val title: String?,
    val text: String?,
    val looksLikeScheduleChange: Boolean,
)

/** The last few raw screen reads from Fourth, for diagnostics in Settings. */
@Entity(tableName = "raw_captures")
data class RawCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val capturedAt: Long,
    val text: String,
    val result: String,
)

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM shifts ORDER BY startUtc")
    fun observeShifts(): Flow<List<ShiftEntity>>

    /** One-shot reads for the read-only share with the user's other apps (see share/ShiftProvider). */
    @Query("SELECT * FROM shifts ORDER BY startUtc")
    suspend fun shiftsOnce(): List<ShiftEntity>

    @Query("SELECT day FROM covered_days ORDER BY day")
    suspend fun coveredOnce(): List<Long>

    @Query("SELECT * FROM shifts WHERE startUtc >= :fromUtc AND startUtc < :toUtc ORDER BY startUtc")
    suspend fun shiftsStartingBetween(fromUtc: Long, toUtc: Long): List<ShiftEntity>

    @Insert
    suspend fun insertShifts(shifts: List<ShiftEntity>)

    @Query("DELETE FROM shifts WHERE id IN (:ids)")
    suspend fun deleteShifts(ids: List<Long>)

    @Query("DELETE FROM shifts WHERE id = :id")
    suspend fun deleteShift(id: Long)

    @Insert
    suspend fun insertChanges(changes: List<ChangeEntity>)

    /** Debug/testing only: removes history rows created by an on-device test. */
    @Query("DELETE FROM changes WHERE detectedAt >= :since")
    suspend fun deleteChangesSince(since: Long)

    /** Debug/testing only: removes simulated Fourth notifications. */
    @Query("DELETE FROM fourth_notifications WHERE postedAt >= :since")
    suspend fun deleteNotificationsSince(since: Long)

    @Query("SELECT * FROM changes ORDER BY detectedAt DESC, day")
    fun observeChanges(): Flow<List<ChangeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCovered(days: List<CoveredDayEntity>)

    @Query("SELECT day FROM covered_days WHERE day IN (:days)")
    suspend fun coveredAmong(days: List<Long>): List<Long>

    @Query("SELECT * FROM covered_days")
    fun observeCovered(): Flow<List<CoveredDayEntity>>

    @Query("SELECT * FROM source_status WHERE source = :source")
    suspend fun status(source: String): SourceStatusEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStatus(status: SourceStatusEntity)

    @Query("SELECT * FROM source_status")
    fun observeStatus(): Flow<List<SourceStatusEntity>>

    @Insert
    suspend fun insertNotification(n: FourthNotificationEntity)

    @Query("SELECT * FROM fourth_notifications ORDER BY postedAt DESC LIMIT 30")
    fun observeNotifications(): Flow<List<FourthNotificationEntity>>

    @Insert
    suspend fun insertRawCapture(c: RawCaptureEntity)

    @Query("DELETE FROM raw_captures WHERE id NOT IN (SELECT id FROM raw_captures ORDER BY capturedAt DESC LIMIT 10)")
    suspend fun trimRawCaptures()

    @Query("SELECT * FROM raw_captures ORDER BY capturedAt DESC LIMIT 10")
    fun observeRawCaptures(): Flow<List<RawCaptureEntity>>
}

@Database(
    entities = [
        ShiftEntity::class, ChangeEntity::class, CoveredDayEntity::class,
        SourceStatusEntity::class, FourthNotificationEntity::class, RawCaptureEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ScheduleDao

    companion object {
        /**
         * Version 1 treated a past day selected in Fourth's date strip as the start of a covered
         * range, wrongly marking the days between it and today as OFF. Forget those past
         * "days off" that have no shift; they get re-read from Fourth instead.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """DELETE FROM covered_days WHERE day < lastSeenAt / 86400000
                       AND NOT EXISTS (SELECT 1 FROM shifts WHERE shifts.startUtc / 86400000 = covered_days.day)""",
                )
            }
        }

        /**
         * Version 2 mistook Fourth's Feed (whose hidden side menu lists "My Schedule") for the
         * schedule screen and saved its text as diagnostics. Delete every saved read that isn't
         * the schedule list itself.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM raw_captures WHERE text NOT LIKE '%Close My Schedule%'")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "fourthbetter.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
