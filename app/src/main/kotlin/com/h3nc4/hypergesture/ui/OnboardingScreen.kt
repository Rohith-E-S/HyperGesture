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

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.navigation.EnableRequestOutcome
import com.h3nc4.hypergesture.setup.EnableMethod
import com.h3nc4.hypergesture.setup.OnboardingPolicy
import com.h3nc4.hypergesture.setup.OnboardingStep
import com.h3nc4.hypergesture.setup.TileAddOutcome
import kotlinx.coroutines.delay

@Composable
internal fun OnboardingScreen(
    model: AppModel,
    canExitBack: Boolean,
    onExitBack: () -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val steps = OnboardingPolicy.steps()
    var stepName by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME.name) }
    val currentStep = runCatching { OnboardingStep.valueOf(stepName) }.getOrDefault(OnboardingStep.WELCOME)
    val stepIndex = steps.indexOf(currentStep).coerceAtLeast(0)

    var openedAppInfo by rememberSaveable { mutableStateOf(false) }
    var visitedAutostart by rememberSaveable { mutableStateOf(false) }
    var visitedBattery by rememberSaveable { mutableStateOf(false) }
    var sawServiceNotWorking by rememberSaveable { mutableStateOf(model.status != ServiceStatus.WORKING) }
    var autoAdvancedFromEnable by rememberSaveable { mutableStateOf(false) }
    var showShizukuDialog by rememberSaveable { mutableStateOf(false) }
    var tileOutcome by rememberSaveable(stateSaver = TileAddOutcomeSaver) {
        mutableStateOf<TileAddOutcome?>(
            TileAddOutcome.Unsupported.takeUnless { TileAddOutcome.promptAvailable(Build.VERSION.SDK_INT) },
        )
    }
    var navigationOutcome by rememberSaveable(stateSaver = EnableRequestOutcomeSaver) {
        mutableStateOf<EnableRequestOutcome?>(null)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        model.onNotificationPermissionResult(granted)
    }

    fun goTo(target: OnboardingStep) {
        stepName = target.name
    }

    fun finishFlow() {
        model.completeOnboarding()
        onComplete()
    }

    fun handleBack() {
        if (stepIndex > 0) {
            goTo(steps[stepIndex - 1])
        } else if (canExitBack) {
            onExitBack()
        }
    }

    BackHandler(enabled = stepIndex > 0 || canExitBack) {
        handleBack()
    }

    // Track when the service isn't live yet so re-running the guide with gestures active
    // doesn't immediately skip past the Enable step.
    LaunchedEffect(currentStep, model.status) {
        if (currentStep == OnboardingStep.ENABLE && model.status != ServiceStatus.WORKING) {
            sawServiceNotWorking = true
        }
    }

    // Once Accessibility becomes live, briefly confirm and advance to Keep Running.
    LaunchedEffect(currentStep, model.status, sawServiceNotWorking, autoAdvancedFromEnable) {
        if (sawServiceNotWorking &&
            OnboardingPolicy.shouldAutoAdvanceFromEnable(currentStep, model.status, autoAdvancedFromEnable)
        ) {
            autoAdvancedFromEnable = true
            delay(AUTO_ADVANCE_DELAY_MS)
            goTo(OnboardingStep.KEEP_RUNNING)
        }
    }

    val hyperOs = model.diagnostics.navigationIntegrationAvailable
    val restrictedApplies = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val restrictedDone = !restrictedApplies ||
        model.record.restrictedSettingsConfirmed ||
        model.record.serviceEverEnabled ||
        model.status != ServiceStatus.OFF
    val batteryDone = model.batteryUnrestricted || model.record.batteryConfirmed
    val enableMethod = model.enableMethod

    val bottomActions = computeBottomActions(
        step = currentStep,
        model = model,
        enableMethod = enableMethod,
        restrictedApplies = restrictedApplies,
        restrictedDone = restrictedDone,
        openedAppInfo = openedAppInfo,
        onGoTo = ::goTo,
        onFinish = ::finishFlow,
        onOpenAppInfo = {
            openedAppInfo = true
            openAppInfo(context)
        },
        onOpenAccessibility = { openAccessibility(context) },
        onOpenShizuku = { openShizuku(context) },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OnboardingTopBar(
            stepIndex = stepIndex,
            totalSteps = steps.size,
            showBack = stepIndex > 0 || canExitBack,
            showSkip = currentStep != OnboardingStep.FINISH,
            onBack = ::handleBack,
            onSkip = ::finishFlow,
            modifier = Modifier.widthIn(max = CONTENT_MAX_WIDTH),
        )

        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val slideIn = slideInHorizontally(tween(TRANSITION_MS, easing = FastOutSlowInEasing)) { width ->
                    if (forward) width / 5 else -width / 5
                } + fadeIn(tween(TRANSITION_MS))
                val slideOut = slideOutHorizontally(tween(TRANSITION_MS, easing = FastOutSlowInEasing)) { width ->
                    if (forward) -width / 5 else width / 5
                } + fadeOut(tween(TRANSITION_MS / 2))
                slideIn togetherWith slideOut
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "onboarding_step",
        ) { step ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = CONTENT_MAX_WIDTH)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    when (step) {
                        OnboardingStep.WELCOME -> WelcomeStep(hyperOs = hyperOs)
                        OnboardingStep.ENABLE -> EnableStep(
                            model = model,
                            enableMethod = enableMethod,
                            restrictedApplies = restrictedApplies,
                            restrictedDone = restrictedDone,
                            openedAppInfo = openedAppInfo,
                            autoAdvancing = sawServiceNotWorking && autoAdvancedFromEnable,
                            onOpenAppInfo = {
                                openedAppInfo = true
                                openAppInfo(context)
                            },
                            onOpenAccessibility = { openAccessibility(context) },
                            onShowShizukuInfo = { showShizukuDialog = true },
                            onRetryShizuku = { model.applyShizukuSetup(forceRetry = true) },
                        )
                        OnboardingStep.KEEP_RUNNING -> KeepRunningStep(
                            model = model,
                            hyperOs = hyperOs,
                            batteryDone = batteryDone,
                            visitedAutostart = visitedAutostart,
                            visitedBattery = visitedBattery,
                            onOpenAutostart = {
                                visitedAutostart = true
                                openAutostart(context)
                            },
                            onOpenBattery = {
                                visitedBattery = true
                                openAppInfo(context)
                            },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                        OnboardingStep.FINISH -> FinishStep(
                            model = model,
                            hyperOs = hyperOs,
                            tileOutcome = tileOutcome,
                            navigationOutcome = navigationOutcome,
                            onAddTile = {
                                requestTile(context) { tileOutcome = it }
                            },
                            onOpenNavigationSettings = {
                                model.hideNavigationBar { navigationOutcome = it }
                            },
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        OnboardingBottomBar(
            primaryLabel = bottomActions.primaryLabel,
            primaryEnabled = bottomActions.primaryEnabled,
            primaryLoading = bottomActions.primaryLoading,
            onPrimary = bottomActions.onPrimary,
            secondaryLabel = bottomActions.secondaryLabel,
            onSecondary = bottomActions.onSecondary,
        )
    }

    if (showShizukuDialog) {
        AlertDialog(
            onDismissRequest = { showShizukuDialog = false },
            title = { Text(stringResource(R.string.onboarding_shizuku_sheet_title)) },
            text = { Text(stringResource(R.string.onboarding_shizuku_sheet_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showShizukuDialog = false
                        openShizukuDownload(context)
                    },
                ) {
                    Text(stringResource(R.string.onboarding_shizuku_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { showShizukuDialog = false }) {
                    Text(stringResource(R.string.onboarding_shizuku_close))
                }
            },
        )
    }
}

private data class BottomActions(
    val primaryLabel: String,
    val primaryEnabled: Boolean = true,
    val primaryLoading: Boolean = false,
    val onPrimary: () -> Unit,
    val secondaryLabel: String? = null,
    val onSecondary: (() -> Unit)? = null,
)

@Composable
private fun computeBottomActions(
    step: OnboardingStep,
    model: AppModel,
    enableMethod: EnableMethod,
    restrictedApplies: Boolean,
    restrictedDone: Boolean,
    openedAppInfo: Boolean,
    onGoTo: (OnboardingStep) -> Unit,
    onFinish: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenShizuku: () -> Unit,
): BottomActions = when (step) {
    OnboardingStep.WELCOME -> BottomActions(
        primaryLabel = stringResource(R.string.onboarding_get_started),
        onPrimary = { onGoTo(OnboardingStep.ENABLE) },
    )
    OnboardingStep.ENABLE -> when {
        model.status == ServiceStatus.WORKING -> BottomActions(
            primaryLabel = stringResource(R.string.onboarding_continue),
            onPrimary = { onGoTo(OnboardingStep.KEEP_RUNNING) },
        )
        model.shizukuAutoEnabling -> BottomActions(
            primaryLabel = stringResource(R.string.step_shizuku_applying),
            primaryEnabled = false,
            primaryLoading = true,
            onPrimary = {},
        )
        model.status == ServiceStatus.STOPPED -> BottomActions(
            primaryLabel = stringResource(R.string.onboarding_enable_open_accessibility),
            onPrimary = onOpenAccessibility,
            secondaryLabel = stringResource(R.string.onboarding_finish_later),
            onSecondary = onFinish,
        )
        enableMethod == EnableMethod.SHIZUKU_AUTO -> BottomActions(
            primaryLabel = stringResource(R.string.action_apply),
            onPrimary = { model.applyShizukuSetup(forceRetry = true) },
            secondaryLabel = stringResource(R.string.onboarding_set_up_manually),
            onSecondary = { model.skipShizukuSetup() },
        )
        enableMethod == EnableMethod.SHIZUKU_GRANT -> BottomActions(
            primaryLabel = stringResource(R.string.onboarding_enable_grant_shizuku),
            onPrimary = { model.requestShizukuPermission() },
            secondaryLabel = stringResource(R.string.onboarding_set_up_manually),
            onSecondary = { model.skipShizukuSetup() },
        )
        enableMethod == EnableMethod.SHIZUKU_START -> BottomActions(
            primaryLabel = stringResource(R.string.action_open_shizuku),
            onPrimary = onOpenShizuku,
            secondaryLabel = stringResource(R.string.onboarding_set_up_manually),
            onSecondary = { model.skipShizukuSetup() },
        )
        else -> {
            val needRestrictedFirst = restrictedApplies && !restrictedDone && !openedAppInfo
            BottomActions(
                primaryLabel = stringResource(
                    if (needRestrictedFirst) R.string.action_open_app_info else R.string.onboarding_enable_open_accessibility,
                ),
                onPrimary = if (needRestrictedFirst) onOpenAppInfo else onOpenAccessibility,
                secondaryLabel = stringResource(R.string.onboarding_skip_for_now),
                onSecondary = { onGoTo(OnboardingStep.KEEP_RUNNING) },
            )
        }
    }
    OnboardingStep.KEEP_RUNNING -> BottomActions(
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = { onGoTo(OnboardingStep.FINISH) },
        secondaryLabel = stringResource(R.string.onboarding_skip_for_now),
        onSecondary = { onGoTo(OnboardingStep.FINISH) },
    )
    OnboardingStep.FINISH -> BottomActions(
        primaryLabel = stringResource(R.string.onboarding_done),
        onPrimary = onFinish,
    )
}

internal const val TRANSITION_MS = 220
private const val AUTO_ADVANCE_DELAY_MS = 700L
