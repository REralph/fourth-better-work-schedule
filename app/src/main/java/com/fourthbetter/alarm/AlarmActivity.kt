package com.fourthbetter.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.ui.Palette
import com.fourthbetter.ui.devRef
import com.fourthbetter.ui.fmtTime
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The ringing screen: opened by the alarm itself (it shows over the lock screen and turns the
 * screen on), and starts [AlarmService] for the sound. Snooze or Dismiss; nothing else.
 */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startRinging(intent)

        val zone = ZoneId.systemDefault()
        setContent {
            val ringing by AlarmService.ringing.collectAsStateWithLifecycle()
            var seenRinging by remember { mutableStateOf(false) }
            // Close once ringing stops: dismissed or snoozed from the notification, or rang too long.
            LaunchedEffect(ringing) { if (ringing) seenRinging = true else if (seenRinging) finish() }
            val shiftStart = intent.getLongExtra(WorkAlarm.EXTRA_SHIFT_START, 0).takeIf { it != 0L }
            val shiftEnd = intent.getLongExtra(WorkAlarm.EXTRA_SHIFT_END, 0).takeIf { it != 0L }
            Column(
                Modifier.devRef("ALARM-002").fillMaxSize().background(Palette.bg).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(fmtTime(ZonedDateTime.now(zone)), color = Palette.text, fontSize = 72.sp, fontWeight = FontWeight.Bold)
                Text("Work alarm", color = Palette.dim, fontSize = 18.sp)
                if (shiftStart != null && shiftEnd != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Shift ${fmtTime(Instant.ofEpochMilli(shiftStart).atZone(zone))}–${fmtTime(Instant.ofEpochMilli(shiftEnd).atZone(zone))}",
                        color = Palette.work, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(48.dp))
                OutlinedButton(
                    onClick = { AlarmService.send(this@AlarmActivity, AlarmService.ACTION_SNOOZE); finish() },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Snooze ${WorkAlarm.SNOOZE.toMinutes()} min", color = Palette.text, fontSize = 20.sp) }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { AlarmService.send(this@AlarmActivity, AlarmService.ACTION_DISMISS); finish() },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.work, contentColor = Color.Black),
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Dismiss", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }

    private var startedRinging = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startRinging(intent)
    }

    private fun startRinging(intent: Intent) {
        if (AlarmService.ringing.value) { startedRinging = true; return }
        val service = Intent(this, AlarmService::class.java)
            .putExtra(WorkAlarm.EXTRA_SILENT_TEST, intent.getBooleanExtra(WorkAlarm.EXTRA_SILENT_TEST, false))
        runCatching { ContextCompat.startForegroundService(this, service) }
            .onSuccess { startedRinging = true }
    }
}
