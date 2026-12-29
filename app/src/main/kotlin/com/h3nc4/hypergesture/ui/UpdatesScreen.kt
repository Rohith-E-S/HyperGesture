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

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.update.UpdateViewModel
import kotlinx.coroutines.launch

@Composable
internal fun UpdatesScreen(updates: UpdateViewModel, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by updates.state.collectAsState()
    val repoUrl = stringResource(R.string.url_repository)
    val obtainiumUrl = stringResource(R.string.url_obtainium)
    val copiedMessage = stringResource(R.string.snackbar_repo_url_copied)
    val obtainiumMissingMessage = stringResource(R.string.snackbar_obtainium_not_installed)
    val obtainiumOpenFailedMessage = stringResource(R.string.snackbar_obtainium_open_failed)

    Column(
        modifier = Modifier.testTag(TestTags.SCREEN_UPDATES),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GroupedPanel {
            ToggleRow(
                label = stringResource(R.string.update_switch),
                checked = state.enabled,
                tag = TestTags.SWITCH_UPDATE_CHECK,
                onChange = updates::setEnabled,
            )
        }
        FootNote(stringResource(R.string.update_switch_body))
        if (state.enabled) {
            GroupedPanel {
                UpdateStatusRow(
                    state = state,
                    onCheckNow = updates::checkNow,
                    onInstall = updates::downloadAndInstall,
                    onAllowInstalls = {
                        context.startFirst(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                "package:${context.packageName}".toUri(),
                            ),
                        )
                    },
                )
            }
        }

        SectionHeader(stringResource(R.string.update_obtainium_section))
        GroupedPanel {
            InfoRow(
                title = stringResource(R.string.update_obtainium_title),
                supporting = stringResource(R.string.update_obtainium_body),
                actions = {
                    Button(
                        onClick = {
                            val message = when (openInObtainium(context, repoUrl)) {
                                ObtainiumLaunchResult.OPENED -> null
                                ObtainiumLaunchResult.FALLBACK_COPIED -> obtainiumMissingMessage
                                ObtainiumLaunchResult.OPEN_FAILED_COPIED -> obtainiumOpenFailedMessage
                            }
                            if (message != null) {
                                scope.launch { snackbar.showSnackbar(message) }
                            }
                        },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.update_obtainium_add))
                    }
                    OutlinedButton(
                        onClick = {
                            copyRepoUrl(context, repoUrl)
                            scope.launch { snackbar.showSnackbar(copiedMessage) }
                        },
                        shape = RoundedCornerShape(BUTTON_CORNER_RADIUS),
                    ) {
                        Text(stringResource(R.string.action_copy_url))
                    }
                    TextButton(
                        onClick = { context.startFirst(Intent(Intent.ACTION_VIEW, obtainiumUrl.toUri())) },
                    ) {
                        Text(stringResource(R.string.update_obtainium_get))
                    }
                },
            )
            Text(
                text = repoUrl,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}
