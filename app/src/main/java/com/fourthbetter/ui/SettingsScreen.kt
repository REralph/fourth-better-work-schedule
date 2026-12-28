package com.fourthbetter.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import com.fourthbetter.source.AutoSync
import com.fourthbetter.source.FourthNotificationListener
import com.fourthbetter.source.FourthScreenReaderService
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun SettingsScreen(d: AppData, app: FourthBetterApp, resumeTick: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val s = d.settings
    fun set(t: (RoutineSettings) -> RoutineSettings) = app.settings.update(t)
    val devMode by app.settings.devMode.collectAsStateWithLifecycle()

    // Re-evaluated on every resume (resumeTick) so returning from system settings updates these.
    val a11yOn = remember(resumeTick) { FourthScreenReaderService.isEnabled(context) }
    var autoOn by remember(resumeTick) { mutableStateOf(AutoSync.isEnabled(context)) }
    var checkTime by remember(resumeTick) { mutableStateOf(AutoSync.checkTime(context)) }
    val workApp by app.workSource.selected.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackRow("Settings", onBack)

        // Which app the rota is read from, and its connection (SRC-001). First, because nothing else works until it is connected.
        WorkScheduleCard(d, app, resumeTick)

        // Only shown when something Fourth Better needs is switched off (and Fourth is the app the rota comes from).
        if (!a11yOn && workApp == com.fourthbetter.source.WorkApp.FOURTH) {
            Card(accent = Palette.warn, modifier = Modifier.devRef("FOURTH-001")) {
                Text("Fourth access is off", color = Palette.warn, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Needed to read your schedule from Fourth.", color = Palette.dim, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                    Text("Turn on")
                }
            }
        }

        Card(modifier = Modifier.devRef("SET-001")) {
            SectionTitle("Schedule")
            DurationSetting("Getting ready before work", s.gettingReady, step = 5) { v -> set { it.copy(gettingReady = v) } }
            DurationSetting("Getting ready at the least", s.leastGettingReady, step = 5) { v -> set { it.copy(leastGettingReady = v) } }
            DurationSetting("Travel to work", s.travelToWork, step = 5) { v -> set { it.copy(travelToWork = v) } }
            DurationSetting("Travel home", s.travelHome, step = 5) { v -> set { it.copy(travelHome = v) } }
            DurationSetting("Personal time before sleep", s.minPersonalTime, step = 15) { v -> set { it.copy(minPersonalTime = v) } }
        }

        Card(modifier = Modifier.devRef("SET-002")) {
            SectionTitle("Sleep")
            DurationSetting("Sleep target", s.targetSleep, step = 15) { v -> set { it.copy(targetSleep = v) } }
            TimeSetting("Latest bedtime", s.latestBedtime, step = 15) { v -> set { it.copy(latestBedtime = v) } }
        }

        Card(modifier = Modifier.devRef("ALARM-003")) {
            SectionTitle("Work alarm")
            var alarmOn by remember(resumeTick) { mutableStateOf(com.fourthbetter.alarm.WorkAlarm.isEnabled(context)) }
            val scope = rememberCoroutineScope()
            SwitchRow("Work alarm", alarmOn) { on ->
                alarmOn = on
                scope.launch { com.fourthbetter.alarm.WorkAlarm.setEnabled(context, on) }
            }
            if (alarmOn && workApp == null) {
                Text("Not ringing yet: choose your work app above — the alarm follows its schedule.", color = Palette.warn, fontSize = 13.sp)
            }
            if (alarmOn && workApp != null) {
                val plan = remember(resumeTick) { com.fourthbetter.alarm.WorkAlarm.plan(context) }
                val next = remember(resumeTick, d.shifts, alarmOn) { com.fourthbetter.alarm.WorkAlarmRule.nextAlarm(d.shifts, d.now, plan) }
                Text(
                    next?.let { (shift, at) -> "Next: ${fmtDay(at.toLocalDate())} ${fmtTime(at)} · for the ${fmtTime(shift.start)} shift" }
                        ?: "No upcoming shift — no alarm set",
                    color = Palette.text, fontSize = 14.sp,
                )
                Text(
                    com.fourthbetter.alarm.ShiftKind.entries.joinToString(" · ") { "${it.title}: ${plan[it].summary()}" } +
                        ". Days off: no alarm. Hold ⏰ at the top of the main page for the times, the alarm sound and a test ring.",
                    color = Palette.dim, fontSize = 12.sp,
                )
            }
        }

        Card(modifier = Modifier.devRef("SYNC-001")) {
            SectionTitle("Automatic schedule check")
            SwitchRow("Automatic check", autoOn) {
                autoOn = it
                AutoSync.setEnabled(context, it)
            }
            if (autoOn) {
                TimeSetting("Check time", checkTime, step = 30) {
                    checkTime = it
                    AutoSync.setCheckTime(context, it)
                }
                Text(
                    "Once a day: if your phone is unlocked between ${fmtClock(checkTime)} and ${fmtClock(checkTime.plusHours(1))}, " +
                        "Fourth Better reads your schedule from Fourth. Fourth is never opened at any other time.",
                    color = Palette.dim, fontSize = 12.sp,
                )
            }
        }

        Card(modifier = Modifier.devRef("DEV-001")) {
            SectionTitle("Developer")
            SwitchRow("Developer Mode", devMode) { app.settings.setDevMode(it) }
        }

        if (devMode) DeveloperTools(d, app, resumeTick)
        Spacer(Modifier.height(8.dp))
    }
}

private fun fmtClock(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

/** "8 hours", "1 hour", "30 minutes", "1h 30m". */
private fun fmtSetting(d: Duration): String {
    val m = d.toMinutes()
    return when {
        m == 0L -> "0 minutes"
        m % 60 == 0L -> if (m == 60L) "1 hour" else "${m / 60} hours"
        m < 60 -> "$m minutes"
        else -> fmtDur(d)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Palette.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TimeSetting(label: String, value: LocalTime, step: Long, onChange: (LocalTime) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Palette.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        StepButton("−") { onChange(value.minusMinutes(step)) }
        Text(fmtClock(value), color = Palette.work, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(96.dp).padding(horizontal = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+") { onChange(value.plusMinutes(step)) }
    }
}

@Composable
private fun DurationSetting(label: String, value: Duration, step: Long, onChange: (Duration) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Palette.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        StepButton("−") { onChange(maxOf(Duration.ZERO, value.minusMinutes(step))) }
        Text(fmtSetting(value), color = Palette.work, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(96.dp).padding(horizontal = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+") { onChange(value.plusMinutes(step)) }
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.width(44.dp).height(36.dp)) {
        Text(label, color = Palette.text, fontSize = 18.sp)
    }
}

/**
 * Developer Mode only: the technical cards that used to clutter Settings — connection status,
 * notification access, Work-alarm explanation, sync status, the phone's next alarm, the manual
 * fallback, diagnostics and the reference-code legend. All functionality is unchanged.
 */
@Composable
private fun DeveloperTools(d: AppData, app: FourthBetterApp, resumeTick: Int) {
    val context = LocalContext.current
    val s = d.settings
    val a11yOn = remember(resumeTick) { FourthScreenReaderService.isEnabled(context) }
    val listenerOn = remember(resumeTick) { FourthNotificationListener.isEnabled(context) }
    var notifPermission by remember(resumeTick) {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifPermission = it }

    Text("DEVELOPER TOOLS", color = Palette.bad, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

    Card(accent = if (a11yOn) Palette.ok else Palette.warn, modifier = Modifier.devRef("FOURTH-002")) {
        StatusRow("Fourth screen reading", "Accessibility access, restricted to the Fourth app.", if (a11yOn) Palette.ok else Palette.warn, if (a11yOn) "ON" else "OFF")
        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility settings") }
    }

    Card(accent = if (listenerOn) Palette.ok else Palette.warn, modifier = Modifier.devRef("NOTIF-001")) {
        StatusRow("Fourth notifications", "Notices Fourth's schedule notifications. Other apps are ignored.", if (listenerOn) Palette.ok else Palette.warn, if (listenerOn) "ON" else "OFF")
        OutlinedButton(onClick = {
            val intent = if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, FourthNotificationListener.component(context).flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            runCatching { context.startActivity(intent) }.onFailure { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }) { Text("Notification access settings") }
        if (!notifPermission) {
            Button(
                onClick = { if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                colors = ButtonDefaults.buttonColors(containerColor = Palette.work, contentColor = Color.Black),
            ) { Text("Allow Fourth Better's own alerts") }
        }
    }

    Card(modifier = Modifier.devRef("ALARM-001")) {
        SectionTitle("Work alarm")
        Text(
            "Fourth Better rings its own work alarm (Settings → Work alarm). Samsung Clock's alarms can't be read or edited by other apps (signature|privileged permissions), so your old Samsung \"Work\" alarm isn't touched.",
            color = Palette.dim, fontSize = 12.sp,
        )
        OutlinedButton(onClick = { runCatching { context.startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } }) { Text("Open Clock alarms") }
        val next = remember(resumeTick) { context.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock }
        KV("Phone's next alarm", next?.let { fmtStamp(it.triggerTime) } ?: "none")
    }

    Card(modifier = Modifier.devRef("SYNC-002")) {
        SectionTitle("Sync status")
        val st = d.screenStatus
        val nightly = remember(resumeTick) { AutoSync.lastNightlyResult(context) }
        KV("Next automatic check", AutoSync.nextCheck(context)?.let { fmtStamp(it) } ?: "off")
        KV(
            "Last automatic check",
            nightly?.let { (r, at) ->
                fmtStamp(at) + " · " + when (r) {
                    AutoSync.Result.OK -> "read Fourth"
                    AutoSync.Result.LOCKED -> "phone locked, skipped"
                    AutoSync.Result.FAILED -> "failed"
                    AutoSync.Result.RUNNING -> "running"
                }
            } ?: "not yet",
        )
        KV("Last successful sync", st?.lastSuccessAt?.let { fmtStamp(it) } ?: "never")
        KV("Last attempt", st?.lastAttemptAt?.let { fmtStamp(it) } ?: "never")
        st?.lastError?.let { KV("Last error", it, valueColor = Palette.bad) }
        KV("Last Fourth notification", d.notifStatus?.lastEventAt?.let { fmtStamp(it) } ?: "none seen")
        KV("Days captured", d.covered.size.toString())
    }

    Card(modifier = Modifier.devRef("SET-003")) {
        SectionTitle("Calculation")
        DurationSetting("Severe sleep deficit over", s.severeDeficit, step = 15) { v -> app.settings.update { it.copy(severeDeficit = v) } }
        KV("Minimum gap between shifts", fmtDur(s.minimumGapForTarget))
    }

    ManualShiftCard(app)
    Diagnostics(d)
    Card(modifier = Modifier.devRef("DEV-002")) {
        SectionTitle("Reference codes")
        Text(
            "PAGE pages · HDR main header · CAL calendar · SCH schedule · BTN buttons · SET settings sections · " +
                "SYNC automatic check / sync status · SRC work schedule (which app, connection) · FOURTH Fourth connection · NOTIF notifications · ALARM Work alarm · " +
                "MAN manual shift · DIAG diagnostics · DEV developer · NTF Fourth Better's notifications. " +
                "Everything inside a section belongs to that section's code.",
            color = Palette.dim, fontSize = 11.sp,
        )
    }
}

/** Manual fallback only — the schedule normally comes from Fourth. */
@Composable
private fun ManualShiftCard(app: FourthBetterApp) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var start by remember { mutableStateOf("14:00") }
    var end by remember { mutableStateOf("22:30") }
    var msg by remember { mutableStateOf<String?>(null) }
    Card(modifier = Modifier.devRef("MAN-001")) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Manual fallback: add a shift")
            Spacer(Modifier.weight(1f))
            Text(if (open) "▲" else "▼", color = Palette.dim)
        }
        if (open) {
            Text("Only for when Fourth can't be read. A later Fourth sync replaces the days it covers.", color = Palette.dim, fontSize = 12.sp)
            OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row {
                OutlinedTextField(start, { start = it }, label = { Text("Start HH:MM") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(end, { end = it }, label = { Text("End HH:MM") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                val shift = runCatching {
                    Shift.of(LocalDate.parse(date.trim()), LocalTime.parse(start.trim()), LocalTime.parse(end.trim()), ZoneId.systemDefault())
                }.getOrNull()
                if (shift == null) {
                    msg = "Couldn't read that — use 2026-09-30 and 14:00"
                } else {
                    scope.launch { app.repository.addManualShift(shift, System.currentTimeMillis()) }
                    msg = "Added ${fmtDay(shift.date)} ${fmtRange(shift)}"
                }
            }) { Text("Add shift") }
            msg?.let { Text(it, color = Palette.dim, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun Diagnostics(d: AppData) {
    var open by remember { mutableStateOf(false) }
    Card(modifier = Modifier.devRef("DIAG-001")) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Diagnostics")
            Spacer(Modifier.weight(1f))
            Text(if (open) "▲" else "▼", color = Palette.dim)
        }
        if (open) {
            Text("Recent Fourth notifications", color = Palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            if (d.notifications.isEmpty()) Text("None seen yet.", color = Palette.dim, fontSize = 12.sp)
            d.notifications.take(10).forEach {
                Text(
                    "${fmtStamp(it.postedAt)}${if (it.looksLikeScheduleChange) " [schedule]" else ""}: ${listOfNotNull(it.title, it.text).joinToString(" — ")}",
                    color = Palette.dim, fontSize = 12.sp,
                )
            }
            Text("Recent My Schedule reads", color = Palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            if (d.rawCaptures.isEmpty()) Text("None yet.", color = Palette.dim, fontSize = 12.sp)
            d.rawCaptures.take(5).forEach {
                Text("${fmtStamp(it.capturedAt)} — ${it.result}", color = Palette.dim, fontSize = 12.sp)
                Text(
                    it.text.replace(Regex("[\\uE000-\\uF8FF]"), "·").take(1200),
                    color = Palette.dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
    }
}
