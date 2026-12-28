package com.fourthbetter.alarm

/**
 * Settings on the phone that would stop the alarm being heard or seen, as plain sentences for the ⏰ page — so "it doesn't
 * seem to be working" can be checked without guessing (2026-12-05).
 */
object AlarmReadiness {
    enum class Fix { VOLUME, NOTIFICATIONS, FULL_SCREEN }

    data class Problem(val text: String, val fix: Fix)

    fun problems(alarmVolume: Int, notificationsOn: Boolean, fullScreenOn: Boolean): List<Problem> = buildList {
        if (alarmVolume <= 0) add(Problem("Your phone's alarm volume is at 0, so the alarm would be silent.", Fix.VOLUME))
        if (!notificationsOn) add(Problem("Fourth Better's notifications are off, so the alarm can't show its Snooze / Dismiss screen.", Fix.NOTIFICATIONS))
        if (!fullScreenOn) add(Problem("Full-screen alarms are off for Fourth Better, so on the lock screen it would only show a notification.", Fix.FULL_SCREEN))
    }
}
