package com.fourthbetter.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fourthbetter.data.ChangeEntity
import com.fourthbetter.data.FourthNotificationEntity
import com.fourthbetter.data.RawCaptureEntity
import com.fourthbetter.data.ScheduleRepository
import com.fourthbetter.data.SourceStatusEntity
import com.fourthbetter.engine.DayPlan
import com.fourthbetter.engine.Planner
import com.fourthbetter.engine.RestStatus
import com.fourthbetter.engine.ShiftPlan
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import com.fourthbetter.source.AutoSync
import com.fourthbetter.source.SyncCoordinator
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

data class AppData(
    val now: ZonedDateTime,
    val shifts: List<Shift>,
    val covered: Set<LocalDate>,
    val changes: List<ChangeEntity>,
    val statuses: List<SourceStatusEntity>,
    val notifications: List<FourthNotificationEntity>,
    val rawCaptures: List<RawCaptureEntity>,
    val settings: RoutineSettings,
    val sync: SyncCoordinator.State,
    val lateBeds: Map<Long, Long> = emptyMap(),
) {
    val today: LocalDate get() = now.toLocalDate()
    val screenStatus get() = statuses.firstOrNull { it.source == Shift.SOURCE_FOURTH_SCREEN }
    val notifStatus get() = statuses.firstOrNull { it.source == ScheduleRepository.SOURCE_NOTIFICATIONS }

    fun days(from: LocalDate, count: Int): List<DayPlan> = Planner.days(from, count, shifts, covered, settings, lateBeds)
}

// ---------------------------------------------------------------- freshness

enum class FreshLevel { FRESH, PENDING, STALE, NEVER }
data class Freshness(val level: FreshLevel, val title: String, val detail: String?)

/** "03:04 today", "22:11 yesterday", "Thu 24 Sept, 22:11". */
fun fmtWhen(epochMs: Long, now: ZonedDateTime): String {
    val t = java.time.Instant.ofEpochMilli(epochMs).atZone(now.zone)
    return when (t.toLocalDate()) {
        now.toLocalDate() -> "${fmtTime(t)} today"
        now.toLocalDate().minusDays(1) -> "${fmtTime(t)} yesterday"
        else -> fmtStamp(epochMs)
    }
}

/**
 * Never presents old data as current: says when the schedule was last read, whether the automatic
 * check worked, and whether Fourth has reported something newer since.
 */
fun freshness(d: AppData, nightly: Pair<AutoSync.Result, Long>?): Freshness {
    val success = d.screenStatus?.lastSuccessAt
        ?: return Freshness(FreshLevel.NEVER, "No schedule captured yet", "Tap ⟳, or open My Schedule in Fourth.")
    val lastScheduleNotif = d.notifications.firstOrNull { it.looksLikeScheduleChange }?.postedAt
    val age = Duration.between(java.time.Instant.ofEpochMilli(success), d.now.toInstant())
    val last = "Last sync: ${fmtWhen(success, d.now)}"
    val nightlyAfterSuccess = nightly?.takeIf { it.second > success }?.first
    return when {
        nightlyAfterSuccess == AutoSync.Result.FAILED ->
            Freshness(FreshLevel.STALE, "Schedule check failed — Fourth requires attention", "The automatic check couldn't reach My Schedule (Fourth may need you to sign in). $last.")
        lastScheduleNotif != null && lastScheduleNotif > success ->
            Freshness(FreshLevel.PENDING, "Fourth reported a change — tap ⟳", "Fourth notification ${fmtWhen(lastScheduleNotif, d.now)}. $last.")
        age > Duration.ofHours(26) ->
            Freshness(
                FreshLevel.STALE, "Schedule may be outdated",
                "$last (${fmtAgo(success, d.now)})." +
                    if (nightlyAfterSuccess == AutoSync.Result.LOCKED) " The automatic check couldn't read Fourth because the phone was locked." else "",
            )
        else -> Freshness(FreshLevel.FRESH, last, null)
    }
}

/**
 * The header: the title, the ⏰ auto alarm (tap = alarm on / off, a soft green glow when on and red when off; hold = its page,
 * PAGE-006), then a small ⟳ — green when the schedule is up to date, orange when it needs refreshing, spinning while a check
 * runs. Tap = check now; hold = the Automatic check page.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopBar(d: AppData, onHistory: () -> Unit, onSettings: () -> Unit, onAutoCheck: () -> Unit, onAutoAlarm: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val f = freshness(d, remember(d.now, d.screenStatus) { AutoSync.lastNightlyResult(context) })
    val running = d.sync is SyncCoordinator.State.Running
    val fresh = f.level == FreshLevel.FRESH && d.sync !is SyncCoordinator.State.Failed
    val spin = rememberInfiniteTransition(label = "refresh")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Column(Modifier.devRef("HDR-001", Alignment.BottomEnd).fillMaxWidth().background(Palette.bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Fourth Better", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            AlarmToggle(d, onOpenPage = onAutoAlarm)
            Box(
                Modifier.devRef("BTN-001").size(48.dp).clip(CircleShape)
                    .combinedClickable(
                        onClickLabel = "Check now",
                        onLongClickLabel = "Automatic check",
                        onClick = { if (!running) SyncCoordinator.start(context) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAutoCheck()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Sync, if (fresh) "Schedule up to date" else "Schedule needs refreshing",
                    tint = when {
                        running -> Palette.work
                        fresh -> Palette.ok
                        else -> Color(0xFFFF9800) // orange: needs refreshing
                    },
                    modifier = Modifier.size(24.dp).rotate(if (running) angle else 0f),
                )
            }
            IconButton(onClick = onHistory, modifier = Modifier.devRef("BTN-002")) { Icon(Icons.Default.History, "Change history", tint = Palette.text) }
            IconButton(onClick = onSettings, modifier = Modifier.devRef("BTN-003")) { Icon(Icons.Default.Settings, "Settings", tint = Palette.text) }
        }
        HorizontalDivider(color = Palette.cardHi, thickness = 0.5.dp)
    }
}

// ---------------------------------------------------------------- Changes

@Composable
fun ChangesScreen(d: AppData, onBack: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            BackRow("Schedule history", onBack)
            Text("Every change Fourth Better has detected. Nothing is overwritten.", color = Palette.dim, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
        }
        if (d.changes.isEmpty()) {
            item {
                Card {
                    Text("No changes detected yet.", color = Palette.text)
                    Text(
                        "After the first sync, any shift that is moved, added or removed in Fourth shows up here with the original and new times.",
                        color = Palette.dim, fontSize = 13.sp,
                    )
                }
            }
        }
        items(d.changes, key = { it.id }) { c ->
            Card(accent = Palette.change) { ChangeDetail(c) }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ChangeSummary(c: ChangeEntity) {
    val date = LocalDate.ofEpochDay(c.day)
    val text = when (c.type) {
        "CHANGED" -> "${fmtRange(c.oldStartUtc!!, c.oldEndUtc!!, c.zone)} → ${fmtRange(c.newStartUtc!!, c.newEndUtc!!, c.zone)}"
        "ADDED" -> "added ${fmtRange(c.newStartUtc!!, c.newEndUtc!!, c.zone)}"
        else -> "removed ${fmtRange(c.oldStartUtc!!, c.oldEndUtc!!, c.zone)}"
    }
    Text("${fmtDay(date)}: $text", color = Palette.text, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun ChangeDetail(c: ChangeEntity) {
    val date = LocalDate.ofEpochDay(c.day)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(fmtLongDay(date), color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Chip(
            when (c.type) { "CHANGED" -> "CHANGED"; "ADDED" -> "ADDED"; else -> "REMOVED" },
            when (c.type) { "REMOVED" -> Palette.bad; "ADDED" -> Palette.ok; else -> Palette.change },
        )
    }
    Spacer(Modifier.height(4.dp))
    if (c.oldStartUtc != null) KV("Originally", fmtRange(c.oldStartUtc, c.oldEndUtc!!, c.zone))
    if (c.newStartUtc != null) KV(if (c.type == "ADDED") "New shift" else "Changed to", fmtRange(c.newStartUtc, c.newEndUtc!!, c.zone), bold = true)
    if (c.type == "REMOVED") KV("Now", "OFF", valueColor = Palette.off, bold = true)
    KV("Detected", fmtStamp(c.detectedAt) + if (c.source == Shift.SOURCE_MANUAL) " (manual)" else "")
}

@Composable
fun BackRow(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.devRef("BTN-004")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.text) }
        Text(title, color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}
