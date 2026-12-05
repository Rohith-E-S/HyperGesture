// Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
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

import android.app.StatusBarManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import com.h3nc4.hypergesture.R

internal enum class TileTarget { TOGGLE, ACCESSIBILITY_SETTINGS }

/** What the tile shows and where a tap leads, kept apart from TileService so it is testable. */
internal data class TileFace(
    val active: Boolean,
    @param:StringRes val subtitle: Int,
    val target: TileTarget,
) {
    companion object {
        fun of(
            serviceEnabled: Boolean,
            gesturesEnabled: Boolean = true,
            shizukuAvailable: Boolean = false,
        ): TileFace = when {
            !serviceEnabled -> TileFace(
                active = false,
                subtitle = R.string.status_inactive,
                target = if (shizukuAvailable) {
                    TileTarget.TOGGLE
                } else {
                    TileTarget.ACCESSIBILITY_SETTINGS
                },
            )
            gesturesEnabled -> TileFace(
                active = true,
                subtitle = R.string.status_active,
                target = TileTarget.TOGGLE,
            )
            else -> TileFace(
                active = false,
                subtitle = R.string.status_inactive,
                target = TileTarget.TOGGLE,
            )
        }
    }
}

/**
 * Where Shizuku stands for the tile: the server can be up, still binding, present but not
 * allowed yet, or not installed at all. Each answer has its own way of staying distraction-free.
 */
internal enum class ShizukuTileState { AVAILABLE, BINDER_DOWN, PERMISSION_DENIED, ABSENT }

/** What a tap should do, decided from a [TileSnapshot] alone so the choice stays testable. */
internal enum class TileAction {
    DISABLE,
    ENABLE_LOCAL,
    ENABLE_VIA_SHIZUKU,
    WAIT_FOR_BINDER,
    REQUEST_PERMISSION,
    ACCESSIBILITY_SETTINGS,
}

/** How a tap ended: a switch that moved, a prompt the user closed, or Settings opened. */
internal enum class TileToggleOutcome { TOGGLED, DISMISSED, OPEN_ACCESSIBILITY_SETTINGS }

/** Everything the answer depends on, read once at the start of a tap. */
internal data class TileSnapshot(
    val serviceLive: Boolean,
    val gesturesEnabled: Boolean,
    val shizukuState: ShizukuTileState,
    val shizukuSkipped: Boolean,
)

internal data class TileToggleResult(val gesturesEnabled: Boolean, val outcome: TileToggleOutcome)

/**
 * A binder that is still binding, a permission never granted and a missing Shizuku all read as
 * off on the tile, but only the last two are the user's to fix. A binder on its way up is
 * waited for, since opening Settings over the panel is exactly what the tile exists to avoid.
 * A dead server is not fixable from here either, so that one does open Settings.
 */
internal fun resolveTileAction(snapshot: TileSnapshot): TileAction = when {
    snapshot.serviceLive && snapshot.gesturesEnabled -> TileAction.DISABLE
    snapshot.serviceLive -> TileAction.ENABLE_LOCAL
    snapshot.shizukuSkipped -> TileAction.ACCESSIBILITY_SETTINGS
    snapshot.shizukuState == ShizukuTileState.AVAILABLE -> TileAction.ENABLE_VIA_SHIZUKU
    snapshot.shizukuState == ShizukuTileState.BINDER_DOWN -> TileAction.WAIT_FOR_BINDER
    snapshot.shizukuState == ShizukuTileState.PERMISSION_DENIED -> TileAction.REQUEST_PERMISSION
    else -> TileAction.ACCESSIBILITY_SETTINGS
}

/**
 * The device as the tile sees it, in plain Kotlin so every decision above the system calls can
 * be tested: the switch's stored state, whether the service is live and switched on, where
 * Shizuku stands, and the writes a tap needs.
 */
internal interface TileEnvironment {
    suspend fun snapshot(): TileSnapshot

    fun isServiceLive(): Boolean

    fun isServiceSwitchedOn(): Boolean

    suspend fun awaitBinder()

    suspend fun requestShizukuPermission(): Boolean

    suspend fun grantAccessibilityViaShizuku(): Boolean

    suspend fun disableAccessibilityViaShizuku()

    suspend fun persistGesturesEnabled(enabled: Boolean)

    suspend fun restoreButtons()

    suspend fun launchRecovery()

    suspend fun pause(millis: Long)

    /** Moves the tile at once, so a long wait is never shown as the old state. */
    suspend fun onStateChanged(gesturesEnabled: Boolean)
}

/**
 * One tap, end to end. Callers serialize [toggle] on their own mutex: every wait below is a
 * chance for the next tap to arrive, and the two must not both think the switch is theirs.
 */
internal class TileToggleCoordinator(private val env: TileEnvironment) {

    suspend fun toggle(): TileToggleResult {
        val snapshot = env.snapshot()
        return when (resolveTileAction(snapshot)) {
            TileAction.DISABLE -> disable()
            TileAction.ENABLE_LOCAL -> enableLocal()
            TileAction.ENABLE_VIA_SHIZUKU -> enableViaShizuku()
            TileAction.WAIT_FOR_BINDER -> waitForBinder(snapshot.gesturesEnabled)
            TileAction.REQUEST_PERMISSION -> requestPermission(snapshot.gesturesEnabled)
            TileAction.ACCESSIBILITY_SETTINGS -> TileToggleResult(
                snapshot.gesturesEnabled,
                TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS,
            )
        }
    }

    /**
     * The write that stops the service is the one that races: a tap on again right after this
     * can be granted while the old serve still holds the switch. So this waits until both read
     * stopped, bounded, because a service that refuses to go must not hold the lock forever.
     */
    private suspend fun disable(): TileToggleResult {
        env.persistGesturesEnabled(false)
        env.restoreButtons()
        // disableSelf needs no Shizuku; the environment falls back to the list write when it fails.
        env.disableAccessibilityViaShizuku()
        env.onStateChanged(false)
        repeat(DISABLE_POLLS) {
            if (!env.isServiceLive() && !env.isServiceSwitchedOn()) {
                return TileToggleResult(false, TileToggleOutcome.TOGGLED)
            }
            env.pause(DISABLE_POLL_MS)
        }
        return TileToggleResult(false, TileToggleOutcome.TOGGLED)
    }

    private suspend fun enableLocal(): TileToggleResult {
        env.persistGesturesEnabled(true)
        env.launchRecovery()
        return TileToggleResult(true, TileToggleOutcome.TOGGLED)
    }

    private suspend fun waitForBinder(gesturesEnabled: Boolean): TileToggleResult {
        env.awaitBinder()
        return when (env.snapshot().shizukuState) {
            ShizukuTileState.AVAILABLE -> enableViaShizuku()
            ShizukuTileState.PERMISSION_DENIED -> requestPermission(gesturesEnabled)
            // The binder never came: Shizuku is stopped or gone, which is not a wait's problem.
            else -> TileToggleResult(gesturesEnabled, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS)
        }
    }

    private suspend fun requestPermission(gesturesEnabled: Boolean): TileToggleResult = if (env.requestShizukuPermission()) {
        enableViaShizuku()
    } else {
        // A closed or timed-out prompt is a no, not a reason to throw Settings over the panel.
        TileToggleResult(gesturesEnabled, TileToggleOutcome.DISMISSED)
    }

    /**
     * The grant alone, then only the state write: launching a recovery here would queue it
     * behind the repair the grant's own restore holds, so it waits until the service is live.
     */
    private suspend fun enableViaShizuku(): TileToggleResult {
        env.persistGesturesEnabled(true)
        if (!env.grantAccessibilityViaShizuku()) {
            return TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS)
        }
        var live = awaitServiceLive(GRANT_SETTLE_POLLS)
        if (!live) {
            val shouldWaitRemaining = if (!env.isServiceSwitchedOn()) {
                // A disableSelf or a switch write that landed late can undo the grant a moment
                // after it, so the same write is asserted once more before giving up on the panel.
                env.grantAccessibilityViaShizuku()
            } else {
                true
            }
            if (shouldWaitRemaining) {
                live = awaitServiceLive(GRANT_REMAINING_POLLS)
            }
        }
        return if (live) {
            env.launchRecovery()
            TileToggleResult(true, TileToggleOutcome.TOGGLED)
        } else {
            TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS)
        }
    }

    private suspend fun awaitServiceLive(polls: Int): Boolean {
        repeat(polls) {
            if (env.isServiceLive()) return true
            env.pause(LIVE_POLL_MS)
        }
        return env.isServiceLive()
    }

    private companion object {
        /** The service binds a moment after the write, so the tile gives it that moment. */
        const val LIVE_POLL_MS = 200L
        const val GRANT_SETTLE_POLLS = 10
        const val GRANT_REMAINING_POLLS = 30
        const val DISABLE_POLL_MS = 100L
        const val DISABLE_POLLS = 15
    }
}

// AOSP guards the details page with a signature permission, and a denied start fails silently.
internal fun detailsReachable(
    resolves: Boolean,
    requiredPermission: String?,
    isGranted: (String) -> Boolean,
): Boolean = resolves && (requiredPermission == null || isGranted(requiredPermission))

internal sealed interface TileAddOutcome {
    data object Added : TileAddOutcome
    data object AlreadyAdded : TileAddOutcome
    data object Dismissed : TileAddOutcome

    /** One of StatusBarManager's TILE_ADD_REQUEST_ERROR codes. */
    data class Refused(val code: Int) : TileAddOutcome
    data class Failed(val reason: String) : TileAddOutcome {
        constructor(error: Throwable) : this(error.message ?: error.javaClass.name)
    }

    /** Android 12 and older have no add prompt, so the tile goes in by editing Control Center. */
    data object Unsupported : TileAddOutcome

    companion object {
        fun promptAvailable(sdkInt: Int): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        fun fromResult(code: Int): TileAddOutcome = when (code) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> Added
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> AlreadyAdded
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Dismissed
            else -> Refused(code)
        }
    }
}
