package com.fourthbetter.data

import android.content.Context
import com.fourthbetter.source.WorkApp
import com.fourthbetter.source.initialWorkApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Which work app the rota is read from (see [WorkApp]) — the "Connect work schedule" setting — and whether a new user has been through, or skipped, the
 * first-start question. Kept in SharedPreferences "worksource".
 */
class WorkSourceStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _selected = MutableStateFlow(WorkApp.fromName(prefs.getString(KEY_APP, null)))

    /** The chosen work app, or null while none has been chosen. */
    val selected: StateFlow<WorkApp?> = _selected

    private val _skipped = MutableStateFlow(prefs.getBoolean(KEY_SKIPPED, false))

    /** True once a new user pressed Skip on the first-start page (so it doesn't come back every time the app opens; Settings still has the choice). */
    val skipped: StateFlow<Boolean> = _skipped

    /** Chooses [app]; false (and nothing changes) for one that can't be read yet. */
    fun select(app: WorkApp): Boolean {
        if (!app.supported) return false
        prefs.edit().putString(KEY_APP, app.name).apply()
        _selected.value = app
        return true
    }

    fun skip() {
        prefs.edit().putBoolean(KEY_SKIPPED, true).apply()
        _skipped.value = true
    }

    companion object {
        const val PREFS = "worksource"
        private const val KEY_APP = "app"
        private const val KEY_SKIPPED = "skipped"

        /** The chosen work app, read straight from storage (for the alarm, which has no store of its own). */
        fun selectedOf(context: Context): WorkApp? = WorkApp.fromName(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_APP, null))

        /**
         * Run once when the app starts: someone who was already using Fourth Better before there was a choice (their settings exist, or screen reading is
         * already on) is moved to Fourth, so nothing changes for them; a new user is left with nothing chosen and gets asked.
         */
        fun migrate(context: Context, accessOn: Boolean) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (WorkApp.fromName(prefs.getString(KEY_APP, null)) != null) return
            val existing = accessOn || context.getSharedPreferences("routine", Context.MODE_PRIVATE).all.isNotEmpty()
            initialWorkApp(prefs.getString(KEY_APP, null), existing)?.let { prefs.edit().putString(KEY_APP, it.name).apply() }
        }
    }
}
