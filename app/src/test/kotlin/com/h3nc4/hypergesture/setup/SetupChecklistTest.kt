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

import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecklistTest {

    /** HyperOS: its own autostart and power switches come first, then Shizuku, then the rest. */
    private val hyperOsFirstRun = SetupFacts(
        restrictedSettingsApply = true,
        restrictedSettingsConfirmed = false,
        serviceEverEnabled = false,
        service = ServiceStatus.OFF,
        batteryUnrestricted = false,
        batteryConfirmed = false,
        autostartApplies = true,
        autostartConfirmed = false,
        tileAdded = false,
        navigationBarChangeable = true,
        navigationBarHidden = false,
    )

    /** Standard Android: only the battery needs a hand, so Shizuku leads. */
    private val standardFirstRun = hyperOsFirstRun.copy(autostartApplies = false)

    private val hyperOsAllSet = hyperOsFirstRun.copy(
        restrictedSettingsConfirmed = true,
        serviceEverEnabled = true,
        service = ServiceStatus.WORKING,
        batteryUnrestricted = true,
        autostartConfirmed = true,
        tileAdded = true,
        navigationBarHidden = true,
        shizukuStatus = ShizukuSetupStatus.GRANTED,
    )

    private val standardAllSet = hyperOsAllSet.copy(autostartApplies = false)

    private fun state(facts: SetupFacts, step: SetupStep) = SetupChecklist.evaluate(facts)[step]?.state

    private fun steps(facts: SetupFacts) = SetupChecklist.evaluate(facts).required.map { it.step }

    @Test
    fun `first run on HyperOS asks for autostart and battery before shizuku`() {
        val list = SetupChecklist.evaluate(hyperOsFirstRun)
        assertEquals(listOf(SetupStep.AUTOSTART, SetupStep.BATTERY, SetupStep.SHIZUKU), steps(hyperOsFirstRun))
        assertEquals(StepState.UNVERIFIED, list[SetupStep.AUTOSTART]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.BATTERY]?.state)
        assertEquals(StepState.LOCKED, list[SetupStep.SHIZUKU]?.state)
        assertEquals(SetupStep.AUTOSTART, list[SetupStep.SHIZUKU]?.waitsOn)
        assertNull(list[SetupStep.RESTRICTED_SETTINGS])
        assertNull(list[SetupStep.ACCESSIBILITY])
        assertEquals(0, list.requiredDone)
        assertEquals(3, list.required.size)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `shizuku waits on whichever manual first step is left`() {
        val batteryDone = hyperOsFirstRun.copy(batteryConfirmed = true)
        assertEquals(SetupStep.AUTOSTART, SetupChecklist.evaluate(batteryDone)[SetupStep.SHIZUKU]?.waitsOn)
        val autostartDone = hyperOsFirstRun.copy(autostartConfirmed = true)
        assertEquals(SetupStep.BATTERY, SetupChecklist.evaluate(autostartDone)[SetupStep.SHIZUKU]?.waitsOn)
    }

    @Test
    fun `completing autostart and battery unlocks shizuku`() {
        val facts = hyperOsFirstRun.copy(autostartConfirmed = true, batteryConfirmed = true)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.DONE, list[SetupStep.AUTOSTART]?.state)
        assertEquals(StepState.DONE, list[SetupStep.BATTERY]?.state)
        assertEquals(StepState.TO_DO, list[SetupStep.SHIZUKU]?.state)
        assertNull(list[SetupStep.SHIZUKU]?.waitsOn)
        assertNull(list[SetupStep.RESTRICTED_SETTINGS])
        assertNull(list[SetupStep.ACCESSIBILITY])
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `first run off HyperOS offers shizuku straight away`() {
        val list = SetupChecklist.evaluate(standardFirstRun)
        assertEquals(listOf(SetupStep.SHIZUKU), steps(standardFirstRun))
        assertEquals(StepState.TO_DO, list[SetupStep.SHIZUKU]?.state)
        assertNull(list[SetupStep.AUTOSTART])
        assertNull(list[SetupStep.BATTERY])
        assertNull(list[SetupStep.RESTRICTED_SETTINGS])
        assertNull(list[SetupStep.ACCESSIBILITY])
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `granting shizuku and auto enabling finishes setup on HyperOS`() {
        val facts = hyperOsAllSet.copy(tileAdded = false, navigationBarHidden = false)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(
            listOf(
                SetupStep.AUTOSTART,
                SetupStep.BATTERY,
                SetupStep.SHIZUKU,
                SetupStep.RESTRICTED_SETTINGS,
                SetupStep.ACCESSIBILITY,
            ),
            steps(facts),
        )
        assertTrue(list.required.all { it.state == StepState.DONE })
        assertTrue(list.essentialsDone)
    }

    @Test
    fun `granting shizuku and auto enabling finishes setup off HyperOS`() {
        val list = SetupChecklist.evaluate(standardAllSet)
        assertEquals(
            listOf(
                SetupStep.SHIZUKU,
                SetupStep.RESTRICTED_SETTINGS,
                SetupStep.ACCESSIBILITY,
                SetupStep.BATTERY,
            ),
            steps(standardAllSet),
        )
        assertTrue(list.required.all { it.state == StepState.DONE })
        assertTrue(list.essentialsDone)
    }

    @Test
    fun `skipping shizuku reveals the manual steps and only recommends it back`() {
        val facts = standardFirstRun.copy(shizukuSkipped = true)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(
            listOf(SetupStep.RESTRICTED_SETTINGS, SetupStep.ACCESSIBILITY, SetupStep.BATTERY),
            steps(facts),
        )
        assertEquals(StepState.UNVERIFIED, list[SetupStep.RESTRICTED_SETTINGS]?.state)
        assertEquals(StepState.TO_DO, list[SetupStep.ACCESSIBILITY]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.BATTERY]?.state)
        assertEquals(SetupItem(SetupStep.SHIZUKU, SetupGroup.RECOMMENDED, StepState.UNAVAILABLE), list[SetupStep.SHIZUKU])
        assertFalse(list.essentialsDone)
        // The tile and the bar are the only things still counted as recommended.
        assertEquals(2, list.recommendedLeft)
    }

    @Test
    fun `skipping shizuku on HyperOS keeps the manual switches first`() {
        val facts = hyperOsFirstRun.copy(shizukuSkipped = true)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(
            listOf(
                SetupStep.AUTOSTART,
                SetupStep.BATTERY,
                SetupStep.RESTRICTED_SETTINGS,
                SetupStep.ACCESSIBILITY,
            ),
            steps(facts),
        )
        assertEquals(StepState.UNVERIFIED, list[SetupStep.AUTOSTART]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.BATTERY]?.state)
        assertEquals(StepState.UNAVAILABLE, list[SetupStep.SHIZUKU]?.state)
        assertEquals(SetupGroup.RECOMMENDED, list[SetupStep.SHIZUKU]?.group)
        assertEquals(2, list.recommendedLeft)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `skipping shizuku stays recommended even when the permission was granted`() {
        // A grant that arrived before the skip must not turn the skipped step into a dead end in
        // the required list; the manual rows stay, and Shizuku is only offered back.
        val facts = standardFirstRun.copy(shizukuSkipped = true, shizukuStatus = ShizukuSetupStatus.GRANTED)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(SetupItem(SetupStep.SHIZUKU, SetupGroup.RECOMMENDED, StepState.UNAVAILABLE), list[SetupStep.SHIZUKU])
        assertEquals(
            listOf(SetupStep.RESTRICTED_SETTINGS, SetupStep.ACCESSIBILITY, SetupStep.BATTERY),
            steps(facts),
        )
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `the manual steps finish setup without shizuku`() {
        val facts = hyperOsFirstRun.copy(
            shizukuSkipped = true,
            restrictedSettingsConfirmed = true,
            batteryConfirmed = true,
            autostartConfirmed = true,
            service = ServiceStatus.WORKING,
            tileAdded = true,
            navigationBarHidden = true,
        )
        val list = SetupChecklist.evaluate(facts)
        assertTrue(list.essentialsDone)
        assertEquals(0, list.recommendedLeft)
        // Everything the fallback granted leaves nothing to recommend Shizuku for.
        assertNull(list[SetupStep.SHIZUKU])
    }

    @Test
    fun `a failed auto enable falls back to the manual steps`() {
        val facts = standardFirstRun.copy(
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            shizukuAutoEnableFailed = true,
        )
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.DONE, list[SetupStep.SHIZUKU]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.RESTRICTED_SETTINGS]?.state)
        assertEquals(StepState.TO_DO, list[SetupStep.ACCESSIBILITY]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.BATTERY]?.state)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `a failed auto enable falls back on HyperOS too`() {
        val facts = hyperOsFirstRun.copy(
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            shizukuAutoEnableFailed = true,
        )
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.RESTRICTED_SETTINGS]?.state)
        assertEquals(StepState.TO_DO, list[SetupStep.ACCESSIBILITY]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.BATTERY]?.state)
    }

    @Test
    fun `a granted shizuku stays to do while the manual steps are still left`() {
        // A permission granted before the app was opened is not a running service: the row stands
        // for the auto-enable, which has to run without waiting for the HyperOS confirmations.
        val facts = hyperOsFirstRun.copy(shizukuStatus = ShizukuSetupStatus.GRANTED)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.TO_DO, list[SetupStep.SHIZUKU]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.AUTOSTART]?.state)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `a pre-granted shizuku on HyperOS with Autostart unconfirmed still has the service to enable`() {
        // The reported bug: Shizuku and the battery were already granted, but Autostart was not
        // confirmed yet, so the row said "Permission granted" with the service still off.
        val facts = hyperOsFirstRun.copy(
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            batteryUnrestricted = true,
            service = ServiceStatus.OFF,
        )
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.TO_DO, list[SetupStep.SHIZUKU]?.state)
        assertEquals(StepState.DONE, list[SetupStep.BATTERY]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.AUTOSTART]?.state)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `a pre-granted shizuku that finished reads done and leaves Autostart to the user`() {
        val facts = hyperOsFirstRun.copy(
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            batteryUnrestricted = true,
            service = ServiceStatus.WORKING,
            restrictedSettingsConfirmed = true,
        )
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.DONE, list[SetupStep.SHIZUKU]?.state)
        assertEquals(StepState.DONE, list[SetupStep.RESTRICTED_SETTINGS]?.state)
        assertEquals(StepState.DONE, list[SetupStep.ACCESSIBILITY]?.state)
        assertEquals(StepState.DONE, list[SetupStep.BATTERY]?.state)
        assertEquals(StepState.UNVERIFIED, list[SetupStep.AUTOSTART]?.state)
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `a granted shizuku stays to do until the auto enable finishes`() {
        val facts = standardFirstRun.copy(shizukuStatus = ShizukuSetupStatus.GRANTED)
        val list = SetupChecklist.evaluate(facts)
        assertEquals(StepState.TO_DO, list[SetupStep.SHIZUKU]?.state)
        // Nothing is left to do by hand, so the auto enable alone decides when setup is done.
        assertEquals(listOf(SetupStep.SHIZUKU), steps(facts))
        assertFalse(list.essentialsDone)
    }

    @Test
    fun `a granted shizuku reads done once the auto enable has nothing left to do`() {
        val facts = standardFirstRun.copy(
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            restrictedSettingsConfirmed = true,
            service = ServiceStatus.WORKING,
            batteryUnrestricted = true,
        )
        assertEquals(StepState.DONE, state(facts, SetupStep.SHIZUKU))
        assertTrue(SetupChecklist.evaluate(facts).essentialsDone)
    }

    @Test
    fun `a confirmation marks restricted settings done`() {
        val facts = standardFirstRun.copy(restrictedSettingsConfirmed = true, shizukuSkipped = true)
        assertEquals(StepState.DONE, state(facts, SetupStep.RESTRICTED_SETTINGS))
    }

    @Test
    fun `a service that was ever on proves restricted settings were allowed`() {
        val fallback = standardFirstRun.copy(shizukuSkipped = true)
        assertEquals(StepState.DONE, state(fallback.copy(serviceEverEnabled = true), SetupStep.RESTRICTED_SETTINGS))
        assertEquals(StepState.DONE, state(fallback.copy(service = ServiceStatus.STOPPED), SetupStep.RESTRICTED_SETTINGS))
    }

    @Test
    fun `restricted settings are left out where they do not exist`() {
        val list = SetupChecklist.evaluate(standardFirstRun.copy(restrictedSettingsApply = false, shizukuSkipped = true))
        assertNull(list[SetupStep.RESTRICTED_SETTINGS])
        assertEquals(listOf(SetupStep.ACCESSIBILITY, SetupStep.BATTERY), steps(standardFirstRun.copy(restrictedSettingsApply = false, shizukuSkipped = true)))
    }

    @Test
    fun `a stopped service still leaves accessibility to do`() {
        val facts = standardFirstRun.copy(shizukuSkipped = true, service = ServiceStatus.STOPPED)
        assertEquals(StepState.TO_DO, state(facts, SetupStep.ACCESSIBILITY))
    }

    @Test
    fun `a running service proves accessibility and restricted settings`() {
        val facts = standardFirstRun.copy(shizukuSkipped = true, service = ServiceStatus.WORKING)
        assertEquals(StepState.DONE, state(facts, SetupStep.ACCESSIBILITY))
        assertEquals(StepState.DONE, state(facts, SetupStep.RESTRICTED_SETTINGS))
        assertEquals(StepState.UNVERIFIED, state(facts, SetupStep.BATTERY))
    }

    @Test
    fun `an unrestricted battery reads done`() {
        val facts = standardFirstRun.copy(shizukuSkipped = true, batteryUnrestricted = true)
        assertEquals(StepState.DONE, state(facts, SetupStep.BATTERY))
    }

    @Test
    fun `a confirmed battery reads done where the app cannot see the restriction`() {
        val facts = standardFirstRun.copy(shizukuSkipped = true, batteryConfirmed = true)
        assertEquals(StepState.DONE, state(facts, SetupStep.BATTERY))
    }

    @Test
    fun `autostart is left out off HyperOS`() {
        assertNull(SetupChecklist.evaluate(standardFirstRun.copy(shizukuSkipped = true))[SetupStep.AUTOSTART])
    }

    @Test
    fun `existing users who granted everything skip shizuku`() {
        val facts = hyperOsFirstRun.copy(
            serviceEverEnabled = true,
            restrictedSettingsConfirmed = true,
            service = ServiceStatus.WORKING,
            batteryConfirmed = true,
            autostartConfirmed = true,
        )
        val list = SetupChecklist.evaluate(facts)
        assertNull(list[SetupStep.SHIZUKU])
        assertTrue(list.required.all { it.state == StepState.DONE })
        assertTrue(list.essentialsDone)
    }

    @Test
    fun `the navigation bar waits for the service and then for the tile`() {
        val bar = SetupChecklist.evaluate(hyperOsFirstRun)[SetupStep.NAVIGATION_BAR]
        assertEquals(StepState.LOCKED, bar?.state)
        assertEquals(SetupStep.ACCESSIBILITY, bar?.waitsOn)
        val running = hyperOsFirstRun.copy(service = ServiceStatus.WORKING)
        val withService = SetupChecklist.evaluate(running)[SetupStep.NAVIGATION_BAR]
        assertEquals(StepState.LOCKED, withService?.state)
        assertEquals(SetupStep.TILE, withService?.waitsOn)
        assertEquals(StepState.TO_DO, state(running.copy(tileAdded = true), SetupStep.NAVIGATION_BAR))
    }

    @Test
    fun `a hidden bar reads done and an unchangeable one is a fact`() {
        assertEquals(StepState.DONE, state(hyperOsAllSet, SetupStep.NAVIGATION_BAR))
        val generic = SetupChecklist.evaluate(hyperOsAllSet.copy(navigationBarChangeable = false, navigationBarHidden = false))
        assertEquals(StepState.UNAVAILABLE, generic[SetupStep.NAVIGATION_BAR]?.state)
        assertEquals(0, generic.recommendedLeft)
    }

    @Test
    fun `essentials are done once every required step is`() {
        val facts = hyperOsAllSet.copy(tileAdded = false, navigationBarHidden = false)
        val list = SetupChecklist.evaluate(facts)
        assertTrue(list.essentialsDone)
        assertEquals(2, list.recommendedLeft)
    }

    @Test
    fun `everything set leaves nothing to do`() {
        listOf(hyperOsAllSet, standardAllSet).forEach { facts ->
            val list = SetupChecklist.evaluate(facts)
            assertTrue(list.essentialsDone)
            assertEquals(0, list.recommendedLeft)
            assertTrue(list.items.all { it.state == StepState.DONE })
        }
    }
}
