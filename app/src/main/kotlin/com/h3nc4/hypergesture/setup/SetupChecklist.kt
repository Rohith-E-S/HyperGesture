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

enum class SetupStep { BATTERY, AUTOSTART, SHIZUKU, RESTRICTED_SETTINGS, ACCESSIBILITY, TILE, NAVIGATION_BAR }

enum class SetupGroup { REQUIRED, RECOMMENDED }

/** Whether Shizuku can run the commands that grant the permissions the app cannot ask for itself. */
enum class ShizukuSetupStatus { UNAVAILABLE, PERMISSION_REQUIRED, GRANTED }

enum class StepState {
    DONE,
    TO_DO,

    /** The app cannot read this setting, so the user confirms it by hand. */
    UNVERIFIED,

    /** Waits on an earlier step, named by [SetupItem.waitsOn]. */
    LOCKED,

    /** A fact about this device rather than something left to do. */
    UNAVAILABLE,
}

/** What the app can read, plus what the user confirmed for the settings it cannot. */
data class SetupFacts(
    val restrictedSettingsApply: Boolean,
    val restrictedSettingsConfirmed: Boolean,
    val serviceEverEnabled: Boolean,
    val service: ServiceStatus,
    val batteryUnrestricted: Boolean,
    val batteryConfirmed: Boolean,
    val autostartApplies: Boolean,
    val autostartConfirmed: Boolean,
    val tileAdded: Boolean,
    val navigationBarChangeable: Boolean,
    val navigationBarHidden: Boolean,
    val shizukuStatus: ShizukuSetupStatus = ShizukuSetupStatus.UNAVAILABLE,
    val shizukuInstalled: Boolean = false,
    val shizukuSkipped: Boolean = false,
    val shizukuAutoEnableFailed: Boolean = false,
)

data class SetupItem(
    val step: SetupStep,
    val group: SetupGroup,
    val state: StepState,
    val waitsOn: SetupStep? = null,
)

data class SetupChecklist(val items: List<SetupItem>) {

    val required: List<SetupItem> get() = items.filter { it.group == SetupGroup.REQUIRED }

    val recommended: List<SetupItem> get() = items.filter { it.group == SetupGroup.RECOMMENDED }

    val requiredDone: Int get() = required.count { it.state == StepState.DONE }

    /** Gestures keep working once these are done, so home stops leading with setup. */
    val essentialsDone: Boolean get() = requiredDone == required.size

    val recommendedLeft: Int
        get() = recommended.count { it.state != StepState.DONE && it.state != StepState.UNAVAILABLE }

    operator fun get(step: SetupStep): SetupItem? = items.firstOrNull { it.step == step }

    companion object {

        /**
         * Keeps the checklist honest and aligned with [ShizukuSetupPolicy]:
         * - Shizuku is never locked behind HyperOS Autostart or Battery confirmations.
         * - Shizuku is only promoted as a required step when it is actually installed or running
         *   and has not been skipped; users without Shizuku go straight to the manual steps.
         * - Accessibility and Restricted Settings stay visible whenever manual setup is active,
         *   so nothing silently appears or vanishes behind an unrelated tap.
         */
        fun evaluate(facts: SetupFacts): SetupChecklist {
            val accessibility = when (facts.service) {
                ServiceStatus.WORKING -> StepState.DONE
                ServiceStatus.STOPPED, ServiceStatus.OFF -> StepState.TO_DO
            }
            val accessibilityDone = accessibility == StepState.DONE
            val restrictedDone = !facts.restrictedSettingsApply ||
                facts.restrictedSettingsConfirmed ||
                facts.serviceEverEnabled ||
                facts.service != ServiceStatus.OFF
            val batteryDone = facts.batteryUnrestricted || facts.batteryConfirmed
            val autoObtainableAllDone = restrictedDone && accessibilityDone && (facts.autostartApplies || batteryDone)
            val shizukuPresent = facts.shizukuInstalled || facts.shizukuStatus != ShizukuSetupStatus.UNAVAILABLE
            val shizukuLeading = shizukuPresent && !facts.shizukuSkipped && !facts.shizukuAutoEnableFailed && !autoObtainableAllDone
            val showManualCore = !shizukuLeading
            val shizuku = when {
                autoObtainableAllDone ->
                    SetupItem(SetupStep.SHIZUKU, SetupGroup.REQUIRED, StepState.DONE)
                        .takeIf { facts.shizukuStatus == ShizukuSetupStatus.GRANTED && !facts.shizukuSkipped }
                facts.shizukuSkipped ->
                    SetupItem(SetupStep.SHIZUKU, SetupGroup.RECOMMENDED, StepState.UNAVAILABLE)
                        .takeIf { shizukuPresent }
                facts.shizukuStatus == ShizukuSetupStatus.GRANTED ->
                    required(
                        SetupStep.SHIZUKU,
                        if (facts.shizukuAutoEnableFailed) StepState.DONE else StepState.TO_DO,
                    )
                facts.shizukuInstalled ->
                    required(SetupStep.SHIZUKU, StepState.TO_DO)
                else -> null
            }
            val items = buildList {
                shizuku?.takeIf { it.group == SetupGroup.REQUIRED }?.let { add(it) }
                if (showManualCore) {
                    if (facts.restrictedSettingsApply) {
                        add(required(SetupStep.RESTRICTED_SETTINGS, if (restrictedDone) StepState.DONE else StepState.UNVERIFIED))
                    }
                    add(required(SetupStep.ACCESSIBILITY, accessibility))
                }
                if (facts.autostartApplies) {
                    add(required(SetupStep.AUTOSTART, if (facts.autostartConfirmed) StepState.DONE else StepState.UNVERIFIED))
                }
                if (facts.autostartApplies || showManualCore) {
                    add(required(SetupStep.BATTERY, if (batteryDone) StepState.DONE else StepState.UNVERIFIED))
                }
                shizuku?.takeIf { it.group == SetupGroup.RECOMMENDED }?.let { add(it) }
                add(
                    SetupItem(
                        SetupStep.TILE,
                        SetupGroup.RECOMMENDED,
                        if (facts.tileAdded) StepState.DONE else StepState.TO_DO,
                    ),
                )
                add(navigationBar(facts, accessibilityDone))
            }
            return SetupChecklist(items)
        }

        private fun required(step: SetupStep, state: StepState) = SetupItem(step, SetupGroup.REQUIRED, state)

        // The bar waits for a running service and the tile, which are the way back if gestures stop.
        private fun navigationBar(facts: SetupFacts, accessibilityDone: Boolean): SetupItem {
            fun item(state: StepState, waitsOn: SetupStep? = null) = SetupItem(SetupStep.NAVIGATION_BAR, SetupGroup.RECOMMENDED, state, waitsOn)
            return when {
                !facts.navigationBarChangeable -> item(StepState.UNAVAILABLE)
                facts.navigationBarHidden -> item(StepState.DONE)
                !accessibilityDone -> item(StepState.LOCKED, SetupStep.ACCESSIBILITY)
                !facts.tileAdded -> item(StepState.LOCKED, SetupStep.TILE)
                else -> item(StepState.TO_DO)
            }
        }
    }
}
