package com.fourthbetter.source

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.R
import com.fourthbetter.engine.ChangeType
import com.fourthbetter.engine.Planner
import com.fourthbetter.engine.ShiftChange
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.ui.MainActivity
import com.fourthbetter.ui.fmtDay
import com.fourthbetter.ui.fmtDur
import com.fourthbetter.ui.fmtRange
import com.fourthbetter.ui.fmtTime
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Fourth Better's own notifications. */
object Notifier {
    private const val CH_CHANGES = "changes"
    private const val CH_SYNC = "sync"
    private const val CH_ALARM = "alarm"
    const val EXTRA_SYNC = "com.fourthbetter.SYNC"

    private const val ID_CHANGES_BASE = 1000
    private const val ID_SYNC = 2
    private const val ID_ALARM = 3

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_CHANGES, "Shift changes", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "Work alarm reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_SYNC, "Refresh prompts", NotificationManager.IMPORTANCE_LOW))
    }

    /** Developer Mode: the notification's reference code, shown as its small subtext. */
    private fun devSub(context: Context, code: String): String? =
        code.takeIf { context.getSharedPreferences("routine", Context.MODE_PRIVATE).getBoolean("devMode", false) }

    private fun canPost(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context, requestCode: Int, sync: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (sync) intent.putExtra(EXTRA_SYNC, true)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun openClock(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 20, Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** A Fourth schedule notification arrived: quiet, one-tap refresh. Nothing opens by itself. */
    fun promptSync(context: Context, fourthText: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_SYNC)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-003"))
            .setContentTitle("Fourth sent a schedule update")
            .setContentText("Tap to refresh Fourth Better")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Tap to refresh Fourth Better now, or it will update at the next automatic check.\n\nFourth said: $fourthText"))
            .setContentIntent(openApp(context, 1, sync = true))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID_SYNC, n)
    }

    /**
     * One notification per changed day, for future shifts only. Changes are recorded exactly once
     * (the schedule is diffed against what was stored), so the same change is never notified twice.
     */
    suspend fun notifyChanges(context: Context, changes: List<ShiftChange>) {
        if (!canPost(context)) return
        val now = ZonedDateTime.now()
        val future = changes.filter { !it.date.isBefore(now.toLocalDate()) }
        if (future.isEmpty()) return

        val app = context.applicationContext as FourthBetterApp
        val shifts = app.repository.shifts.first()
        val covered = app.repository.coveredDays.first()
        val settings = app.settings.settings.value
        val from = future.minOf { it.date }.minusDays(1)
        val days = Planner.days(from, (future.maxOf { it.date }.toEpochDay() - from.toEpochDay() + 3).toInt(), shifts, covered, settings)
        val allPlans = days.flatMap { it.shifts }

        for (c in future) {
            val weekday = c.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)
            val headline = when (c.type) {
                ChangeType.CHANGED -> "Your $weekday shift has changed from ${fmtRange(c.old!!)} to ${fmtRange(c.new!!)}."
                ChangeType.ADDED -> "New shift on $weekday ${fmtDay(c.date)}: ${fmtRange(c.new!!)}."
                ChangeType.REMOVED -> "Your $weekday shift (${fmtRange(c.old!!)}) has been removed — you're now OFF."
            }
            val lines = mutableListOf(headline)

            // Sleep before the new shift, and before the shift after it (a later finish can hurt the next morning).
            val affected = allPlans.filter { it.shift.date == c.date || it.shift.date == c.date.plusDays(1) }
            affected.firstOrNull { it.rest.sleepShort }?.let { p ->
                lines += "Your ${if (p.shift.date == c.date) "new shift" else "${fmtDay(p.shift.date)} shift"} may only allow approximately ${fmtDur(p.rest.sleep)} of sleep (${fmtDur(p.rest.deficit)} short)."
            }
            c.new?.let { ns -> allPlans.firstOrNull { it.shift.sameTimesAs(ns) } }?.let {
                lines += if (com.fourthbetter.alarm.WorkAlarm.isEnabled(context)) {
                    "Your alarm has moved to ${fmtTime(com.fourthbetter.alarm.WorkAlarmRule.alarmFor(it.shift.start))}."
                } else {
                    "Wake ${fmtTime(it.rest.wakeUp)} — set your Work alarm to ${fmtTime(it.rest.wakeUp)}."
                }
            }

            val early = isEarlyShiftChange(c)
            val n = NotificationCompat.Builder(context, CH_CHANGES)
                .setSmallIcon(R.drawable.ic_launcher)
                .setSubText(devSub(context, "NTF-001"))
                .setContentTitle(if (early) "⚠ Shift changed to an early start" else "Shift changed")
                .setContentText(headline)
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
                .setContentIntent(openApp(context, 100 + (c.date.toEpochDay() % 1000).toInt()))
                .addAction(0, "Open alarms", openClock(context))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(ID_CHANGES_BASE + (c.date.toEpochDay() % 1000).toInt(), n)
        }
    }

    fun alarmAdvice(context: Context, advice: AlarmAdvisor.Advice, s: RoutineSettings) {
        if (!canPost(context)) return
        val (title, body) = when (advice) {
            is AlarmAdvisor.Advice.SetTo -> {
                val p = advice.plan
                "Work alarm: ${fmtTime(p.rest.wakeUp)}" to
                    "Set your Work alarm to ${fmtTime(p.rest.wakeUp)} for ${fmtDay(p.shift.date)} ${fmtRange(p.shift)} " +
                    "(${fmtDur(java.time.Duration.between(p.rest.wakeUp, p.shift.start))} before your ${fmtTime(p.shift.start)} start)."
            }
            is AlarmAdvisor.Advice.DayOff ->
                "No shift ${fmtDay(advice.date)}" to "You're OFF ${fmtDay(advice.date)} — switch your Work alarm off if it repeats."
        }
        val n = NotificationCompat.Builder(context, CH_ALARM)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-002"))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openClock(context))
            .addAction(0, "Open alarms", openClock(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID_ALARM, n)
    }

    /** An afternoon/evening shift moved to a morning start (or any start moved 3h+ earlier). */
    fun isEarlyShiftChange(c: ShiftChange): Boolean {
        val old = c.old ?: return false
        val new = c.new ?: return false
        val oldStart = old.start.toLocalTime()
        val newStart = new.start.toLocalTime()
        val movedEarlier = java.time.Duration.between(newStart, oldStart).toHours() >= 3
        return movedEarlier || (oldStart.hour >= 12 && newStart.hour < 10)
    }
}
