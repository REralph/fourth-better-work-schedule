package com.fourthbetter.source

import android.content.Context
import kotlin.math.ceil
import kotlin.math.exp

// The scanning cover's step-by-step story and its time bar (2026-12-06). A check can't know in advance how long Fourth will take, so the bar
// is a rough estimate: how long your last few successful checks took (the middle one of them, so one slow night doesn't skew it).

/** One step of a check, as the cover tells it: a short headline and one line about what is happening. */
enum class ScanStep(val headline: String, val detail: String) {
    OPENING("Opening Fourth…", "Fourth is starting up behind this screen."),
    MENU("Opening Fourth's menu…", "Finding the way to My Schedule."),
    SCHEDULE("Going to My Schedule…", "That's the page in Fourth that lists your shifts."),
    LOADING("Waiting for your rota to load…", "Fourth is still fetching your shifts."),
    READING("Reading your shifts…", "Collecting the dates and times and comparing them with what Fourth Better already has."),
    DONE("Done", ""),
}

object ScanEstimate {
    /** The guess before any check has been timed. */
    const val DEFAULT_MS = 15_000L

    /** How many of the latest successful checks the estimate is taken from. */
    const val KEEP = 10

    /** Anything quicker than this can't be a real check, so it isn't kept. */
    const val MIN_MS = 1_000L

    /** How full the bar is when the usual time is up; after that it only creeps towards [BAR_CEILING] until the check really finishes. */
    const val BAR_AT_ESTIMATE = 0.9f
    const val BAR_CEILING = 0.97f

    /** The usual time: the middle of the timed checks (median), or [DEFAULT_MS] when none has been timed yet. */
    fun estimateMs(history: List<Long>): Long {
        if (history.isEmpty()) return DEFAULT_MS
        val sorted = history.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** [history] with one more timed check, keeping only the latest [KEEP]. Impossible times (too quick, or past the time-out) are left out. */
    fun add(history: List<Long>, durationMs: Long): List<Long> =
        if (durationMs < MIN_MS || durationMs > SyncCoordinator.TIMEOUT_MS) history else (history + durationMs).takeLast(KEEP)

    /**
     * How full the bar is, 0..1, [elapsedMs] into a check that usually takes [estimateMs]. It fills evenly to [BAR_AT_ESTIMATE] at the usual
     * time, then slows right down and never passes [BAR_CEILING]: only a finished check fills it.
     */
    fun progress(elapsedMs: Long, estimateMs: Long): Float {
        val part = elapsedMs.coerceAtLeast(0) / estimateMs.coerceAtLeast(MIN_MS).toFloat()
        return if (part <= 1f) BAR_AT_ESTIMATE * part
        else BAR_AT_ESTIMATE + (BAR_CEILING - BAR_AT_ESTIMATE) * (1f - exp(-2f * (part - 1f)))
    }

    /** The line under the bar while the check runs. */
    fun timeLeftText(elapsedMs: Long, estimateMs: Long): String {
        val left = estimateMs - elapsedMs
        return when {
            left >= 1_500 -> "About ${ceil(left / 1000.0).toInt()} s left"
            elapsedMs <= estimateMs * 3 / 2 -> "Almost done…"
            else -> "Taking a little longer than usual…"
        }
    }

    /** Where the estimate comes from, in words. */
    fun basisText(history: List<Long>): String {
        val seconds = ceil(estimateMs(history) / 1000.0).toInt()
        return when (history.size) {
            0 -> "First timed check: about $seconds s is a guess until a few have been timed"
            1 -> "Usually about $seconds s, timed from your last check"
            else -> "Usually about $seconds s, timed from your last ${history.size} checks"
        }
    }

    fun doneHeadline(changes: Int): String = when (changes) {
        0 -> "Done: no changes"
        1 -> "Done: 1 change found"
        else -> "Done: $changes changes found"
    }

    fun tookText(durationMs: Long): String = "Took ${ceil(durationMs.coerceAtLeast(0) / 1000.0).toInt()} s"

    fun encode(history: List<Long>): String = history.joinToString(",")

    fun decode(saved: String?): List<Long> =
        saved.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 }.takeLast(KEEP)
}

/** The timed checks, kept on the phone only. */
object ScanTimes {
    private const val PREFS = "scan_times"
    private const val KEY = "durations"

    fun history(c: Context): List<Long> =
        ScanEstimate.decode(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun record(c: Context, durationMs: Long) {
        val next = ScanEstimate.add(history(c), durationMs)
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, ScanEstimate.encode(next)).apply()
    }
}
