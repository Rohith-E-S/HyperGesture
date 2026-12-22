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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.navigation.EnableRequestOutcome
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.RecoveryStatus
import com.h3nc4.hypergesture.setup.EnableMethod
import com.h3nc4.hypergesture.setup.OnboardingPolicy
import com.h3nc4.hypergesture.setup.OnboardingStep
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import com.h3nc4.hypergesture.setup.TileAddOutcome
import com.h3nc4.hypergesture.ui.theme.onSuccessContainer
import com.h3nc4.hypergesture.ui.theme.onWarningContainer
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.successContainer
import com.h3nc4.hypergesture.ui.theme.warningContainer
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

    // Step backward cleanly within the walkthrough before leaving.
    BackHandler(enabled = stepIndex > 0 || canExitBack) {
        handleBack()
    }

    // Record when the service isn't working yet so re-running the guide with gestures already
    // live does not immediately skip past the Enable step.
    LaunchedEffect(currentStep, model.status) {
        if (currentStep == OnboardingStep.ENABLE && model.status != ServiceStatus.WORKING) {
            sawServiceNotWorking = true
        }
    }

    // Once Accessibility transitions to running, celebrate briefly and glide to Keep Running.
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
    ) {
        OnboardingTopBar(
            stepIndex = stepIndex,
            totalSteps = steps.size,
            showBack = stepIndex > 0 || canExitBack,
            showSkip = currentStep != OnboardingStep.FINISH,
            onBack = ::handleBack,
            onSkip = ::finishFlow,
        )

        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val slideIn = slideInHorizontally(tween(TRANSITION_MS)) { width ->
                    if (forward) width / 4 else -width / 4
                } + fadeIn(tween(TRANSITION_MS))
                val slideOut = slideOutHorizontally(tween(TRANSITION_MS)) { width ->
                    if (forward) -width / 4 else width / 4
                } + fadeOut(tween(TRANSITION_MS))
                slideIn togetherWith slideOut
            },
            modifier = Modifier.weight(1f),
            label = "onboarding_step",
        ) { step ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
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

@Composable
private fun OnboardingTopBar(
    stepIndex: Int,
    totalSteps: Int,
    showBack: Boolean,
    showSkip: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(64.dp), contentAlignment = Alignment.CenterStart) {
            if (showBack) {
                IconButton(onClick = onBack, modifier = Modifier.testTag(TestTags.NAV_BACK)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_navigate_up),
                    )
                }
            }
        }

        // Segmented step progress bar
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(totalSteps) { index ->
                val active = index <= stepIndex
                val color by animateColorAsState(
                    targetValue = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    animationSpec = tween(TRANSITION_MS),
                    label = "segment_color",
                )
                Box(
                    modifier = Modifier
                        .height(4.dp)
                        .width(if (index == stepIndex) 28.dp else 14.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }

        Box(modifier = Modifier.width(64.dp), contentAlignment = Alignment.CenterEnd) {
            if (showSkip) {
                TextButton(
                    onClick = onSkip,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag(TestTags.ONBOARDING_SKIP),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_skip),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingBottomBar(
    primaryLabel: String,
    primaryEnabled: Boolean,
    primaryLoading: Boolean,
    onPrimary: () -> Unit,
    secondaryLabel: String?,
    onSecondary: (() -> Unit)?,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = onPrimary,
                    enabled = primaryEnabled,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag(TestTags.ONBOARDING_PRIMARY),
                ) {
                    if (primaryLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (secondaryLabel != null && onSecondary != null) {
                    TextButton(
                        onClick = onSecondary,
                        modifier = Modifier.testTag(TestTags.ONBOARDING_SECONDARY),
                    ) {
                        Text(
                            text = secondaryLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeStep(hyperOs: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GesturePhoneHero()
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(
                if (hyperOs) {
                    R.string.onboarding_welcome_title_hyperos
                } else {
                    R.string.onboarding_welcome_title_generic
                },
            ),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(
                if (hyperOs) {
                    R.string.onboarding_welcome_body_hyperos
                } else {
                    R.string.onboarding_welcome_body_generic
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GestureSummaryPill(stringResource(R.string.onboarding_pill_back))
            GestureSummaryPill(stringResource(R.string.onboarding_pill_home))
            GestureSummaryPill(stringResource(R.string.onboarding_pill_recents))
        }
        Spacer(modifier = Modifier.height(24.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(14.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.onboarding_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GestureSummaryPill(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun EnableStep(
    model: AppModel,
    enableMethod: EnableMethod,
    restrictedApplies: Boolean,
    restrictedDone: Boolean,
    openedAppInfo: Boolean,
    autoAdvancing: Boolean,
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onShowShizukuInfo: () -> Unit,
    onRetryShizuku: () -> Unit,
) {
    val isWorking = model.status == ServiceStatus.WORKING
    val isStopped = model.status == ServiceStatus.STOPPED
    val showShizukuCard = !isWorking && !isStopped && enableMethod != EnableMethod.MANUAL
    val focusStep2 = !restrictedApplies || restrictedDone || openedAppInfo

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StepHeader(
            stepNumber = 2,
            totalSteps = OnboardingPolicy.steps().size,
            title = stringResource(R.string.onboarding_enable_title),
            subtitle = stringResource(
                when {
                    isWorking -> R.string.onboarding_enable_running_subtitle
                    showShizukuCard -> R.string.onboarding_enable_subtitle_shizuku
                    restrictedApplies -> R.string.onboarding_enable_subtitle_manual
                    else -> R.string.onboarding_enable_subtitle_manual_legacy
                },
            ),
        )

        when {
            isWorking -> {
                Surface(
                    color = successContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SuccessCheckBadge()
                        Text(
                            text = stringResource(R.string.onboarding_enable_running_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = onSuccessContainer,
                        )
                        Text(
                            text = stringResource(
                                if (autoAdvancing) {
                                    R.string.onboarding_enable_running_body
                                } else {
                                    R.string.onboarding_enable_running_ready_body
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = onSuccessContainer.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            isStopped -> {
                WarningNoticeCard(
                    title = stringResource(R.string.onboarding_enable_stopped_title),
                    body = stringResource(R.string.onboarding_enable_stopped_body),
                )
            }
            showShizukuCard -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (model.shizukuAutoEnabling) {
                            CircularProgressIndicator(modifier = Modifier.size(48.dp), strokeWidth = 3.dp)
                        } else {
                            AutoSetupBadge()
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                text = stringResource(R.string.onboarding_shizuku_badge),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = stringResource(
                                when {
                                    model.shizukuAutoEnabling -> R.string.step_shizuku_applying
                                    enableMethod == EnableMethod.SHIZUKU_AUTO -> R.string.onboarding_enable_card_shizuku_auto
                                    enableMethod == EnableMethod.SHIZUKU_GRANT -> R.string.onboarding_enable_card_shizuku_grant
                                    else -> R.string.onboarding_enable_card_shizuku_start
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            else -> {
                if (model.shizukuAutoEnableFailed) {
                    WarningNoticeCard(
                        title = stringResource(R.string.onboarding_enable_failed_title),
                        body = stringResource(R.string.onboarding_enable_failed_body),
                        actionLabel = stringResource(R.string.action_retry).takeIf {
                            model.shizukuStatus == ShizukuSetupStatus.GRANTED
                        },
                        onAction = onRetryShizuku,
                    )
                }

                if (restrictedApplies) {
                    NumberedActionCard(
                        number = 1,
                        title = stringResource(R.string.step_restricted),
                        body = stringResource(R.string.step_restricted_body),
                        hint = stringResource(R.string.onboarding_enable_step_restricted_path),
                        done = restrictedDone,
                        highlighted = !focusStep2,
                        actionLabel = stringResource(R.string.action_open_app_info),
                        onAction = onOpenAppInfo,
                        secondaryLabel = stringResource(R.string.action_i_did_it).takeIf { !restrictedDone },
                        onSecondary = { model.setFlag(SetupFlag.RESTRICTED_SETTINGS_CONFIRMED, true) },
                    )
                }

                NumberedActionCard(
                    number = if (restrictedApplies) 2 else 1,
                    title = stringResource(R.string.step_accessibility),
                    body = stringResource(R.string.step_accessibility_body),
                    hint = stringResource(R.string.onboarding_enable_step_accessibility_path),
                    done = false,
                    highlighted = focusStep2,
                    actionLabel = stringResource(R.string.onboarding_enable_open_accessibility),
                    onAction = onOpenAccessibility,
                )

                // Quiet optional link for users who already have or want Shizuku.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (model.shizukuInstalled) {
                        TextButton(onClick = { model.useShizukuSetup() }) {
                            Text(
                                text = stringResource(R.string.onboarding_have_shizuku),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else {
                        TextButton(onClick = onShowShizukuInfo) {
                            Text(
                                text = stringResource(R.string.onboarding_have_shizuku),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeepRunningStep(
    model: AppModel,
    hyperOs: Boolean,
    batteryDone: Boolean,
    visitedAutostart: Boolean,
    visitedBattery: Boolean,
    onOpenAutostart: () -> Unit,
    onOpenBattery: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ReliabilityShieldBadge()
        }
        StepHeader(
            stepNumber = 3,
            totalSteps = OnboardingPolicy.steps().size,
            title = stringResource(
                if (hyperOs) {
                    R.string.onboarding_keep_running_title_hyperos
                } else {
                    R.string.onboarding_keep_running_title_generic
                },
            ),
            subtitle = stringResource(
                if (hyperOs) {
                    R.string.onboarding_keep_running_body_hyperos
                } else {
                    R.string.onboarding_keep_running_body_generic
                },
            ),
            centered = true,
        )

        var number = 1
        if (hyperOs) {
            val autostartDone = model.record.autostartConfirmed
            val promptAutostartDone = visitedAutostart && !autostartDone
            NumberedActionCard(
                number = number++,
                title = stringResource(R.string.step_autostart),
                body = stringResource(R.string.step_autostart_body),
                done = autostartDone,
                highlighted = !autostartDone,
                actionLabel = stringResource(
                    when {
                        autostartDone -> R.string.onboarding_action_marked_done
                        promptAutostartDone -> R.string.action_i_did_it
                        else -> R.string.onboarding_action_open
                    },
                ),
                onAction = if (promptAutostartDone) {
                    { model.setFlag(SetupFlag.AUTOSTART_CONFIRMED, true) }
                } else {
                    onOpenAutostart
                },
                secondaryLabel = when {
                    autostartDone -> stringResource(R.string.action_undo)
                    promptAutostartDone -> stringResource(R.string.onboarding_action_reopen)
                    else -> stringResource(R.string.action_i_did_it)
                },
                onSecondary = if (promptAutostartDone) {
                    onOpenAutostart
                } else {
                    { model.setFlag(SetupFlag.AUTOSTART_CONFIRMED, !autostartDone) }
                },
            )
        }

        val promptBatteryDone = visitedBattery && !batteryDone && !model.batteryUnrestricted
        NumberedActionCard(
            number = number++,
            title = stringResource(R.string.step_battery),
            body = stringResource(R.string.step_battery_body),
            done = batteryDone,
            highlighted = !batteryDone && (!hyperOs || model.record.autostartConfirmed),
            actionLabel = stringResource(
                when {
                    batteryDone -> R.string.onboarding_action_marked_done
                    promptBatteryDone -> R.string.action_i_did_it
                    else -> R.string.onboarding_action_open
                },
            ),
            onAction = if (promptBatteryDone) {
                { model.setFlag(SetupFlag.BATTERY_CONFIRMED, true) }
            } else {
                onOpenBattery
            },
            secondaryLabel = when {
                model.batteryUnrestricted -> null
                model.record.batteryConfirmed -> stringResource(R.string.action_undo)
                promptBatteryDone -> stringResource(R.string.onboarding_action_reopen)
                else -> stringResource(R.string.action_i_did_it)
            },
            onSecondary = when {
                model.batteryUnrestricted -> null
                promptBatteryDone -> onOpenBattery
                else -> {
                    { model.setFlag(SetupFlag.BATTERY_CONFIRMED, !model.record.batteryConfirmed) }
                }
            },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifyDone = model.notificationPermissionGranted
            NumberedActionCard(
                number = number,
                title = stringResource(R.string.onboarding_notify_title),
                body = stringResource(R.string.onboarding_notify_body),
                done = notifyDone,
                highlighted = false,
                actionLabel = stringResource(
                    if (notifyDone) R.string.onboarding_action_allowed else R.string.onboarding_action_allow,
                ),
                actionEnabled = !notifyDone,
                onAction = onRequestNotifications,
                badge = stringResource(R.string.onboarding_optional_badge),
            )
        }
    }
}

@Composable
private fun FinishStep(
    model: AppModel,
    hyperOs: Boolean,
    tileOutcome: TileAddOutcome?,
    navigationOutcome: EnableRequestOutcome?,
    onAddTile: () -> Unit,
    onOpenNavigationSettings: () -> Unit,
) {
    val ready = model.status == ServiceStatus.WORKING
    val tileAdded = model.record.tileAdded
    val barHidden = model.diagnostics.navigationMode == NavigationMode.GESTURAL
    val canPromptTile = TileAddOutcome.promptAvailable(Build.VERSION.SDK_INT)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (ready) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SuccessCheckBadge()
            }
        }
        StepHeader(
            stepNumber = 4,
            totalSteps = OnboardingPolicy.steps().size,
            title = stringResource(
                if (ready) R.string.onboarding_finish_title_ready else R.string.onboarding_finish_title_skipped,
            ),
            subtitle = stringResource(
                if (ready) R.string.onboarding_finish_body_ready else R.string.onboarding_finish_body_skipped,
            ),
            centered = ready,
        )

        // Compact visual gesture cheat sheet
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_try_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                GestureGuideRow(
                    kind = MiniGestureKind.BACK,
                    title = stringResource(R.string.gesture_back_name),
                    subtitle = stringResource(R.string.onboarding_try_back),
                )
                GestureGuideRow(
                    kind = MiniGestureKind.HOME,
                    title = stringResource(R.string.value_home_label),
                    subtitle = stringResource(R.string.onboarding_try_home),
                )
                GestureGuideRow(
                    kind = MiniGestureKind.RECENTS,
                    title = stringResource(R.string.value_recents_label),
                    subtitle = stringResource(R.string.onboarding_try_recents),
                )
            }
        }

        Text(
            text = stringResource(R.string.onboarding_extras_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )

        ExtraActionCard(
            title = stringResource(R.string.onboarding_tile_title),
            body = stringResource(R.string.onboarding_tile_body),
            outcome = tileOutcome?.let { tileOutcomeMessage(it) },
            done = tileAdded,
            actionLabel = stringResource(
                if (tileAdded) R.string.chip_done else R.string.action_add_tile,
            ),
            actionVisible = tileAdded || canPromptTile,
            onAction = onAddTile,
        )

        if (hyperOs) {
            val needsTileFirst = !tileAdded && !barHidden
            val useShizuku = model.canHideNavigationBarWithShizuku
            ExtraActionCard(
                title = stringResource(R.string.onboarding_nav_bar_title),
                body = stringResource(
                    when {
                        needsTileFirst -> R.string.onboarding_nav_bar_safety_hint
                        useShizuku -> R.string.onboarding_nav_bar_body_shizuku
                        else -> R.string.onboarding_nav_bar_body
                    },
                ),
                outcome = navigationOutcome?.let { enableOutcomeMessage(it) },
                done = barHidden,
                actionLabel = stringResource(
                    when {
                        barHidden -> R.string.step_navigation_bar_done
                        model.hidingNavigationBar -> R.string.action_hiding_navigation_bar
                        useShizuku -> R.string.action_hide_navigation_bar
                        else -> R.string.action_open_navigation_settings
                    },
                ),
                actionEnabled = !barHidden && !needsTileFirst && !model.hidingNavigationBar,
                onAction = onOpenNavigationSettings,
            )

            if (model.shizukuInstalled || model.shizukuStatus != ShizukuSetupStatus.UNAVAILABLE) {
                val recovery = model.recoveryState
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.onboarding_recovery_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.onboarding_recovery_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = recovery.enabled,
                                onCheckedChange = { model.setRecoveryEnabled(it) },
                            )
                        }
                        if (recovery.enabled) {
                            val hintRes = when (recovery.status) {
                                RecoveryStatus.VERIFIED -> R.string.onboarding_recovery_hint_active
                                RecoveryStatus.SHIZUKU_UNAVAILABLE -> R.string.onboarding_recovery_hint_unavailable
                                RecoveryStatus.SETUP_INCOMPLETE -> R.string.onboarding_recovery_hint_setup
                                RecoveryStatus.PERMISSION_DENIED -> R.string.recovery_status_permission
                                else -> null
                            }
                            hintRes?.let {
                                Text(
                                    text = stringResource(it),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (recovery.status == RecoveryStatus.VERIFIED) {
                                        success
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                            if (recovery.status == RecoveryStatus.PERMISSION_DENIED) {
                                OutlinedButton(onClick = model::requestShizukuPermission) {
                                    Text(stringResource(R.string.onboarding_enable_grant_shizuku))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepHeader(
    stepNumber: Int,
    totalSteps: Int,
    title: String,
    subtitle: String,
    centered: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.onboarding_step_label, stepNumber, totalSteps),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumberedActionCard(
    number: Int,
    title: String,
    body: String,
    hint: String? = null,
    badge: String? = null,
    done: Boolean,
    highlighted: Boolean,
    actionLabel: String,
    actionEnabled: Boolean = true,
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val border = when {
        done -> BorderStroke(1.dp, success.copy(alpha = 0.45f))
        highlighted -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
    val container = when {
        done -> successContainer.copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        color = container,
        shape = RoundedCornerShape(18.dp),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                done -> successContainer
                                highlighted -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = onSuccessContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text(
                            text = number.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (highlighted) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        badge?.let {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    hint?.let {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 40.dp),
            ) {
                if (done) {
                    OutlinedButton(onClick = onAction, enabled = actionEnabled) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(actionLabel)
                    }
                } else {
                    OutlinedButton(onClick = onAction, enabled = actionEnabled) {
                        Text(actionLabel)
                    }
                }
                if (secondaryLabel != null && onSecondary != null) {
                    TextButton(onClick = onSecondary) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun WarningNoticeCard(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        color = warningContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = onWarningContainer,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = onWarningContainer,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = onWarningContainer.copy(alpha = 0.9f),
                )
                if (actionLabel != null && onAction != null) {
                    TextButton(
                        onClick = onAction,
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(actionLabel, color = onWarningContainer, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureGuideRow(
    kind: MiniGestureKind,
    title: String,
    subtitle: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MiniGestureIcon(kind = kind)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExtraActionCard(
    title: String,
    body: String,
    outcome: String? = null,
    done: Boolean,
    actionLabel: String,
    actionVisible: Boolean = true,
    actionEnabled: Boolean = !done,
    onAction: () -> Unit,
) {
    Surface(
        color = if (done) successContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = if (done) BorderStroke(1.dp, success.copy(alpha = 0.45f)) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (done) {
                    StatusChip(stringResource(R.string.chip_done), Tone.GOOD)
                }
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            outcome?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (actionVisible && !done) {
                OutlinedButton(onClick = onAction, enabled = actionEnabled) {
                    Text(actionLabel)
                }
            }
        }
    }
}

private const val TRANSITION_MS = 260
private const val AUTO_ADVANCE_DELAY_MS = 700L
