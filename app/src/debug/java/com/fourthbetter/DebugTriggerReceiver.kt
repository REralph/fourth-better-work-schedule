package com.fourthbetter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fourthbetter.source.AlarmAdvisor
import com.fourthbetter.source.FourthNotificationListener
import com.fourthbetter.source.NightlyCheckReceiver
import kotlinx.coroutines.launch

/** adb shell am broadcast -a com.fourthbetter.debug.<ACTION> -p com.fourthbetter [--es title … --es text …] */
class DebugTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "com.fourthbetter.debug.NIGHTLY" -> NightlyCheckReceiver().onReceive(context, intent)
            "com.fourthbetter.debug.FOURTH_NOTIFICATION" -> FourthNotificationListener.handleFourthNotification(
                context, System.currentTimeMillis(), intent.getStringExtra("title"), intent.getStringExtra("text"),
            )
            // Applies a one-day snapshot through the real pipeline, e.g. --es date 2026-09-25 --es start 06:00 --es end 14:30
            "com.fourthbetter.debug.SIMULATE_CHANGE" -> {
                val app = context.applicationContext as FourthBetterApp
                val pending = goAsync()
                app.scope.launch {
                    try {
                        val zone = java.time.ZoneId.systemDefault()
                        val date = java.time.LocalDate.parse(intent.getStringExtra("date"))
                        val shifts = if (intent.getStringExtra("start") == null) emptyList() else listOf(
                            com.fourthbetter.model.Shift.of(
                                date, java.time.LocalTime.parse(intent.getStringExtra("start")), java.time.LocalTime.parse(intent.getStringExtra("end")),
                                zone, source = com.fourthbetter.model.Shift.SOURCE_FOURTH_SCREEN,
                            ),
                        )
                        val changes = app.repository.applySnapshot(
                            com.fourthbetter.model.ScheduleSnapshot(com.fourthbetter.model.Shift.SOURCE_FOURTH_SCREEN, setOf(date), shifts, java.time.ZonedDateTime.now(zone)),
                        )
                        android.util.Log.i("DebugTrigger", "Simulated snapshot for $date -> ${changes.size} change(s): $changes")
                        com.fourthbetter.source.Notifier.notifyChanges(context, changes)
                        AlarmAdvisor.check(context)
                    } finally { pending.finish() }
                }
            }
            // Runs the same background scan the 03:00 check uses (cover, read, return home), ignoring the time window.
            "com.fourthbetter.debug.BACKGROUND_SCAN" -> com.fourthbetter.source.SyncCoordinator.start(context, background = true)
            // Which window-mode options this phone lets an app use (pop-up investigation, 2026-11-11).
            "com.fourthbetter.debug.LIST_OPTIONS" -> {
                for (c in listOf(android.app.ActivityOptions::class.java)) {
                    c.methods.filter { m -> listOf("indow", "sem", "Launch", "Freeform", "PopOver", "Bounds").any { m.name.contains(it) } }
                        .sortedBy { it.name }.forEach { android.util.Log.i("PopupProbe", "${c.simpleName}.${it.name}(${it.parameterTypes.joinToString { t -> t.simpleName }})") }
                }
                runCatching { Class.forName("com.samsung.android.multiwindow.MultiWindowManager") }
                    .onSuccess { k -> k.methods.sortedBy { it.name }.forEach { android.util.Log.i("PopupProbe", "MWM.${it.name}(${it.parameterTypes.joinToString { t -> t.simpleName }})") } }
                    .onFailure { android.util.Log.i("PopupProbe", "no MultiWindowManager: $it") }
            }
            // Rings the work alarm silently (vibration only, a few seconds) after --el delay ms.
            "com.fourthbetter.debug.TEST_ALARM" -> com.fourthbetter.alarm.WorkAlarm.scheduleSilentTest(context, intent.getLongExtra("delay", 30_000))
            // Shows the scanning cover for ~12 s with made-up steps: opens nothing, reads nothing, lets touches through.
            "com.fourthbetter.debug.SCAN_COVER" -> com.fourthbetter.source.FourthScreenReaderService.previewCover()
            // Shows the "No shift changes" notification without checking anything.
            "com.fourthbetter.debug.NO_CHANGES" -> com.fourthbetter.source.Notifier.checkResult(context, 0)
            "com.fourthbetter.debug.DEV_MODE" -> (context.applicationContext as FourthBetterApp).settings.setDevMode(intent.getBooleanExtra("on", false))
            "com.fourthbetter.debug.PURGE_CHANGES" -> {
                val app = context.applicationContext as FourthBetterApp
                val pending = goAsync()
                app.scope.launch {
                    try { app.repository.purgeTestDataSince(intent.getLongExtra("since", Long.MAX_VALUE)) } finally { pending.finish() }
                }
            }
            "com.fourthbetter.debug.ALARM_CHECK" -> {
                val app = context.applicationContext as FourthBetterApp
                val pending = goAsync()
                app.scope.launch {
                    try {
                        if (intent.getBooleanExtra("reset", false)) context.getSharedPreferences("alarm", Context.MODE_PRIVATE).edit().clear().apply()
                        AlarmAdvisor.check(context)
                    } finally { pending.finish() }
                }
            }
        }
    }
}
