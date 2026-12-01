package com.fourthbetter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fourthbetter.source.AutoSync
import com.fourthbetter.source.SyncCoordinator
import java.time.LocalTime

/**
 * PAGE-004, opened by holding the ⟳ button: when Fourth Better checks Fourth by itself each day,
 * plus how fresh the schedule is (the detail the coloured ⟳ only hints at).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoCheckScreen(d: AppData, resumeTick: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    var autoOn by remember(resumeTick) { mutableStateOf(AutoSync.isEnabled(context)) }
    val saved = remember(resumeTick) { AutoSync.checkTime(context) }
    val picker = rememberTimePickerState(initialHour = saved.hour, initialMinute = saved.minute, is24Hour = true)
    var shownNext by remember { mutableStateOf(AutoSync.nextCheck(context)) }

    // Every change on the clock face is saved straight away and the daily check re-set.
    LaunchedEffect(picker.hour, picker.minute) {
        val t = LocalTime.of(picker.hour, picker.minute)
        if (t != AutoSync.checkTime(context)) {
            AutoSync.setCheckTime(context, t)
            shownNext = AutoSync.nextCheck(context)
        }
    }

    val f = freshness(d, remember(d.now, d.screenStatus) { AutoSync.lastNightlyResult(context) })
    val running = d.sync is SyncCoordinator.State.Running
    val fresh = f.level == FreshLevel.FRESH && d.sync !is SyncCoordinator.State.Failed

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackRow("Automatic check", onBack)

        Card(accent = if (fresh) Palette.ok else Palette.warn, modifier = Modifier.devRef("SYNC-004")) {
            Text(
                when (val s = d.sync) {
                    is SyncCoordinator.State.Running -> "Checking Fourth now…"
                    is SyncCoordinator.State.Failed -> "Last check failed: ${s.message}"
                    else -> f.title
                },
                color = if (fresh) Palette.text else Palette.warn, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            )
            f.detail?.let { Text(it, color = Palette.dim, fontSize = 13.sp) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { SyncCoordinator.start(context) },
                enabled = !running,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.work, contentColor = Color.Black),
                modifier = Modifier.devRef("BTN-006"),
            ) { Text(if (running) "Checking…" else "Check now") }
        }

        Card(modifier = Modifier.devRef("SYNC-005")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Check automatically every day", color = Palette.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Switch(checked = autoOn, onCheckedChange = {
                    autoOn = it
                    AutoSync.setEnabled(context, it)
                    shownNext = AutoSync.nextCheck(context)
                })
            }
            if (autoOn) {
                Spacer(Modifier.height(12.dp))
                TimePicker(
                    state = picker,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    // The app's own blue and greys instead of Material's default purple.
                    colors = TimePickerDefaults.colors(
                        clockDialColor = Palette.cardHi,
                        selectorColor = Palette.work,
                        clockDialSelectedContentColor = Color.Black,
                        clockDialUnselectedContentColor = Palette.text,
                        timeSelectorSelectedContainerColor = Palette.work.copy(alpha = 0.30f),
                        timeSelectorUnselectedContainerColor = Palette.cardHi,
                        timeSelectorSelectedContentColor = Palette.text,
                        timeSelectorUnselectedContentColor = Palette.text,
                    ),
                )
                val start = LocalTime.of(picker.hour, picker.minute)
                Text(
                    "Runs once a day if your phone is unlocked between ${"%02d:%02d".format(start.hour, start.minute)} " +
                        "and ${"%02d:%02d".format(start.plusHours(1).hour, start.plusHours(1).minute)}.",
                    color = Palette.dim, fontSize = 13.sp,
                )
                shownNext?.let { Text("Next check: ${fmtStamp(it)}", color = Palette.text, fontSize = 13.sp) }
            }
        }
    }
}
