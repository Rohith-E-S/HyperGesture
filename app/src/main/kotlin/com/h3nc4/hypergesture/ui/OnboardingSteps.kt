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

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.navigation.EnableRequestOutcome
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.RecoveryStatus
import com.h3nc4.hypergesture.setup.EnableMethod
import com.h3nc4.hypergesture.setup.SetupFlag
import com.h3nc4.hypergesture.setup.ShizukuSetupStatus
import com.h3nc4.hypergesture.setup.TileAddOutcome
import com.h3nc4.hypergesture.ui.theme.onSuccessContainer
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.successContainer
import com.h3nc4.hypergesture.ui.theme.warning

@Composable
internal fun WelcomeStep(hyperOs: Boolean) {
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
internal fun EnableStep(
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
internal fun ShizukuStatusPanel(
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
internal fun KeepRunningStep(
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
internal fun FinishStep(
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
