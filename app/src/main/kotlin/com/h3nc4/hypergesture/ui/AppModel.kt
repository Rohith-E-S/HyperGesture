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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.DiagnosticReport
import com.h3nc4.hypergesture.diagnostics.Diagnostics
import com.h3nc4.hypergesture.diagnostics.DiagnosticsCollector
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.gesture.withGestureDefaults
import com.h3nc4.hypergesture.navigation.EnableRequestOutcome
import com.h3nc4.hypergesture.navigation.NavigationIntegration
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.NavigationModeReader
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRepository
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRuntime
import com.h3nc4.hypergesture.navigation.RecoveryState
import com.h3nc4.hypergesture.navigation.RecoveryStatus
import com.h3nc4.hypergesture.navigation.RecoveryTrigger
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import com.h3nc4.hypergesture.navigation.applyGesturesEnabled
import com.h3nc4.hypergesture.service.AppSwitcher
import com.h3nc4.hypergesture.service.GestureActionPerformer
import com.h3nc4.hypergesture.service.HyperGestureAccessibilityService
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.AccessibilityAlert
import com.h3nc4.hypergesture.setup.EnableMethod
import com.h3nc4.hypergesture.setup.GestureTileService
import com.h3nc4.hypergesture.setup.OnboardingPolicy
import com.h3nc4.hypergesture.setup.SetupChecklist
import com.h3nc4.hypergesture.setup.SetupFacts
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.SetupRecord
import com.h3nc4.hypergesture.setup.SetupStateRepository
import com.h3nc4.hypergesture.setup.ShizukuSetupPolicy
import com.h3nc4.hypergesture.setup.ShizukuSetupSignals
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import com.h3nc4.hypergesture.setup.StatusCardMode
import com.h3nc4.hypergesture.setup.setupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** Everything the screens show, read once per resume and kept current by the two flows. */
@Stable
internal class AppModel(
    private val context: Context,
    private val settings: GestureSettingsRepository,
    private val setupState: SetupStateRepository,
    private val scope: CoroutineScope,
) {
    val integration: NavigationIntegration = NavigationIntegration.create(context)
    val navigationRecovery = NavigationRecoveryRepository(context)
    private val recoveryRunner = NavigationRecoveryRuntime.runner(context)
    val snackbar = SnackbarHostState()

    /** A device fact, not something a resume can change, so it is read once. */
    private val hyperOs = NavigationModeReader.isHyperOsDevice()

    var configuration by mutableStateOf(GestureConfiguration())
        private set
    var record by mutableStateOf(SetupRecord())
        private set
    var recordLoaded by mutableStateOf(false)
        private set
    var diagnosticsLoaded by mutableStateOf(false)
        private set
    var recoveryState by mutableStateOf(RecoveryState())
        private set
    var diagnostics: Diagnostics by mutableStateOf(Diagnostics.empty())
        private set
    var usageAccess by mutableStateOf(hasUsageAccess(context))
        private set
    var assistant by mutableStateOf(readAssistant(context))
        private set
    var shizukuStatus by mutableStateOf(readShizukuStatus())
        private set
    var shizukuInstalled by mutableStateOf(isShizukuInstalled(context))
        private set
    var shizukuAutoEnabling by mutableStateOf(false)
        private set
    var hidingNavigationBar by mutableStateOf(false)
        private set

    /** The last auto-enable fell short, so the manual rows take over until a retry succeeds. */
    var shizukuAutoEnableFailed by mutableStateOf(false)
        private set

    /**
     * A "no" to the Shizuku prompt is not the same as skipping it: the permission can still be
     * granted in the Shizuku app, and finding it granted then hands setup back to the auto-enable.
     */
    private var shizukuPermissionDenied by mutableStateOf(false)

    /** The status the flags above were read against, so a new grant can be noticed. */
    private var previousShizukuStatus = shizukuStatus

    /** The one auto-enable in flight; the checks before it suspend, so this is what serialises it. */
    private var shizukuSetupJob: Job? = null

    /**
     * Collectors launched by [observe], tracked so a re-entry (the host model outliving a
     * rotation) cannot stack duplicates on the host scope, which outlives the composition.
     */
    private var observeJobs: List<Job> = emptyList()

    var batteryUnrestricted by mutableStateOf(batteryUnrestricted(context))
        private set

    var notificationPermissionGranted by mutableStateOf(hasNotificationPermission(context))
        private set

    val status: ServiceStatus get() = diagnostics.serviceStatus

    val initialLoadDone: Boolean get() = recordLoaded && diagnosticsLoaded

    val shouldShowOnboardingOnLaunch: Boolean
        get() = OnboardingPolicy.shouldShowOnLaunch(record, status)

    val enableMethod: EnableMethod
        get() = OnboardingPolicy.enableMethod(
            shizukuInstalled = shizukuInstalled,
            shizukuStatus = shizukuStatus,
            shizukuSkipped = record.shizukuSkipped || shizukuPermissionDenied,
            shizukuAutoEnableFailed = shizukuAutoEnableFailed,
        )

    val checklist: SetupChecklist
        get() = SetupChecklist.evaluate(
            SetupFacts(
                restrictedSettingsApply = RESTRICTED_SETTINGS_APPLY,
                restrictedSettingsConfirmed = record.restrictedSettingsConfirmed,
                serviceEverEnabled = record.serviceEverEnabled,
                service = status,
                batteryUnrestricted = batteryUnrestricted,
                batteryConfirmed = record.batteryConfirmed,
                autostartApplies = diagnostics.navigationIntegrationAvailable,
                autostartConfirmed = record.autostartConfirmed,
                tileAdded = record.tileAdded,
                navigationBarChangeable = diagnostics.navigationIntegrationAvailable,
                navigationBarHidden = diagnostics.navigationMode == NavigationMode.GESTURAL,
                shizukuStatus = shizukuStatus,
                shizukuInstalled = shizukuInstalled,
                // A denied prompt falls back to the manual rows just as an explicit skip does,
                // but it is never written down: a later grant is honoured.
                shizukuSkipped = record.shizukuSkipped || shizukuPermissionDenied,
                shizukuAutoEnableFailed = shizukuAutoEnableFailed,
            ),
        )

    /** Whether the status card offers the manual Accessibility prompt or says Shizuku is on it. */
    val statusCardMode: StatusCardMode
        get() = ShizukuSetupPolicy.statusCardMode(
            shizukuSignals(
                gesturesEnabled = configuration.enabled,
                // Only the cached facts here: this is read in composition, so it probes nothing.
                accessibilityDone = status == ServiceStatus.WORKING,
                batteryDone = batteryUnrestricted || record.batteryConfirmed,
            ),
        )

    /**
     * Everything the auto-enable and the card decide on, from the last read of the device.
     * The live reads are passed in, so a caller that just probed is not second-guessed by a
     * stale field.
     */
    private fun shizukuSignals(
        gesturesEnabled: Boolean,
        shizuku: ShizukuSetupStatus = shizukuStatus,
        record: SetupRecord = this.record,
        accessibilityDone: Boolean,
        batteryDone: Boolean,
    ): ShizukuSetupSignals = ShizukuSetupSignals(
        gesturesEnabled = gesturesEnabled,
        shizukuStatus = shizuku,
        skipped = record.shizukuSkipped || shizukuPermissionDenied,
        autoEnableFailed = shizukuAutoEnableFailed,
        autoEnabling = shizukuAutoEnabling,
        restrictedSettingsApply = RESTRICTED_SETTINGS_APPLY,
        restrictedSettingsDone = !RESTRICTED_SETTINGS_APPLY ||
            record.restrictedSettingsConfirmed ||
            record.serviceEverEnabled ||
            accessibilityDone,
        accessibilityDone = accessibilityDone,
        batteryDone = batteryDone,
        hyperOs = hyperOs,
    )

    private fun readShizukuStatus(): ShizukuSetupStatus = when (SystemShizukuGateway.availability()) {
        ShizukuAvailability.Available -> ShizukuSetupStatus.GRANTED
        ShizukuAvailability.PermissionDenied -> ShizukuSetupStatus.PERMISSION_REQUIRED
        ShizukuAvailability.BinderDown -> ShizukuSetupStatus.UNAVAILABLE
    }

    fun refresh() {
        // The Shizuku binder, the package manager, the settings providers and the assistant
        // lookup are all slow enough to matter, so everything is read beside the diagnostics
        // and only then written back on the main thread.
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                RefreshSnapshot(
                    diagnostics = DiagnosticsCollector.collect(context),
                    shizukuStatus = readShizukuStatus(),
                    shizukuInstalled = isShizukuInstalled(context),
                    usageAccess = hasUsageAccess(context),
                    assistant = readAssistant(context),
                    batteryUnrestricted = batteryUnrestricted(context),
                    notificationPermissionGranted = hasNotificationPermission(context),
                )
            }
            diagnostics = snapshot.diagnostics
            updateShizukuStatus(snapshot.shizukuStatus)
            shizukuInstalled = snapshot.shizukuInstalled
            usageAccess = snapshot.usageAccess
            assistant = snapshot.assistant
            batteryUnrestricted = snapshot.batteryUnrestricted
            notificationPermissionGranted = snapshot.notificationPermissionGranted
            diagnosticsLoaded = true
            // Both auto-obtainable grants landing is what proves the auto-enable worked. On
            // HyperOS the battery is a manual step, so only the service has to be live there.
            // Off HyperOS an ungranted battery is a failure still being retried, not a stale one.
            if (HyperGestureAccessibilityService.isRunning() && (hyperOs || batteryUnrestricted)) {
                shizukuAutoEnableFailed = false
            }
            if (status != ServiceStatus.OFF && !record.serviceEverEnabled) {
                setFlag(SetupFlag.SERVICE_EVER_ENABLED, true)
            }
            applyShizukuSetup()
        }
        checkRecovery()
        scope.launch { AccessibilityAlert.refresh(context) }
    }

    /**
     * Writes the status down and notices a permission granted outside the app. A "no" to the
     * prompt, or a run that fell short, is stale once Shizuku is granted again, so the
     * auto-enable is free to run and prove itself.
     */
    private fun updateShizukuStatus(status: ShizukuSetupStatus) {
        if (status == ShizukuSetupStatus.GRANTED && previousShizukuStatus != ShizukuSetupStatus.GRANTED) {
            shizukuPermissionDenied = false
            shizukuAutoEnableFailed = false
        }
        shizukuStatus = status
        previousShizukuStatus = status
    }

    fun reinstallOverlays() {
        val ok = HyperGestureAccessibilityService.reinstallOverlays()
        refresh()
        scope.launch {
            snackbar.showSnackbar(
                if (ok) {
                    context.getString(R.string.snackbar_overlays_restarted)
                } else {
                    context.getString(R.string.snackbar_service_not_running)
                },
            )
        }
    }

    fun clearFailureLog() {
        FailureLog.clear(context)
        GestureActionPerformer.clearFailures()
        AppSwitcher.clearFailure()
        refresh()
        scope.launch {
            snackbar.showSnackbar(context.getString(R.string.snackbar_failure_log_cleared))
        }
    }

    fun copyDiagnosticReport() {
        val report = generateDiagnosticReport()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("HyperGesture Diagnostics", report))
        scope.launch {
            snackbar.showSnackbar(context.getString(R.string.snackbar_report_copied))
        }
    }

    fun generateDiagnosticReport(): String = DiagnosticReport.format(
        diagnostics = diagnostics,
        recoveryState = recoveryState,
        usageAccess = usageAccess,
        assistant = assistant,
        batteryUnrestricted = batteryUnrestricted,
    )

    fun update(transform: (GestureConfiguration) -> GestureConfiguration) {
        scope.launch { settings.update(transform) }
    }

    /**
     * The switch behind every gesture. Off takes the strips down and hands the phone back
     * its buttons; on lets the repair hide them again while recovery is on.
     */
    fun setGesturesEnabled(enabled: Boolean) {
        scope.launch {
            applyGesturesEnabled(context, enabled)
            refresh()
            GestureTileService.requestRefresh(context, enabled)
        }
    }

    /** True when Shizuku is granted and active so hiding the 3-button bar can skip Settings. */
    val canHideNavigationBarWithShizuku: Boolean
        get() = shizukuStatus == ShizukuSetupStatus.GRANTED &&
            !record.shizukuSkipped &&
            !shizukuPermissionDenied

    /** The way back when gestures are off and the buttons never came up. */
    fun openNavigationSettings() {
        integration.requestEnable()
        refresh()
    }

    /**
     * Hides the 3-button bar directly through Shizuku when available and safety setup is done.
     * Falls back to opening the system navigation-mode settings screen if Shizuku is unavailable
     * or if the shell write fails or is reverted by the vendor watchdog.
     */
    fun hideNavigationBar(onOutcome: (EnableRequestOutcome) -> Unit) {
        if (hidingNavigationBar) return
        if (!canHideNavigationBarWithShizuku) {
            onOutcome(integration.requestEnable())
            refresh()
            return
        }
        hidingNavigationBar = true
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) { recoveryRunner.hideButtons() }
                val outcome = when (status) {
                    RecoveryStatus.VERIFIED -> EnableRequestOutcome.Applied
                    RecoveryStatus.SETUP_INCOMPLETE -> EnableRequestOutcome.Failed(
                        context.getString(R.string.outcome_hide_bar_setup_incomplete),
                    )
                    RecoveryStatus.GESTURES_OFF -> EnableRequestOutcome.Failed(
                        context.getString(R.string.recovery_status_gestures_off),
                    )
                    else -> when (val launched = integration.requestEnable()) {
                        is EnableRequestOutcome.LaunchedSettings ->
                            launched.copy(fallbackFromShizuku = true)
                        else -> launched
                    }
                }
                onOutcome(outcome)
            } finally {
                hidingNavigationBar = false
                refresh()
            }
        }
    }

    fun setFlag(flag: SetupFlag, value: Boolean) {
        scope.launch {
            setupState.set(flag, value)
            // These two steps gate the Shizuku repair, so completing them must unpause it.
            if (flag == SetupFlag.AUTOSTART_CONFIRMED || flag == SetupFlag.BATTERY_CONFIRMED) {
                checkRecovery()
            }
            if (flag in SHIZUKU_GATED_FLAGS) {
                // Only a skip being lifted is worth forcing: the grants it stood in for were
                // never attempted, and a retry has to ignore the earlier failure.
                applyShizukuSetup(forceRetry = flag == SetupFlag.SHIZUKU_SKIPPED && !value)
            }
        }
    }

    fun skipShizukuSetup() {
        setFlag(SetupFlag.SHIZUKU_SKIPPED, true)
    }

    fun useShizukuSetup() {
        shizukuPermissionDenied = false
        shizukuAutoEnableFailed = false
        setFlag(SetupFlag.SHIZUKU_SKIPPED, false)
    }

    fun completeOnboarding() {
        setFlag(SetupFlag.ONBOARDING_COMPLETED, true)
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        notificationPermissionGranted = granted || hasNotificationPermission(context)
    }

    /** The prompt's answer decides: a yes starts the grants, a no shows the manual rows at once. */
    fun onShizukuPermissionResult(granted: Boolean) {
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
    fun applyShizukuSetup(forceRetry: Boolean = false) {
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

    fun setRecoveryEnabled(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            navigationRecovery.setEnabled(enabled)
            // The runner forces while the exemptions are still ungranted, and its own scope
            // keeps the repair alive if this screen goes away.
            if (enabled) recoveryRunner.launch(RecoveryTrigger.MANUAL)
        }
    }

    fun requestShizukuPermission() {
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

    fun checkRecovery() {
        scope.launch(Dispatchers.IO) { recoveryRunner.run(RecoveryTrigger.RESUME) }
    }

    /** Reset has no confirmation, so the snackbar offers the old values back instead. */
    fun resetGestureSettings(message: String, undoLabel: String) {
        val previous = configuration
        update { it.withGestureDefaults() }
        scope.launch {
            val result = snackbar.showSnackbar(message, actionLabel = undoLabel, withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) update { previous }
        }
    }

    /**
     * Starts the flow collectors once. Idempotent: while any collector is active a second
     * call is a no-op, and the jobs die with the host scope when the owner is cleared.
     */
    internal fun observe() {
        if (observeJobs.any { it.isActive }) return
        observeJobs = listOf(
            scope.launch { settings.configuration.collect { configuration = it } },
            scope.launch {
                setupState.record.collect {
                    record = it
                    recordLoaded = true
                }
            },
            scope.launch { navigationRecovery.state.collect { recoveryState = it } },
            // UiAutomation, which uiautomator and screen readers use, unbinds the service for a moment.
            // So a stop shows only once it outlasts that, and a return shows at once.
            scope.launch {
                HyperGestureAccessibilityService.running.collectLatest { running ->
                    if (!running) delay(STOP_GRACE_MS)
                    // A live service is the proof the auto-enable asked for, so a failure is stale now.
                    // Off HyperOS the run also grants the battery exemption, so a missing one still
                    // counts and clearing it there would retry on every collect, forever.
                    if (running && (hyperOs || batteryUnrestricted)) shizukuAutoEnableFailed = false
                    refresh()
                }
            },
        )
    }
}

private const val STOP_GRACE_MS = 3_000L
private const val SHIZUKU_SERVICE_POLLS = 25
private const val SHIZUKU_SERVICE_POLL_MS = 200L

/** Android 13 greys the Accessibility switch out until restricted settings are allowed. */
private val RESTRICTED_SETTINGS_APPLY = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
private val SHIZUKU_GATED_FLAGS = setOf(
    SetupFlag.AUTOSTART_CONFIRMED,
    SetupFlag.BATTERY_CONFIRMED,
    SetupFlag.SHIZUKU_SKIPPED,
)
internal const val SHIZUKU_PERMISSION_REQUEST = 8107

/** Everything a resume reads off the device before any of it is shown. */
private data class RefreshSnapshot(
    val diagnostics: Diagnostics,
    val shizukuStatus: ShizukuSetupStatus,
    val shizukuInstalled: Boolean,
    val usageAccess: Boolean,
    val assistant: Assistant,
    val batteryUnrestricted: Boolean,
    val notificationPermissionGranted: Boolean,
)

/**
 * Keeps the one [AppModel] (and its collector scope) across rotation; only cleared when the
 * activity finishes. Holding the model here, rather than in `remember`, means a recreated
 * activity reuses the same instance instead of stacking fresh collectors on this scope.
 */
internal class AppModelHost : ViewModel() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var modelInstance: AppModel? = null

    @Synchronized
    fun model(context: Context): AppModel {
        modelInstance?.let { return it }
        val appContext = context.applicationContext
        val created = AppModel(
            appContext,
            GestureSettingsRepository(appContext),
            appContext.setupState,
            scope,
        )
        modelInstance = created
        return created
    }

    override fun onCleared() {
        scope.cancel()
        modelInstance = null
    }
}

@Composable
internal fun rememberAppModel(): AppModel {
    val context = LocalContext.current
    val host: AppModelHost = viewModel()
    val model = host.model(context)
    // Collectors run on the host scope; this effect only kicks them off (idempotently, so a
    // rotation's re-entry cannot stack duplicates) once composition has committed.
    LaunchedEffect(model) { model.observe() }
    // The answer can arrive while the dialog has the activity paused, so the listener is held
    // for as long as the model is: a dropped grant would leave the auto-enable unable to start.
    DisposableEffect(model) {
        val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQUEST) {
                model.onShizukuPermissionResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(permissionListener)
        onDispose { Shizuku.removeRequestPermissionResultListener(permissionListener) }
    }
    // Settings changes everything here from another activity, so it is read again on resume.
    LifecycleResumeEffect(model) {
        model.refresh()
        val binderListener = Shizuku.OnBinderReceivedListener {
            model.refresh()
            model.checkRecovery()
        }
        // The probe decides: a dead binder is only a problem when a repair would be needed.
        val binderDeadListener = Shizuku.OnBinderDeadListener {
            model.refresh()
            model.checkRecovery()
        }
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        onPauseOrDispose {
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
        }
    }
    return model
}
