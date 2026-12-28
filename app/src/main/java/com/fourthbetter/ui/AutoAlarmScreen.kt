package com.fourthbetter.ui

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import com.fourthbetter.alarm.AlarmReadiness
import com.fourthbetter.alarm.AlarmService
import com.fourthbetter.data.WorkSourceStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.alarm.AlarmChoice
import com.fourthbetter.alarm.ShiftKind
import com.fourthbetter.alarm.WorkAlarm
import com.fourthbetter.alarm.WorkAlarmRule
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The dial's maths, kept apart from the drawing so it can be tested.
 *
 * Two faces: "hours before the shift" — once round = 6 hours, so one degree is one minute — and "set time", a clock face
 * where once round = 12 hours and going over the 12 turns morning into afternoon (and back), like a real clock hand.
 */
object DialMath {
    /** Minutes per step: the dial moves in 5-minute steps. */
    const val STEP = 5
    /** Once round the "hours before" dial: 6 hours. */
    const val LEAD_RANGE = 360
    const val MIN_LEAD = 5

    /** The angle of a point [dx], [dy] from the centre, in degrees clockwise from 12 o'clock (0 until 360). */
    fun angle(dx: Float, dy: Float): Float {
        val a = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
        return (a + 360f) % 360f
    }

    /**
     * Minutes before the shift for a touch at [angle]. A tap ([dragging] false) goes straight there. While dragging, the
     * top of the dial is an end stop: dragging on past 6h stays at 6h, and back past the start stays at the shortest.
     */
    fun leadFromAngle(angle: Float, current: Int, dragging: Boolean): Int {
        val raw = (angle / STEP).roundToInt() * STEP
        if (dragging && current > LEAD_RANGE * 3 / 4 && raw < LEAD_RANGE / 4) return LEAD_RANGE
        if (dragging && current < LEAD_RANGE / 4 && raw > LEAD_RANGE * 3 / 4) return MIN_LEAD
        return raw.coerceIn(MIN_LEAD, LEAD_RANGE)
    }

    /**
     * A clock time (minutes after midnight) for a touch at [angle], keeping [current]'s half of the day (am / pm). While
     * dragging, going over the 12 clockwise moves into the next half, anticlockwise into the previous one.
     */
    fun timeFromAngle(angle: Float, current: Int, dragging: Boolean): Int {
        val inHalf = ((angle * 2f / STEP).roundToInt() * STEP) % 720
        val half = if (current >= 720) 720 else 0
        val currentInHalf = current - half
        var next = half + inHalf
        if (dragging && currentInHalf > 540 && inHalf < 180) next += 720
        if (dragging && currentInHalf < 180 && inHalf > 540) next -= 720
        return ((next % 1440) + 1440) % 1440
    }

    /** Where the dial's knob sits for [choice], in degrees clockwise from 12 o'clock. */
    fun angleOf(choice: AlarmChoice): Float =
        if (choice.beforeShift) choice.minutes.toFloat() * 360f / LEAD_RANGE else (choice.minutes % 720) / 2f

    /** The ± 5 min buttons. */
    fun nudge(choice: AlarmChoice, by: Int): AlarmChoice =
        if (choice.beforeShift) choice.copy(minutes = (choice.minutes + by).coerceIn(MIN_LEAD, LEAD_RANGE))
        else choice.copy(minutes = ((choice.minutes + by) % 1440 + 1440) % 1440)
}

/** "2h", "2h 30m", "45m". */
fun fmtLead(minutes: Int): String = when {
    minutes < 60 -> "${minutes}m"
    minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes / 60}h ${"%02d".format(minutes % 60)}m"
}

/** "2h before" or "09:00". */
fun AlarmChoice.summary(): String = if (beforeShift) "${fmtLead(minutes)} before" else "%02d:%02d".format(minutes / 60, minutes % 60)

/** When a shift of each kind usually starts on the user's rota, for the example under the dial when no real one is coming up. */
private fun typicalStart(kind: ShiftKind): LocalTime = when (kind) {
    ShiftKind.MORNING -> LocalTime.of(7, 0)
    ShiftKind.MIDDAY -> LocalTime.of(11, 0)
    ShiftKind.AFTERNOON -> LocalTime.of(14, 30)
}

private val DIAL_SIZE = 250.dp

/**
 * PAGE-006, opened by holding the ⏰ button at the top of the main page (tapping it turns the alarm on / off): the auto alarm
 * (2026-12-01; sound choice and the "check it works" card 2026-12-05). One alarm per kind of shift — morning,
 * midday, afternoon / evening — each either a number of hours before the shift or a set wake-up time, chosen on the dial in the
 * middle. Every change is saved at once and the real alarm moved as soon as the dial is let go.
 */
@Composable
fun AutoAlarmScreen(d: AppData, app: FourthBetterApp, resumeTick: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val workApp by app.workSource.selected.collectAsStateWithLifecycle()
    var on by remember(resumeTick) { mutableStateOf(WorkAlarm.isEnabled(context)) }
    var plan by remember { mutableStateOf(WorkAlarm.plan(context)) }
    val upcoming = remember(d.shifts, d.now, plan) { WorkAlarmRule.upcoming(d.shifts, d.now, plan) }
    fun kindOf(start: ZonedDateTime) = ShiftKind.of(start.toLocalTime())
    // Opens on the kind of the next shift, the alarm you're most likely to want to change.
    var kind by remember { mutableStateOf(upcoming.firstOrNull()?.let { kindOf(it.first.start) } ?: ShiftKind.MORNING) }

    fun change(k: ShiftKind, c: AlarmChoice) {
        plan = plan.with(k, c)
        WorkAlarm.savePlan(context, plan)
    }
    // The real alarm is moved once the dial has been still for a moment, and again on leaving the page.
    LaunchedEffect(plan) {
        delay(400)
        WorkAlarm.reschedule(context)
    }
    DisposableEffect(Unit) { onDispose { app.scope.launch { WorkAlarm.reschedule(app) } } }

    /** The next real shift of kind [k], or a made-up one at its usual time tomorrow. */
    fun exampleStart(k: ShiftKind): ZonedDateTime =
        d.shifts.filter { it.start.isAfter(d.now) && kindOf(it.start) == k }.minByOrNull { it.start.toInstant() }?.start
            ?: d.today.plusDays(1).atTime(typicalStart(k)).atZone(d.now.zone)

    // Switching between the two faces keeps the alarm where it was for the example shift.
    fun useHoursBefore(k: ShiftKind) {
        if (plan[k].beforeShift) return
        val start = exampleStart(k)
        val lead = Duration.between(WorkAlarmRule.alarmFor(start, plan), start).toMinutes().toInt()
        change(k, AlarmChoice(true, (lead / DialMath.STEP * DialMath.STEP).coerceIn(DialMath.MIN_LEAD, DialMath.LEAD_RANGE)))
    }
    fun useSetTime(k: ShiftKind) {
        if (!plan[k].beforeShift) return
        val at = WorkAlarmRule.alarmFor(exampleStart(k), plan)
        change(k, AlarmChoice(false, at.hour * 60 + at.minute))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackRow("Auto alarm", onBack)

        Card(modifier = Modifier.devRef("ALARM-004")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Auto alarm", color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = on, onCheckedChange = {
                    on = it
                    app.scope.launch { WorkAlarm.setEnabled(app, it) }
                })
            }
            when {
                !on -> Text("Off — no work alarm will ring.", color = Palette.dim, fontSize = 13.sp)
                workApp == null -> Text("Not ringing yet: choose your work app in Settings — the alarm follows its schedule.", color = Palette.warn, fontSize = 13.sp)
                else -> Text(
                    upcoming.firstOrNull()?.let { (shift, at) ->
                        "Next: ${fmtDay(at.toLocalDate())} ${fmtTime(at)} · ${kindOf(shift.start).alarmName.lowercase()} for the ${fmtTime(shift.start)} shift"
                    } ?: "No upcoming shift — no alarm set",
                    color = Palette.text, fontSize = 14.sp,
                )
            }
        }

        // The three kinds of shift, each with its own alarm.
        Row(Modifier.fillMaxWidth().devRef("ALARM-005"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShiftKind.entries.forEach { k ->
                KindTab(k, plan[k], selected = k == kind, onClick = { kind = k }, modifier = Modifier.weight(1f))
            }
        }

        Card(modifier = Modifier.devRef("ALARM-006")) {
            val choice = plan[kind]
            Text(kind.startsText, color = Palette.dim, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Palette.bg)) {
                Segment("Hours before shift", choice.beforeShift, Modifier.weight(1f)) { useHoursBefore(kind) }
                Segment("Set time", !choice.beforeShift, Modifier.weight(1f)) { useSetTime(kind) }
            }
            Spacer(Modifier.height(10.dp))
            AlarmDial(choice, onChange = { change(kind, it) }, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                SmallButton("− 5 min") { change(kind, DialMath.nudge(choice, -DialMath.STEP)) }
                if (!choice.beforeShift) {
                    Spacer(Modifier.width(10.dp))
                    val pm = choice.minutes >= 720
                    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.bg)) {
                        Segment("AM", !pm, Modifier.width(52.dp)) { if (pm) change(kind, choice.copy(minutes = choice.minutes - 720)) }
                        Segment("PM", pm, Modifier.width(52.dp)) { if (!pm) change(kind, choice.copy(minutes = choice.minutes + 720)) }
                    }
                }
                Spacer(Modifier.width(10.dp))
                SmallButton("+ 5 min") { change(kind, DialMath.nudge(choice, DialMath.STEP)) }
            }
            Spacer(Modifier.height(8.dp))
            val start = exampleStart(kind)
            val at = WorkAlarmRule.alarmFor(start, plan)
            val real = d.shifts.any { it.start == start }
            Text(
                (if (real) "Next ${kind.title.lowercase()} shift: ${fmtDay(start.toLocalDate())}, ${fmtTime(start)} → ⏰ ${fmtTime(at)}"
                else "e.g. a ${fmtTime(start)} shift → ⏰ ${fmtTime(at)}") +
                    if (!choice.beforeShift && at.toLocalTime() != choice.time) " (1 hour before — the set time is too late for it)" else "",
                color = Palette.text, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }

        Card(modifier = Modifier.devRef("ALARM-007")) {
            SectionTitle("Coming up")
            Spacer(Modifier.height(4.dp))
            if (upcoming.isEmpty()) Text("No upcoming shifts in the schedule.", color = Palette.dim, fontSize = 13.sp)
            upcoming.take(7).forEach { (shift, alarmAt) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(kindOf(shift.start).emoji, fontSize = 14.sp, modifier = Modifier.width(26.dp))
                    Text(fmtDay(shift.date), color = Palette.text, fontSize = 14.sp, modifier = Modifier.width(96.dp))
                    Text("${fmtTime(shift.start)} shift", color = Palette.dim, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("⏰ ${fmtTime(alarmAt)}", color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        SoundCard()

        ReadyCard(resumeTick)

        Text(
            "Days off have no alarm. A set time never rings later than 1 hour before the shift. Snooze is ${WorkAlarm.SNOOZE.toMinutes()} minutes. " +
                "Fourth Better rings by itself — it never touches the phone's Clock app or its alarms.",
            color = Palette.dim, fontSize = 12.sp,
        )
    }
}

/**
 * ALARM-008: what the alarm plays. "Alarm sounds" opens the phone's own list of alarm sounds; "My music" lets you pick any song or
 * audio file on the phone. ▶ plays the choice (at alarm volume, up to 15 seconds). If the chosen music ever can't be played, the
 * alarm uses the phone's alarm sound instead, so it is never silent.
 */
@Composable
private fun SoundCard() {
    val context = LocalContext.current
    var name by remember { mutableStateOf(WorkAlarm.soundName(context)) }
    var preview by remember { mutableStateOf<MediaPlayer?>(null) }
    fun stopPreview() {
        preview?.runCatching { stop(); release() }
        preview = null
    }
    DisposableEffect(Unit) { onDispose { stopPreview() } }
    LaunchedEffect(preview) {
        if (preview != null) {
            delay(15_000)
            stopPreview()
        }
    }

    fun choose(uri: Uri?, title: String?) {
        stopPreview()
        // A music file chosen before keeps a lasting read permission; let it go when something else is chosen.
        WorkAlarm.soundUri(context)?.takeIf { old -> old != uri && context.contentResolver.persistedUriPermissions.any { it.uri == old } }
            ?.let { old -> runCatching { context.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        val isDefault = uri == null || uri == Settings.System.DEFAULT_ALARM_ALERT_URI
        WorkAlarm.setSound(context, if (isDefault) null else uri, title)
        name = WorkAlarm.soundName(context)
    }

    val alarmSounds = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) return@rememberLauncherForActivityResult
        val uri = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        choose(uri, uri?.let { runCatching { RingtoneManager.getRingtone(context, it)?.getTitle(context) }.getOrNull() })
    }
    val music = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val title = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
            }
        }.getOrNull()
        choose(uri, title ?: "My music")
    }

    Card(modifier = Modifier.devRef("ALARM-008")) {
        SectionTitle("Alarm sound")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("🎵", fontSize = 18.sp, modifier = Modifier.width(30.dp))
            Text(name, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
            SmallButton(if (preview != null) "■ Stop" else "▶ Play") {
                if (preview != null) {
                    stopPreview()
                } else {
                    val uri = WorkAlarm.soundUri(context) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    preview = uri?.let { AlarmService.startPlayer(context, it, looping = false) }?.also { p -> p.setOnCompletionListener { stopPreview() } }
                    if (preview == null) Toast.makeText(context, "Can't play that — the alarm would use the phone's alarm sound", Toast.LENGTH_LONG).show()
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Alarm sounds", Modifier.weight(1f)) {
                stopPreview()
                alarmSounds.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound")
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, WorkAlarm.soundUri(context) ?: Settings.System.DEFAULT_ALARM_ALERT_URI),
                )
            }
            WideButton("My music", Modifier.weight(1f)) {
                stopPreview()
                music.launch(arrayOf("audio/*"))
            }
        }
        Text("Plays at your alarm volume.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * ALARM-009: is the phone set up so the alarm can be heard and seen? Lists anything in the way with a button to the right
 * settings page, and a test ring 10 seconds later through exactly the same path as the real alarm.
 */
@Composable
private fun ReadyCard(resumeTick: Int) {
    val context = LocalContext.current
    val problems = remember(resumeTick) {
        val volume = context.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 1
        val notifications = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val fullScreen = Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        AlarmReadiness.problems(volume, notifications, fullScreen)
    }
    var testAt by remember { mutableStateOf<ZonedDateTime?>(null) }

    fun open(fix: AlarmReadiness.Fix) {
        val intent = when (fix) {
            AlarmReadiness.Fix.VOLUME -> Intent(Settings.ACTION_SOUND_SETTINGS)
            AlarmReadiness.Fix.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            AlarmReadiness.Fix.FULL_SCREEN ->
                if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
    }

    Card(modifier = Modifier.devRef("ALARM-009"), accent = if (problems.isEmpty()) Palette.ok else Palette.warn) {
        SectionTitle("Check it works")
        Spacer(Modifier.height(6.dp))
        if (problems.isEmpty()) {
            Text("✓ Alarm volume on, notifications on, full-screen alarm allowed.", color = Palette.ok, fontSize = 14.sp)
        }
        problems.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.text, color = Palette.warn, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
                SmallButton("Fix") { open(p.fix) }
            }
        }
        Spacer(Modifier.height(10.dp))
        WideButton("Test the alarm in 10 seconds", Modifier.fillMaxWidth()) {
            WorkAlarm.scheduleTest(context, 10_000)
            testAt = ZonedDateTime.now().plusSeconds(10)
        }
        testAt?.let {
            Text(
                "Rings at ${it.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))} — lock the phone to see the full-screen alarm. " +
                    "Snooze or Dismiss on a test never changes your real alarm.",
                color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun WideButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Palette.work).clickable(onClick = onClick).padding(vertical = 10.dp),
    )
}

/** What tapping ⏰ says: whether the alarm is now on, and when it next rings. */
fun toggleMessage(on: Boolean, hasWorkApp: Boolean, next: ZonedDateTime?): String = when {
    !on -> "Alarm off — it won't ring until you turn it back on"
    !hasWorkApp -> "Alarm on — choose your work app in Settings so it knows your shifts"
    next != null -> "Alarm on — next ${fmtDay(next.toLocalDate())} ${fmtTime(next)}"
    else -> "Alarm on — no work shift coming up yet"
}

/**
 * BTN-007, at the top of the main page: ⏰ with a soft neon ring — green while the auto alarm is on, red while it's off. Tap turns
 * the alarm on or off (and says so); hold opens the Auto alarm page (times, sound, test).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlarmToggle(d: AppData, onOpenPage: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as FourthBetterApp
    val haptics = LocalHapticFeedback.current
    var on by remember { mutableStateOf(WorkAlarm.isEnabled(context)) }
    Box(
        Modifier.devRef("BTN-007").size(48.dp).combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(bounded = false, radius = 22.dp),
            onClickLabel = if (on) "Turn the auto alarm off" else "Turn the auto alarm on",
            onLongClickLabel = "Auto alarm times and sound",
            onClick = {
                on = !on
                val nowOn = on
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                app.scope.launch { WorkAlarm.setEnabled(app, nowOn) }
                val next = WorkAlarmRule.nextAlarm(d.shifts, d.now, WorkAlarm.plan(context))?.second
                Toast.makeText(context, toggleMessage(nowOn, WorkSourceStore.selectedOf(context) != null, next), Toast.LENGTH_SHORT).show()
            },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onOpenPage()
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).ringGlow(if (on) NeonGreen else NeonRed, if (on) NeonGreenCore else NeonCore, ALARM_GLOW_BRIGHTNESS),
            contentAlignment = Alignment.Center,
        ) { Text("⏰", fontSize = 17.sp) }
    }
}

@Composable
private fun KindTab(kind: ShiftKind, choice: AlarmChoice, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape)
            .background(if (selected) Palette.work.copy(alpha = 0.16f) else Palette.card)
            .border(1.5.dp, if (selected) Palette.work else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(kind.emoji, fontSize = 20.sp)
        Text(kind.title, color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(choice.summary(), color = if (selected) Palette.work else Palette.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = if (selected) Color.Black else Palette.text,
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) Palette.work else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
    )
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Text(
        text, color = Palette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.cardHi).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * The round dial in the middle of the page. Touch or drag anywhere on the ring to move the knob; the middle shows the value.
 * "Hours before": once round = 6 hours, lit in blue from the top to the knob. "Set time": a 12-hour clock face (AM / PM under it).
 */
@Composable
private fun AlarmDial(choice: AlarmChoice, onChange: (AlarmChoice) -> Unit, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(choice)
    val latestOnChange by rememberUpdatedState(onChange)
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(color = Palette.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

    Box(
        modifier.size(DIAL_SIZE).pointerInput(Unit) {
            fun moveTo(p: Offset, dragging: Boolean) {
                val c = latest
                val a = DialMath.angle(p.x - size.width / 2f, p.y - size.height / 2f)
                val v = if (c.beforeShift) DialMath.leadFromAngle(a, c.minutes, dragging) else DialMath.timeFromAngle(a, c.minutes, dragging)
                if (v != c.minutes) latestOnChange(c.copy(minutes = v))
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                val r = size.width / 2f
                // Only the ring answers; the middle is left alone so the page can still be scrolled from there.
                if (hypot(down.position.x - r, down.position.y - size.height / 2f) < r * 0.45f) return@awaitEachGesture
                down.consume()
                moveTo(down.position, dragging = false)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    moveTo(change.position, dragging = true)
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            val ring = r - 18.dp.toPx()
            val track = 14.dp.toPx()
            drawCircle(Palette.bg, radius = ring, center = center, style = Stroke(track))
            // Ticks every 15 minutes, longer on the hours.
            val ticks = if (choice.beforeShift) 24 else 48
            for (i in 0 until ticks) {
                val a = Math.toRadians(i * 360.0 / ticks)
                val hour = i % 4 == 0
                val outer = ring - track / 2f - 3.dp.toPx()
                val inner = outer - (if (hour) 7.dp else 3.dp).toPx()
                drawLine(
                    if (hour) Palette.dim else Palette.cardHi,
                    Offset(center.x + (sin(a) * inner).toFloat(), center.y - (cos(a) * inner).toFloat()),
                    Offset(center.x + (sin(a) * outer).toFloat(), center.y - (cos(a) * outer).toFloat()),
                    strokeWidth = (if (hour) 2.dp else 1.dp).toPx(), cap = StrokeCap.Round,
                )
            }
            // Hour labels: 1h … 6h, or 12, 1 … 11 like a clock.
            val labelR = ring - track / 2f - 22.dp.toPx()
            val labels = if (choice.beforeShift) (1..6).map { it * 60f to "${it}h" } else (0..11).map { it * 30f to if (it == 0) "12" else "$it" }
            labels.forEach { (deg, text) ->
                val a = Math.toRadians(deg.toDouble())
                val layout = measurer.measure(text, labelStyle)
                drawText(
                    layout,
                    topLeft = Offset(
                        center.x + (sin(a) * labelR).toFloat() - layout.size.width / 2f,
                        center.y - (cos(a) * labelR).toFloat() - layout.size.height / 2f,
                    ),
                )
            }
            val deg = DialMath.angleOf(choice)
            val arcTopLeft = Offset(center.x - ring, center.y - ring)
            val arcSize = Size(ring * 2, ring * 2)
            if (choice.beforeShift) {
                // The time before the shift, lit from the top round to the knob, with a soft blue glow.
                listOf(track + 10.dp.toPx() to 0.12f, track + 4.dp.toPx() to 0.22f, track * 0.55f to 1f).forEach { (width, alpha) ->
                    drawArc(Palette.work.copy(alpha = alpha), -90f, deg, false, arcTopLeft, arcSize, style = Stroke(width, cap = StrokeCap.Round))
                }
            } else {
                // A clock hand from the middle's edge out to the knob.
                val a = Math.toRadians(deg.toDouble())
                val from = r * 0.42f
                drawLine(
                    Palette.work.copy(alpha = 0.6f),
                    Offset(center.x + (sin(a) * from).toFloat(), center.y - (cos(a) * from).toFloat()),
                    Offset(center.x + (sin(a) * ring).toFloat(), center.y - (cos(a) * ring).toFloat()),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                )
            }
            val a = Math.toRadians(deg.toDouble())
            val knob = Offset(center.x + (sin(a) * ring).toFloat(), center.y - (cos(a) * ring).toFloat())
            drawCircle(Palette.work.copy(alpha = 0.22f), radius = 20.dp.toPx(), center = knob)
            drawCircle(Palette.work, radius = 12.dp.toPx(), center = knob)
            drawCircle(Color.White, radius = 4.dp.toPx(), center = knob)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (choice.beforeShift) {
                Text(
                    if (choice.minutes < 60) "${choice.minutes}m" else "${choice.minutes / 60}h ${"%02d".format(choice.minutes % 60)}m",
                    color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                )
                Text("before the shift", color = Palette.dim, fontSize = 13.sp)
            } else {
                Text("%02d:%02d".format(choice.minutes / 60, choice.minutes % 60), color = Palette.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text("wake-up time", color = Palette.dim, fontSize = 13.sp)
            }
        }
    }
}
