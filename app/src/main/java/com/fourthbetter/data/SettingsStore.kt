package com.fourthbetter.data

import android.content.Context
import com.fourthbetter.model.RoutineSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration
import java.time.LocalTime

/** Routine settings persisted as minutes in SharedPreferences; every change recalculates the UI. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("routine", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<RoutineSettings> = _settings

    private fun m(key: String, def: Duration) = Duration.ofMinutes(prefs.getLong(key, def.toMinutes()))

    // "v3." keys changed meaning or default on 2026-10-31: wake-up is now worked out from getting-ready
    // and travel time, and those two start from the new defaults rather than any earlier value.
    private fun load(): RoutineSettings {
        val d = RoutineSettings()
        return RoutineSettings(
            targetSleep = m("v2.targetSleep", d.targetSleep),
            // "v4." (2026-12-26): the normal morning is now 1h 30m, with a least one for short nights.
            gettingReady = m("v4.gettingReady", d.gettingReady),
            leastGettingReady = m("v4.leastGettingReady", d.leastGettingReady),
            travelToWork = m("v3.travelToWork", d.travelToWork),
            travelHome = m("v2.travelHome", d.travelHome),
            latestBedtime = LocalTime.ofSecondOfDay(prefs.getLong("v3.latestBedtime", d.latestBedtime.toSecondOfDay() / 60L) * 60),
            minPersonalTime = m("v2.minPersonalTime", d.minPersonalTime),
            severeDeficit = m("v2.severeDeficit", d.severeDeficit),
        )
    }

    /** Developer Mode (reference-code overlay). Off by default; persists until turned off. */
    private val _devMode = MutableStateFlow(prefs.getBoolean("devMode", false))
    val devMode: StateFlow<Boolean> = _devMode

    fun setDevMode(on: Boolean) {
        prefs.edit().putBoolean("devMode", on).apply()
        _devMode.value = on
    }

    fun update(transform: (RoutineSettings) -> RoutineSettings) {
        val s = transform(_settings.value)
        prefs.edit()
            .putLong("v2.targetSleep", s.targetSleep.toMinutes())
            .putLong("v4.gettingReady", s.gettingReady.toMinutes())
            .putLong("v4.leastGettingReady", s.leastGettingReady.toMinutes())
            .putLong("v3.travelToWork", s.travelToWork.toMinutes())
            .putLong("v2.travelHome", s.travelHome.toMinutes())
            .putLong("v3.latestBedtime", s.latestBedtime.toSecondOfDay() / 60L)
            .putLong("v2.minPersonalTime", s.minPersonalTime.toMinutes())
            .putLong("v2.severeDeficit", s.severeDeficit.toMinutes())
            .apply()
        _settings.value = s
    }
}
