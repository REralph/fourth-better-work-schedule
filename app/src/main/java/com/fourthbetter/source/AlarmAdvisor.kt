package com.fourthbetter.source

import android.content.Context
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.engine.Planner
import com.fourthbetter.engine.ShiftPlan
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The Work alarm lives in Samsung Clock, whose alarm list is protected by
 * com.sec.android.app.clockpackage.permission.READ_ALARM / WRITE_ALARM (signature|privileged —
 * verified on the device). No third-party app can read or edit it, and Android's only public alarm
 * API (AlarmClock.ACTION_SET_ALARM) creates a *new* alarm rather than moving an existing one, so
 * using it would produce duplicate "Work" alarms. Fourth Better therefore never touches the Clock
 * app's alarms: it works out the right time and tells you, once, whenever that time changes.
 */
object AlarmAdvisor {
    private const val PREFS = "alarm"
    /** Only advise about wake-ups this close, so the message arrives when it's actionable. */
    private val horizon: Duration = Duration.ofHours(30)

    sealed interface Advice {
        val key: String
        data class SetTo(val plan: ShiftPlan) : Advice {
            override val key get() = "wake:${plan.shift.date}:${plan.rest.wakeUp.toLocalTime()}"
        }
        data class DayOff(val date: LocalDate) : Advice {
            override val key get() = "off:$date"
        }
    }

    /** The next wake-up the Work alarm should be set for (first shift whose wake-up is still ahead). */
    fun nextWake(shifts: List<Shift>, covered: Set<LocalDate>, settings: RoutineSettings, now: ZonedDateTime, lateBeds: Map<Long, Long> = emptyMap()): ShiftPlan? =
        Planner.days(now.toLocalDate().minusDays(1), 10, shifts, covered, settings, lateBeds)
            .flatMap { it.shifts }
            .firstOrNull { it.rest.wakeUp.isAfter(now) }

    fun advise(shifts: List<Shift>, covered: Set<LocalDate>, settings: RoutineSettings, now: ZonedDateTime, lateBeds: Map<Long, Long> = emptyMap()): Advice? {
        val next = nextWake(shifts, covered, settings, now, lateBeds)
        if (next != null && Duration.between(now, next.rest.wakeUp) <= horizon) return Advice.SetTo(next)
        // No work wake-up soon. If tomorrow is a confirmed day off after a working day, the alarm
        // that was set for today would ring again tomorrow if it repeats.
        val today = now.toLocalDate()
        val tomorrow = today.plusDays(1)
        val workedToday = shifts.any { it.date == today }
        if (tomorrow in covered && shifts.none { it.date == tomorrow } && workedToday) return Advice.DayOff(tomorrow)
        return null
    }

    /** Posts the advice notification if it differs from the last one — never the same advice twice. */
    suspend fun check(context: Context) {
        // Fourth Better's own alarm is on: make sure it's set, which also says so once it's near ("Alarm set 10:00 for work").
        if (com.fourthbetter.alarm.WorkAlarm.isEnabled(context)) return com.fourthbetter.alarm.WorkAlarm.reschedule(context)
        val app = context.applicationContext as FourthBetterApp
        val advice = advise(
            app.repository.shifts.first(), app.repository.coveredDays.first(),
            app.settings.settings.value, ZonedDateTime.now(), app.lateNights.beds.value,
        ) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString("lastAdvice", null) == advice.key) return
        prefs.edit().putString("lastAdvice", advice.key).putLong("lastAdviceAt", System.currentTimeMillis()).apply()
        Notifier.alarmAdvice(context, advice)
    }
}
