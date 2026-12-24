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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R

@Composable
internal fun SetupScreen(model: AppModel, onOpenGuide: () -> Unit) {
    val checklist = model.checklist
    val hyperOs = model.diagnostics.navigationIntegrationAvailable
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        model.onNotificationPermissionResult(granted)
    }

    // Offer the step-by-step walkthrough right at the top for anyone who wants to re-run it.
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.setup_guide_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = stringResource(R.string.setup_open_guide_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            )
            Button(onClick = onOpenGuide) {
                Text(stringResource(R.string.setup_open_guide))
            }
        }
    }

    // Put the "why" right above the checklist instead of burying it in a footnote at the bottom.
    Text(
        text = stringResource(
            if (hyperOs) {
                R.string.setup_footer_hyperos
            } else {
                R.string.setup_footer
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )

    SectionHeader(stringResource(R.string.setup_group_required))
    SetupRows(checklist.required, model)

    SectionHeader(stringResource(R.string.setup_group_recommended))
    SetupRows(checklist.recommended, model)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !model.notificationPermissionGranted) {
        InfoRow(
            title = stringResource(R.string.onboarding_notify_title),
            supporting = stringResource(R.string.onboarding_notify_body),
            trailing = { StatusChip(stringResource(R.string.onboarding_optional_badge), Tone.NEUTRAL) },
            actions = {
                OutlinedButton(
                    onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                ) {
                    Text(stringResource(R.string.onboarding_action_allow))
                }
            },
        )
    }

    if (hyperOs) {
        NavigationRecoveryCard(model)
    }
}
