package com.fourthbetter.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.fourthbetter.ui.fmtTime
import java.time.Instant
import java.time.ZoneId

/**
 * The alarm ringing: started by [AlarmReceiver] when the alarm goes off. Plays the chosen sound (alarm volume, looping) with
 * vibration, and shows a notification with Snooze and Dismiss whose full-screen part opens the ringing screen
 * ([AlarmActivity]) over the lock screen. Stops by itself after [MAX_RING_MS] so it never rings forever.
 */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    /** This ring is a test from the ⏰ page: Snooze / Dismiss just stop it. */
    private var test = false
    private val autoStop = Runnable {
        Log.i(TAG, "Rang for ${MAX_RING_MS / 60_000} minutes without an answer — stopping")
        finishRinging(Action.DISMISS)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> finishRinging(Action.SNOOZE)
            ACTION_DISMISS -> finishRinging(Action.DISMISS)
            else -> startRinging(intent)
        }
        return START_NOT_STICKY
    }

    private fun startRinging(intent: Intent?) {
        val silentTest = intent?.getBooleanExtra(WorkAlarm.EXTRA_SILENT_TEST, false) == true
        if (_ringing.value && player != null) return // already ringing
        test = intent?.getBooleanExtra(WorkAlarm.EXTRA_TEST, false) == true
        // Set before the notification goes up: the ringing screen it opens closes itself if nothing is ringing.
        _ringing.value = true
        val notification = notification(intent)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        if (!silentTest) playSound()
        vibrate(if (silentTest) 2 else -1)
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, if (silentTest) SILENT_TEST_MS else MAX_RING_MS)
    }

    /**
     * The chosen sound (music or an alarm sound), or the phone's alarm sound if none is chosen or the chosen one can't be played
     * (a music file deleted or moved, say) — so the alarm is never silent because of the choice.
     */
    private fun playSound() {
        if (player != null) return
        val fallback = listOfNotNull(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        for (uri in listOfNotNull(WorkAlarm.soundUri(this)) + fallback) {
            player = startPlayer(this, uri, looping = true)
            if (player != null) return
        }
    }

    /** [repeatTimes] -1 = keep vibrating until stopped. */
    private fun vibrate(repeatTimes: Int) {
        val v = getSystemService(Vibrator::class.java) ?: return
        val pattern = longArrayOf(0, 800, 600)
        if (repeatTimes < 0) {
            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            v.vibrate(VibrationEffect.createWaveform(LongArray(repeatTimes * 2 + 1) { if (it == 0) 0L else if (it % 2 == 1) 500L else 400L }, -1))
        }
    }

    private enum class Action { SNOOZE, DISMISS }

    private fun finishRinging(action: Action) {
        handler.removeCallbacks(autoStop)
        player?.runCatching { stop(); release() }
        player = null
        getSystemService(Vibrator::class.java)?.cancel()
        _ringing.value = false
        val app = application as FourthBetterApp
        val wasTest = test
        app.scope.launch {
            when {
                wasTest -> WorkAlarm.reschedule(this@AlarmService) // a test never snoozes or moves the real alarm
                action == Action.SNOOZE -> WorkAlarm.snooze(this@AlarmService)
                else -> WorkAlarm.dismiss(this@AlarmService)
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        player?.runCatching { stop(); release() }
        player = null
        getSystemService(Vibrator::class.java)?.cancel()
        _ringing.value = false
        super.onDestroy()
    }

    private fun notification(intent: Intent?): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Work alarm", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        )
        val screen = Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent?.extras?.let { screen.putExtras(it) }
        val open = PendingIntent.getActivity(this, 40, screen, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val zone = ZoneId.systemDefault()
        val start = intent?.getLongExtra(WorkAlarm.EXTRA_SHIFT_START, 0)?.takeIf { it != 0L }?.let { Instant.ofEpochMilli(it).atZone(zone) }
        val end = intent?.getLongExtra(WorkAlarm.EXTRA_SHIFT_END, 0)?.takeIf { it != 0L }?.let { Instant.ofEpochMilli(it).atZone(zone) }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(
                when {
                    test -> "Test alarm"
                    start != null -> ShiftKind.of(start.toLocalTime()).alarmName
                    else -> "Work alarm"
                },
            )
            .setContentText(if (start != null && end != null) "Shift ${fmtTime(start)}–${fmtTime(end)}" else "Time to get up for work")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(0, "Snooze ${WorkAlarm.SNOOZE.toMinutes()} min", action(this, ACTION_SNOOZE, 41))
            .addAction(0, "Dismiss", action(this, ACTION_DISMISS, 42))
            .build()
    }

    companion object {
        private const val TAG = "AlarmService"
        private const val CHANNEL = "work_alarm"
        private const val NOTIFICATION_ID = 77
        private const val MAX_RING_MS = 10 * 60_000L
        private const val SILENT_TEST_MS = 4_000L
        const val ACTION_SNOOZE = "com.fourthbetter.alarm.SNOOZE"
        const val ACTION_DISMISS = "com.fourthbetter.alarm.DISMISS"

        private val _ringing = MutableStateFlow(false)
        /** The ringing screen closes itself when this turns false (e.g. dismissed from the notification). */
        val ringing: StateFlow<Boolean> = _ringing

        private fun action(c: Context, action: String, code: Int) = PendingIntent.getService(
            c, code, Intent(c, AlarmService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )

        fun send(c: Context, action: String) {
            c.startService(Intent(c, AlarmService::class.java).setAction(action))
        }

        /** Plays [uri] at alarm volume, or returns null if it can't be played. Also used to preview a sound on the ⏰ page. */
        fun startPlayer(c: Context, uri: Uri, looping: Boolean): MediaPlayer? = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(c, uri)
                isLooping = looping
                prepare()
                start()
            }
        }.onFailure { Log.w(TAG, "Couldn't play $uri", it) }.getOrNull()
    }
}
