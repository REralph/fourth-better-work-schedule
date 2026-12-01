package com.fourthbetter.source

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.fourthbetter.FourthBetterApp
import kotlinx.coroutines.launch

/**
 * Watches for notifications posted by Fourth only; every other app's notifications are ignored
 * immediately and never stored. A Fourth notification that mentions the schedule marks the stored
 * schedule as possibly out of date and offers a one-tap refresh — the notification text alone
 * isn't a reliable source of the new shift times.
 */
class FourthNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != FourthBetterApp.FOURTH_PACKAGE) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        handleFourthNotification(this, sbn.postTime, title, text)
    }

    companion object {
        /** Shared by the listener and the debug trigger used for on-device testing. */
        fun handleFourthNotification(context: Context, postTime: Long, title: String?, text: String?) {
            val looksLikeChange = scheduleWords.containsMatchIn("${title.orEmpty()} ${text.orEmpty()}")
            val app = context.applicationContext as FourthBetterApp
            app.scope.launch {
                app.repository.recordFourthNotification(postTime, title, text, looksLikeChange)
            }
            // Never opens Fourth by itself: the only way to read the new schedule is Fourth's screen,
            // so offer a one-tap refresh (and the timeline shows the schedule may be out of date).
            if (looksLikeChange) Notifier.promptSync(context, listOfNotNull(title, text).joinToString(" — "))
        }

        val scheduleWords = Regex("shift|schedule|rota|roster|published|swap|cover|hours", RegexOption.IGNORE_CASE)

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun component(context: Context) = ComponentName(context, FourthNotificationListener::class.java)
    }
}
