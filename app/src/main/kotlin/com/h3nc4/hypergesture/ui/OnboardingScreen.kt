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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.successContainer
import com.h3nc4.hypergesture.ui.theme.warning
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

@Composable
private fun OnboardingTopBar(
    stepIndex: Int,
    totalSteps: Int,
    showBack: Boolean,
    showSkip: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progressLabel = stringResource(R.string.onboarding_step_label, stepIndex + 1, totalSteps)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            IconButton(onClick = onBack, modifier = Modifier.testTag(TestTags.NAV_BACK)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_navigate_up),
                )
            }
        } else {
            Spacer(modifier = Modifier.width(12.dp))
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = progressLabel },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(totalSteps) { index ->
                val color by animateColorAsState(
                    targetValue = if (index <= stepIndex) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    animationSpec = tween(TRANSITION_MS),
                    label = "segment_color",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }

        if (showSkip) {
            TextButton(
                onClick = onSkip,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.testTag(TestTags.ONBOARDING_SKIP),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_skip),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Spacer(modifier = Modifier.width(12.dp))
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
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .widthIn(max = CONTENT_MAX_WIDTH)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = onPrimary,
                    enabled = primaryEnabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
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
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.ONBOARDING_SECONDARY),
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

@Composable
private fun WelcomeStep(hyperOs: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        GestureEdgeCanvas(
            interactive = true,
            showIdleCue = true,
            height = 228.dp,
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(
                    if (hyperOs) {
                        R.string.onboarding_welcome_title_hyperos
                    } else {
                        R.string.onboarding_welcome_title_generic
                    },
                ),
                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.4).sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(
                    if (hyperOs) {
                        R.string.onboarding_welcome_body_hyperos
                    } else {
                        R.string.onboarding_welcome_body_generic
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        GestureKeyRow()

        Text(
            text = stringResource(R.string.onboarding_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        StepHeader(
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
                GroupedPanel {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(successContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = onSuccessContainer,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.onboarding_enable_running_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            isStopped -> {
                NoticeStrip(
                    title = stringResource(R.string.onboarding_enable_stopped_title),
                    body = stringResource(R.string.onboarding_enable_stopped_body),
                )
            }
            showShizukuCard -> {
                ShizukuStatusPanel(
                    model = model,
                    enableMethod = enableMethod,
                    restrictedApplies = restrictedApplies,
                )
            }
            else -> {
                if (model.shizukuAutoEnableFailed) {
                    NoticeStrip(
                        title = stringResource(R.string.onboarding_enable_failed_title),
                        body = stringResource(R.string.onboarding_enable_failed_body),
                        actionLabel = stringResource(R.string.action_retry).takeIf {
                            model.shizukuStatus == ShizukuSetupStatus.GRANTED
                        },
                        onAction = onRetryShizuku,
                    )
                }

                GroupedPanel {
                    if (restrictedApplies) {
                        ChecklistRow(
                            number = 1,
                            title = stringResource(R.string.step_restricted),
                            body = stringResource(R.string.step_restricted_body),
                            hint = stringResource(R.string.onboarding_enable_step_restricted_path),
                            done = restrictedDone,
                            active = !focusStep2,
                            showChevron = focusStep2,
                            onRowClick = onOpenAppInfo,
                            secondaryLabel = stringResource(R.string.action_i_did_it).takeIf { !restrictedDone },
                            onSecondary = { model.setFlag(SetupFlag.RESTRICTED_SETTINGS_CONFIRMED, true) },
                        )
                        RowDivider()
                    }

                    ChecklistRow(
                        number = if (restrictedApplies) 2 else 1,
                        title = stringResource(R.string.step_accessibility),
                        body = stringResource(R.string.step_accessibility_body),
                        hint = stringResource(R.string.onboarding_enable_step_accessibility_path),
                        done = false,
                        active = focusStep2,
                        showChevron = !focusStep2,
                        onRowClick = onOpenAccessibility,
                    )
                }

                if (!model.shizukuAutoEnableFailed) {
                    NoticeStrip(
                        title = stringResource(R.string.onboarding_no_shizuku_warning_title),
                        body = stringResource(R.string.onboarding_no_shizuku_warning_body),
                        actionLabel = stringResource(
                            if (model.shizukuInstalled) R.string.action_use_shizuku else R.string.onboarding_shizuku_download,
                        ),
                        onAction = if (model.shizukuInstalled) {
                            { model.useShizukuSetup() }
                        } else {
                            onShowShizukuInfo
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ShizukuStatusPanel(
    model: AppModel,
    enableMethod: EnableMethod,
    restrictedApplies: Boolean,
) {
    val statusDotColor = when {
        model.shizukuAutoEnabling -> MaterialTheme.colorScheme.primary
        enableMethod == EnableMethod.SHIZUKU_AUTO -> success
        else -> warning
    }
    val statusLabel = when {
        model.shizukuAutoEnabling -> R.string.step_shizuku_applying
        enableMethod == EnableMethod.SHIZUKU_AUTO -> R.string.onboarding_shizuku_state_ready
        enableMethod == EnableMethod.SHIZUKU_GRANT -> R.string.onboarding_shizuku_state_permission
        else -> R.string.onboarding_shizuku_state_stopped
    }
    val detail = when {
        model.shizukuAutoEnabling -> R.string.step_shizuku_applying
        enableMethod == EnableMethod.SHIZUKU_AUTO -> R.string.onboarding_enable_card_shizuku_auto
        enableMethod == EnableMethod.SHIZUKU_GRANT -> R.string.onboarding_enable_card_shizuku_grant
        else -> R.string.onboarding_enable_card_shizuku_start
    }

    GroupedPanel {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (model.shizukuAutoEnabling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    StatusDot(color = statusDotColor)
                }
                Text(
                    text = stringResource(statusLabel),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = stringResource(detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RowDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_shizuku_will_enable),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (restrictedApplies) {
                Text(
                    text = stringResource(R.string.step_restricted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = stringResource(R.string.step_accessibility),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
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
    val autostartDone = model.record.autostartConfirmed
    val requiredTotal = if (hyperOs) 2 else 1
    val requiredDone = (if (hyperOs && autostartDone) 1 else 0) + (if (batteryDone) 1 else 0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        StepHeader(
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
            statusEyebrow = stringResource(R.string.setup_progress_ratio, requiredDone, requiredTotal),
            statusDotColor = if (requiredDone == requiredTotal) success else MaterialTheme.colorScheme.primary,
        )

        GroupedPanel {
            var number = 1
            if (hyperOs) {
                val promptAutostartDone = visitedAutostart && !autostartDone
                ChecklistRow(
                    number = number++,
                    title = stringResource(R.string.step_autostart),
                    body = stringResource(R.string.step_autostart_body),
                    done = autostartDone,
                    active = !autostartDone,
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
                RowDivider()
            }

            val promptBatteryDone = visitedBattery && !batteryDone && !model.batteryUnrestricted
            ChecklistRow(
                number = number++,
                title = stringResource(R.string.step_battery),
                body = stringResource(R.string.step_battery_body),
                done = batteryDone,
                active = !batteryDone && (!hyperOs || autostartDone),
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
                RowDivider()
                val notifyDone = model.notificationPermissionGranted
                ChecklistRow(
                    number = number,
                    title = stringResource(R.string.onboarding_notify_title),
                    optionalLabel = stringResource(R.string.onboarding_optional_badge),
                    body = stringResource(R.string.onboarding_notify_body),
                    done = notifyDone,
                    active = false,
                    actionLabel = stringResource(
                        if (notifyDone) R.string.onboarding_action_allowed else R.string.onboarding_action_allow,
                    ),
                    actionEnabled = !notifyDone,
                    onAction = onRequestNotifications,
                )
            }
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        StepHeader(
            title = stringResource(
                if (ready) R.string.onboarding_finish_title_ready else R.string.onboarding_finish_title_skipped,
            ),
            subtitle = stringResource(
                if (ready) R.string.onboarding_finish_body_ready else R.string.onboarding_finish_body_skipped,
            ),
            statusEyebrow = stringResource(
                if (ready) R.string.status_active else R.string.status_inactive,
            ),
            statusDotColor = if (ready) success else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GestureEdgeCanvas(
                interactive = true,
                height = 192.dp,
                showHintCaption = true,
            )
            GestureKeyRow()
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.onboarding_extras_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            GroupedPanel {
                ExtraRow(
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
                    RowDivider()
                    val needsTileFirst = !tileAdded && !barHidden
                    val useShizuku = model.canHideNavigationBarWithShizuku
                    ExtraRow(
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
                        doneLabel = stringResource(R.string.step_navigation_bar_done),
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
                        RowDivider()
                        val recovery = model.recoveryState
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = recovery.enabled,
                                    role = Role.Switch,
                                    onValueChange = { model.setRecoveryEnabled(it) },
                                )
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
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.onboarding_recovery_title),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.onboarding_recovery_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = recovery.enabled,
                                    onCheckedChange = null,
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
                                    OutlinedButton(
                                        onClick = model::requestShizukuPermission,
                                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                                    ) {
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
}

@Composable
private fun StepHeader(
    title: String,
    subtitle: String,
    statusEyebrow: String? = null,
    statusDotColor: Color? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (statusEyebrow != null && statusDotColor != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusDot(color = statusDotColor)
                Text(
                    text = statusEyebrow,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.25).sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GroupedPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun NoticeStrip(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(warning),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = warning,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (actionLabel != null && onAction != null) {
                        TextButton(
                            onClick = onAction,
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) {
                            Text(
                                text = actionLabel,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChecklistRow(
    number: Int,
    title: String,
    body: String,
    optionalLabel: String? = null,
    hint: String? = null,
    done: Boolean,
    active: Boolean,
    showChevron: Boolean = false,
    onRowClick: (() -> Unit)? = null,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val largeFont = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    val rowModifier = if (onRowClick != null) {
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    }

    Column(
        modifier = rowModifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            done -> successContainer
                            active -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = onSuccessContainer,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Text(
                        text = number.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    optionalLabel?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                hint?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        val hasPrimary = actionLabel != null && onAction != null
        val hasSecondary = secondaryLabel != null && onSecondary != null
        if (hasPrimary || hasSecondary) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = if (largeFont) Modifier else Modifier.padding(start = 36.dp),
            ) {
                if (hasPrimary) {
                    OutlinedButton(
                        onClick = onAction,
                        enabled = actionEnabled,
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        if (done) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(actionLabel)
                    }
                }
                if (hasSecondary) {
                    TextButton(onClick = onSecondary) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraRow(
    title: String,
    body: String,
    outcome: String? = null,
    done: Boolean,
    doneLabel: String = stringResource(R.string.chip_done),
    actionLabel: String,
    actionVisible: Boolean = true,
    actionEnabled: Boolean = !done,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (done) {
                StatusChip(doneLabel, Tone.GOOD)
            }
        }
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        outcome?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (actionVisible && !done) {
            OutlinedButton(
                onClick = onAction,
                enabled = actionEnabled,
                shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
            ) {
                Text(actionLabel)
            }
        }
    }
}

private const val TRANSITION_MS = 220
private const val AUTO_ADVANCE_DELAY_MS = 700L
private const val STACKED_FONT_SCALE = 1.4f
private val CONTENT_MAX_WIDTH = 600.dp
private val BUTTON_CORNER_RADIUS = 12.dp
