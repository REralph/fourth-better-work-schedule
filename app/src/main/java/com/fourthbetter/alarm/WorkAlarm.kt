package com.fourthbetter.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.data.WorkSourceStore
import com.fourthbetter.model.Shift
import com.fourthbetter.ui.MainActivity
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Fourth Better's own work alarm. One alarm is kept set at a time — the next working morning's,
 * from [WorkAlarmRule] — and it's re-set whenever the schedule changes, after it rings, after a
 * restart and when the clock or time zone changes. Days off simply have no alarm.
 *
 * Uses AlarmManager.setAlarmClock: exact, works in Doze, and shows the alarm icon in the status bar.
 */
object WorkAlarm {
    private const val TAG = "WorkAlarm"
    private const val PREFS = "workalarm"
    private const val REQUEST_RING = 30
    private const val REQUEST_SHOW = 31
    val SNOOZE: Duration = Duration.ofMinutes(10)

    const val EXTRA_SHIFT_START = "shiftStart"
    const val EXTRA_SHIFT_END = "shiftEnd"
    const val EXTRA_SILENT_TEST = "silentTest"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(c: Context) = prefs(c).getBoolean("enabled", true)

    /** The alarm currently set (epoch ms) and the shift start it's for, or null. */
    fun next(c: Context): Pair<Long, Long>? {
        val p = prefs(c)
        val at = p.getLong("nextAt", 0).takeIf { it != 0L } ?: return null
        return at to p.getLong("nextShiftStart", 0)
    }

    suspend fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).remove("snoozeUntil").apply()
        reschedule(c)
    }

    suspend fun reschedule(c: Context) {
        val app = c.applicationContext as FourthBetterApp
        schedule(c, app.repository.shifts.first())
    }

    fun schedule(c: Context, shifts: List<Shift>, now: ZonedDateTime = ZonedDateTime.now()) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (!WorkAlarmRule.isActive(isEnabled(c), WorkSourceStore.selectedOf(c))) {
            am.cancel(ringIntent(c, null))
            prefs(c).edit().remove("nextAt").remove("nextShiftStart").apply()
            Log.i(TAG, "Work alarm is off, or no work app is chosen")
            return
        }
        val next = WorkAlarmRule.nextAlarm(shifts, now)
        val snoozeUntil = prefs(c).getLong("snoozeUntil", 0).takeIf { it > now.toInstant().toEpochMilli() }
        val at = snoozeUntil ?: next?.second?.toInstant()?.toEpochMilli()
        if (at == null) {
            am.cancel(ringIntent(c, null))
            prefs(c).edit().remove("nextAt").remove("nextShiftStart").apply()
            Log.i(TAG, "No upcoming shift — no alarm set")
            return
        }
        val shift = next?.first
        val show = PendingIntent.getActivity(
            c, REQUEST_SHOW, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ringIntent(c, shift)) }
            .onSuccess {
                prefs(c).edit().putLong("nextAt", at).putLong("nextShiftStart", shift?.start?.toInstant()?.toEpochMilli() ?: 0).apply()
                Log.i(TAG, "Alarm set for ${Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())}" + if (snoozeUntil != null) " (snooze)" else "")
            }
            .onFailure { Log.w(TAG, "Couldn't set the alarm", it) }
    }

    /** Opens the ringing screen when the alarm goes off. */
    private fun ringIntent(c: Context, shift: Shift?): PendingIntent {
        val i = Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (shift != null) {
            i.putExtra(EXTRA_SHIFT_START, shift.start.toInstant().toEpochMilli())
            i.putExtra(EXTRA_SHIFT_END, shift.end.toInstant().toEpochMilli())
        }
        return PendingIntent.getActivity(c, REQUEST_RING, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Debug/testing only: rings silently (vibration only, a few seconds) after [delayMs], separate from the real alarm. */
    fun scheduleSilentTest(c: Context, delayMs: Long) {
        val i = Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_SILENT_TEST, true)
        val pi = PendingIntent.getActivity(c, REQUEST_RING + 10, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val show = PendingIntent.getActivity(c, REQUEST_SHOW, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis() + delayMs, show), pi)
    }

    suspend fun snooze(c: Context) {
        prefs(c).edit().putLong("snoozeUntil", System.currentTimeMillis() + SNOOZE.toMillis()).apply()
        reschedule(c)
    }

    suspend fun dismiss(c: Context) {
        prefs(c).edit().remove("snoozeUntil").apply()
        reschedule(c)
    }
}
