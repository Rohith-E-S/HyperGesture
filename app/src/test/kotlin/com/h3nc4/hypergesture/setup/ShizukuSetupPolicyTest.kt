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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuSetupPolicyTest {

    private fun signals(
        gesturesEnabled: Boolean = true,
        shizukuStatus: ShizukuSetupStatus = ShizukuSetupStatus.GRANTED,
        skipped: Boolean = false,
        autoEnableFailed: Boolean = false,
        autoEnabling: Boolean = false,
        restrictedSettingsApply: Boolean = true,
        restrictedSettingsDone: Boolean = false,
        accessibilityDone: Boolean = false,
        batteryDone: Boolean = false,
        hyperOs: Boolean = false,
    ) = ShizukuSetupSignals(
        gesturesEnabled = gesturesEnabled,
        shizukuStatus = shizukuStatus,
        skipped = skipped,
        autoEnableFailed = autoEnableFailed,
        autoEnabling = autoEnabling,
        restrictedSettingsApply = restrictedSettingsApply,
        restrictedSettingsDone = restrictedSettingsDone,
        accessibilityDone = accessibilityDone,
        batteryDone = batteryDone,
        hyperOs = hyperOs,
    )

    @Test
    fun `a pre-granted shizuku on HyperOS enables the service without the manual steps`() {
        // The reported case: Shizuku and the battery are already granted, Autostart is not
        // confirmed, and the service is off. The auto-enable must not wait for that.
        val signals = signals(hyperOs = true, batteryDone = true)
        val plan = ShizukuSetupPolicy.decide(signals)
        assertEquals(ShizukuSetupPlan(needsRestricted = true, needsAccessibility = true, needsBattery = false), plan)
        // And the card says Shizuku is on it instead of asking for Accessibility by hand.
        assertEquals(StatusCardMode.SHIZUKU, ShizukuSetupPolicy.statusCardMode(signals))
    }

    @Test
    fun `a running service off HyperOS only needs the battery`() {
        // Accessibility is already live, so rewriting the service list would drop it for the
        // moment between the strip and the re-add, and only the exemption is left.
        val signals = signals(accessibilityDone = true, restrictedSettingsDone = true)
        val plan = ShizukuSetupPolicy.decide(signals)
        assertEquals(ShizukuSetupPlan(needsRestricted = false, needsAccessibility = false, needsBattery = true), plan)
    }

    @Test
    fun `a granted battery off HyperOS leaves only the service to enable`() {
        val signals = signals(batteryDone = true)
        val plan = ShizukuSetupPolicy.decide(signals)
        assertEquals(ShizukuSetupPlan(needsRestricted = true, needsAccessibility = true, needsBattery = false), plan)
    }

    @Test
    fun `the app-op rides along whenever the service is written`() {
        // Android can revoke ACCESS_RESTRICTED_SETTINGS, or keep the cached rejection, so a
        // service that has to be written is written behind a fresh app-op.
        val plan = ShizukuSetupPolicy.decide(signals(restrictedSettingsDone = true))
        assertEquals(true, plan?.needsRestricted)
        // Nothing to write means nothing to lift: no process is spent on the app-op alone.
        assertNull(ShizukuSetupPolicy.decide(signals(restrictedSettingsDone = true, accessibilityDone = true, batteryDone = true)))
    }

    @Test
    fun `restricted settings are left out where the platform has none`() {
        val plan = ShizukuSetupPolicy.decide(signals(restrictedSettingsApply = false))
        assertEquals(ShizukuSetupPlan(needsRestricted = false, needsAccessibility = true, needsBattery = true), plan)
    }

    @Test
    fun `every grant done leaves nothing to run`() {
        val signals = signals(restrictedSettingsDone = true, accessibilityDone = true, batteryDone = true)
        assertNull(ShizukuSetupPolicy.decide(signals))
        assertEquals(StatusCardMode.MANUAL, ShizukuSetupPolicy.statusCardMode(signals))
    }

    @Test
    fun `the switch being off pauses setup instead of turning accessibility back on`() {
        // A manual off toggle, or the banking pause Control Center sets, is a decision: a grant
        // run here would undo it behind the user's back.
        val signals = signals(gesturesEnabled = false)
        assertNull(ShizukuSetupPolicy.decide(signals))
        assertFalse(ShizukuSetupPolicy.canAutoEnable(signals))
        assertEquals(StatusCardMode.PAUSED, ShizukuSetupPolicy.statusCardMode(signals))
    }

    @Test
    fun `a skipped shizuku is not revived by the permission`() {
        val signals = signals(skipped = true)
        assertNull(ShizukuSetupPolicy.decide(signals, forceRetry = true))
        assertEquals(StatusCardMode.MANUAL, ShizukuSetupPolicy.statusCardMode(signals))
    }

    @Test
    fun `without the permission only the manual route is left`() {
        listOf(ShizukuSetupStatus.UNAVAILABLE, ShizukuSetupStatus.PERMISSION_REQUIRED).forEach { status ->
            val signals = signals(shizukuStatus = status)
            assertNull(ShizukuSetupPolicy.decide(signals, forceRetry = true))
            assertEquals(StatusCardMode.MANUAL, ShizukuSetupPolicy.statusCardMode(signals))
        }
    }

    @Test
    fun `a permission granted after a denied prompt runs the auto-enable again`() {
        // The denial is in memory only and clears when the permission is found granted, so the
        // same signals with the skip lifted are the retry the policy has to allow.
        val granted = signals(shizukuStatus = ShizukuSetupStatus.GRANTED, skipped = false)
        assertFalse(ShizukuSetupPolicy.canAutoEnable(granted.copy(skipped = true)))
        assertTrue(ShizukuSetupPolicy.canAutoEnable(granted))
        assertEquals(StatusCardMode.SHIZUKU, ShizukuSetupPolicy.statusCardMode(granted))
    }

    @Test
    fun `a failed auto enable falls back until a retry is asked for`() {
        val signals = signals(autoEnableFailed = true)
        assertNull(ShizukuSetupPolicy.decide(signals))
        assertEquals(StatusCardMode.MANUAL, ShizukuSetupPolicy.statusCardMode(signals))
        // The retry button is what lets it run again, without waiting for a new grant.
        assertEquals(
            ShizukuSetupPlan(needsRestricted = true, needsAccessibility = true, needsBattery = true),
            ShizukuSetupPolicy.decide(signals, forceRetry = true),
        )
    }

    @Test
    fun `a run in flight is what the card says`() {
        assertEquals(StatusCardMode.SHIZUKU, ShizukuSetupPolicy.statusCardMode(signals(autoEnabling = true)))
        // Paused still wins: the switch was flipped while the run was going.
        assertEquals(
            StatusCardMode.PAUSED,
            ShizukuSetupPolicy.statusCardMode(signals(autoEnabling = true, gesturesEnabled = false)),
        )
    }

    @Test
    fun `a plan with nothing left is null rather than an empty run`() {
        assertTrue(ShizukuSetupPlan(needsRestricted = false, needsAccessibility = false, needsBattery = false).nothingToDo)
        assertFalse(ShizukuSetupPlan(needsRestricted = false, needsAccessibility = false, needsBattery = true).nothingToDo)
    }
}
