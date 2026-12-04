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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.h3nc4.hypergesture.navigation.NavigationIntegration
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.NavigationModeReader
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRepository
import com.h3nc4.hypergesture.navigation.NavigationRecoveryRuntime
import com.h3nc4.hypergesture.navigation.RecoveryState
import com.h3nc4.hypergesture.navigation.RecoveryTrigger
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import com.h3nc4.hypergesture.navigation.applyGesturesEnabled
import com.h3nc4.hypergesture.service.AppSwitcher
import com.h3nc4.hypergesture.service.GestureActionPerformer
import com.h3nc4.hypergesture.service.HyperGestureAccessibilityService
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.AccessibilityAlert
import com.h3nc4.hypergesture.setup.GestureTileService
import com.h3nc4.hypergesture.setup.SetupChecklist
import com.h3nc4.hypergesture.setup.SetupFacts
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.SetupRecord
import com.h3nc4.hypergesture.setup.SetupStateRepository
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import com.h3nc4.hypergesture.setup.setupState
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

    var configuration by mutableStateOf(GestureConfiguration())
        private set
    var record by mutableStateOf(SetupRecord())
        private set
    var recoveryState by mutableStateOf(RecoveryState())
        private set
    var diagnostics: Diagnostics by mutableStateOf(DiagnosticsCollector.collect(context))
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

    /** The last auto-enable fell short, so the manual rows take over until a retry succeeds. */
    var shizukuAutoEnableFailed by mutableStateOf(false)
        private set

    /** The one auto-enable in flight; the checks before it suspend, so this is what serialises it. */
    private var shizukuSetupJob: Job? = null

    private var batteryUnrestricted by mutableStateOf(batteryUnrestricted(context))

    val status: ServiceStatus get() = diagnostics.serviceStatus

    val checklist: SetupChecklist
        get() = SetupChecklist.evaluate(
            SetupFacts(
                restrictedSettingsApply = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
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
                shizukuSkipped = record.shizukuSkipped,
                shizukuAutoEnableFailed = shizukuAutoEnableFailed,
            ),
        )

    private fun readShizukuStatus(): ShizukuSetupStatus = when (SystemShizukuGateway.availability()) {
        ShizukuAvailability.Available -> ShizukuSetupStatus.GRANTED
        ShizukuAvailability.PermissionDenied -> ShizukuSetupStatus.PERMISSION_REQUIRED
        ShizukuAvailability.BinderDown -> ShizukuSetupStatus.UNAVAILABLE
    }

    fun refresh() {
        usageAccess = hasUsageAccess(context)
        assistant = readAssistant(context)
        batteryUnrestricted = batteryUnrestricted(context)
        // The Shizuku binder and the package manager are both slow enough to matter, so the
        // grants are read beside the diagnostics and only then written back on the main thread.
        scope.launch {
            val (newDiagnostics, newShizukuStatus, newShizukuInstalled) = withContext(Dispatchers.IO) {
                Triple(DiagnosticsCollector.collect(context), readShizukuStatus(), isShizukuInstalled(context))
            }
            diagnostics = newDiagnostics
            shizukuStatus = newShizukuStatus
            shizukuInstalled = newShizukuInstalled
            // Both auto-obtainable grants landing is what proves the auto-enable worked. On
            // HyperOS the battery is a manual step, so only the service has to be live there.
            if (HyperGestureAccessibilityService.isRunning() && (NavigationModeReader.isHyperOsDevice() || batteryUnrestricted)) {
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

    /** The way back when gestures are off and the buttons never came up. */
    fun openNavigationSettings() {
        integration.requestEnable()
        refresh()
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
        shizukuAutoEnableFailed = false
        setFlag(SetupFlag.SHIZUKU_SKIPPED, false)
    }

    /** The prompt's answer decides: a yes starts the grants, a no shows the manual rows at once. */
    fun onShizukuPermissionResult(granted: Boolean) {
        shizukuStatus = readShizukuStatus()
        if (granted) {
            // The auto-enable reads the skip back from the repository, so an earlier "no" has to
            // be cleared and persisted before it runs, or it would bail out on its own record.
            scope.launch {
                setupState.set(SetupFlag.SHIZUKU_SKIPPED, false)
                checkRecovery()
                applyShizukuSetup(forceRetry = true)
            }
        } else {
            setFlag(SetupFlag.SHIZUKU_SKIPPED, true)
        }
    }

    /**
     * Runs the whole auto-enable: restricted settings, the accessibility service, and off
     * HyperOS the battery exemptions. It only starts once the two HyperOS switches are the
     * user's own confirmations, because Shizuku cannot read them back.
     */
    fun applyShizukuSetup(forceRetry: Boolean = false) {
        // The checks inside suspend on the record, so two callers could both get past them: the
        // job in flight is what really keeps one auto-enable at a time.
        if (shizukuSetupJob?.isActive == true) return
        shizukuSetupJob = scope.launch {
            if (shizukuAutoEnabling) return@launch
            shizukuStatus = readShizukuStatus()
            if (shizukuStatus != ShizukuSetupStatus.GRANTED) return@launch
            val currentRecord = runCatching { setupState.record.first() }.getOrNull() ?: record
            if (currentRecord.shizukuSkipped) return@launch
            if (!forceRetry && shizukuAutoEnableFailed) return@launch
            val hyperOs = NavigationModeReader.isHyperOsDevice()
            val batteryDone = batteryUnrestricted(context) || currentRecord.batteryConfirmed
            val manualFirstDone = !hyperOs || (currentRecord.autostartConfirmed && batteryDone)
            if (!manualFirstDone) return@launch
            val restrictedApplies = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            val restrictedDone = !restrictedApplies ||
                currentRecord.restrictedSettingsConfirmed ||
                currentRecord.serviceEverEnabled ||
                DiagnosticsCollector.isAccessibilityServiceEnabled(context) ||
                DiagnosticsCollector.isAccessibilityServiceSwitchedOn(context)
            val accessibilityDone = HyperGestureAccessibilityService.isRunning()
            val needsBattery = !hyperOs && !batteryDone
            // Nothing the shell could grant is left, so no process is spent on one.
            if (restrictedDone && accessibilityDone && !needsBattery) return@launch

            shizukuAutoEnabling = true
            shizukuAutoEnableFailed = false
            try {
                val ok = withContext(Dispatchers.IO) {
                    recoveryRunner.grantSetupPermissions(
                        restrictedSettingsApply = restrictedApplies,
                        includeBattery = !hyperOs,
                    )
                }
                if (!ok) {
                    shizukuAutoEnableFailed = true
                } else {
                    if (restrictedApplies) {
                        setupState.set(SetupFlag.RESTRICTED_SETTINGS_CONFIRMED, true)
                    }
                    // Android binds the service a moment after the shell writes the setting, so
                    // the live instance is polled briefly before calling the run a failure.
                    var serviceRunning = HyperGestureAccessibilityService.isRunning()
                    repeat(SHIZUKU_SERVICE_POLLS) {
                        if (!serviceRunning) {
                            delay(SHIZUKU_SERVICE_POLL_MS)
                            serviceRunning = HyperGestureAccessibilityService.isRunning()
                        }
                    }
                    batteryUnrestricted = batteryUnrestricted(context)
                    val batteryReady = hyperOs || batteryUnrestricted || currentRecord.batteryConfirmed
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
        if (Shizuku.pingBinder()) {
            runCatching {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
            }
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

    internal suspend fun observe() {
        scope.launch { settings.configuration.collect { configuration = it } }
        scope.launch { setupState.record.collect { record = it } }
        scope.launch { navigationRecovery.state.collect { recoveryState = it } }
        // UiAutomation, which uiautomator and screen readers use, unbinds the service for a moment.
        // So a stop shows only once it outlasts that, and a return shows at once.
        HyperGestureAccessibilityService.running.collectLatest { running ->
            if (!running) delay(STOP_GRACE_MS)
            // A live service is the proof the auto-enable asked for, so a failure is stale now.
            if (running) shizukuAutoEnableFailed = false
            refresh()
        }
    }
}

private const val STOP_GRACE_MS = 3_000L
private const val SHIZUKU_SERVICE_POLLS = 17
private const val SHIZUKU_SERVICE_POLL_MS = 150L
private val SHIZUKU_GATED_FLAGS = setOf(
    SetupFlag.AUTOSTART_CONFIRMED,
    SetupFlag.BATTERY_CONFIRMED,
    SetupFlag.SHIZUKU_SKIPPED,
)
internal const val SHIZUKU_PERMISSION_REQUEST = 8107

/** Keeps the write scope across rotation; only cleared when the activity finishes. */
internal class AppModelHost : ViewModel() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onCleared() = scope.cancel()
}

@Composable
internal fun rememberAppModel(): AppModel {
    val context = LocalContext.current
    val host: AppModelHost = viewModel()
    val model = remember {
        AppModel(
            context.applicationContext,
            GestureSettingsRepository(context.applicationContext),
            context.applicationContext.setupState,
            host.scope,
        )
    }
    LaunchedEffect(model) { model.observe() }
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
        val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQUEST) {
                model.onShizukuPermissionResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        onPauseOrDispose {
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionListener)
        }
    }
    return model
}
