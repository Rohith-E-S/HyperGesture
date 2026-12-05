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

/** The grants a Shizuku auto-enable still has to run. */
data class ShizukuSetupPlan(
    val needsRestricted: Boolean,
    val needsAccessibility: Boolean,
    val needsBattery: Boolean,
) {
    val nothingToDo: Boolean get() = !needsRestricted && !needsAccessibility && !needsBattery
}

/**
 * What the auto-enable and the status card decide on, gathered once so the two can never
 * disagree about whether Shizuku is handling setup.
 */
data class ShizukuSetupSignals(
    /** The app's own switch. Off is a choice, not a missing permission. */
    val gesturesEnabled: Boolean,
    val shizukuStatus: ShizukuSetupStatus,
    /** The user asked for the manual rows, so Shizuku is not offered again. */
    val skipped: Boolean,
    /** The last run fell short, so the manual rows take over until a retry succeeds. */
    val autoEnableFailed: Boolean,
    val autoEnabling: Boolean = false,
    val restrictedSettingsApply: Boolean,
    val restrictedSettingsDone: Boolean,
    val accessibilityDone: Boolean,
    val batteryDone: Boolean,
    /** HyperOS leaves battery for the user's own confirmation. */
    val hyperOs: Boolean,
)

/** What the status card leads with, and whether the manual Accessibility prompt belongs there. */
enum class StatusCardMode {
    /** Gestures are switched off, in the app or by a banking app through Control Center. */
    PAUSED,

    /** Shizuku is enabling the service, or is about to: the manual prompt would fight it. */
    SHIZUKU,

    /** Manual setup is active: Shizuku cannot help, was skipped, failed, or nothing is left. */
    MANUAL,
}

/**
 * The one place the Shizuku auto-enable is decided. It is deliberately free of Android types
 * so every edge case can be read from a plain unit test.
 */
object ShizukuSetupPolicy {

    /**
     * Whether an auto-enable may run at all. A granted permission is not enough: the switch
     * has to be on, an explicit skip wins over the grant, and a failed run waits for a retry
     * so a ROM that refuses one grant cannot spawn a shell on every refresh.
     */
    fun canAutoEnable(signals: ShizukuSetupSignals, forceRetry: Boolean = false): Boolean = signals.gesturesEnabled &&
        !signals.skipped &&
        signals.shizukuStatus == ShizukuSetupStatus.GRANTED &&
        (forceRetry || !signals.autoEnableFailed)

    /**
     * The grants left to run, or null when Shizuku has nothing to do here.
     *
     * Nothing waits for the HyperOS Autostart or Battery confirmations: those cannot be read
     * back through the shell, so a pre-granted Shizuku must still enable Accessibility.
     */
    fun decide(signals: ShizukuSetupSignals, forceRetry: Boolean = false): ShizukuSetupPlan? {
        if (!canAutoEnable(signals, forceRetry)) return null
        val needsAccessibility = !signals.accessibilityDone
        val plan = ShizukuSetupPlan(
            // The app-op rides along whenever the service is written, even when it reads done:
            // Android can revoke it, or cache the earlier rejection, until it is allowed again.
            needsRestricted = signals.restrictedSettingsApply && (!signals.restrictedSettingsDone || needsAccessibility),
            needsAccessibility = needsAccessibility,
            needsBattery = !signals.hyperOs && !signals.batteryDone,
        )
        return plan.takeUnless { it.nothingToDo }
    }

    /** Whether the card says paused, says Shizuku is on it, or offers the manual prompt. */
    fun statusCardMode(signals: ShizukuSetupSignals): StatusCardMode = when {
        !signals.gesturesEnabled -> StatusCardMode.PAUSED
        signals.autoEnabling -> StatusCardMode.SHIZUKU
        decide(signals) != null -> StatusCardMode.SHIZUKU
        else -> StatusCardMode.MANUAL
    }
}
