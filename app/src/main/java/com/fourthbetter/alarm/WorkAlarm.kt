package com.fourthbetter.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.data.WorkSourceStore
import com.fourthbetter.model.Shift
import com.fourthbetter.source.Notifier
import com.fourthbetter.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Fourth Better's own work alarm (the "auto alarm"). One alarm is kept set at a time — the next working day's,
 * from [WorkAlarmRule] and the user's [AlarmPlan] — and it's re-set whenever the schedule changes, after it rings, after a
 * restart and when the clock or time zone changes. Days off simply have no alarm.
 *
 * Uses AlarmManager.setAlarmClock: exact, works in Doze, and shows the alarm icon in the status bar. When it goes off it
 * wakes [AlarmReceiver], which starts [AlarmService]: the sound (the user's chosen music, or the phone's alarm sound) plus a
 * full-screen notification that opens the ringing screen over the lock screen (2026-12-05 — before, the alarm tried to open
 * the ringing screen directly, which Android may refuse for an app in the background, and only then started the sound).
 * It never touches the phone's own Clock app or its alarms.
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
    /** A test ring from the ⏰ page: stops on Snooze or Dismiss without snoozing or touching the real alarm. */
    const val EXTRA_TEST = "test"
    private const val REQUEST_TEST = 40
    /** "Alarm set 10:00 for work" is shown once the alarm is this close, so it's about the next working day and not one far off. */
    private val ANNOUNCE_WITHIN: Duration = Duration.ofHours(30)

    /** The alarm Android has accepted: when it rings and the start of the shift it's for (epoch ms). */
    data class SetAlarm(val at: Long, val shiftStart: Long)

    private val _current = MutableStateFlow<SetAlarm?>(null)
    /** The alarm that is really set now, or null (off, nothing to set, refused, or snoozing). Known from app start, as [schedule] runs then. */
    val current: StateFlow<SetAlarm?> = _current

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(c: Context) = prefs(c).getBoolean("enabled", true)

    /** The alarm currently set (epoch ms) and the shift start it's for, or null. */
    fun next(c: Context): Pair<Long, Long>? {
        val p = prefs(c)
        val at = p.getLong("nextAt", 0).takeIf { it != 0L } ?: return null
        return at to p.getLong("nextShiftStart", 0)
    }

    /** The auto alarm's times, one per kind of shift (the ⏰ page, PAGE-006); [AlarmPlan.DEFAULT] until changed. */
    fun plan(c: Context): AlarmPlan {
        val p = prefs(c)
        fun read(kind: ShiftKind): AlarmChoice {
            val def = AlarmPlan.DEFAULT[kind]
            return AlarmChoice(p.getBoolean("plan.${kind.name}.before", def.beforeShift), p.getInt("plan.${kind.name}.minutes", def.minutes))
        }
        return AlarmPlan(read(ShiftKind.MORNING), read(ShiftKind.MIDDAY), read(ShiftKind.AFTERNOON))
    }

    /** Saves the times (cheap, so it can follow a finger on the dial); call [reschedule] afterwards to move the alarm itself. */
    fun savePlan(c: Context, plan: AlarmPlan) {
        val e = prefs(c).edit()
        ShiftKind.entries.forEach { kind ->
            e.putBoolean("plan.${kind.name}.before", plan[kind].beforeShift).putInt("plan.${kind.name}.minutes", plan[kind].minutes)
        }
        e.apply()
    }

    /** The chosen alarm sound: a sound from the phone's alarm-sound list or a music file, or null for the phone's default alarm sound. */
    fun soundUri(c: Context): Uri? = prefs(c).getString("sound.uri", null)?.let { Uri.parse(it) }

    /** What to call the chosen sound ("Default alarm sound" when none is chosen). */
    fun soundName(c: Context): String = prefs(c).getString("sound.name", null) ?: "Default alarm sound"

    fun setSound(c: Context, uri: Uri?, name: String?) {
        prefs(c).edit().apply {
            if (uri == null) remove("sound.uri").remove("sound.name") else putString("sound.uri", uri.toString()).putString("sound.name", name)
        }.apply()
    }

    suspend fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).remove("snoozeUntil").remove("announcedAt").apply()
        Notifier.clearAlarm(c) // what it said (set, or not set) is no longer true
        reschedule(c)
    }

    suspend fun reschedule(c: Context) {
        val app = c.applicationContext as FourthBetterApp
        schedule(c, app.repository.shifts.first())
    }

    fun schedule(c: Context, shifts: List<Shift>, now: ZonedDateTime = ZonedDateTime.now()) {
        val am = c.getSystemService(AlarmManager::class.java)
        cancelOldStyleAlarm(c, am)
        var set: SetAlarm? = null
        try {
            set = setNext(c, am, shifts, now)
        } finally {
            _current.value = set
        }
    }

    /** Sets, moves or cancels the alarm; what it's now set for, or null. */
    private fun setNext(c: Context, am: AlarmManager, shifts: List<Shift>, now: ZonedDateTime): SetAlarm? {
        if (!WorkAlarmRule.isActive(isEnabled(c), WorkSourceStore.selectedOf(c))) {
            am.cancel(ringIntent(c, null))
            prefs(c).edit().remove("nextAt").remove("nextShiftStart").apply()
            announce(c, null, now)
            Log.i(TAG, "Work alarm is off, or no work app is chosen")
            return null
        }
        val next = WorkAlarmRule.nextAlarm(shifts, now, plan(c))
        val snoozeUntil = prefs(c).getLong("snoozeUntil", 0).takeIf { it > now.toInstant().toEpochMilli() }
        val at = snoozeUntil ?: next?.second?.toInstant()?.toEpochMilli()
        if (at == null) {
            am.cancel(ringIntent(c, null))
            prefs(c).edit().remove("nextAt").remove("nextShiftStart").apply()
            announce(c, null, now)
            Log.i(TAG, "No upcoming shift — no alarm set")
            return null
        }
        val shift = next?.first
        val show = PendingIntent.getActivity(
            c, REQUEST_SHOW, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val accepted = runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ringIntent(c, shift)) }
            .onSuccess {
                prefs(c).edit().putLong("nextAt", at).putLong("nextShiftStart", shift?.start?.toInstant()?.toEpochMilli() ?: 0).apply()
                announce(c, at, now)
                Log.i(TAG, "Alarm set for ${Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())}" + if (snoozeUntil != null) " (snooze)" else "")
            }
            .onFailure { Log.w(TAG, "Couldn't set the alarm", it) }
            .isSuccess
        return shift?.takeIf { accepted && snoozeUntil == null }?.let { SetAlarm(at, it.start.toInstant().toEpochMilli()) }
    }

    /**
     * Says once that the alarm is set for [at] (a silent notification), and takes that down when it stops being true: the alarm
     * moved far off, or there is none. Only called after Android accepted the alarm. The same alarm is never announced twice.
     */
    private fun announce(c: Context, at: Long?, now: ZonedDateTime) {
        val p = prefs(c)
        if (at == null || at - now.toInstant().toEpochMilli() > ANNOUNCE_WITHIN.toMillis()) {
            if (p.contains("announcedAt")) {
                p.edit().remove("announcedAt").apply()
                Notifier.clearAlarm(c)
            }
            return
        }
        if (p.getLong("announcedAt", 0) == at) return
        if (Notifier.alarmSet(c, Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))) p.edit().putLong("announcedAt", at).apply()
    }

    /** Wakes [AlarmReceiver] when the alarm goes off. */
    private fun ringIntent(c: Context, shift: Shift?): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java)
        if (shift != null) {
            i.putExtra(EXTRA_SHIFT_START, shift.start.toInstant().toEpochMilli())
            i.putExtra(EXTRA_SHIFT_END, shift.end.toInstant().toEpochMilli())
        }
        return PendingIntent.getBroadcast(c, REQUEST_RING, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * Builds up to 2026-12-01 set the alarm to open the ringing screen directly. Android keeps a set alarm through an app
     * update, so that old one is cancelled here, or it would go off beside the new one.
     */
    private fun cancelOldStyleAlarm(c: Context, am: AlarmManager) {
        listOf(REQUEST_RING, REQUEST_RING + 10).forEach { code ->
            PendingIntent.getActivity(c, code, Intent(c, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
                ?.let { am.cancel(it); it.cancel() }
        }
    }

    /**
     * A test ring after [delayMs] through exactly the same path as the real alarm (sound, vibration, full-screen screen), so the
     * user can check it works. Separate from the real alarm, which stays set. [silent]: vibration only, a few seconds (debug).
     */
    fun scheduleTest(c: Context, delayMs: Long, silent: Boolean = false) {
        val i = Intent(c, AlarmReceiver::class.java).putExtra(EXTRA_TEST, true).putExtra(EXTRA_SILENT_TEST, silent)
        val pi = PendingIntent.getBroadcast(c, REQUEST_TEST, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val show = PendingIntent.getActivity(c, REQUEST_SHOW, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis() + delayMs, show), pi)
        Log.i(TAG, "Test alarm in ${delayMs / 1000} s" + if (silent) " (silent)" else "")
    }

    /** Debug only: rings silently (vibration only, a few seconds) after [delayMs]. */
    fun scheduleSilentTest(c: Context, delayMs: Long) = scheduleTest(c, delayMs, silent = true)

    suspend fun snooze(c: Context) {
        prefs(c).edit().putLong("snoozeUntil", System.currentTimeMillis() + SNOOZE.toMillis()).apply()
        reschedule(c)
    }

    suspend fun dismiss(c: Context) {
        prefs(c).edit().remove("snoozeUntil").apply()
        reschedule(c)
    }
}
