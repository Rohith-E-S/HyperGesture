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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.Diagnostics
import com.h3nc4.hypergesture.diagnostics.FailureKind
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.navigation.GenericAndroidNavigationIntegration
import com.h3nc4.hypergesture.navigation.HyperOSNavigationIntegration
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.RecoveryState
import com.h3nc4.hypergesture.navigation.RecoveryStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TroubleshootingScreen(model: AppModel) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { model.refresh() }
    val diagnostics = model.diagnostics
    val recovery = model.recoveryState
    val shizukuInstalled = remember(diagnostics) { isShizukuInstalled(context) }

    SectionHeader(stringResource(R.string.section_known_fixes))
    GroupedPanel {
        var needDivider = false

        @Composable
        fun addRow(content: @Composable () -> Unit) {
            if (needDivider) RowDivider()
            content()
            needDivider = true
        }

        if (!model.usageAccess && diagnostics.lastAppSwitchFailureKind == FailureKind.USAGE_ACCESS) {
            addRow {
                InfoRow(
                    title = stringResource(R.string.fix_usage_access_title),
                    supporting = stringResource(R.string.fix_usage_access_body),
                    actions = {
                        OutlinedButton(
                            onClick = { openUsageAccess(context) },
                            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        ) {
                            Text(stringResource(R.string.action_open))
                        }
                    },
                )
            }
        }
        if (diagnostics.lastCircleToSearchFailureKind == FailureKind.ASSISTANT) {
            addRow {
                InfoRow(
                    title = stringResource(R.string.fix_assistant_title),
                    supporting = stringResource(R.string.fix_assistant_body),
                    actions = {
                        OutlinedButton(
                            onClick = { openAssistantSettings(context) },
                            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        ) {
                            Text(stringResource(R.string.action_open))
                        }
                    },
                )
            }
        }
        if (recovery.enabled && recovery.status == RecoveryStatus.PERMISSION_DENIED) {
            addRow {
                InfoRow(
                    title = stringResource(R.string.fix_shizuku_permission_title),
                    supporting = stringResource(R.string.fix_shizuku_permission_body),
                    actions = {
                        OutlinedButton(
                            onClick = model::requestShizukuPermission,
                            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        ) {
                            Text(stringResource(R.string.action_grant))
                        }
                    },
                )
            }
        }
        if (recovery.enabled && recovery.status == RecoveryStatus.SHIZUKU_UNAVAILABLE && shizukuInstalled) {
            addRow {
                InfoRow(
                    title = stringResource(R.string.fix_shizuku_unavailable_title),
                    supporting = stringResource(R.string.fix_shizuku_unavailable_body),
                    actions = {
                        OutlinedButton(
                            onClick = { openShizuku(context) },
                            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        ) {
                            Text(stringResource(R.string.action_open_shizuku))
                        }
                    },
                )
            }
        }

        addRow {
            InfoRow(
                title = stringResource(R.string.fix_restart_overlays_title),
                supporting = stringResource(R.string.fix_restart_overlays_body),
                actions = {
                    OutlinedButton(
                        onClick = model::reinstallOverlays,
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.action_restart))
                    }
                },
            )
        }
        addRow {
            InfoRow(
                title = stringResource(
                    if (diagnostics.serviceStatus == ServiceStatus.STOPPED) {
                        R.string.fix_service_stopped_title
                    } else {
                        R.string.fix_stopped_title
                    },
                ),
                supporting = stringResource(
                    if (diagnostics.serviceStatus == ServiceStatus.STOPPED) {
                        R.string.fix_service_stopped_body
                    } else {
                        R.string.fix_stopped_body
                    },
                ),
                actions = {
                    OutlinedButton(
                        onClick = { openAccessibility(context) },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.action_open))
                    }
                },
            )
        }
        addRow {
            InfoRow(
                title = stringResource(R.string.fix_greyed_out_title),
                supporting = stringResource(R.string.fix_greyed_out_body),
                actions = {
                    OutlinedButton(
                        onClick = { openAppInfo(context) },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.action_open_app_info))
                    }
                },
            )
        }
        addRow {
            InfoRow(
                title = stringResource(R.string.fix_banking_title),
                supporting = stringResource(R.string.fix_banking_body),
            )
        }
    }

    SectionHeader(stringResource(R.string.section_this_device))
    GroupedPanel {
        DeviceRows(diagnostics, model.recoveryState)
    }

    SectionHeader(stringResource(R.string.section_last_problems))
    if (model.configuration.enabled && diagnostics.accessibilityServiceRunning && !diagnostics.overlaysInteractive) {
        NoticeStrip(
            title = stringResource(R.string.warn_overlays_frozen_title),
            body = stringResource(R.string.warn_overlays_frozen_body),
            actionLabel = stringResource(R.string.action_restart),
            onAction = model::reinstallOverlays,
        )
    }
    val none = stringResource(R.string.diag_none)
    GroupedPanel {
        ValueRow(stringResource(R.string.diag_last_failure), diagnostics.lastGlobalActionFailure ?: none)
        RowDivider()
        ValueRow(stringResource(R.string.label_last_app_switch_failure), diagnostics.lastAppSwitchFailure ?: none)
        RowDivider()
        ValueRow(
            label = stringResource(R.string.diag_last_circle_to_search_failure),
            value = diagnostics.lastCircleToSearchFailure ?: none,
            valueTag = TestTags.DIAG_CIRCLE_TO_SEARCH_FAILURE,
        )
        diagnostics.lastRecordedFailure?.let { failure ->
            RowDivider()
            InfoRow(
                title = stringResource(R.string.diag_recorded_failure),
                actions = {
                    OutlinedButton(
                        onClick = model::clearFailureLog,
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        modifier = Modifier.tagged(TestTags.ACTION_CLEAR_FAILURES),
                    ) {
                        Text(stringResource(R.string.action_clear_failures))
                    }
                },
            )
            val displayText = if (failure.length > DISPLAY_FAILURE_CHARS) {
                "${failure.take(DISPLAY_FAILURE_CHARS)}\n... (${failure.length - DISPLAY_FAILURE_CHARS} more chars in clipboard report)"
            } else {
                failure
            }
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp),
            )
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        OutlinedButton(
            onClick = model::copyDiagnosticReport,
            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
            modifier = Modifier.tagged(TestTags.ACTION_COPY_REPORT),
        ) {
            Text(stringResource(R.string.action_copy_report))
        }
        TextButton(onClick = model::refresh) {
            Text(stringResource(R.string.action_refresh_diagnostics))
        }
    }
    FootNote(stringResource(R.string.diag_local_only))
}

@Composable
private fun DeviceRows(diagnostics: Diagnostics, recoveryState: RecoveryState) {
    val none = stringResource(R.string.diag_none)
    val unknown = stringResource(R.string.diag_unknown)
    val yes = stringResource(R.string.value_yes)
    val no = stringResource(R.string.value_no)
    fun yesNo(value: Boolean) = if (value) yes else no

    var needDivider = false

    @Composable
    fun row(label: String, value: String) {
        if (needDivider) RowDivider()
        ValueRow(label, value)
        needDivider = true
    }

    row(
        stringResource(R.string.diag_android_version),
        stringResource(R.string.value_android_version, diagnostics.androidRelease ?: unknown, diagnostics.sdkInt),
    )
    row(
        stringResource(R.string.diag_device),
        listOfNotNull(diagnostics.manufacturer, diagnostics.model).joinToString(" ").ifBlank { unknown },
    )
    row(stringResource(R.string.diag_hyperos), diagnostics.hyperOsVersion ?: diagnostics.miuiVersion ?: none)
    row(
        stringResource(R.string.diag_navigation_mode),
        stringResource(navigationModeLabel(diagnostics.navigationMode)),
    )
    row(stringResource(R.string.diag_service_enabled), yesNo(diagnostics.accessibilityServiceSwitchedOn))
    row(stringResource(R.string.diag_service_bound), yesNo(diagnostics.accessibilityServiceEnabled))
    row(stringResource(R.string.diag_service_running), yesNo(diagnostics.accessibilityServiceRunning))
    row(stringResource(R.string.diag_overlays_active), yesNo(diagnostics.overlaysInteractive))
    if (diagnostics.failedOverlayEdges.isNotEmpty()) {
        row(
            stringResource(R.string.diag_failed_overlay_edges),
            diagnostics.failedOverlayEdges.joinToString { it.name },
        )
    }
    row(stringResource(R.string.diag_integration), integrationLabel(diagnostics.navigationIntegrationId))
    if (diagnostics.navigationIntegrationAvailable) {
        val recoveryLabel = stringResource(
            when (recoveryState.status) {
                RecoveryStatus.DISABLED -> R.string.recovery_status_disabled
                RecoveryStatus.SHIZUKU_UNAVAILABLE -> R.string.recovery_status_unavailable
                RecoveryStatus.PERMISSION_DENIED -> R.string.recovery_status_permission
                RecoveryStatus.VERIFIED -> R.string.recovery_status_verified
                RecoveryStatus.COMMAND_FAILED -> R.string.recovery_status_command_failed
                RecoveryStatus.NOT_VERIFIED -> R.string.recovery_status_not_verified
                RecoveryStatus.SETUP_INCOMPLETE -> R.string.recovery_status_setup_incomplete
                RecoveryStatus.GESTURES_OFF -> R.string.recovery_status_gestures_off
            },
        )
        row(stringResource(R.string.recovery_title), recoveryLabel)
    }
}

private fun navigationModeLabel(mode: NavigationMode): Int = when (mode) {
    NavigationMode.GESTURAL -> R.string.value_navigation_gestural
    NavigationMode.THREE_BUTTON -> R.string.value_navigation_buttons
    NavigationMode.UNKNOWN -> R.string.diag_unknown
}

@Composable
private fun integrationLabel(id: String): String = when (id) {
    HyperOSNavigationIntegration.ID -> stringResource(R.string.integration_hyperos)
    GenericAndroidNavigationIntegration.ID -> stringResource(R.string.integration_generic)
    else -> id
}

private const val DISPLAY_FAILURE_CHARS = 2000
