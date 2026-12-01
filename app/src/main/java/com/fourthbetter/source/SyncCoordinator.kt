package com.fourthbetter.source

import android.content.Context
import android.content.Intent
import com.fourthbetter.FourthBetterApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Reads Fourth: opens it (as a pop-up if Fourth is in pop-up mode, otherwise behind
 * [FourthScreenReaderService]'s full-screen cover), walks to My Schedule (menu → My Schedule),
 * reads it, and closes it again. Only started by ⟳ or the automatic check.
 */
object SyncCoordinator {
    sealed interface State {
        data object Idle : State
        data class Running(val startedAt: Long, val background: Boolean) : State
        data class Failed(val message: String, val at: Long) : State
        data class Done(val at: Long, val changes: Int) : State
    }

    const val TIMEOUT_MS = 45_000L

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    val isRunning: Boolean get() = _state.value is State.Running
    val isBackground: Boolean get() = (_state.value as? State.Running)?.background == true

    /**
     * Returns false (and records why) if Fourth can't be opened. A [background] sync (the automatic
     * check) goes to the home screen afterwards instead of opening Fourth Better.
     */
    fun start(context: Context, background: Boolean = false): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(FourthBetterApp.FOURTH_PACKAGE)
        if (launch == null) {
            _state.value = State.Failed("Fourth isn't installed", System.currentTimeMillis())
            return false
        }
        if (!FourthScreenReaderService.isEnabled(context)) {
            _state.value = State.Failed("Turn on screen reading for Fourth Better first (Settings tab)", System.currentTimeMillis())
            return false
        }
        _state.value = State.Running(System.currentTimeMillis(), background)
        // If Fourth is in pop-up mode it opens as a pop-up and no cover is needed.
        FourthScreenReaderService.notifySyncStarted(popup = FourthPopup.isPopup(context))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun finish(changes: Int) {
        _state.value = State.Done(System.currentTimeMillis(), changes)
    }

    fun fail(message: String) {
        _state.value = State.Failed(message, System.currentTimeMillis())
    }
}
