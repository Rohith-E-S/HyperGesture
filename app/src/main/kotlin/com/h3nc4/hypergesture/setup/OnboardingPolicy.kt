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

/** The linear screens of the first-run walkthrough. */
enum class OnboardingStep { WELCOME, ENABLE, KEEP_RUNNING, FINISH }

/** Which path the Enable step should lead with based on current device state. */
enum class EnableMethod {
    /** Shizuku is running and permitted — one tap enables permissions automatically. */
    SHIZUKU_AUTO,

    /** Shizuku is running, waiting for the user to allow HyperGesture. */
    SHIZUKU_GRANT,

    /** Shizuku is installed on the device, but its service is currently stopped. */
    SHIZUKU_START,

    /** Straightforward manual setup (default when Shizuku is absent, skipped, or failed). */
    MANUAL,
}

/**
 * Pure decision logic for the first-run walkthrough so every launch, branch, and
 * auto-advance edge case is covered by plain unit tests.
 */
object OnboardingPolicy {

    /**
     * Show onboarding automatically only on a genuinely fresh install.
     * Existing users upgrading from earlier versions (with any recorded flag or an already
     * enabled/stopped service) go straight to Home so they are never interrupted.
     */
    fun shouldShowOnLaunch(record: SetupRecord, service: ServiceStatus): Boolean {
        if (record.onboardingCompleted) return false
        if (service != ServiceStatus.OFF) return false
        val hasPriorProgress = record.serviceEverEnabled ||
            record.tileAdded ||
            record.restrictedSettingsConfirmed ||
            record.batteryConfirmed ||
            record.autostartConfirmed ||
            record.shizukuSkipped
        return !hasPriorProgress
    }

    /**
     * Choose the least-friction way to turn on Accessibility.
     * Shizuku is offered first only when it is actually installed or running and has not been
     * skipped or failed; otherwise the user goes straight to manual setup without friction.
     */
    fun enableMethod(
        shizukuInstalled: Boolean,
        shizukuStatus: ShizukuSetupStatus,
        shizukuSkipped: Boolean,
        shizukuAutoEnableFailed: Boolean,
    ): EnableMethod = when {
        shizukuSkipped || shizukuAutoEnableFailed -> EnableMethod.MANUAL
        shizukuStatus == ShizukuSetupStatus.GRANTED -> EnableMethod.SHIZUKU_AUTO
        shizukuStatus == ShizukuSetupStatus.PERMISSION_REQUIRED -> EnableMethod.SHIZUKU_GRANT
        shizukuInstalled && shizukuStatus == ShizukuSetupStatus.UNAVAILABLE -> EnableMethod.SHIZUKU_START
        else -> EnableMethod.MANUAL
    }

    /** Ordered steps for the walkthrough progress indicator and navigation. */
    fun steps(): List<OnboardingStep> = OnboardingStep.entries

    /**
     * Auto-advance once Accessibility actually starts running so the user gets immediate
     * momentum instead of having to manually tap "I did it" or "Next".
     */
    fun shouldAutoAdvanceFromEnable(
        currentStep: OnboardingStep,
        service: ServiceStatus,
        alreadyAutoAdvanced: Boolean,
    ): Boolean = currentStep == OnboardingStep.ENABLE &&
        service == ServiceStatus.WORKING &&
        !alreadyAutoAdvanced
}
