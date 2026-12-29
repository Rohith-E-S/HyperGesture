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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.update.UpdateViewModel

@Composable
internal fun HomeScreen(model: AppModel, updates: UpdateViewModel, onOpen: (Screen) -> Unit) {
    val updateState by updates.state.collectAsState()
    // The master switch, first on the screen: it decides whether the rows below describe
    // gestures that are actually there.
    GroupedPanel {
        ToggleRow(
            label = stringResource(R.string.gestures_master_label),
            checked = model.configuration.enabled,
            supporting = stringResource(R.string.gestures_master_summary),
            tag = TestTags.SWITCH_GESTURES_MASTER,
            onChange = model::setGesturesEnabled,
        )
    }

    StatusBlock(model)

    SetupGroup(
        model = model,
        onOpenSetup = { onOpen(Screen.SETUP) },
        onOpenGuide = { onOpen(Screen.ONBOARDING) },
    )

    SectionHeader(stringResource(R.string.section_features))
    GroupedPanel {
        SplitSwitchRow(
            title = stringResource(R.string.section_app_switch),
            supporting = appSwitchingSummary(model),
            checked = model.configuration.appSwitchEnabled,
            rowTag = TestTags.ROW_APP_SWITCHING,
            switchTag = TestTags.SWITCH_APP_SWITCH,
            onOpen = { onOpen(Screen.APP_SWITCHING) },
        ) { on -> model.update { it.copy(appSwitchEnabled = on) } }
        RowDivider()
        SplitSwitchRow(
            title = stringResource(R.string.section_circle_to_search),
            supporting = circleToSearchSummary(model),
            checked = model.configuration.circleToSearchEnabled,
            rowTag = TestTags.ROW_CIRCLE_TO_SEARCH,
            switchTag = TestTags.SWITCH_CIRCLE_TO_SEARCH,
            onOpen = { onOpen(Screen.CIRCLE_TO_SEARCH) },
        ) { on -> model.update { it.copy(circleToSearchEnabled = on) } }
        RowDivider()
        SplitSwitchRow(
            title = stringResource(R.string.section_updates),
            supporting = updatesSummary(updateState),
            checked = updateState.enabled,
            rowTag = TestTags.ROW_UPDATES,
            switchTag = TestTags.SWITCH_UPDATE_CHECK,
            onOpen = { onOpen(Screen.UPDATES) },
            onChange = updates::setEnabled,
        )
    }

    SectionHeader(stringResource(R.string.section_more))
    GroupedPanel {
        NavigationRow(
            title = stringResource(R.string.section_gestures),
            supporting = gestureSettingsSummary(model.configuration),
            tag = TestTags.ROW_GESTURE_SETTINGS,
        ) { onOpen(Screen.GESTURE_SETTINGS) }
        RowDivider()
        NavigationRow(
            title = stringResource(R.string.section_troubleshooting),
            tag = TestTags.ROW_TROUBLESHOOTING,
        ) { onOpen(Screen.TROUBLESHOOTING) }
        RowDivider()
        NavigationRow(
            title = stringResource(R.string.section_about),
            supporting = model.diagnostics.appVersionName?.let {
                stringResource(R.string.about_version_summary, it)
            },
            tag = TestTags.ROW_ABOUT,
        ) { onOpen(Screen.ABOUT) }
    }
}

/** Shows a calm progress panel while steps remain (avoiding duplicate buttons with StatusBlock). */
@Composable
private fun SetupGroup(
    model: AppModel,
    onOpenSetup: () -> Unit,
    onOpenGuide: () -> Unit,
) {
    val checklist = model.checklist
    if (checklist.essentialsDone) {
        val left = checklist.recommendedLeft
        GroupedPanel {
            NavigationRow(
                title = stringResource(R.string.section_setup),
                supporting = if (left == 0) {
                    stringResource(R.string.chip_done)
                } else {
                    pluralStringResource(R.plurals.setup_recommended_left, left, left)
                },
                tag = TestTags.ROW_SETUP,
                onClick = onOpenSetup,
            )
        }
        return
    }
    val total = checklist.required.size.coerceAtLeast(1)
    val done = checklist.requiredDone
    val remaining = (total - done).coerceAtLeast(0)
    val progress = done.toFloat() / total.toFloat()

    GroupedPanel(
        modifier = Modifier
            .clip(RoundedCornerShape(PANEL_CORNER_RADIUS))
            .testTag(TestTags.ROW_SETUP)
            .clickable(onClick = onOpenSetup),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.setup_finish_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.setup_progress_ratio, done, total),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
            )
            Text(
                text = pluralStringResource(R.plurals.setup_steps_left, remaining, remaining),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenGuide,
                shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
            ) {
                Text(stringResource(R.string.setup_continue))
            }
        }
    }
}
