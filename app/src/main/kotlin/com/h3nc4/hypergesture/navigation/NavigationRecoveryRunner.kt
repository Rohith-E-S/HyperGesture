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
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package com.h3nc4.hypergesture.navigation

import android.content.Context
import android.os.PowerManager
import com.h3nc4.hypergesture.diagnostics.DiagnosticsCollector
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.setupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class NavigationRecoveryRunner(
    private val store: RecoveryStore,
    private val settings: SettingsReader,
    private val shell: ShellRunner,
    private val gateway: ShizukuGateway,
    private val isHyperOs: () -> Boolean,
    /** Accessibility running, Autostart confirmed and Battery done, read when a repair is needed. */
    private val setupComplete: suspend () -> Boolean,
    private val serviceEverEnabled: suspend () -> Boolean = { false },
    private val isAccessibilityRunning: () -> Boolean = { false },
    /** The app's own switch. While it is off the buttons are wanted, not hidden. */
    private val gesturesEnabled: suspend () -> Boolean = { true },
    private val packageName: String,
    private val now: () -> Long,
    private val scope: CoroutineScope,
) {
    private val repairMutex = Mutex()
    private val launchLock = Any()
    private val pendingLaunches = mutableListOf<PendingLaunch>()
    private var leaderRunning = false

    private class PendingLaunch(
        val trigger: RecoveryTrigger,
        val force: Boolean,
        val completion: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    /**
     * The returned job completes only when the pass representing this launch has run: a
     * delayed launch waits out its delay first, then folds into the leader's pending batch
     * like any other, so [NavigationRecoveryReceiver]'s goAsync hold is preserved.
     */
    fun launch(trigger: RecoveryTrigger, force: Boolean = false, delayMs: Long = 0): Job = scope.launch {
        if (delayMs > 0) delay(delayMs)
        val request = PendingLaunch(trigger, force)
        enqueueLaunch(request)
        request.completion.await()
    }

    private fun enqueueLaunch(request: PendingLaunch) {
        val startLeader = synchronized(launchLock) {
            pendingLaunches += request
            if (leaderRunning) {
                false
            } else {
                leaderRunning = true
                true
            }
        }
        if (startLeader) scope.launch { runLaunchLoop() }
    }

    /**
     * One leader drains [pendingLaunches] in batches, so a storm of triggers folds into
     * passes instead of queueing a repair per trigger. Requests that land mid-pass form the
     * next batch, which probes first and so spawns no shell when the pass before it already
     * repaired the values. A batch runs forced when any of its launches asked for it, and
     * records under the first launch's trigger.
     */
    private suspend fun runLaunchLoop() {
        while (true) {
            val batch = synchronized(launchLock) {
                if (pendingLaunches.isEmpty()) {
                    leaderRunning = false
                    return
                }
                pendingLaunches.toList().also { pendingLaunches.clear() }
            }
            try {
                run(batch.first().trigger, batch.any { it.force })
                batch.forEach { it.completion.complete(Unit) }
            } catch (cancelled: CancellationException) {
                val stranded = synchronized(launchLock) {
                    leaderRunning = false
                    pendingLaunches.toList().also { pendingLaunches.clear() }
                }
                (batch + stranded).forEach { it.completion.completeExceptionally(cancelled) }
                throw cancelled
            } catch (throwable: Throwable) {
                batch.forEach { it.completion.completeExceptionally(throwable) }
            }
        }
    }

    /** Probes first, so a steady state spawns no process at all. */
    suspend fun run(trigger: RecoveryTrigger, force: Boolean = false): RecoveryStatus? {
        if (!store.isEnabled()) return null

        // The app's switch is off, so the buttons are the only navigation there is: they are
        // put back here, and the repair that would take them away again never runs.
        if (!gesturesEnabled()) return finishWithButtons(trigger)

        // The exemption grants cannot be read back, so until a forced run reports success
        // every trigger retries that path; otherwise enabling while Shizuku was down would
        // leave the app without its app-ops/doze/standby exemptions forever.
        val forceRun = force || !store.exemptionsGranted()
        val hyperOs = isHyperOs()

        val availability = gateway.availability()
        // The repair writes gestural navigation and disables the three-button overlay, which
        // takes away the only navigation a user has when accessibility is not actually live.
        // HyperOS can revoke it across a reboot or battery saver, so the stored setup is not enough either.
        ensureSetup(availability, hyperOs)?.let { return finishLocked(it, trigger) }
        if (!forceRun && valuesAreCorrect(hyperOs)) {
            return finishLocked(availability.status(), trigger)
        }
        if (availability != ShizukuAvailability.Available) {
            return finishLocked(availability.status(), trigger)
        }

        return repairMutex.withLock {
            // A run that queued behind another may already have repaired the values, and the
            // user may have turned gestures off while it waited: never hide the bar then.
            if (!store.isEnabled()) return@withLock null
            if (!gesturesEnabled()) return@withLock finishWithButtonsLocked(trigger)
            ensureSetupLocked(hyperOs)?.let { return@withLock finish(it, trigger) }
            if (!forceRun && valuesAreCorrect(hyperOs)) {
                return@withLock finish(RecoveryStatus.VERIFIED, trigger)
            }
            finish(repair(forceRun, hyperOs), trigger)
        }
    }

    /** Takes [repairMutex]; Shizuku unavailable means only the missing step to report. */
    private suspend fun ensureSetup(
        availability: ShizukuAvailability,
        hyperOs: Boolean,
    ): RecoveryStatus? {
        if (setupComplete()) return null
        if (availability != ShizukuAvailability.Available) return RecoveryStatus.SETUP_INCOMPLETE
        return repairMutex.withLock { ensureSetupLocked(hyperOs) }
    }

    /** Caller holds [repairMutex] (it is not reentrant) — the only place the repair runs. */
    private suspend fun ensureSetupLocked(hyperOs: Boolean): RecoveryStatus? {
        if (setupComplete()) return null
        // Never toggle accessibility_enabled 0 -> 1 when the service is already live: missing
        // Battery/Autostart confirmations leave setupComplete false, and rewriting a live
        // service can unbind it right after it connected.
        if (serviceEverEnabled() && !isAccessibilityRunning()) {
            restoreAccessibilityService()
        }
        if (!setupComplete() && buttonsHidden()) {
            executeRestoreButtons(hyperOs)
        }
        return if (setupComplete()) null else RecoveryStatus.SETUP_INCOMPLETE
    }

    /** The switch turned gestures off, so a bar a repair hid has to come back. */
    private suspend fun finishWithButtons(trigger: RecoveryTrigger): RecoveryStatus = repairMutex.withLock { finishWithButtonsLocked(trigger) }

    /** Caller holds [repairMutex]. */
    private suspend fun finishWithButtonsLocked(trigger: RecoveryTrigger): RecoveryStatus {
        val restored = restoreButtonsLocked()
        // A restore that left the bar hidden is a failure, not a quiet gestures-off.
        return finish(
            if (restored) RecoveryStatus.GESTURES_OFF else RecoveryStatus.COMMAND_FAILED,
            trigger,
        )
    }

    /**
     * The one the switch calls directly, because a user who turned recovery off keeps a
     * hidden bar with no repair left to ask for it.
     *
     * True when the buttons are usable: they were never hidden, or this restored them.
     */
    suspend fun restoreButtons(): Boolean = repairMutex.withLock { restoreButtonsLocked() }

    /**
     * One-shot hide of the 3-button bar via Shizuku without requiring periodic recovery to be
     * turned on. Respects the same [gesturesEnabled] and [setupComplete] safety guards so a
     * user cannot be stranded without navigation, and probes first to skip redundant shells.
     */
    suspend fun hideButtons(): RecoveryStatus = repairMutex.withLock {
        val hyperOs = isHyperOs()
        if (!gesturesEnabled()) return@withLock RecoveryStatus.GESTURES_OFF
        if (!setupComplete()) return@withLock RecoveryStatus.SETUP_INCOMPLETE
        val availability = gateway.availability()
        if (availability != ShizukuAvailability.Available) return@withLock availability.status()
        if (valuesAreCorrect(hyperOs)) return@withLock RecoveryStatus.VERIFIED
        repair(force = false, hyperOs = hyperOs)
    }

    /**
     * Puts the phantom-process monitor and the ceiling behind it back to their platform
     * defaults, undoing the device-wide half of the keep-alive a forced repair applied.
     * Best effort, like [restoreButtons]: false when Shizuku cannot run it. Serialized on
     * [repairMutex], so a repair already in flight finishes (and re-applies) first, and a
     * queued run re-checks [RecoveryStore.isEnabled] before it could re-apply afterwards.
     */
    suspend fun restoreShizukuKeepAlive(): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildRestoreShizukuKeepAlive()
        runCatching {
            val result = shell.exec(script, SHELL_TIMEOUT_SECONDS)
            !result.timedOut && result.exitCode == 0
        }.getOrElse { if (it is CancellationException) throw it else false }
    }

    /** Removes HyperGesture from enabled_accessibility_services through Shizuku. */
    suspend fun disableAccessibilityService(): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildDisableAccessibilityService(packageName)
        runCatching { shell.exec(script, SHELL_TIMEOUT_SECONDS).exitCode == 0 }
            .getOrElse { if (it is CancellationException) throw it else false }
    }

    /**
     * The whole setup checklist's grants in one shell, in the order they need: restricted
     * settings, then the accessibility service when it is not live yet, then the battery
     * exemptions. Each part is left out when it reads done already.
     *
     * True only when the script ran to the end and every grant reported success.
     */
    suspend fun grantSetupPermissions(
        restrictedSettingsApply: Boolean,
        includeBattery: Boolean,
        includeAccessibility: Boolean = true,
    ): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = packageName,
            restrictedSettingsApply = restrictedSettingsApply,
            includeBattery = includeBattery,
            includeAccessibility = includeAccessibility,
        )
        val result = try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock false
        }
        !result.timedOut &&
            result.exitCode == 0 &&
            NavigationRecoveryScript.setupGrantsSucceeded(result.output)
    }

    /** Caller holds [repairMutex]. False only when the bar stays hidden with no way to write it. */
    private suspend fun restoreButtonsLocked(): Boolean {
        if (!buttonsHidden()) return true
        if (gateway.availability() != ShizukuAvailability.Available) return false
        executeRestoreButtons(isHyperOs())
        return !buttonsHidden()
    }

    private suspend fun repair(force: Boolean, hyperOs: Boolean): RecoveryStatus {
        val script = NavigationRecoveryScript.build(
            packageName = packageName,
            includeExemptions = force,
            hyperOs = hyperOs,
            guard = !force,
        )
        val result = try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return if (valuesAreCorrect(hyperOs)) {
                RecoveryStatus.VERIFIED
            } else {
                gateway.availability().failureStatus()
            }
        }
        if (force && !result.timedOut && NavigationRecoveryScript.grantsSucceeded(result.output)) {
            store.markExemptionsGranted(true)
        }
        // The settings provider is the truth, even when the shell timed out or exited non-zero.
        return when {
            valuesAreCorrect(hyperOs) -> RecoveryStatus.VERIFIED
            result.timedOut || result.exitCode != 0 -> RecoveryStatus.COMMAND_FAILED
            else -> RecoveryStatus.NOT_VERIFIED
        }
    }

    private fun valuesAreCorrect(hyperOs: Boolean): Boolean = NavigationSettingTargets.verified(
        runCatching { settings.navigationValues() }.getOrDefault(emptyMap()),
        includeHyperOs = hyperOs,
    )

    private suspend fun executeRestoreButtons(hyperOs: Boolean) {
        val script = NavigationRecoveryScript.buildRestoreButtons(hyperOs)
        try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best effort restoration
        }
    }

    private suspend fun restoreAccessibilityService() {
        val script = NavigationRecoveryScript.buildRestoreAccessibilityService(packageName)
        try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best effort restoration
        }
    }

    private fun buttonsHidden(): Boolean = NavigationSettingTargets.buttonsHidden(
        runCatching { settings.navigationValues() }.getOrDefault(emptyMap()),
    )

    /**
     * Records a probe outcome under [repairMutex] like every other outcome, so concurrent
     * triggers cannot overwrite each other's status out of order.
     */
    private suspend fun finishLocked(status: RecoveryStatus, trigger: RecoveryTrigger): RecoveryStatus = repairMutex.withLock { finish(status, trigger) }

    private suspend fun finish(status: RecoveryStatus, trigger: RecoveryTrigger): RecoveryStatus {
        store.record(status, trigger, now())
        return status
    }

    private fun ShizukuAvailability.status(): RecoveryStatus = when (this) {
        ShizukuAvailability.Available -> RecoveryStatus.VERIFIED
        ShizukuAvailability.BinderDown -> RecoveryStatus.SHIZUKU_UNAVAILABLE
        ShizukuAvailability.PermissionDenied -> RecoveryStatus.PERMISSION_DENIED
    }

    private fun ShizukuAvailability.failureStatus(): RecoveryStatus = if (this == ShizukuAvailability.Available) RecoveryStatus.COMMAND_FAILED else status()

    private companion object {
        const val SHELL_TIMEOUT_SECONDS = 8L
    }
}

/** One runner per process: the worker and the service share it, and it outlives unbind. */
internal object NavigationRecoveryRuntime {

    @Volatile
    private var runner: NavigationRecoveryRunner? = null

    fun runner(context: Context): NavigationRecoveryRunner = runner ?: synchronized(this) {
        runner ?: create(context.applicationContext).also { runner = it }
    }

    private fun create(context: Context): NavigationRecoveryRunner {
        val failures = CoroutineExceptionHandler { _, throwable ->
            FailureLog.record(context, "navigation recovery", throwable = throwable)
        }
        val gestureSettings = GestureSettingsRepository(context)
        return NavigationRecoveryRunner(
            store = NavigationRecoveryRepository(context),
            settings = ContentResolverSettingsReader(context),
            shell = ShizukuShellRunner(),
            gateway = SystemShizukuGateway,
            isHyperOs = { NavigationModeReader.isHyperOsDevice() },
            setupComplete = { safetySetupDone(context) },
            serviceEverEnabled = {
                runCatching { context.setupState.record.first().serviceEverEnabled }.getOrDefault(false)
            },
            isAccessibilityRunning = { DiagnosticsCollector.isAccessibilityServiceRunning() },
            gesturesEnabled = { gestureSettings.read().enabled },
            packageName = context.packageName,
            now = System::currentTimeMillis,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + failures),
        )
    }

    /**
     * Read at repair time rather than when recovery is enabled: HyperOS can revoke
     * accessibility across a reboot, and the navigation buttons must stay whenever
     * gestures cannot actually run. The battery and autostart steps are the user's
     * confirmations from the setup checklist.
     */
    private suspend fun safetySetupDone(context: Context): Boolean {
        // An unreadable store reads as "not set up", which keeps the buttons rather than
        // letting a corrupt file make the repair hide them.
        val record = runCatching { context.setupState.record.first() }.getOrNull() ?: return false
        // The checklist's "done" is the live service, not merely the Accessibility toggle.
        val accessibilityDone = DiagnosticsCollector.isAccessibilityServiceRunning()
        // A yes is trusted; HyperOS keeps its own Power setting, so a no proves nothing there.
        val batteryUnrestricted = context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
        val batteryDone = batteryUnrestricted || record.batteryConfirmed
        val autostartDone = !NavigationModeReader.isHyperOsDevice() || record.autostartConfirmed
        return accessibilityDone && batteryDone && autostartDone
    }
}

/**
 * The single implementation behind every master gestures toggle: persists the new state,
 * triggers the recovery runner to hide buttons if turning on, or restores them if turning off.
 */
internal suspend fun applyGesturesEnabled(context: Context, enabled: Boolean) {
    persistGesturesEnabled(context, enabled)
    val runner = NavigationRecoveryRuntime.runner(context)
    if (enabled) {
        runner.launch(RecoveryTrigger.MANUAL)
    } else {
        // Without Shizuku this reports failure only by leaving the bar hidden, which
        // the status card then says out loud.
        withContext(Dispatchers.IO) { runner.restoreButtons() }
    }
}

/**
 * Only the stored state, with no repair behind it: a tile that enables through Shizuku has to
 * write the switch's answer first and grant second, so the repair cannot hold the lock the
 * grant's own restore needs. The repair is launched separately once the service is live.
 */
internal suspend fun persistGesturesEnabled(context: Context, enabled: Boolean) {
    GestureSettingsRepository(context).update { it.copy(enabled = enabled) }
}
