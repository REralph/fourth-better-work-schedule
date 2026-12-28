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
import com.fourthbetter.engine.Planner
import com.fourthbetter.engine.ShiftChange
import com.fourthbetter.ui.MainActivity
import com.fourthbetter.ui.fmtDay
import com.fourthbetter.ui.fmtDur
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime

/** Fourth Better's own notifications. */
object Notifier {
    private const val CH_CHANGES = "changes"
    private const val CH_SYNC = "sync"
    private const val CH_ALARM = "alarm"
    private const val CH_ALARM_SET = "alarm_set"
    const val EXTRA_SYNC = "com.fourthbetter.SYNC"

    private const val ID_CHANGES_BASE = 1000
    private const val ID_SYNC = 2
    private const val ID_ALARM = 3

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_CHANGES, "Shift changes", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "Work alarm reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM_SET, "Alarm set", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_SYNC, "Fourth updates and checks", NotificationManager.IMPORTANCE_LOW))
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
    fun promptSync(context: Context) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_SYNC)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-003"))
            .setContentTitle(NoticeText.fourthUpdate.title)
            .setContentText(NoticeText.fourthUpdate.text)
            .setContentIntent(openApp(context, 1, sync = true))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID_SYNC, n)
    }

    /**
     * A check of Fourth has finished: with nothing changed, a quiet "No shift changes" takes the place of the "Fourth sent an
     * update" prompt; with [upcomingChanges] the prompt just goes, as [notifyChanges] has told each one.
     */
    fun checkResult(context: Context, upcomingChanges: Int) {
        if (upcomingChanges > 0) {
            NotificationManagerCompat.from(context).cancel(ID_SYNC)
            return
        }
        if (!canPost(context)) return
        val notice = NoticeText.noChanges(ZonedDateTime.now())
        val n = NotificationCompat.Builder(context, CH_SYNC)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-004"))
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setContentIntent(openApp(context, 2))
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
        val future = NoticeText.upcoming(changes, now.toLocalDate())
        if (future.isEmpty()) return

        val app = context.applicationContext as FourthBetterApp
        val shifts = app.repository.shifts.first()
        val covered = app.repository.coveredDays.first()
        val settings = app.settings.settings.value
        val from = future.minOf { it.date }.minusDays(1)
        val days = Planner.days(from, (future.maxOf { it.date }.toEpochDay() - from.toEpochDay() + 3).toInt(), shifts, covered, settings, app.lateNights.beds.value)
        val allPlans = days.flatMap { it.shifts }

        for (c in future) {
            // Only when it costs sleep, a second line: before this shift, or before the next day's (a later finish).
            val shortSleep = allPlans.filter { it.shift.date == c.date || it.shift.date == c.date.plusDays(1) }
                .firstOrNull { it.rest.sleepShort }
                ?.let { "Only ${fmtDur(it.rest.sleep)} sleep before ${fmtDay(it.shift.date)}" }
            val notice = NoticeText.change(c, isEarlyShiftChange(c))
            val n = NotificationCompat.Builder(context, CH_CHANGES)
                .setSmallIcon(R.drawable.ic_launcher)
                .setSubText(devSub(context, "NTF-001"))
                .setContentTitle(notice.title)
                .setContentText(notice.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(notice.text, shortSleep).joinToString("\n")))
                .setContentIntent(openApp(context, 100 + (c.date.toEpochDay() % 1000).toInt()))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(ID_CHANGES_BASE + (c.date.toEpochDay() % 1000).toInt(), n)
        }
    }

    /** Fourth Better's alarm has been set for [at]: a silent confirmation. False if notifications aren't allowed. */
    fun alarmSet(context: Context, at: ZonedDateTime): Boolean {
        if (!canPost(context)) return false
        val notice = NoticeText.alarmSet(at)
        val n = NotificationCompat.Builder(context, CH_ALARM_SET)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-005"))
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setContentIntent(openApp(context, 3))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID_ALARM, n)
        return true
    }

    /** Takes down the alarm notification (set or advice) once it's no longer true. */
    fun clearAlarm(context: Context) = NotificationManagerCompat.from(context).cancel(ID_ALARM)

    /** Only while Fourth Better's own alarm is switched off. */
    fun alarmAdvice(context: Context, advice: AlarmAdvisor.Advice) {
        if (!canPost(context)) return
        val notice = when (advice) {
            is AlarmAdvisor.Advice.SetTo -> NoticeText.alarmOff(advice.plan.rest.wakeUp)
            is AlarmAdvisor.Advice.DayOff -> NoticeText.dayOff(advice.date)
        }
        val n = NotificationCompat.Builder(context, CH_ALARM)
            .setSmallIcon(R.drawable.ic_launcher)
            .setSubText(devSub(context, "NTF-002"))
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setContentIntent(openClock(context))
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
