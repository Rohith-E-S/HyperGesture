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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.navigation.RecoveryStatus
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.warning

@Composable
internal fun NavigationRecoveryCard(model: AppModel, modifier: Modifier = Modifier) {
    val state = model.recoveryState
    val statusText = when (state.status) {
        RecoveryStatus.VERIFIED -> R.string.onboarding_recovery_hint_active
        RecoveryStatus.SHIZUKU_UNAVAILABLE -> R.string.onboarding_recovery_hint_unavailable
        RecoveryStatus.SETUP_INCOMPLETE -> R.string.onboarding_recovery_hint_setup
        RecoveryStatus.PERMISSION_DENIED -> R.string.recovery_status_permission
        RecoveryStatus.COMMAND_FAILED -> R.string.recovery_status_command_failed
        RecoveryStatus.NOT_VERIFIED -> R.string.recovery_status_not_verified
        RecoveryStatus.GESTURES_OFF -> R.string.recovery_status_gestures_off
        RecoveryStatus.DISABLED -> null
    }
    val dotColor = when (state.status) {
        RecoveryStatus.VERIFIED -> success
        RecoveryStatus.GESTURES_OFF -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> warning
    }

    GroupedPanel(modifier = modifier) {
        ToggleRow(
            label = stringResource(R.string.onboarding_recovery_title),
            supporting = stringResource(R.string.onboarding_recovery_body),
            checked = state.enabled,
            onChange = { model.setRecoveryEnabled(it) },
        )
        if (state.enabled && statusText != null) {
            RowDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusDot(color = dotColor)
                Text(
                    text = stringResource(statusText),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.status == RecoveryStatus.PERMISSION_DENIED) {
                OutlinedButton(
                    onClick = { model.requestShizukuPermission() },
                    shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                ) {
                    Text(stringResource(R.string.onboarding_enable_grant_shizuku))
                }
            }
        }
    }
}
