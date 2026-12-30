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

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.h3nc4.hypergesture.diagnostics.Diagnostics
import com.h3nc4.hypergesture.diagnostics.DiagnosticsCollector
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.SetupFacts
import com.h3nc4.hypergesture.setup.SetupRecord
import com.h3nc4.hypergesture.setup.ShizukuSetupSignals
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import com.h3nc4.hypergesture.setup.setupState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import rikka.shizuku.Shizuku

/** Android 13 greys the Accessibility switch out until restricted settings are allowed. */
internal val RESTRICTED_SETTINGS_APPLY = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal const val SHIZUKU_PERMISSION_REQUEST = 8107

/** Everything a resume reads off the device before any of it is shown. */
internal data class RefreshSnapshot(
    val diagnostics: Diagnostics,
    val shizukuStatus: ShizukuSetupStatus,
    val shizukuInstalled: Boolean,
    val usageAccess: Boolean,
    val assistant: Assistant,
    val batteryUnrestricted: Boolean,
    val notificationPermissionGranted: Boolean,
)

internal fun readRefreshSnapshot(context: Context): RefreshSnapshot = RefreshSnapshot(
    diagnostics = DiagnosticsCollector.collect(context),
    shizukuStatus = readShizukuStatus(),
    shizukuInstalled = isShizukuInstalled(context),
    usageAccess = hasUsageAccess(context),
    assistant = readAssistant(context),
    batteryUnrestricted = batteryUnrestricted(context),
    notificationPermissionGranted = hasNotificationPermission(context),
)

internal fun readShizukuStatus(): ShizukuSetupStatus = when (SystemShizukuGateway.availability()) {
    ShizukuAvailability.Available -> ShizukuSetupStatus.GRANTED
    ShizukuAvailability.PermissionDenied -> ShizukuSetupStatus.PERMISSION_REQUIRED
    ShizukuAvailability.BinderDown -> ShizukuSetupStatus.UNAVAILABLE
}

internal fun buildSetupFacts(
    record: SetupRecord,
    diagnostics: Diagnostics,
    status: ServiceStatus,
    batteryUnrestricted: Boolean,
    shizukuStatus: ShizukuSetupStatus,
    shizukuInstalled: Boolean,
    shizukuSkipped: Boolean,
    shizukuAutoEnableFailed: Boolean,
): SetupFacts = SetupFacts(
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
    shizukuSkipped = shizukuSkipped,
    shizukuAutoEnableFailed = shizukuAutoEnableFailed,
)

internal fun buildShizukuSignals(
    gesturesEnabled: Boolean,
    shizukuStatus: ShizukuSetupStatus,
    record: SetupRecord,
    shizukuPermissionDenied: Boolean,
    shizukuAutoEnableFailed: Boolean,
    shizukuAutoEnabling: Boolean,
    accessibilityDone: Boolean,
    batteryDone: Boolean,
    hyperOs: Boolean,
): ShizukuSetupSignals = ShizukuSetupSignals(
    gesturesEnabled = gesturesEnabled,
    shizukuStatus = shizukuStatus,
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
