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
import com.h3nc4.hypergesture.R
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileModelTest {

    @Test
    fun `running service with gestures enabled shows an active tile`() {
        val face = TileFace.of(serviceEnabled = true, gesturesEnabled = true)
        assertTrue(face.active)
        assertEquals(R.string.status_active, face.subtitle)
    }

    @Test
    fun `running service with gestures disabled shows an inactive tile`() {
        val face = TileFace.of(serviceEnabled = true, gesturesEnabled = false)
        assertFalse(face.active)
        assertEquals(R.string.status_inactive, face.subtitle)
    }

    @Test
    fun `stopped service shows an inactive tile`() {
        val face = TileFace.of(serviceEnabled = false, gesturesEnabled = true)
        assertFalse(face.active)
        assertEquals(R.string.status_inactive, face.subtitle)
    }

    @Test
    fun `stopped service with gestures disabled shows an inactive tile`() {
        val face = TileFace.of(serviceEnabled = false, gesturesEnabled = false)
        assertFalse(face.active)
        assertEquals(R.string.status_inactive, face.subtitle)
    }

    @Test
    fun `details page is used only when it resolves and its permission is held`() {
        val guard = "android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS"
        assertTrue(detailsReachable(resolves = true, requiredPermission = null) { false })
        assertTrue(detailsReachable(resolves = true, requiredPermission = guard) { it == guard })
        assertFalse(detailsReachable(resolves = true, requiredPermission = guard) { false })
        assertFalse(detailsReachable(resolves = false, requiredPermission = null) { true })
    }

    @Test
    fun `the three answers of the add prompt map to their outcomes`() {
        assertEquals(
            TileAddOutcome.Added,
            TileAddOutcome.fromResult(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED),
        )
        assertEquals(
            TileAddOutcome.AlreadyAdded,
            TileAddOutcome.fromResult(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED),
        )
        assertEquals(
            TileAddOutcome.Dismissed,
            TileAddOutcome.fromResult(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED),
        )
    }

    @Test
    fun `an error code is reported as a refusal that keeps the code`() {
        val code = StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND
        assertEquals(TileAddOutcome.Refused(code), TileAddOutcome.fromResult(code))
    }

    @Test
    fun `an unknown code from a vendor build is a refusal too`() {
        assertEquals(TileAddOutcome.Refused(-7), TileAddOutcome.fromResult(-7))
    }

    @Test
    fun `the add prompt exists from Android 13`() {
        assertFalse(TileAddOutcome.promptAvailable(32))
        assertTrue(TileAddOutcome.promptAvailable(33))
        assertTrue(TileAddOutcome.promptAvailable(37))
    }

    @Test
    fun `a request that throws is reported by its message, else by its type`() {
        assertEquals(TileAddOutcome.Failed("no binder"), TileAddOutcome.Failed(IllegalStateException("no binder")))
        assertEquals(
            TileAddOutcome.Failed("java.lang.SecurityException"),
            TileAddOutcome.Failed(SecurityException()),
        )
    }

    /** Every answer of the tile, in the order the rules are written. */
    @Test
    fun `a live service toggles the switch and never asks Shizuku`() {
        assertEquals(
            TileAction.DISABLE,
            resolveTileAction(snapshot(serviceLive = true, gesturesEnabled = true)),
        )
        assertEquals(
            TileAction.ENABLE_LOCAL,
            resolveTileAction(snapshot(serviceLive = true, gesturesEnabled = false)),
        )
        // A dead binder does not change what a live service can do by itself.
        assertEquals(
            TileAction.DISABLE,
            resolveTileAction(
                snapshot(serviceLive = true, gesturesEnabled = true, shizuku = ShizukuTileState.ABSENT),
            ),
        )
    }

    @Test
    fun `a stopped service uses Shizuku where it can and Settings where it cannot`() {
        assertEquals(
            TileAction.ENABLE_VIA_SHIZUKU,
            resolveTileAction(snapshot(shizuku = ShizukuTileState.AVAILABLE)),
        )
        assertEquals(
            TileAction.WAIT_FOR_BINDER,
            resolveTileAction(snapshot(shizuku = ShizukuTileState.BINDER_DOWN)),
        )
        assertEquals(
            TileAction.REQUEST_PERMISSION,
            resolveTileAction(snapshot(shizuku = ShizukuTileState.PERMISSION_DENIED)),
        )
        assertEquals(
            TileAction.ACCESSIBILITY_SETTINGS,
            resolveTileAction(snapshot(shizuku = ShizukuTileState.ABSENT)),
        )
    }

    @Test
    fun `skipping Shizuku sends a stopped tile to Settings whatever the binder says`() {
        ShizukuTileState.entries.forEach { state ->
            assertEquals(
                "$state with Shizuku skipped",
                TileAction.ACCESSIBILITY_SETTINGS,
                resolveTileAction(snapshot(shizuku = state, shizukuSkipped = true)),
            )
        }
    }

    @Test
    fun `a tap while Shizuku binds waits for it and enables without leaving the panel`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.BINDER_DOWN)
        env.binderState = ShizukuTileState.AVAILABLE
        env.onPause = {
            env.serviceLive = true
            env.switchedOn = true
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(listOf("awaitBinder", "persist:true", "grant", "launchRecovery"), env.calls)
    }

    @Test
    fun `a binder that arrives with permission denied prompts and enables when granted`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.BINDER_DOWN)
        env.binderState = ShizukuTileState.PERMISSION_DENIED
        env.permissionGranted = true
        env.onPause = { env.serviceLive = true }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(
            listOf("awaitBinder", "requestPermission", "persist:true", "grant", "launchRecovery"),
            env.calls,
        )
    }

    @Test
    fun `a binder that arrives with permission denied keeps stored state when dismissed`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.BINDER_DOWN, gesturesEnabled = true)
        env.binderState = ShizukuTileState.PERMISSION_DENIED
        env.permissionGranted = false

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.DISMISSED), result)
        assertEquals(listOf("awaitBinder", "requestPermission"), env.calls)
    }

    @Test
    fun `a binder that never arrives opens Settings rather than hanging`() = runBlocking {
        // Shizuku is installed but its server is stopped, so waiting cannot help.
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.BINDER_DOWN, gesturesEnabled = true)

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS), result)
        assertTrue(env.calls.none { it.startsWith("grant") })
        assertTrue(env.calls.none { it == "launchRecovery" })
    }

    @Test
    fun `a granted permission enables through Shizuku`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.PERMISSION_DENIED)
        env.permissionGranted = true
        env.onPause = { env.serviceLive = true }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(listOf("requestPermission", "persist:true", "grant", "launchRecovery"), env.calls)
    }

    @Test
    fun `a denied permission is dismissed and preserves stored gestures state without Settings`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.PERMISSION_DENIED, gesturesEnabled = true)
        env.permissionGranted = false

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.DISMISSED), result)
        assertEquals(listOf("requestPermission"), env.calls)
    }

    @Test
    fun `a failed re-grant still waits out the remaining bind budget`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.switchedOn = false
        env.onGrant = {
            if (env.grants == 2) env.granted = false
        }
        env.onPause = {
            if (env.pauses >= 15) env.serviceLive = true
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(2, env.grants)
        assertEquals(15, env.pauses)
        assertEquals("launchRecovery", env.calls.last())
    }

    @Test
    fun `a grant cleared late by disableSelf is asserted once more before giving up`() = runBlocking {
        // The switch is still on, but the service is not live yet: disableSelf is in flight.
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.switchedOn = true
        env.onGrant = {
            if (env.grants == 2) env.serviceLive = true
        }
        env.onPause = {
            // The in-flight disableSelf lands after the settle window, clearing the switch.
            if (env.pauses == 10) env.switchedOn = false
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(2, env.grants)
        assertEquals(10, env.pauses)
        assertEquals("launchRecovery", env.calls.last())
    }

    @Test
    fun `a service still binding past the initial window gets the remaining wait without re-granting`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.switchedOn = true
        env.onPause = {
            if (env.pauses >= 15) env.serviceLive = true
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(1, env.grants)
        assertEquals(15, env.pauses)
        assertEquals("launchRecovery", env.calls.last())
    }

    @Test
    fun `a stalled bind with the switch still on re-grants once after the slow-bind window`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.switchedOn = true
        env.onGrant = {
            if (env.grants == 2) env.serviceLive = true
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(2, env.grants)
        assertEquals(25, env.pauses)
        assertEquals("launchRecovery", env.calls.last())
    }

    @Test
    fun `a stalled bind that never comes live after the retry opens Settings`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.switchedOn = true

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS), result)
        assertEquals(2, env.grants)
        assertEquals(40, env.pauses)
        assertTrue(env.calls.none { it == "launchRecovery" })
    }

    @Test
    fun `recovery is launched only once the service is live`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.onGrant = { env.calls += "granted" }
        env.onPause = {
            env.calls += "pause"
            env.serviceLive = true
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertTrue(env.calls.indexOf("granted") < env.calls.indexOf("pause"))
        assertEquals("launchRecovery", env.calls.last())
    }

    @Test
    fun `a grant that fails opens Settings instead of pretending to have enabled`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.AVAILABLE)
        env.granted = false

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS), result)
        assertEquals(listOf("persist:true", "grant"), env.calls)
    }

    @Test
    fun `a live service with gestures off is enabled locally without Shizuku`() = runBlocking {
        val env = FakeTileEnvironment(serviceLive = true, gesturesEnabled = false)

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.TOGGLED), result)
        assertEquals(listOf("persist:true", "launchRecovery"), env.calls)
        assertNull(env.lastGranted)
    }

    @Test
    fun `disabling waits for the switch and the service to read stopped`() = runBlocking {
        val env = FakeTileEnvironment(serviceLive = true, gesturesEnabled = true)
        env.switchedOn = true
        env.onPause = {
            if (env.pauses >= 3) {
                env.serviceLive = false
                env.switchedOn = false
            }
        }

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(false, TileToggleOutcome.TOGGLED), result)
        assertEquals(3, env.pauses)
        assertEquals(listOf(100L, 100L, 100L), env.pausedMs)
        assertEquals(
            listOf("persist:false", "restoreButtons", "disable", "stateChanged:false"),
            env.calls,
        )
    }

    @Test
    fun `disabling gives up after its budget when the service will not stop`() = runBlocking {
        val env = FakeTileEnvironment(serviceLive = true, gesturesEnabled = true)
        env.switchedOn = true

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(false, TileToggleOutcome.TOGGLED), result)
        assertEquals(15, env.pauses)
    }

    @Test
    fun `opening Settings from a stopped tile keeps the stored answer`() = runBlocking {
        val env = FakeTileEnvironment(shizuku = ShizukuTileState.ABSENT, gesturesEnabled = true)

        val result = TileToggleCoordinator(env).toggle()

        assertEquals(TileToggleResult(true, TileToggleOutcome.OPEN_ACCESSIBILITY_SETTINGS), result)
        assertTrue(env.calls.isEmpty())
    }

    private fun snapshot(
        serviceLive: Boolean = false,
        gesturesEnabled: Boolean = false,
        shizuku: ShizukuTileState = ShizukuTileState.AVAILABLE,
        shizukuSkipped: Boolean = false,
    ) = TileSnapshot(
        serviceLive = serviceLive,
        gesturesEnabled = gesturesEnabled,
        shizukuState = shizuku,
        shizukuSkipped = shizukuSkipped,
    )

    /** The device the coordinator decides over, with every wait and write recorded. */
    private class FakeTileEnvironment(
        var shizuku: ShizukuTileState = ShizukuTileState.AVAILABLE,
        var gesturesEnabled: Boolean = false,
        var serviceLive: Boolean = false,
        var shizukuSkipped: Boolean = false,
    ) : TileEnvironment {

        val calls = mutableListOf<String>()
        val pausedMs = mutableListOf<Long>()
        var switchedOn = false
        var pauses = 0
        var grants = 0
        var granted = true
        var permissionGranted = false
        var binderState: ShizukuTileState? = null
        var lastGranted: Boolean? = null
        var onGrant: () -> Unit = {}
        var onPause: () -> Unit = {}

        override suspend fun snapshot() = TileSnapshot(
            serviceLive = serviceLive,
            gesturesEnabled = gesturesEnabled,
            shizukuState = shizuku,
            shizukuSkipped = shizukuSkipped,
        )

        override fun isServiceLive() = serviceLive

        override fun isServiceSwitchedOn() = switchedOn

        override suspend fun awaitBinder() {
            calls += "awaitBinder"
            binderState?.let { shizuku = it }
        }

        override suspend fun requestShizukuPermission(): Boolean {
            calls += "requestPermission"
            return permissionGranted
        }

        override suspend fun grantAccessibilityViaShizuku(): Boolean {
            calls += "grant"
            grants++
            lastGranted = granted
            onGrant()
            return granted
        }

        override suspend fun disableAccessibilityViaShizuku() {
            calls += "disable"
        }

        override suspend fun persistGesturesEnabled(enabled: Boolean) {
            calls += "persist:$enabled"
            gesturesEnabled = enabled
        }

        override suspend fun restoreButtons() {
            calls += "restoreButtons"
        }

        override suspend fun launchRecovery() {
            calls += "launchRecovery"
        }

        override suspend fun pause(millis: Long) {
            pauses++
            pausedMs += millis
            onPause()
        }

        override suspend fun onStateChanged(gesturesEnabled: Boolean) {
            calls += "stateChanged:$gesturesEnabled"
        }
    }
}
