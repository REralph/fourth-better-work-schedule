package com.fourthbetter.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Woken by the alarm going off (WorkAlarm sets it with AlarmManager.setAlarmClock). Starts [AlarmService], which plays the sound
 * and shows the ringing screen. An app may start a foreground service straight from an exact alarm like this, even while it is
 * in the background or the phone is asleep.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = Intent(context, AlarmService::class.java)
        intent.extras?.let { service.putExtras(it) }
        runCatching { ContextCompat.startForegroundService(context, service) }
            .onSuccess { Log.i("AlarmReceiver", "Alarm went off — ringing") }
            .onFailure { Log.e("AlarmReceiver", "Couldn't start the alarm sound", it) }
    }
}
