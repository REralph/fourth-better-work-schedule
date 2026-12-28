package com.fourthbetter.source

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.view.WindowManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.fourthbetter.FourthBetterApp
import com.fourthbetter.ui.MainActivity
import com.fourthbetter.ui.ScanCoverView
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Reads Fourth's screen text through Android's accessibility API. Restricted to Fourth's package
 * in res/xml/fourth_screen_reader.xml, so no other app's content ever reaches it. Only the
 * My Schedule screen is parsed and stored; every other Fourth screen is discarded in memory.
 *
 * Modes:
 *  - Passive (all day): whenever you open My Schedule in Fourth yourself, the schedule is captured.
 *  - ⟳ Sync now, or the automatic check: [SyncCoordinator] opens Fourth and this service taps
 *    menu → My Schedule — in Fourth's pop-up window if Fourth is in pop-up mode, so the phone
 *    stays usable, otherwise behind a full-screen cover.
 * It never opens Fourth on its own outside the hour after the automatic check time.
 */
class FourthScreenReaderService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastText: String? = null
    private var menuTappedAt = 0L
    private var scheduleTappedAt = 0L
    /** This check is reading Fourth in a pop-up window rather than full screen behind the cover. */
    private var popupMode = false
    private var readScheduled = false
    private val readRunnable = Runnable {
        readScheduled = false
        readScreen()
    }
    private val timeoutRunnable = Runnable {
        if (SyncCoordinator.isRunning) {
            val background = SyncCoordinator.isBackground
            SyncCoordinator.fail("Couldn't reach My Schedule in Fourth — it may need you to sign in")
            if (background) AutoSync.recordFailure(this)
            if (popupMode) {
                closePopup(background)
            } else {
                hideCover()
                if (background) performGlobalAction(GLOBAL_ACTION_HOME)
            }
            app.scope.launch { app.repository.recordSyncFailure("Sync timed out before My Schedule loaded", System.currentTimeMillis()) }
        }
    }

    private val app get() = application as FourthBetterApp

    /** Unlocking within the hour after the check time lets a check that found the phone locked run. Never at other times. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.postDelayed({ AutoSync.tryNightlyScan(this@FourthScreenReaderService) }, 1500)
        }
    }

    override fun onServiceConnected() {
        instance = this
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        AutoSync.scheduleNext(this)
        // If Fourth's schedule is already on screen (e.g. after an update or restart), read it. Read-only.
        scheduleRead(1000)
    }

    override fun onDestroy() {
        instance = null
        hideCover()
        runCatching { unregisterReceiver(unlockReceiver) }
        super.onDestroy()
    }

    // ---- cover: hides Fourth while it is being read (the star screen with the steps and the time bar, ScanCoverView)

    private var cover: ScanCoverView? = null
    private var coverShownAt = 0L

    /** The step the check is on, kept so a cover that appears part-way through (pop-up check falling back) starts on the right one. */
    private var step = ScanStep.OPENING

    private fun setStep(next: ScanStep) {
        step = next
        cover?.setStep(next)
    }

    /** [preview]: the debug look at the cover (no check, nothing opened); it lets every touch through to what is underneath. */
    private fun showCover(preview: Boolean = false) {
        if (cover != null) return
        val running = SyncCoordinator.state.value as? SyncCoordinator.State.Running
        val history = ScanTimes.history(this)
        val view = ScanCoverView(
            this,
            startedAt = running?.startedAt ?: System.currentTimeMillis(),
            estimateMs = ScanEstimate.estimateMs(history),
            basis = ScanEstimate.basisText(history),
            automatic = running?.background == true,
            dev = getSharedPreferences("routine", MODE_PRIVATE).getBoolean("devMode", false),
        )
        view.setStep(step)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Touchable, so your taps can't reach Fourth underneath; it turns untouchable only for the
            // instant this service taps Fourth itself (see setCoverTouchable).
            // Keep screen on: the scan must finish before the screen timeout locks the phone.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                (if (preview) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            PixelFormat.OPAQUE,
        )
        runCatching { getSystemService(WindowManager::class.java).addView(view, lp) }
            .onSuccess { cover = view; coverShownAt = System.currentTimeMillis() }
            .onFailure { Log.w(TAG, "Couldn't show cover", it) }
    }

    private fun hideCover() {
        stopPreview()
        val v = cover ?: return
        cover = null
        runCatching { getSystemService(WindowManager::class.java).removeView(v) }
    }

    private fun setCoverTouchable(touchable: Boolean) {
        val v = cover ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) }
    }

    // ---- pop-up window

    /**
     * Whether Fourth opened as a pop-up decides whether the cover is needed. Fourth Better can't
     * choose that itself (Android blocks apps from requesting pop-up mode), but when Fourth is
     * already in pop-up mode it opens that way every time. Rechecked until Fourth's window appears.
     */
    private val popupCheck = object : Runnable {
        var tries = 0
        override fun run() {
            if (!SyncCoordinator.isRunning) return
            val window = fourthWindow()
            if (window == null) {
                if (++tries < 8) handler.postDelayed(this, 1000) else if (popupMode) { popupMode = false; showCover() }
                return
            }
            applyWindowMode(window)
        }
    }

    /** Remembers whether Fourth is a pop-up and, during a check, shows or drops the cover to match. */
    private fun applyWindowMode(window: android.view.accessibility.AccessibilityWindowInfo) {
        val popup = isPopupWindow(window)
        FourthPopup.record(this, popup)
        if (!SyncCoordinator.isRunning) return
        if (popup && !popupMode) {
            Log.i(TAG, "Fourth opened as a pop-up — no cover needed")
            popupMode = true
            hideCover()
        } else if (!popup && popupMode) {
            Log.i(TAG, "Fourth opened full screen — using the cover")
            popupMode = false
            showCover()
        }
    }

    private fun isPopupWindow(window: android.view.accessibility.AccessibilityWindowInfo): Boolean {
        val bounds = Rect().also { window.getBoundsInScreen(it) }
        return bounds.width() < resources.displayMetrics.widthPixels * 0.95
    }

    /**
     * Hides Fourth's pop-up with Back, which keeps Fourth in pop-up mode for the next check (its
     * close button would end that). Back is only pressed while Fourth's pop-up is the window in
     * front, so it can never land in the app you're using.
     */
    private fun closePopup(background: Boolean, presses: Int = 0) {
        val window = fourthWindow()
        if (window == null || !window.isVisibleOnScreen()) {
            Log.i(TAG, "Pop-up closed after $presses Back press(es)")
            popupMode = false
            if (!background) bringBackFourthBetter()
            return
        }
        if (presses >= 4 || !window.isFocused) {
            Log.w(TAG, "Left the pop-up open (presses=$presses, focused=${window.isFocused})")
            popupMode = false
            return
        }
        performGlobalAction(GLOBAL_ACTION_BACK)
        handler.postDelayed({ closePopup(background, presses + 1) }, 800)
    }

    private fun android.view.accessibility.AccessibilityWindowInfo.isVisibleOnScreen(): Boolean {
        val r = Rect().also { getBoundsInScreen(it) }
        return !r.isEmpty
    }

    private fun bringBackFourthBetter() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != FourthBetterApp.FOURTH_PACKAGE) return
        // Throttle, don't debounce: Fourth can send events non-stop (loading spinner, animated feed),
        // and resetting the timer on every event meant a read never happened (seen 2026-10-01).
        if (readScheduled) return
        scheduleRead(if (SyncCoordinator.isRunning) 700 else 1200)
    }

    override fun onInterrupt() {}

    private fun scheduleRead(delayMs: Long) {
        handler.removeCallbacks(readRunnable)
        readScheduled = true
        handler.postDelayed(readRunnable, delayMs)
    }

    internal fun onSyncStarted(popup: Boolean) {
        if (previewing) hideCover()
        step = ScanStep.OPENING
        lastText = null
        menuTappedAt = 0
        scheduleTappedAt = 0
        popupMode = popup
        if (!popup) showCover()
        popupCheck.tries = 0
        handler.removeCallbacks(popupCheck)
        handler.postDelayed(popupCheck, 600)
        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, SyncCoordinator.TIMEOUT_MS)
        scheduleRead(2500)
    }

    private fun readScreen() {
        val root = fourthRoot() ?: return
        fourthWindow()?.let { applyWindowMode(it) }
        val texts = ArrayList<String>()
        collect(root, texts)
        Log.d(TAG, "read: ${texts.size} texts, schedule=${FourthScheduleParser.isScheduleScreen(texts)}")

        val onSchedule = FourthScheduleParser.isScheduleScreen(texts)
        if (SyncCoordinator.isRunning && !onSchedule) {
            navigateTowardsSchedule(root)
            return
        }
        if (!onSchedule) return
        if (SyncCoordinator.isRunning && step != ScanStep.LOADING) setStep(ScanStep.READING)

        val joined = texts.joinToString("\n")
        if (joined == lastText && !SyncCoordinator.isRunning) return
        lastText = joined

        val syncing = SyncCoordinator.isRunning
        app.scope.launch {
            val changes = app.repository.ingestFourthScreen(texts, ZonedDateTime.now())
            Log.i(TAG, "Read My Schedule (${texts.size} texts, syncing=$syncing): " + (changes?.let { "${it.size} change(s)" } ?: "not usable yet"))
            if (changes != null) {
                if (changes.isNotEmpty()) Notifier.notifyChanges(this@FourthScreenReaderService, changes)
                AlarmAdvisor.check(this@FourthScreenReaderService)
                if (syncing) handler.post { completeSync(changes.size, NoticeText.upcoming(changes, java.time.LocalDate.now()).size) }
            } else if (syncing) {
                // Still loading or on another tab — keep waiting until the timeout.
                handler.post { if (SyncCoordinator.isRunning) setStep(ScanStep.LOADING) }
                scheduleRead(1500)
            }
        }
    }

    /**
     * Fourth's own app window. Not simply the active window: the notification shade, a heads-up
     * notification or our cover can be "active" while Fourth is on screen underneath.
     */
    private fun fourthWindow(): android.view.accessibility.AccessibilityWindowInfo? =
        windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                it.root?.packageName?.toString() == FourthBetterApp.FOURTH_PACKAGE
        }

    private fun fourthRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.takeIf { it.packageName?.toString() == FourthBetterApp.FOURTH_PACKAGE }?.let { return it }
        val found = fourthWindow()?.root
        if (found == null && SyncCoordinator.isRunning) {
            Log.d(TAG, "Fourth window not found; windows: " + windows.joinToString { "${it.type}:${it.root?.packageName}" } +
                "; active=${rootInActiveWindow?.packageName}")
            // Fallback: if Android hides the covered Fourth window from accessibility, drop the cover
            // rather than fail — this path only runs for ⟳ or inside the automatic check window.
            if (cover != null && System.currentTimeMillis() - coverShownAt > 10_000) {
                Log.w(TAG, "Fourth not readable behind the cover — continuing without it")
                hideCover()
            }
            scheduleRead(1500)
        }
        return found
    }

    private fun completeSync(changes: Int, upcomingChanges: Int) {
        if (!SyncCoordinator.isRunning) return
        Notifier.checkResult(this, upcomingChanges)
        handler.removeCallbacks(timeoutRunnable)
        val background = SyncCoordinator.isBackground
        (SyncCoordinator.state.value as? SyncCoordinator.State.Running)?.let { ScanTimes.record(this, System.currentTimeMillis() - it.startedAt) }
        step = ScanStep.DONE
        cover?.done(changes)
        SyncCoordinator.finish(changes)
        if (popupMode) {
            // Pop-up: just close it — you're still where you were, so there's nowhere to go back to.
            if (background) AutoSync.recordSuccess(this)
            closePopup(background)
        } else if (background) {
            // Automatic check: leave Fourth and go back to the home screen, then drop the cover.
            AutoSync.recordSuccess(this)
            performGlobalAction(GLOBAL_ACTION_HOME)
            handler.postDelayed({ hideCover() }, COVER_DONE_MS)
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            handler.postDelayed({ hideCover() }, COVER_DONE_MS)
        }
    }

    /** Menu button first (the drawer's items report on-screen bounds even while it's closed), then My Schedule. */
    private fun navigateTowardsSchedule(root: AccessibilityNodeInfo) {
        val now = System.currentTimeMillis()
        if (now - scheduleTappedAt < 6000) {
            scheduleRead(1500)
            return
        }
        if (now - menuTappedAt > 6000) {
            val menu = find(root) { it.contentDescription?.toString() == "Open menu" }
            if (menu != null) {
                tap(menu)
                menuTappedAt = now
                setStep(ScanStep.MENU)
                scheduleRead(1200)
            } else {
                scheduleRead(1500)
            }
            return
        }
        val item = find(root) { it.text?.toString()?.trim() == "My Schedule" && it.isVisibleToUser }
        if (item != null) {
            tap(item)
            scheduleTappedAt = now
            setStep(ScanStep.SCHEDULE)
        }
        scheduleRead(2000)
    }

    private fun tap(node: AccessibilityNodeInfo) {
        var n: AccessibilityNodeInfo? = node
        repeat(4) {
            val cur = n ?: return@repeat
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            n = cur.parent
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        // The cover blocks touches; let this one tap through it, then block again.
        setCoverTouchable(false)
        val done = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { handler.postDelayed({ setCoverTouchable(true) }, 150) }
            override fun onCancelled(gestureDescription: GestureDescription?) { setCoverTouchable(true) }
        }
        if (!dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build(), done, null)) {
            setCoverTouchable(true)
        }
    }

    private fun find(node: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (pred(node)) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            find(c, pred)?.let { return it }
        }
        return null
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<String>) {
        val t = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() && node.childCount == 0 }
        if (t != null) out += t
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            collect(c, out)
        }
    }

    // ---- debug preview of the cover: shows it with made-up steps, opens nothing, reads nothing, and lets touches through

    private var previewing = false
    private val previewSteps = ArrayList<Runnable>()

    internal fun previewCover() {
        if (SyncCoordinator.isRunning || cover != null) return
        step = ScanStep.OPENING
        previewing = true
        showCover(preview = true)
        fun at(ms: Long, block: () -> Unit) = Runnable(block).also { previewSteps += it; handler.postDelayed(it, ms) }
        at(2_500) { setStep(ScanStep.MENU) }
        at(5_000) { setStep(ScanStep.SCHEDULE) }
        at(7_500) { setStep(ScanStep.READING) }
        at(11_000) { cover?.done(0) }
        at(11_000 + COVER_DONE_MS) { hideCover() }
    }

    private fun stopPreview() {
        if (!previewing) return
        previewing = false
        previewSteps.forEach { handler.removeCallbacks(it) }
        previewSteps.clear()
    }

    companion object {
        private const val TAG = "FourthScreenReader"

        /** How long the finished cover stays up: long enough to see the full bar and what was found. */
        private const val COVER_DONE_MS = 900L

        /** Debug builds: a look at the cover without a check (adb broadcast com.fourthbetter.debug.SCAN_COVER). */
        fun previewCover() {
            val svc = instance
            if (svc == null) Log.w(TAG, "Cover preview requested but service not connected")
            svc?.handler?.post { svc.previewCover() }
        }
        @Volatile private var instance: FourthScreenReaderService? = null

        fun isConnected() = instance != null

        fun notifySyncStarted(popup: Boolean) {
            val svc = instance
            if (svc == null) Log.w(TAG, "Sync requested but service not connected")
            svc?.handler?.post { svc.onSyncStarted(popup) }
        }

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, FourthScreenReaderService::class.java).flattenToString()
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return enabled.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
