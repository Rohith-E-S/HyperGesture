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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.diagnostics.ServiceStatus
import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.setup.StatusCardMode
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.warning

/** The answer to why the app was opened, with the one action the current state needs. */
@Composable
internal fun StatusBlock(model: AppModel) {
    val context = LocalContext.current
    val status = model.status
    val configuration = model.configuration
    val cardMode = model.statusCardMode
    val paused = cardMode == StatusCardMode.PAUSED && status != ServiceStatus.STOPPED
    val shizukuWorking = cardMode == StatusCardMode.SHIZUKU
    val isLive = status == ServiceStatus.WORKING && !paused
    val title = when {
        paused -> R.string.status_paused
        else -> when (status) {
            ServiceStatus.OFF -> R.string.status_off
            ServiceStatus.STOPPED -> R.string.status_stopped
            ServiceStatus.WORKING -> R.string.status_working
        }
    }
    val body = when {
        paused -> R.string.status_paused_body
        status != ServiceStatus.WORKING && shizukuWorking -> R.string.step_shizuku_applying
        else -> when (status) {
            ServiceStatus.OFF -> R.string.status_off_body
            ServiceStatus.STOPPED -> R.string.status_stopped_body
            ServiceStatus.WORKING -> workingBody(configuration)
        }
    }

    GroupedPanel {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusDot(color = if (isLive) success else warning, size = 10.dp)
                Text(
                    text = stringResource(title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(TestTags.SERVICE_STATUS),
                )
            }
            Text(
                text = stringResource(body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Gestures off and the bar still hidden is the one state with no navigation at
            // all, so it says so and offers the way back rather than leaving it in a toast.
            if (paused && model.diagnostics.navigationMode == NavigationMode.GESTURAL) {
                Text(
                    text = stringResource(R.string.status_paused_bar_hidden),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (model.integration.isSupported()) {
                    TextButton(
                        onClick = { model.openNavigationSettings() },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(stringResource(R.string.action_open_navigation_settings))
                    }
                }
            }

            when (status) {
                ServiceStatus.OFF -> if (!shizukuWorking && !paused) {
                    Button(
                        onClick = { openAccessibility(context) },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_turn_on),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Text(
                            text = stringResource(R.string.status_restricted_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { openAppInfo(context) },
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) {
                            Text(stringResource(R.string.action_open_app_info))
                        }
                    }
                }
                ServiceStatus.STOPPED -> if (!shizukuWorking) {
                    Button(
                        onClick = { openAccessibility(context) },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_fix),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                ServiceStatus.WORKING -> {
                    if (configuration.enabled && !model.diagnostics.overlaysInteractive) {
                        Button(
                            onClick = model::reinstallOverlays,
                            shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.action_restart),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun workingBody(configuration: GestureConfiguration): Int = when {
    configuration.leftEdgeBackEnabled && configuration.rightEdgeBackEnabled ->
        R.string.status_working_body
    configuration.leftEdgeBackEnabled -> R.string.status_working_body_left
    configuration.rightEdgeBackEnabled -> R.string.status_working_body_right
    else -> R.string.status_working_body_bottom
}
