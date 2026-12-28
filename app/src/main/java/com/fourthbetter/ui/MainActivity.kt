package com.fourthbetter.ui

import android.os.SystemClock
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.source.Notifier
import com.fourthbetter.source.SyncCoordinator
import kotlinx.coroutines.delay
import java.time.ZonedDateTime

class MainActivity : ComponentActivity() {

    /** Bumped on every resume so permission/status checks refresh after visiting system settings. */
    private var resumeTick by mutableIntStateOf(0)

    /**
     * Back to today (2026-11-29): when the app comes back after being out of sight (screen off or another app)
     * for [BackToToday.AWAY_MS] or more, this is bumped and the main page goes back to today's date.
     */
    private var backToToday by mutableIntStateOf(0)

    /** When the app was put away (elapsedRealtime), 0 while it's on screen. Kept in the saved state, so it survives Android closing the app in the background. */
    private var stoppedAt = 0L

    /** A page asked for by the intent that started or woke the app ([EXTRA_OPEN_SCREEN]: "settings" or "connect"); the root shows it once and clears it. */
    private var openRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android may have closed the app while it was away; it comes back with the time it was put away (2026-12-08).
        stoppedAt = savedInstanceState?.getLong(KEY_STOPPED_AT) ?: 0L
        handleSyncIntent(intent)
        openRequest = intent?.getStringExtra(EXTRA_OPEN_SCREEN)
        val app = application as FourthBetterApp
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Palette.bg, surface = Palette.bg, primary = Palette.work)) {
                AppRoot(app, resumeTick, backToToday, openRequest, onOpenHandled = { openRequest = null })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (BackToToday.due(stoppedAt, SystemClock.elapsedRealtime())) backToToday++
        stoppedAt = 0L
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_STOPPED_AT, stoppedAt)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        (application as FourthBetterApp).noteOpened()
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSyncIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_SCREEN)?.let { openRequest = it }
    }

    private fun handleSyncIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(Notifier.EXTRA_SYNC, false) == true) {
            intent.removeExtra(Notifier.EXTRA_SYNC)
            SyncCoordinator.start(this)
        }
    }

    companion object {
        /** Starts the app on a page: "settings" or "connect" (the work-schedule page). Opens only a page of this app; nothing else is done. */
        const val EXTRA_OPEN_SCREEN = "com.fourthbetter.OPEN_SCREEN"

        private const val KEY_STOPPED_AT = "com.fourthbetter.STOPPED_AT"
    }
}

private enum class Screen { TIMELINE, HISTORY, SETTINGS, AUTO_CHECK, CONNECT, AUTO_ALARM }

@Composable
private fun AppRoot(app: FourthBetterApp, resumeTick: Int, backToToday: Int, openRequest: String?, onOpenHandled: () -> Unit) {
    val workApp by app.workSource.selected.collectAsStateWithLifecycle()
    val skipped by app.workSource.skipped.collectAsStateWithLifecycle()
    // A new user (no work app chosen, and the question not skipped) is asked first which app their rota is in.
    var screen by rememberSaveable { mutableStateOf(if (workApp == null && !skipped) Screen.CONNECT else Screen.TIMELINE) }
    androidx.compose.runtime.LaunchedEffect(openRequest) {
        when (openRequest) {
            "settings" -> screen = Screen.SETTINGS
            "connect" -> screen = Screen.CONNECT
            else -> {}
        }
        if (openRequest != null) onOpenHandled()
    }
    BackHandler(enabled = screen != Screen.TIMELINE) {
        if (screen == Screen.CONNECT && workApp == null) app.workSource.skip()
        screen = Screen.TIMELINE
    }

    val shifts by app.repository.shifts.collectAsStateWithLifecycle(emptyList())
    val covered by app.repository.coveredDays.collectAsStateWithLifecycle(emptySet())
    val changes by app.repository.changes.collectAsStateWithLifecycle(emptyList())
    val statuses by app.repository.statuses.collectAsStateWithLifecycle(emptyList())
    val notifications by app.repository.notifications.collectAsStateWithLifecycle(emptyList())
    val raw by app.repository.rawCaptures.collectAsStateWithLifecycle(emptyList())
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val lateBeds by app.lateNights.beds.collectAsStateWithLifecycle()
    val devMode by app.settings.devMode.collectAsStateWithLifecycle()
    val sync by SyncCoordinator.state.collectAsStateWithLifecycle()
    val now by produceState(ZonedDateTime.now(), resumeTick) {
        while (true) {
            value = ZonedDateTime.now()
            delay(30_000)
        }
    }

    val data = AppData(now, shifts, covered, changes, statuses, notifications, raw, settings, sync, lateBeds)

    CompositionLocalProvider(LocalDevMode provides devMode) {
        Box(Modifier.fillMaxSize().background(Palette.bg).safeDrawingPadding()) {
            when (screen) {
                Screen.TIMELINE -> Column(Modifier.devRef("PAGE-001", Alignment.BottomCenter).fillMaxSize()) {
                    TopBar(
                        data,
                        onHistory = { screen = Screen.HISTORY },
                        onSettings = { screen = Screen.SETTINGS },
                        onAutoCheck = { screen = Screen.AUTO_CHECK },
                        onAutoAlarm = { screen = Screen.AUTO_ALARM },
                    )
                    ScheduleHome(data, backToToday)
                }
                Screen.HISTORY -> Box(Modifier.devRef("PAGE-003", Alignment.BottomCenter).fillMaxSize()) {
                    ChangesScreen(data, onBack = { screen = Screen.TIMELINE })
                }
                Screen.AUTO_CHECK -> Box(Modifier.devRef("PAGE-004", Alignment.BottomCenter).fillMaxSize()) {
                    AutoCheckScreen(data, resumeTick, onBack = { screen = Screen.TIMELINE })
                }
                Screen.SETTINGS -> Box(Modifier.devRef("PAGE-002", Alignment.BottomCenter).fillMaxSize()) {
                    SettingsScreen(data, app, resumeTick, onBack = { screen = Screen.TIMELINE })
                }
                Screen.AUTO_ALARM -> Box(Modifier.devRef("PAGE-006", Alignment.BottomCenter).fillMaxSize()) {
                    AutoAlarmScreen(data, app, resumeTick, onBack = { screen = Screen.TIMELINE })
                }
                Screen.CONNECT -> Box(Modifier.devRef("PAGE-005", Alignment.BottomCenter).fillMaxSize()) {
                    ConnectScreen(data, app, resumeTick, onDone = { screen = Screen.TIMELINE })
                }
            }
        }
    }
}
