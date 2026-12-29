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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.setup.SetupChecklist
import com.h3nc4.hypergesture.setup.SetupItem
import com.h3nc4.hypergesture.setup.SetupStep
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val PAGE_SHIZUKU = 0
private const val PAGE_MANUAL = 1

@Composable
internal fun SetupScreen(model: AppModel, onOpenGuide: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hyperOs = model.diagnostics.navigationIntegrationAvailable
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        model.onNotificationPermissionResult(granted)
    }

    // New users default to Shizuku; anyone who explicitly chose manual stays on No Shizuku.
    val pagerState = rememberPagerState(
        initialPage = if (model.record.shizukuSkipped) PAGE_MANUAL else PAGE_SHIZUKU,
        pageCount = { 2 },
    )

    // Persist mode only after the swipe/tap animation settles so DataStore writes and Shizuku
    // probes never compete with transition frames.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (page, scrolling) ->
                if (!scrolling) {
                    val wantManual = page == PAGE_MANUAL
                    if (wantManual != model.record.shizukuSkipped) {
                        if (wantManual) model.skipShizukuSetup() else model.useShizukuSetup()
                    }
                }
            }
    }

    fun selectPage(page: Int) {
        if (pagerState.currentPage == page && !pagerState.isScrollInProgress) return
        scope.launch {
            pagerState.animateScrollToPage(
                page = page,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            )
        }
    }

    // Evaluate both checklists once per fact change so switching tabs triggers zero recomputation.
    val baseFacts = model.setupFacts()
    val shizukuChecklist = remember(baseFacts) {
        SetupChecklist.evaluate(baseFacts.copy(shizukuSkipped = false))
    }
    val manualChecklist = remember(baseFacts) {
        SetupChecklist.evaluate(baseFacts.copy(shizukuSkipped = true))
    }
    val showNotifyRow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !model.notificationPermissionGranted

    var toggleHeightPx by remember { mutableIntStateOf(0) }
    val toggleOffsetPx = remember { Animatable(0f) }

    // Slide the floating toggle smoothly away while scrolling down and bring it back on scroll up.
    val toggleScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val maxHide = toggleHeightPx.toFloat()
                if (maxHide > 0f && available.y != 0f) {
                    val next = (toggleOffsetPx.value + available.y).coerceIn(-maxHide, 0f)
                    if (next != toggleOffsetPx.value) {
                        scope.launch { toggleOffsetPx.snapTo(next) }
                    }
                }
                return Offset.Zero
            }
        }
    }

    // Bring the toggle back into view whenever switching tabs.
    LaunchedEffect(pagerState.currentPage) {
        if (toggleOffsetPx.value != 0f) {
            toggleOffsetPx.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(toggleScrollConnection),
    ) {
        // Keeping both pages warm eliminates composition work during taps and swipes.
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
                    .padding(top = TOGGLE_TOP_CLEARANCE, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (page == PAGE_SHIZUKU) {
                    val remainingRequired = shizukuChecklist.required.filter {
                        it.step == SetupStep.AUTOSTART ||
                            (it.step == SetupStep.BATTERY && (hyperOs || !model.batteryUnrestricted))
                    }
                    val extras = shizukuChecklist.recommended.filter { it.step != SetupStep.SHIZUKU }

                    FootNote(
                        stringResource(
                            if (hyperOs) {
                                R.string.setup_shizuku_intro_hyperos
                            } else {
                                R.string.setup_shizuku_intro_generic
                            },
                        ),
                    )

                    SectionHeader(stringResource(R.string.setup_group_required))
                    GroupedPanel {
                        ShizukuPrimaryRow(
                            model = model,
                            hyperOs = hyperOs,
                            onGetShizuku = { openShizukuDownload(context) },
                            onOpenShizuku = { openShizuku(context) },
                            onSwitchToManual = { selectPage(PAGE_MANUAL) },
                        )
                        if (remainingRequired.isNotEmpty()) {
                            RowDivider()
                            SetupRows(remainingRequired, model)
                        }
                    }

                    OptionalExtrasSection(
                        extras = extras,
                        model = model,
                        showNotifyRow = showNotifyRow,
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )

                    if (hyperOs) {
                        NavigationRecoveryCard(model)
                    }
                } else {
                    val requiredManual = manualChecklist.required.filter { it.step != SetupStep.SHIZUKU }
                    val extras = manualChecklist.recommended.filter { it.step != SetupStep.SHIZUKU }

                    NoticeStrip(
                        title = stringResource(R.string.onboarding_no_shizuku_warning_title),
                        body = stringResource(R.string.onboarding_no_shizuku_warning_body),
                        actionLabel = stringResource(R.string.setup_switch_to_shizuku),
                        onAction = { selectPage(PAGE_SHIZUKU) },
                    )

                    SectionHeader(stringResource(R.string.setup_group_required))
                    GroupedPanel {
                        SetupRows(requiredManual, model)
                    }

                    OptionalExtrasSection(
                        extras = extras,
                        model = model,
                        showNotifyRow = showNotifyRow,
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                }

                // Walkthrough launcher tucked cleanly below the checklist on both tabs.
                GroupedPanel {
                    NavigationRow(
                        title = stringResource(R.string.setup_guide_title),
                        supporting = stringResource(R.string.setup_open_guide_body),
                        onClick = onOpenGuide,
                    )
                }
            }
        }

        // Subtle fade keeps scrolled text from clashing harshly behind the floating pill.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { toggleHeightPx = it.height }
                .graphicsLayer {
                    val offset = toggleOffsetPx.value
                    translationY = offset
                    alpha = if (toggleHeightPx > 0) {
                        (1f + offset / toggleHeightPx).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                }
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background,
                        0.72f to MaterialTheme.colorScheme.background,
                        1f to Color.Transparent,
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            SetupModeToggle(
                pagerState = pagerState,
                onSelectPage = ::selectPage,
            )
        }
    }
}

@Composable
private fun SetupModeToggle(
    pagerState: PagerState,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val gap = 4.dp
    val gapPx = with(density) { gap.toPx() }
    val segmentWidthPx = if (rowSize.width > 0) (rowSize.width - gapPx) / 2f else 0f
    val selectedColor = MaterialTheme.colorScheme.onPrimaryContainer
    val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) {
            if (rowSize.width > 0 && rowSize.height > 0) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                .coerceIn(0f, 1f)
                            translationX = progress * (segmentWidthPx + gapPx)
                        }
                        .width(with(density) { segmentWidthPx.toDp() })
                        .height(with(density) { rowSize.height.toDp() })
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { rowSize = it }
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                val shizukuColor by animateColorAsState(
                    targetValue = if (pagerState.currentPage == PAGE_SHIZUKU) selectedColor else unselectedColor,
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "tab_shizuku_fg",
                )
                val manualColor by animateColorAsState(
                    targetValue = if (pagerState.currentPage == PAGE_MANUAL) selectedColor else unselectedColor,
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "tab_manual_fg",
                )
                SetupTabSegment(
                    label = stringResource(R.string.setup_tab_shizuku),
                    selected = pagerState.currentPage == PAGE_SHIZUKU,
                    color = shizukuColor,
                    onClick = { onSelectPage(PAGE_SHIZUKU) },
                    modifier = Modifier.weight(1f),
                )
                SetupTabSegment(
                    label = stringResource(R.string.setup_tab_manual),
                    selected = pagerState.currentPage == PAGE_MANUAL,
                    color = manualColor,
                    onClick = { onSelectPage(PAGE_MANUAL) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SetupTabSegment(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(50))
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ShizukuPrimaryRow(
    model: AppModel,
    hyperOs: Boolean,
    onGetShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onSwitchToManual: () -> Unit,
) {
    val granted = model.shizukuStatus == ShizukuSetupStatus.GRANTED
    val batteryReady = hyperOs || model.batteryUnrestricted || model.record.batteryConfirmed
    val autoDone = granted && model.status == ServiceStatus.WORKING && batteryReady
    val failed = granted && model.shizukuAutoEnableFailed && !autoDone
    val applying = model.shizukuAutoEnabling

    val (chipLabel, chipTone) = when {
        applying -> R.string.chip_locked to Tone.NEUTRAL
        autoDone -> R.string.chip_done to Tone.GOOD
        failed -> R.string.chip_incomplete to Tone.ATTENTION
        else -> R.string.chip_to_do to Tone.ATTENTION
    }

    val supporting = when {
        applying -> R.string.step_shizuku_applying
        autoDone -> R.string.step_shizuku_done
        failed -> R.string.step_shizuku_failed
        granted -> R.string.step_shizuku_body
        model.shizukuStatus == ShizukuSetupStatus.PERMISSION_REQUIRED -> R.string.step_shizuku_grant_body
        model.shizukuInstalled -> R.string.step_shizuku_stopped_body
        else -> R.string.step_shizuku_not_installed_body
    }

    val primaryAction: Pair<Int, () -> Unit>? = when {
        applying || autoDone -> null
        failed -> R.string.action_retry to { model.applyShizukuSetup(forceRetry = true) }
        granted -> R.string.action_apply to { model.applyShizukuSetup(forceRetry = true) }
        model.shizukuStatus == ShizukuSetupStatus.PERMISSION_REQUIRED ->
            R.string.onboarding_enable_grant_shizuku to { model.requestShizukuPermission() }
        model.shizukuInstalled -> R.string.action_open_shizuku to onOpenShizuku
        else -> R.string.onboarding_shizuku_download to onGetShizuku
    }

    InfoRow(
        title = stringResource(R.string.step_shizuku),
        supporting = stringResource(supporting),
        trailing = { StatusChip(stringResource(chipLabel), chipTone) },
        actions = if (primaryAction != null || failed) {
            {
                primaryAction?.let { (label, action) ->
                    OutlinedButton(
                        onClick = action,
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(label))
                    }
                }
                if (failed) {
                    TextButton(onClick = onSwitchToManual) {
                        Text(stringResource(R.string.action_continue_without_shizuku))
                    }
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun OptionalExtrasSection(
    extras: List<SetupItem>,
    model: AppModel,
    showNotifyRow: Boolean,
    onRequestNotifications: () -> Unit,
) {
    SectionHeader(stringResource(R.string.setup_group_recommended))
    GroupedPanel {
        SetupRows(extras, model)
        if (showNotifyRow) {
            if (extras.isNotEmpty()) RowDivider()
            InfoRow(
                title = stringResource(R.string.onboarding_notify_title),
                supporting = stringResource(R.string.onboarding_notify_body),
                trailing = { StatusChip(stringResource(R.string.onboarding_optional_badge), Tone.NEUTRAL) },
                actions = {
                    OutlinedButton(
                        onClick = onRequestNotifications,
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.onboarding_action_allow))
                    }
                },
            )
        }
    }
}

private val TOGGLE_TOP_CLEARANCE = 72.dp
