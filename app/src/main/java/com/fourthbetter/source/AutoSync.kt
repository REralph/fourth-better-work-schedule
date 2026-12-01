package com.fourthbetter.source

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.fourthbetter.FourthBetterApp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The one automatic schedule check, once a day at a time set in Settings (default 03:00).
 *
 * Fourth has no API, calendar feed or data export for staff: the schedule exists only inside
 * Fourth's own screen, and Android never lets an app read another app's screen while the phone is
 * locked. So the check can only read Fourth if the phone is unlocked during the hour after the check time.
 * Outside that window Fourth Better never opens Fourth by itself — it stays passive, capturing the
 * schedule whenever you open My Schedule in Fourth yourself, or when you tap ⟳.
 */
object AutoSync {
    private const val TAG = "AutoSync"
    private const val PREFS = "autosync"
    private val DEFAULT_TIME: LocalTime = LocalTime.of(3, 30)
    /** How long after the check time an unlock still lets the check run. */
    private const val WINDOW_MINUTES = 60L

    enum class Result { OK, LOCKED, FAILED, RUNNING }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(c: Context) = prefs(c).getBoolean("enabled", true)

    fun checkTime(c: Context): LocalTime =
        LocalTime.ofSecondOfDay(prefs(c).getInt("v2.checkMinute", DEFAULT_TIME.toSecondOfDay() / 60) * 60L)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()
        scheduleNext(c)
    }

    fun setCheckTime(c: Context, t: LocalTime) {
        prefs(c).edit().putInt("v2.checkMinute", t.toSecondOfDay() / 60).apply()
        scheduleNext(c)
    }

    fun lastNightlyResult(c: Context): Pair<Result, Long>? {
        val p = prefs(c)
        val at = p.getLong("nightlyAt", 0).takeIf { it != 0L } ?: return null
        return runCatching { Result.valueOf(p.getString("nightlyResult", "")!!) }.getOrNull()?.let { it to at }
    }

    fun nextCheck(c: Context): Long? = prefs(c).getLong("nextCheck", 0).takeIf { it != 0L }

    private fun record(c: Context, r: Result) {
        prefs(c).edit().putString("nightlyResult", r.name).putLong("nightlyAt", System.currentTimeMillis()).apply()
        Log.i(TAG, "Automatic check: $r")
    }

    fun recordSuccess(c: Context) = record(c, Result.OK)
    fun recordFailure(c: Context) = record(c, Result.FAILED)

    /** The start of the check window we're currently in, or null if outside it. Handles windows crossing midnight. */
    private fun currentWindowStart(c: Context, now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        val start = listOf(now.toLocalDate(), now.toLocalDate().minusDays(1))
            .map { it.atTime(checkTime(c)).atZone(now.zone) }
            .firstOrNull { !now.isBefore(it) && now.isBefore(it.plusMinutes(WINDOW_MINUTES)) }
        return start
    }

    /** This window's check still hasn't read Fourth (e.g. the phone was locked at the check time). */
    private fun pendingIn(c: Context, windowStart: ZonedDateTime): Boolean {
        val (r, at) = lastNightlyResult(c) ?: return true
        return at < windowStart.toInstant().toEpochMilli() || r == Result.LOCKED
    }

    /**
     * Runs the check only inside the hour after the check time, only when the phone is unlocked,
     * only if the automatic check is on, and only once per day. Returns true if a scan was started.
     */
    fun tryNightlyScan(c: Context): Boolean {
        if (!isEnabled(c) || SyncCoordinator.isRunning) return false
        val windowStart = currentWindowStart(c) ?: return false
        if (!pendingIn(c, windowStart)) return false
        val pm = c.getSystemService(PowerManager::class.java)
        val km = c.getSystemService(KeyguardManager::class.java)
        if (!pm.isInteractive || km.isKeyguardLocked || !FourthScreenReaderService.isConnected()) {
            record(c, Result.LOCKED)
            return false
        }
        record(c, Result.RUNNING)
        return SyncCoordinator.start(c, background = true)
    }

    fun scheduleNext(c: Context) {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var next = now.toLocalDate().atTime(checkTime(c)).atZone(zone)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, 10, Intent(c, NightlyCheckReceiver::class.java).setAction(ACTION_NIGHTLY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (!isEnabled(c)) {
            am.cancel(pi)
            prefs(c).edit().remove("nextCheck").apply()
            Log.i(TAG, "Automatic check is off")
            return
        }
        // Cancel the old midnight alarm from the previous version, if it's still registered.
        PendingIntent.getBroadcast(
            c, 10,
            Intent("com.fourthbetter.MIDNIGHT_SYNC").setComponent(ComponentName(c.packageName, "com.fourthbetter.source.MidnightReceiver")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )?.let { am.cancel(it); it.cancel() }
        // An inexact window needs no special permission and still fires in Doze (within ~5 min).
        am.setWindow(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), 5 * 60_000L, pi)
        prefs(c).edit().putLong("nextCheck", next.toInstant().toEpochMilli())
            // Retry state from the old "sync at next unlock" design, which caused Fourth to pop up.
            .remove("dueSince").remove("dueReason").remove("attempts").remove("lastAttempt")
            .remove("nextMidnight").remove("lastAutoSuccess")
            .apply()
        Log.i(TAG, "Next schedule check $next")
    }

    const val ACTION_NIGHTLY = "com.fourthbetter.NIGHTLY_CHECK"
}

/** Check time: re-check alarm advice from the stored schedule, and read Fourth if the phone is unlocked. */
class NightlyCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutoSync.scheduleNext(context)
        AutoSync.tryNightlyScan(context)
        val app = context.applicationContext as FourthBetterApp
        val pending = goAsync()
        app.scope.launch {
            try { AlarmAdvisor.check(context) } finally { pending?.finish() }
        }
    }
}

/** Re-arms the 03:00 check after a restart, an app update or a clock/time-zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutoSync.scheduleNext(context)
        // Alarms don't survive a restart, and a clock/time-zone change moves them: set the work alarm again.
        val app = context.applicationContext as FourthBetterApp
        val pending = goAsync()
        app.scope.launch {
            try { com.fourthbetter.alarm.WorkAlarm.reschedule(context) } finally { pending?.finish() }
        }
    }
}
