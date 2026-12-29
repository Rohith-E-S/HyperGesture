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

package com.h3nc4.hypergesture.ui

import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.service.HyperGestureAccessibilityService
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.ShizukuSetupPolicy
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

private const val SHIZUKU_SERVICE_POLLS = 25
private const val SHIZUKU_SERVICE_POLL_MS = 200L

/** The prompt's answer decides: a yes starts the grants, a no shows the manual rows at once. */
internal fun AppModel.handleShizukuPermissionResult(granted: Boolean) {
    updateShizukuStatus(readShizukuStatus())
    if (granted) {
        // A yes is the auto-enable's own permission, and a failed run from before it is stale.
        shizukuPermissionDenied = false
        shizukuAutoEnableFailed = false
        scope.launch {
            checkRecovery()
            applyShizukuSetup(forceRetry = true)
        }
    } else {
        // In memory only: an explicit skip is the user's decision, a dismissed prompt is not,
        // and granting Shizuku in its own app has to bring the auto-enable back.
        shizukuPermissionDenied = true
    }
}

/**
 * Runs the whole auto-enable: restricted settings, the accessibility service, and off
 * HyperOS the battery exemptions. It never waits for the HyperOS Autostart or Battery
 * confirmations: Shizuku cannot read those back, and a permission granted before the app
 * was opened must still be turned into a running service.
 */
internal fun AppModel.runShizukuSetup(forceRetry: Boolean = false) {
    // The checks inside suspend on the record, so two callers could both get past them: the
    // job in flight is what really keeps one auto-enable at a time.
    if (shizukuSetupJob?.isActive == true) return
    shizukuSetupJob = scope.launch {
        if (shizukuAutoEnabling) return@launch
        // A manual off toggle, or the banking pause Control Center sets, is the user's own
        // choice: turning Accessibility back on here would undo it behind their back.
        val gesturesEnabled = try {
            settings.configuration.first().enabled
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            configuration.enabled
        }
        val currentRecord = try {
            setupState.record.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            record
        }
        // The live instance and the exemption grant, not a snapshot of them.
        val (liveStatus, serviceRunning, batteryGranted) = withContext(Dispatchers.IO) {
            Triple(readShizukuStatus(), HyperGestureAccessibilityService.isRunning(), batteryUnrestricted(context))
        }
        updateShizukuStatus(liveStatus)
        // A permission granted in the Shizuku app clears the prompt's "no" for good, and the
        // signals are built after that so a retry is not blocked by a flag just cleared.
        if (liveStatus == ShizukuSetupStatus.GRANTED) shizukuPermissionDenied = false
        val signals = shizukuSignals(
            gesturesEnabled = gesturesEnabled,
            shizuku = liveStatus,
            record = currentRecord,
            accessibilityDone = serviceRunning,
            batteryDone = batteryGranted || currentRecord.batteryConfirmed,
        )
        // Nothing the shell could grant is left, or nothing may run yet: no process is spent.
        val plan = ShizukuSetupPolicy.decide(signals, forceRetry)
        if (plan == null) {
            // Nothing left the shell could grant, so a recorded failure is stale (e.g. the
            // user confirmed Battery by hand after Accessibility already came up).
            val withoutFailure = signals.copy(autoEnableFailed = false)
            if (shizukuAutoEnableFailed &&
                ShizukuSetupPolicy.canAutoEnable(withoutFailure) &&
                ShizukuSetupPolicy.decide(withoutFailure) == null
            ) {
                shizukuAutoEnableFailed = false
            }
            return@launch
        }

        shizukuAutoEnabling = true
        shizukuAutoEnableFailed = false
        try {
            val ok = withContext(Dispatchers.IO) {
                recoveryRunner.grantSetupPermissions(
                    restrictedSettingsApply = plan.needsRestricted,
                    includeBattery = plan.needsBattery,
                    // Rewriting the service list would drop one that is already live.
                    includeAccessibility = plan.needsAccessibility,
                )
            }
            if (!ok) {
                shizukuAutoEnableFailed = true
            } else {
                // Android binds the service a moment after the shell writes the setting, so
                // the live instance is polled before calling the run a failure. Nothing was
                // written when the service was already live, so there is nothing to wait for.
                var serviceRunning = HyperGestureAccessibilityService.isRunning()
                var polls = 0
                while (plan.needsAccessibility && !serviceRunning && polls < SHIZUKU_SERVICE_POLLS) {
                    delay(SHIZUKU_SERVICE_POLL_MS)
                    serviceRunning = HyperGestureAccessibilityService.isRunning()
                    polls++
                }
                if (plan.needsRestricted && serviceRunning) {
                    setupState.set(SetupFlag.RESTRICTED_SETTINGS_CONFIRMED, true)
                }
                val batteryNow = withContext(Dispatchers.IO) { batteryUnrestricted(context) }
                batteryUnrestricted = batteryNow
                val batteryReady = hyperOs || batteryNow || currentRecord.batteryConfirmed
                if (!serviceRunning || !batteryReady) shizukuAutoEnableFailed = true
            }
        } finally {
            // A cancellation must not leave the row stuck on "applying" or block the next run.
            shizukuAutoEnabling = false
            shizukuSetupJob = null
        }
        // The job is released by then, so refresh's own applyShizukuSetup either finds nothing
        // left to do or a recorded failure, and cannot loop back into a new run.
        refresh()
    }
}

internal fun AppModel.promptShizukuPermission() {
    if (!Shizuku.pingBinder()) {
        // A dead binder leaves no prompt to answer, so the card has to say what is wrong.
        refresh()
        scope.launch { snackbar.showSnackbar(context.getString(R.string.recovery_status_unavailable)) }
        return
    }
    runCatching {
        Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
    }
}
