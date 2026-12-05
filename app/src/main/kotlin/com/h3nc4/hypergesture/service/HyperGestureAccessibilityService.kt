// Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
// Copyright (C) 2026  Victor Eduardo (@victoresidoro)
//
// This file is part of HyperGesture.
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

// The service uses this privilege for navigation alone, without reading window content or
// keystrokes or sending anything. The app goes online only for its opt-in update check.

package com.h3nc4.hypergesture.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.gesture.GestureAction
import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.gesture.PlatformDefaults
import com.h3nc4.hypergesture.gesture.ScreenEdge
import com.h3nc4.hypergesture.gesture.TouchSample
import com.h3nc4.hypergesture.navigation.ACTION_PREFERRED_ACTIVITY_CHANGED
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRunner
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRuntime
import com.h3nc4.hypergesture.navigation.NavigationSettingsObserver
import com.h3nc4.hypergesture.navigation.RecoveryTrigger
import com.h3nc4.hypergesture.navigation.WATCHDOG_GRACE_MS
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.AccessibilityAlert
import com.h3nc4.hypergesture.setup.GestureTileService
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.setupState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Hosts the edge strips in-process rather than in a foreground service:
 * `TYPE_ACCESSIBILITY_OVERLAY` needs no `SYSTEM_ALERT_WINDOW` permission and no ongoing
 * notification, and the framework rebinds an enabled service itself, so no watchdog.
 */
class HyperGestureAccessibilityService :
    AccessibilityService(),
    TouchReplayer {

    /**
     * An uncaught throw in [scope] - realistically DataStore on an unreadable file -
     * kills the process and gets the service reported as malfunctioning.
     */
    private val coroutineFailures = CoroutineExceptionHandler { _, throwable ->
        FailureLog.record(this, "settings collector", throwable = throwable)
    }
    private var scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineFailures)

    /**
     * [teardown] cancels [scope]; an AccessibilityService instance can be rebound after
     * unbind, so a cancelled scope must be replaced or the settings collector never restarts.
     */
    private fun recreateScopeIfCancelled() {
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineFailures)
        }
    }
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var settings: GestureSettingsRepository
    private lateinit var performer: GestureActionPerformer
    private lateinit var windowManager: WindowManager
    private var overlay: EdgeTouchOverlay? = null
    private var configuration: GestureConfiguration = GestureConfiguration()
    private var lastGeometry: ScreenGeometry? = null
    private var lastInstalledConfiguration: GestureConfiguration? = null
    private var navigationObserver: NavigationSettingsObserver? = null
    private var triggerReceivers: List<BroadcastReceiver> = emptyList()

    /**
     * Rotation reaches the display *after* the configuration change lands, so
     * [onConfigurationChanged] alone would race it.
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) reinstallIfGeometryChanged()
        }
    }

    /**
     * An uncaught throw in setup makes Android mark the service "malfunctioning" and
     * refuse to re-bind it until the user toggles it by hand; degraded but bound is
     * better, and the Diagnostics section shows what failed.
     */
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        runningState.value = true
        // Gestures run again, so an alert posted while they did not has served its purpose.
        AccessibilityAlert.cancel(this)
        // Recorded here, not only from the UI, so a boot revoke still has proof the user
        // had gestures running and deserves the way back.
        recreateScopeIfCancelled()
        scope.launch(Dispatchers.IO) {
            applicationContext.setupState.set(SetupFlag.SERVICE_EVER_ENABLED, true)
        }
        val ready = try {
            setUp()
            true
        } catch (t: Throwable) {
            FailureLog.record(this, "onServiceConnected", throwable = t)
            false
        }
        GestureTileService.requestRefresh(this)
        // Only a service that actually installed its overlays should let recovery hide the
        // buttons. This is also the first moment after a reboot when the setup can be live.
        if (ready) {
            NavigationRecoveryRuntime.runner(applicationContext)
                .launch(RecoveryTrigger.SERVICE_CONNECTED)
        }
    }

    private fun setUp() {
        // onServiceConnected can fire again without an intervening teardown; setting up
        // twice would double-register every listener, observer, receiver and collector.
        if (overlay != null) return
        // teardown cancels scope; same instance can be rebound, so replace it before
        // launching the collector below or that launch would finish immediately.
        recreateScopeIfCancelled()
        settings = GestureSettingsRepository(applicationContext)
        performer = GestureActionPerformer(
            service = this,
            isAppSwitchEnabled = { configuration.appSwitchEnabled },
            onPinnedFallback = { overlay?.bypassBottomTemporarily() },
        )
        windowManager = getSystemService(WindowManager::class.java)
        // Built into a local until every registration below succeeds: assigning to
        // overlay early would leave overlay != null after a partial failure and block retry.
        val newOverlay = EdgeTouchOverlay(
            context = this,
            windowManager = windowManager,
            replayer = this,
            onGestureAction = ::onGestureAction,
            onAppSwitchBegin = performer::prefetchAppSwitch,
        )
        var displayRegistered = false
        var collector: Job? = null
        try {
            performer.prefetchAppSwitch()

            (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .registerDisplayListener(displayListener, handler)
            displayRegistered = true

            val recovery = NavigationRecoveryRuntime.runner(applicationContext)
            navigationObserver = NavigationSettingsObserver(this, recovery, handler).also { it.register() }
            triggerReceivers = registerTriggerReceivers(recovery)

            // Publish only after the registrations above succeeded, then collect settings.
            overlay = newOverlay
            collector = scope.launch {
                settings.configuration.collect { updated ->
                    configuration = updated
                    installOverlay()
                }
            }
        } catch (t: Throwable) {
            // Roll back partial registrations so a retry starts clean and never double-registers.
            collector?.cancel()
            if (displayRegistered) {
                runCatching {
                    (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                        .unregisterDisplayListener(displayListener)
                }
            }
            navigationObserver?.unregister()
            navigationObserver = null
            triggerReceivers.forEach { runCatching { unregisterReceiver(it) } }
            triggerReceivers = emptyList()
            overlay = null
            throw t
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        AccessibilityAlert.refreshSoon(this)
        GestureTileService.requestRefresh(this)
        NavigationRecoveryRuntime.runner(applicationContext)
            .launch(RecoveryTrigger.SETTINGS_OBSERVER)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reinstallIfGeometryChanged()
    }

    /**
     * Package and preferred-home broadcasts never reach manifest receivers on Android 8+,
     * so they are registered here for as long as the service that needs them is bound.
     * The second pass catches the HyperOS watchdog, which resets the settings after the
     * broadcast that wakes it.
     */
    private fun registerTriggerReceivers(runner: NavigationRecoveryRunner): List<BroadcastReceiver> {
        fun receiver(trigger: RecoveryTrigger) = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                runner.launch(trigger)
                runner.launch(trigger, delayMs = WATCHDOG_GRACE_MS)
            }
        }
        val preferredHome = receiver(RecoveryTrigger.PREFERRED_HOME)
        val packages = receiver(RecoveryTrigger.PACKAGE_CHANGE)
        // Both are protected broadcasts sent by system_server, so NOT_EXPORTED still
        // receives them while keeping other apps from addressing this receiver.
        ContextCompat.registerReceiver(
            this,
            preferredHome,
            IntentFilter(ACTION_PREFERRED_ACTIVITY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val packageFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            // Without the scheme this filter matches none of the package intents.
            addDataScheme("package")
        }
        // If the second registration fails, undo the first or a retry would double-register it.
        try {
            ContextCompat.registerReceiver(this, packages, packageFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (t: Throwable) {
            runCatching { unregisterReceiver(preferredHome) }
            throw t
        }
        return listOf(preferredHome, packages)
    }

    /** No events are requested in `accessibility_service_config.xml`. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun installOverlay(force: Boolean = false) {
        // The master switch is off: the strips come down, so an edge swipe is the phone's
        // own navigation again rather than something this service consumes.
        if (!configuration.enabled) {
            overlay?.remove()
            lastGeometry = null
            lastInstalledConfiguration = null
            return
        }
        val geometry = ScreenGeometry.current(this, windowManager)
        val effectiveConfiguration = configuration.copy(platform = platformDefaults())
        // Settings re-emit for changes a strip does not care about (and for haptics, which
        // now applies live), so only rebuild the windows when the effective configuration
        // or geometry actually changed. A partial install is never skipped, so the next
        // emission — or an explicit reinstall — retries the missing strips.
        if (
            !force &&
            shouldSkipOverlayInstall(
                lastConfiguration = lastInstalledConfiguration,
                lastGeometry = lastGeometry,
                newConfiguration = effectiveConfiguration,
                newGeometry = geometry,
                lastInstallComplete = overlay?.isInstalled() ?: false,
            )
        ) {
            overlay?.setHapticsEnabled(effectiveConfiguration.hapticFeedbackEnabled)
            lastInstalledConfiguration = effectiveConfiguration
            lastGeometry = geometry
            return
        }
        lastInstalledConfiguration = effectiveConfiguration
        lastGeometry = geometry
        overlay?.install(effectiveConfiguration, geometry)
    }

    // Read on every install, so a changed touch and hold delay lands with the next settings
    // change or rotation. The AOSP values stand in if the platform refuses.
    private fun platformDefaults(): PlatformDefaults {
        val fallback = PlatformDefaults()
        val touchSlopDp = runCatching {
            ViewConfiguration.get(this).scaledTouchSlop / resources.displayMetrics.density
        }.getOrDefault(fallback.touchSlopDp)
        return fallback.copy(
            longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
            touchSlopDp = touchSlopDp,
        )
    }

    /**
     * Strip windows keep their pixel sizes across a rotation, so a side strip measured
     * against portrait height runs off a landscape screen.
     */
    private fun reinstallIfGeometryChanged() {
        if (overlay == null) return
        if (ScreenGeometry.current(this, windowManager) == lastGeometry) return
        installOverlay()
    }

    private fun teardown() {
        runCatching {
            (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .unregisterDisplayListener(displayListener)
        }
        navigationObserver?.unregister()
        navigationObserver = null
        triggerReceivers.forEach { runCatching { unregisterReceiver(it) } }
        triggerReceivers = emptyList()
        if (::performer.isInitialized) runCatching { performer.dispose() }
        overlay?.remove()
        overlay = null
        lastGeometry = null
        lastInstalledConfiguration = null
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        instance = null
        runningState.value = false
    }

    private fun onGestureAction(action: GestureAction, edge: ScreenEdge) {
        Log.v(TAG, "Gesture from $edge -> $action")
        performer.perform(action)
    }

    /**
     * The strips have been non-touchable and alpha 0 since this touch's `ACTION_DOWN`, so
     * its own duration already counted toward the asynchronous window update and only the
     * remainder of [WINDOW_SETTLE_MS] still has to be waited out.
     */
    override fun replay(samples: List<TouchSample>, onDone: () -> Unit): Boolean {
        val plan = TouchReplayPlanner.plan(
            samples = samples,
            longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
        ) ?: return false

        val path = Path().apply {
            val first = plan.pathPoints.first()
            moveTo(first.first, first.second)
            if (plan.isTap) {
                // dispatchGesture rejects a zero-length path. Nudge by a sub-slop pixel:
                // still a tap, not a drag.
                val second = plan.pathPoints[1]
                lineTo(second.first, second.second)
            } else {
                for (i in 1 until plan.pathPoints.size) {
                    val pt = plan.pathPoints[i]
                    lineTo(pt.first, pt.second)
                }
            }
        }

        val durationMs = plan.durationMs
        val gesture = runCatching {
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
                .build()
        }.getOrElse {
            Log.w(TAG, "Could not build replay gesture", it)
            return false
        }

        val settleDelayMs = TouchReplayPlanner.WINDOW_SETTLE_MS
        var finished = false
        val finish = Runnable {
            if (!finished) {
                finished = true
                onDone()
            }
        }
        // Safety net: release the strips even if the result callback never arrives.
        handler.postDelayed(finish, plan.timeoutMs)
        handler.postDelayed({
            // After this delay the service may be unbound, and dispatchGesture then throws
            // instead of returning false; uncaught that kills the process and gets the
            // service flagged "malfunctioning".
            val dispatched = runCatching {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            releaseStrips()
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            // The touch never reached the app underneath, so the tap is
                            // lost; the strips still have to come back either way.
                            Log.w(TAG, "REPLAY_CANCELLED after ${durationMs}ms")
                            releaseStrips()
                        }

                        private fun releaseStrips() {
                            handler.removeCallbacks(finish)
                            finish.run()
                        }
                    },
                    handler,
                )
            }.getOrElse { throwable ->
                FailureLog.record(this, "dispatchGesture", throwable = throwable)
                false
            }
            if (dispatched) {
                Log.i(TAG, "REPLAY_DISPATCHED ${samples.size} samples over ${durationMs}ms")
            } else {
                Log.w(TAG, "REPLAY_REFUSED dispatchGesture rejected the replay")
                handler.removeCallbacks(finish)
                finish.run()
            }
        }, settleDelayMs)
        return true
    }

    companion object {
        private const val TAG = "HyperGesture"

        const val MAX_REPLAY_MS = TouchReplayPlanner.MAX_REPLAY_MS

        /** A 1ms stroke completes but never clicks. */
        const val MIN_TAP_MS = TouchReplayPlanner.MIN_TAP_MS

        const val TAP_STROKE_CAP_MS = TouchReplayPlanner.TAP_STROKE_CAP_MS

        const val TAP_SLOP_PX = TouchReplayPlanner.TAP_SLOP_PX

        /**
         * Grace for the non-touchable + alpha-0 update to reach the input pipeline, so the
         * injected touch is not discarded as obscured.
         */
        const val WINDOW_SETTLE_MS = TouchReplayPlanner.WINDOW_SETTLE_MS

        const val FINISH_GRACE_MS = TouchReplayPlanner.FINISH_GRACE_MS

        @Volatile
        private var instance: HyperGestureAccessibilityService? = null

        fun isRunning(): Boolean = instance != null

        fun isOverlayInstalled(): Boolean = instance?.overlay?.isInstalled() ?: false

        fun isOverlayInteractive(): Boolean = instance?.overlay?.isInteractive() ?: false

        /** Edges whose strip attached on the last install; empty when not running. */
        fun installedEdges(): Set<ScreenEdge> = instance?.overlay?.installedEdges() ?: emptySet()

        /** Expected edges whose strip failed on the last install; empty when not running. */
        fun failedEdges(): Set<ScreenEdge> = instance?.overlay?.failedEdges() ?: emptySet()

        fun overlayInstalledEdges(): Set<ScreenEdge> = installedEdges()

        fun overlayFailedEdges(): Set<ScreenEdge> = failedEdges()

        /** Edges the last install set out to attach, respecting the side-edge toggles. */
        fun expectedEdges(): Set<ScreenEdge> = instance?.overlay?.expectedEdges() ?: emptySet()

        fun reinstallOverlays(): Boolean {
            val service = instance ?: return false
            service.handler.post { service.installOverlay(force = true) }
            return true
        }

        fun disable(): Boolean {
            val service = instance ?: return false
            service.handler.post { service.disableSelf() }
            return true
        }

        private val runningState = MutableStateFlow(false)

        /** Lets an open screen see the service start or stop without waiting for a resume. */
        val running: StateFlow<Boolean> = runningState.asStateFlow()
    }
}

/**
 * Whether [HyperGestureAccessibilityService] can keep its current windows. Haptics is
 * excluded from the comparison because it now applies live on existing strips via
 * `EdgeTouchOverlay.setHapticsEnabled`; every other field, platform defaults included,
 * must match exactly. A partial last install never skips, so a retry stays possible.
 */
internal fun shouldSkipOverlayInstall(
    lastConfiguration: GestureConfiguration?,
    lastGeometry: ScreenGeometry?,
    newConfiguration: GestureConfiguration,
    newGeometry: ScreenGeometry,
    lastInstallComplete: Boolean,
): Boolean {
    if (!lastInstallComplete || lastConfiguration == null || lastGeometry != newGeometry) return false
    return lastConfiguration.copy(hapticFeedbackEnabled = false) ==
        newConfiguration.copy(hapticFeedbackEnabled = false)
}
