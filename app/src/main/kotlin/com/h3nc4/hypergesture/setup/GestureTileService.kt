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

package com.h3nc4.hypergesture.setup

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.DiagnosticsCollector
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRuntime
import com.h3nc4.hypergesture.navigation.RecoveryTrigger
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import com.h3nc4.hypergesture.navigation.persistGesturesEnabled
import com.h3nc4.hypergesture.service.HyperGestureAccessibilityService
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.ui.SHIZUKU_PERMISSION_REQUEST
import com.h3nc4.hypergesture.ui.isShizukuInstalled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference

// The way back when HyperOS stops the service with the bar hidden, as Control Center still opens.
// A tap never jumps to Settings on its own: a binder still binding is waited for, a permission
// prompt is asked for, and only a Shizuku that is truly gone sends the user out of the panel.
// When running, a tap toggles gestures on or off, and a hold opens the app.
class GestureTileService : TileService() {

    private var listeningJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        // The write scope outlives this instance, so it logs through the app context it kept.
        appContext = applicationContext
    }

    override fun onTileAdded() {
        recordAdded(true)
        refresh()
    }

    override fun onTileRemoved() = recordAdded(false)

    override fun onStartListening() {
        listening = WeakReference(this)
        // Only a tile in the panel listens, which also covers one added before this was recorded.
        recordAdded(true)
        val settings = GestureSettingsRepository(applicationContext)
        listeningJob?.cancel()
        listeningJob = writes.launch {
            settings.configuration.collect { config ->
                lastKnownGesturesEnabled = config.enabled
                withContext(Dispatchers.Main) {
                    refresh()
                }
            }
        }
        refresh()
    }

    override fun onStopListening() {
        if (listening?.get() === this) listening = null
        listeningJob?.cancel()
        listeningJob = null
    }

    override fun onClick() {
        // Everything, binder waits included, happens off the panel's thread: opening Settings
        // from here before asking Shizuku is what the tile exists to avoid.
        writes.launch {
            // Drop extra taps while a toggle (including binder/permission waits) is in flight so
            // they do not queue and flip the switch back a minute later.
            if (!toggleMutex.tryLock()) return@launch
            try {
                val env = ShizukuTileEnvironment()
                val result = try {
                    TileToggleCoordinator(env).toggle()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    FailureLog.record(applicationContext, "gesture tile", throwable = throwable)
                    return@launch
                }
                lastKnownGesturesEnabled = result.gesturesEnabled
                withContext(Dispatchers.Main) {
                    refresh()
                }
                if (result.outcome == TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS &&
                    !env.settingsOpenedDuringWait
                ) {
                    openAccessibilitySettings()
                }
            } finally {
                toggleMutex.unlock()
            }
        }
    }

    private suspend fun openAccessibilitySettings() {
        val opened = withContext(Dispatchers.Main) {
            val target = accessibilityIntent(this@GestureTileService)
            if (isLocked) {
                runCatching {
                    unlockAndRun {
                        if (!open(target)) {
                            openFallback(target)
                        }
                    }
                    true
                }.getOrElse {
                    FailureLog.record(applicationContext, "gesture tile", throwable = it)
                    false
                }
            } else {
                open(target) || openFallback(target)
            }
        }
        if (!opened) {
            // If Android blocked a late start after shade collapse, keep the alert notification up.
            AccessibilityAlert.refresh(applicationContext)
        }
    }

    private fun openFallback(intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        applicationContext.startActivity(intent)
        true
    }.onFailure {
        FailureLog.record(applicationContext, "gesture tile", throwable = it)
    }.getOrDefault(false)

    private fun currentFace() = TileFace.of(
        serviceEnabled = HyperGestureAccessibilityService.isRunning(),
        gesturesEnabled = lastKnownGesturesEnabled ?: true,
    )

    private fun refresh() {
        val tile = qsTile ?: return
        val face = currentFace()
        tile.state = if (face.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        tile.subtitle = getString(face.subtitle)
        tile.updateTile()
    }

    /**
     * The tile's view of the device. Reads are cheap, the writes go through the one repair
     * runner the app shares, and the grant is split from the recovery it would otherwise hold.
     */
    private inner class ShizukuTileEnvironment : TileEnvironment {

        private val settings = GestureSettingsRepository(applicationContext)
        private val runner = NavigationRecoveryRuntime.runner(applicationContext)

        @Volatile
        var settingsOpenedDuringWait: Boolean = false
            private set

        override suspend fun snapshot(): TileSnapshot = TileSnapshot(
            serviceLive = HyperGestureAccessibilityService.isRunning(),
            gesturesEnabled = settings.read().enabled,
            shizukuState = shizukuState(),
            shizukuSkipped = try {
                applicationContext.setupState.record.first().shizukuSkipped
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            },
        )

        override fun isServiceLive(): Boolean = HyperGestureAccessibilityService.isRunning()

        override fun isServiceSwitchedOn(): Boolean = DiagnosticsCollector.isAccessibilityServiceSwitchedOn(applicationContext)

        override suspend fun awaitBinder() {
            if (SystemShizukuGateway.awaitBinder(PASSIVE_BINDER_WAIT_MS) != ShizukuAvailability.BinderDown) {
                return
            }
            if (!isShizukuInstalled(applicationContext)) return
            val request = ShizukuBinderActivity.prepareRequest()
            val locked = withContext(Dispatchers.Main) { isLocked }
            val launched = withContext(Dispatchers.Main) {
                val trampoline = ShizukuBinderActivity.intent(this@GestureTileService)
                if (locked) {
                    runCatching {
                        unlockAndRun {
                            if (!open(trampoline)) {
                                ShizukuBinderActivity.cancelRequest(request)
                            }
                        }
                        true
                    }.getOrElse {
                        FailureLog.record(applicationContext, "gesture tile", throwable = it)
                        false
                    }
                } else {
                    open(trampoline)
                }
            }
            if (!launched) {
                ShizukuBinderActivity.cancelRequest(request)
                return
            }
            val waitMs = if (locked) LOCKED_TRAMPOLINE_WAIT_MS else TRAMPOLINE_WAIT_MS
            val result = try {
                withTimeoutOrNull(waitMs) { request.await() }
            } finally {
                ShizukuBinderActivity.cancelRequest(request)
            }
            if (result == BinderWakeResult.OPENED_SETTINGS) {
                settingsOpenedDuringWait = true
            }
        }

        override suspend fun requestShizukuPermission(): Boolean = SystemShizukuGateway.requestPermission(SHIZUKU_PERMISSION_REQUEST)

        // The whole grant, not only the list write: on Android 13+ the switch stays greyed out
        // until ACCESS_RESTRICTED_SETTINGS is allowed, and a cached AppOps rejection blocks the
        // write even when it is.
        override suspend fun grantAccessibilityViaShizuku(): Boolean = runner.grantSetupPermissions(
            restrictedSettingsApply = RESTRICTED_SETTINGS_APPLY,
            includeBattery = false,
            includeAccessibility = true,
        )

        override suspend fun disableAccessibilityViaShizuku() {
            // Disabling the service itself keeps banking and payment apps from blocking on it;
            // tapping the tile again restores it. The list write is the fallback when no
            // instance is left to ask.
            if (!HyperGestureAccessibilityService.disable() &&
                shizukuState() == ShizukuTileState.AVAILABLE
            ) {
                runner.disableAccessibilityService()
            }
        }

        override suspend fun persistGesturesEnabled(enabled: Boolean) = persistGesturesEnabled(applicationContext, enabled)

        override suspend fun restoreButtons() {
            runner.restoreButtons()
        }

        override suspend fun launchRecovery() {
            runner.launch(RecoveryTrigger.MANUAL)
        }

        override suspend fun pause(millis: Long) {
            delay(millis)
        }

        override suspend fun onStateChanged(gesturesEnabled: Boolean) {
            lastKnownGesturesEnabled = gesturesEnabled
            withContext(Dispatchers.Main) {
                refresh()
            }
        }

        private fun shizukuState(): ShizukuTileState = when {
            !isShizukuInstalled(applicationContext) -> ShizukuTileState.ABSENT
            else -> when (SystemShizukuGateway.availability()) {
                ShizukuAvailability.Available -> ShizukuTileState.AVAILABLE
                ShizukuAvailability.BinderDown -> ShizukuTileState.BINDER_DOWN
                ShizukuAvailability.PermissionDenied -> ShizukuTileState.PERMISSION_DENIED
            }
        }
    }

    // The Intent overload throws on Android 14+, and the PendingIntent one is missing below it.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // A panel that collapsed first, or a dead binder, makes this throw: never a crash.
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        0,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            true
        }.onFailure {
            FailureLog.record(applicationContext, "gesture tile", throwable = it)
        }.getOrDefault(false)
    }

    companion object {

        fun component(context: Context) = ComponentName(context, GestureTileService::class.java)

        // Kept off the service, since the system may destroy it right after onTileRemoved.
        private val writes = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
                // The scope has no Context of its own, so the last service kept one for it.
                appContext?.let { FailureLog.record(it, "gesture tile", throwable = throwable) }
            },
        )
        private val toggleMutex = Mutex()

        @Volatile
        private var appContext: Context? = null

        @Volatile
        private var lastKnownGesturesEnabled: Boolean? = null

        // The system ignores requestListeningState for a tile that is already listening.
        @Volatile
        private var listening: WeakReference<GestureTileService>? = null

        /** Redraws the tile as the gesture service starts or stops, or configuration changes. */
        fun requestRefresh(context: Context, gesturesEnabled: Boolean? = null) {
            if (gesturesEnabled != null) {
                lastKnownGesturesEnabled = gesturesEnabled
            }
            val open = listening?.get()
            if (open != null) {
                open.refresh()
            } else {
                runCatching { requestListeningState(context, component(context)) }
            }
        }

        /** HyperGesture's own Accessibility page where the platform has one, else the full list. */
        fun accessibilityIntent(context: Context): Intent {
            val details = Intent(ACCESSIBILITY_DETAILS_SETTINGS).putExtra(
                Intent.EXTRA_COMPONENT_NAME,
                ComponentName(context, HyperGestureAccessibilityService::class.java)
                    .flattenToString(),
            )
            val target = context.packageManager.resolveActivity(details, 0)?.activityInfo
            val reachable = detailsReachable(target != null, target?.permission) {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
            return if (reachable) details else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }

        // Settings names it only from API 31, and minSdk 30 falls back to the full list.
        private const val ACCESSIBILITY_DETAILS_SETTINGS =
            "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"
        private const val PASSIVE_BINDER_WAIT_MS = 350L
        private const val TRAMPOLINE_WAIT_MS = 2_000L
        private const val LOCKED_TRAMPOLINE_WAIT_MS = 10_000L
    }

    private fun recordAdded(added: Boolean) {
        writes.launch { applicationContext.setupState.set(SetupFlag.TILE_ADDED, added) }
    }
}

/** Android 13 greys the Accessibility switch out until restricted settings are allowed. */
private val RESTRICTED_SETTINGS_APPLY = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
