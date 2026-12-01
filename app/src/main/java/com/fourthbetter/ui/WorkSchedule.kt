package com.fourthbetter.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.source.FourthScreenReaderService
import com.fourthbetter.source.SyncCoordinator
import com.fourthbetter.source.WorkApp
import com.fourthbetter.source.WorkLink
import com.fourthbetter.source.workConnection

/**
 * The work apps to choose from: one row each, the chosen one ticked. Fourth is the only one that works so far; the others are listed greyed out as
 * "Coming later" and can't be picked.
 */
@Composable
fun WorkAppList(selected: WorkApp?, onPick: (WorkApp) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkApp.entries.forEach { app ->
            val shape = RoundedCornerShape(12.dp)
            val ticked = app == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .border(1.dp, if (ticked) Palette.work else Palette.dim.copy(alpha = 0.35f), shape)
                    .clickable(enabled = app.supported) { onPick(app) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(app.label, color = if (app.supported) Palette.text else Palette.dim, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(app.about, color = Palette.dim, fontSize = 12.sp)
                }
                if (ticked) Text("✓", color = Palette.ok, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * The connection to the chosen [app], step by step: not on this phone → screen reading off (opens Android's Accessibility page; switching it on is the
 * user's own act) → connected but nothing read yet → connected. Once it is connected there is a button to read the schedule now (the same read as ⟳:
 * the work app opens for a few seconds); the automatic check does it daily by itself.
 */
@Composable
fun WorkConnectionBlock(d: AppData, app: WorkApp, resumeTick: Int) {
    val context = LocalContext.current
    val installed = remember(resumeTick) { app.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) != null } ?: false }
    val accessOn = remember(resumeTick) { FourthScreenReaderService.isEnabled(context) }
    val link = workConnection(app, installed, accessOn, d.covered.size)
    val colour = when (link.link) {
        WorkLink.CONNECTED -> Palette.ok
        WorkLink.NOT_READ_YET -> Palette.work
        else -> Palette.warn
    }
    StatusRow(link.headline, link.detail, colour)
    when (link.link) {
        WorkLink.NEEDS_ACCESS -> {
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                colors = ButtonDefaults.buttonColors(containerColor = Palette.work, contentColor = Color.Black),
            ) { Text("Turn on screen reading") }
        }
        WorkLink.NOT_READ_YET, WorkLink.CONNECTED -> {
            val running = d.sync is SyncCoordinator.State.Running
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { SyncCoordinator.start(context) }, enabled = !running) { Text(if (running) "Reading ${app.label}…" else "Read my schedule now") }
            when (val s = d.sync) {
                is SyncCoordinator.State.Failed -> Text(s.message, color = Palette.bad, fontSize = 12.sp)
                is SyncCoordinator.State.Done -> Text("Read just now.", color = Palette.dim, fontSize = 12.sp)
                else -> {}
            }
        }
        else -> {}
    }
}

/**
 * Settings → Work schedule (SRC-001): the work app the rota is read from, with Change to pick another, and its connection (see [WorkConnectionBlock]).
 * With no app chosen yet it shows the list straight away.
 */
@Composable
fun WorkScheduleCard(d: AppData, app: FourthBetterApp, resumeTick: Int, modifier: Modifier = Modifier) {
    val selected by app.workSource.selected.collectAsStateWithLifecycle()
    var changing by rememberSaveable { mutableStateOf(false) }
    Card(modifier = modifier.devRef("SRC-001")) {
        SectionTitle("Work schedule")
        val chosen = selected
        if (chosen == null || changing) {
            Text("Which app is your rota in?", color = Palette.text, fontSize = 15.sp, modifier = Modifier.padding(vertical = 6.dp))
            WorkAppList(chosen) { pick -> if (app.chooseWorkApp(pick)) changing = false }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chosen.label, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { changing = true }) { Text("Change") }
            }
            WorkConnectionBlock(d, chosen, resumeTick)
        }
    }
}

/**
 * PAGE-005: what a new user sees first — choose the app the rota is in (only Fourth works so far), then connect it. Back or Skip leaves it for later
 * (Settings → Work schedule has the same thing); Done closes it once an app is chosen.
 */
@Composable
fun ConnectScreen(d: AppData, app: FourthBetterApp, resumeTick: Int, onDone: () -> Unit) {
    val selected by app.workSource.selected.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connect your work schedule", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Choose the app your rota is in. Fourth Better reads your timetable from it by itself and rings your work alarm from it — you never type your shifts in.",
            color = Palette.dim, fontSize = 14.sp,
        )
        Card { WorkAppList(selected) { app.chooseWorkApp(it) } }
        selected?.let { chosen -> Card { WorkConnectionBlock(d, chosen, resumeTick) } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (selected == null) {
                OutlinedButton(onClick = { app.workSource.skip(); onDone() }) { Text("Skip for now") }
            } else {
                Button(onClick = onDone, colors = ButtonDefaults.buttonColors(containerColor = Palette.work, contentColor = Color.Black)) { Text("Done") }
            }
        }
    }
}
