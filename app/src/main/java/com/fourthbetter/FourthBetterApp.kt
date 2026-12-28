package com.fourthbetter

import android.app.Application
import com.fourthbetter.alarm.WorkAlarm
import com.fourthbetter.data.AppDatabase
import com.fourthbetter.data.LateNightStore
import com.fourthbetter.data.ScheduleRepository
import com.fourthbetter.data.SettingsStore
import com.fourthbetter.data.WorkSourceStore
import com.fourthbetter.share.ShiftContract
import com.fourthbetter.source.FourthScreenReaderService
import com.fourthbetter.source.Notifier
import com.fourthbetter.source.WorkApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

class FourthBetterApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database by lazy { AppDatabase.create(this) }
    val repository by lazy { ScheduleRepository(database) }
    val settings by lazy { SettingsStore(this) }
    val workSource by lazy { WorkSourceStore(this) }
    val lateNights by lazy { LateNightStore(this) }

    /** The app has come on screen: past the planned bedtime, tonight's sleep is worked out again from now. */
    fun noteOpened() {
        val now = ZonedDateTime.now()
        scope.launch { lateNights.appOpened(now, repository.shifts.first(), repository.coveredDays.first(), settings.settings.value) }
    }

    /** Chooses the work app the rota is read from, and re-sets the work alarm (it only rings once one is chosen). False for an app that can't be read yet. */
    fun chooseWorkApp(app: WorkApp): Boolean {
        val chosen = workSource.select(app)
        if (chosen) scope.launch { WorkAlarm.reschedule(this@FourthBetterApp) }
        return chosen
    }

    override fun onCreate() {
        super.onCreate()
        // Someone who used Fourth Better before there was a choice of work app is moved to Fourth; a new user is left to choose.
        WorkSourceStore.migrate(this, FourthScreenReaderService.isEnabled(this))
        Notifier.createChannels(this)
        // Tell readers of the shared schedule (the a2 calendar) the moment it changes, so a newly read
        // rota shows there without anyone opening anything. The first emission is just "what is
        // there now", not a change.
        scope.launch {
            combine(repository.shifts, repository.coveredDays) { shifts, covered -> shifts to covered }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    contentResolver.notifyChange(ShiftContract.SHIFTS, null)
                    contentResolver.notifyChange(ShiftContract.COVERED, null)
                }
        }
        // Keep the work alarm on the next working morning: re-set whenever the schedule changes.
        scope.launch {
            repository.shifts.distinctUntilChanged().collect { WorkAlarm.schedule(this@FourthBetterApp, it) }
        }
    }

    companion object {
        const val FOURTH_PACKAGE = "com.fourth.marketplace"
    }
}
