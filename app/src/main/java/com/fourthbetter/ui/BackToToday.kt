package com.fourthbetter.ui

/**
 * When the main page goes back to today's date by itself (2026-11-29, made reliable 2026-12-08): on opening the app, and on coming
 * back to it after being away (screen off or another app) for [AWAY_MS] or more, even if Android closed the app in the meantime.
 * Times are SystemClock.elapsedRealtime() milliseconds, so changing the phone's clock can't fool it.
 */
object BackToToday {
    /** Away this long (the user said "about five to 10 minutes", and 2026-12-08 "let's say, 5 minutes") and the page goes back to today. */
    const val AWAY_MS = 5 * 60 * 1000L

    /** True when the app was put away at [stoppedAt] (0 = it wasn't) and it's [now] at least [AWAY_MS] later. */
    fun due(stoppedAt: Long, now: Long): Boolean = stoppedAt > 0L && now - stoppedAt >= AWAY_MS
}
