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
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingPolicyTest {

    @Test
    fun `fresh install with service off shows onboarding`() {
        assertTrue(OnboardingPolicy.shouldShowOnLaunch(SetupRecord(), ServiceStatus.OFF))
    }

    @Test
    fun `completed onboarding never shows automatically again`() {
        val record = SetupRecord(onboardingCompleted = true)
        assertFalse(OnboardingPolicy.shouldShowOnLaunch(record, ServiceStatus.OFF))
        assertFalse(OnboardingPolicy.shouldShowOnLaunch(record, ServiceStatus.STOPPED))
        assertFalse(OnboardingPolicy.shouldShowOnLaunch(record, ServiceStatus.WORKING))
    }

    @Test
    fun `upgrading users with any prior progress skip onboarding`() {
        val priorRecords = listOf(
            SetupRecord(serviceEverEnabled = true),
            SetupRecord(tileAdded = true),
            SetupRecord(restrictedSettingsConfirmed = true),
            SetupRecord(batteryConfirmed = true),
            SetupRecord(autostartConfirmed = true),
            SetupRecord(shizukuSkipped = true),
        )
        priorRecords.forEach { record ->
            assertFalse(OnboardingPolicy.shouldShowOnLaunch(record, ServiceStatus.OFF))
        }
    }

    @Test
    fun `running or stopped service skips onboarding even with empty record`() {
        assertFalse(OnboardingPolicy.shouldShowOnLaunch(SetupRecord(), ServiceStatus.WORKING))
        assertFalse(OnboardingPolicy.shouldShowOnLaunch(SetupRecord(), ServiceStatus.STOPPED))
    }

    @Test
    fun `absent shizuku defaults directly to manual setup`() {
        val method = OnboardingPolicy.enableMethod(
            shizukuInstalled = false,
            shizukuStatus = ShizukuSetupStatus.UNAVAILABLE,
            shizukuSkipped = false,
            shizukuAutoEnableFailed = false,
        )
        assertEquals(EnableMethod.MANUAL, method)
    }

    @Test
    fun `installed stopped shizuku offers starting shizuku`() {
        val method = OnboardingPolicy.enableMethod(
            shizukuInstalled = true,
            shizukuStatus = ShizukuSetupStatus.UNAVAILABLE,
            shizukuSkipped = false,
            shizukuAutoEnableFailed = false,
        )
        assertEquals(EnableMethod.SHIZUKU_START, method)
    }

    @Test
    fun `running shizuku without permission asks to grant`() {
        val method = OnboardingPolicy.enableMethod(
            shizukuInstalled = true,
            shizukuStatus = ShizukuSetupStatus.PERMISSION_REQUIRED,
            shizukuSkipped = false,
            shizukuAutoEnableFailed = false,
        )
        assertEquals(EnableMethod.SHIZUKU_GRANT, method)
    }

    @Test
    fun `granted shizuku leads with automatic setup`() {
        val method = OnboardingPolicy.enableMethod(
            shizukuInstalled = true,
            shizukuStatus = ShizukuSetupStatus.GRANTED,
            shizukuSkipped = false,
            shizukuAutoEnableFailed = false,
        )
        assertEquals(EnableMethod.SHIZUKU_AUTO, method)
    }

    @Test
    fun `skipped or failed shizuku falls back cleanly to manual setup`() {
        assertEquals(
            EnableMethod.MANUAL,
            OnboardingPolicy.enableMethod(
                shizukuInstalled = true,
                shizukuStatus = ShizukuSetupStatus.GRANTED,
                shizukuSkipped = true,
                shizukuAutoEnableFailed = false,
            ),
        )
        assertEquals(
            EnableMethod.MANUAL,
            OnboardingPolicy.enableMethod(
                shizukuInstalled = true,
                shizukuStatus = ShizukuSetupStatus.GRANTED,
                shizukuSkipped = false,
                shizukuAutoEnableFailed = true,
            ),
        )
    }

    @Test
    fun `enable step auto advances only once when service becomes working`() {
        assertTrue(
            OnboardingPolicy.shouldAutoAdvanceFromEnable(
                currentStep = OnboardingStep.ENABLE,
                service = ServiceStatus.WORKING,
                alreadyAutoAdvanced = false,
            ),
        )
        assertFalse(
            OnboardingPolicy.shouldAutoAdvanceFromEnable(
                currentStep = OnboardingStep.ENABLE,
                service = ServiceStatus.WORKING,
                alreadyAutoAdvanced = true,
            ),
        )
        assertFalse(
            OnboardingPolicy.shouldAutoAdvanceFromEnable(
                currentStep = OnboardingStep.ENABLE,
                service = ServiceStatus.STOPPED,
                alreadyAutoAdvanced = false,
            ),
        )
        assertFalse(
            OnboardingPolicy.shouldAutoAdvanceFromEnable(
                currentStep = OnboardingStep.WELCOME,
                service = ServiceStatus.WORKING,
                alreadyAutoAdvanced = false,
            ),
        )
    }
}
