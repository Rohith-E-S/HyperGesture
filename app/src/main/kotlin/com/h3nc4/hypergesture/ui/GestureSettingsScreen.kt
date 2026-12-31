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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.gesture.BottomIndicatorStyle
import com.h3nc4.hypergesture.gesture.GestureConfiguration
import kotlin.math.roundToInt

@Composable
internal fun GestureSettingsScreen(
    model: AppModel,
    onEdgePreviewChange: (EdgePreviewState?) -> Unit = {},
) {
    val configuration = model.configuration
    DisposableEffect(Unit) {
        onDispose { onEdgePreviewChange(null) }
    }

    SectionHeader(stringResource(R.string.gestures_title))
    GroupedPanel {
        CheatSheet(configuration)
    }

    SectionHeader(stringResource(R.string.section_edges))
    GroupedPanel {
        ToggleRow(
            label = stringResource(R.string.label_left_edge_back),
            checked = configuration.leftEdgeBackEnabled,
        ) { updated -> model.update { it.copy(leftEdgeBackEnabled = updated) } }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_left_edge_width),
            value = configuration.leftEdgeWidthDp,
            range = EDGE_WIDTH_MIN_DP..EDGE_WIDTH_MAX_DP,
            formatter = { stringResource(R.string.value_dp, it) },
            onPreviewChange = { updated ->
                onEdgePreviewChange(
                    EdgePreviewState.from(
                        EdgePreviewMode.LEFT_EDGE_WIDTH,
                        configuration.copy(leftEdgeWidthDp = updated),
                    ),
                )
            },
        ) { updated ->
            onEdgePreviewChange(null)
            model.update { it.copy(leftEdgeWidthDp = updated) }
        }
        RowDivider()
        ToggleRow(
            label = stringResource(R.string.label_right_edge_back),
            checked = configuration.rightEdgeBackEnabled,
        ) { updated -> model.update { it.copy(rightEdgeBackEnabled = updated) } }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_right_edge_width),
            value = configuration.rightEdgeWidthDp,
            range = EDGE_WIDTH_MIN_DP..EDGE_WIDTH_MAX_DP,
            formatter = { stringResource(R.string.value_dp, it) },
            onPreviewChange = { updated ->
                onEdgePreviewChange(
                    EdgePreviewState.from(
                        EdgePreviewMode.RIGHT_EDGE_WIDTH,
                        configuration.copy(rightEdgeWidthDp = updated),
                    ),
                )
            },
        ) { updated ->
            onEdgePreviewChange(null)
            model.update { it.copy(rightEdgeWidthDp = updated) }
        }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_bottom_edge_height),
            value = configuration.edgeWidthDp,
            range = EDGE_WIDTH_MIN_DP..EDGE_WIDTH_MAX_DP,
            formatter = { stringResource(R.string.value_dp, it) },
            onPreviewChange = { updated ->
                onEdgePreviewChange(
                    EdgePreviewState.from(
                        EdgePreviewMode.BOTTOM_EDGE_HEIGHT,
                        configuration.copy(edgeWidthDp = updated),
                    ),
                )
            },
        ) { updated ->
            onEdgePreviewChange(null)
            model.update { it.copy(edgeWidthDp = updated) }
        }
        RowDivider()
        ToggleRow(
            label = stringResource(R.string.label_landscape_confirm),
            checked = configuration.landscapeConfirmEnabled,
            supporting = stringResource(R.string.label_landscape_confirm_body),
            tag = TestTags.SWITCH_LANDSCAPE_CONFIRM,
        ) { updated -> model.update { it.copy(landscapeConfirmEnabled = updated) } }
    }

    SectionHeader(stringResource(R.string.section_distance_and_timing))
    GroupedPanel {
        ThresholdSlider(
            label = stringResource(R.string.label_side_distance),
            value = configuration.sideMinimumSwipeDistanceDp,
            range = SIDE_SWIPE_MIN_DP..SIDE_SWIPE_MAX_DP,
            formatter = { stringResource(R.string.value_dp, it) },
            onPreviewChange = { updated ->
                onEdgePreviewChange(
                    EdgePreviewState.from(
                        EdgePreviewMode.SIDE_SWIPE,
                        configuration.copy(sideMinimumSwipeDistanceDp = updated),
                    ),
                )
            },
        ) { updated ->
            onEdgePreviewChange(null)
            model.update { it.copy(sideMinimumSwipeDistanceDp = updated) }
        }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_bottom_distance),
            value = configuration.bottomMinimumSwipeDistanceDp,
            range = BOTTOM_SWIPE_MIN_DP..BOTTOM_SWIPE_MAX_DP,
            formatter = { stringResource(R.string.value_dp, it) },
            onPreviewChange = { updated ->
                onEdgePreviewChange(
                    EdgePreviewState.from(
                        EdgePreviewMode.BOTTOM_SWIPE,
                        configuration.copy(bottomMinimumSwipeDistanceDp = updated),
                    ),
                )
            },
        ) { updated ->
            onEdgePreviewChange(null)
            model.update { it.copy(bottomMinimumSwipeDistanceDp = updated) }
        }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_recents_hold),
            value = configuration.recentsHoldMs.toFloat(),
            range = 50f..500f,
            formatter = { stringResource(R.string.value_ms, it) },
        ) { updated -> model.update { it.copy(recentsHoldMs = updated.toLong()) } }
        RowDivider()
        ThresholdSlider(
            label = stringResource(R.string.label_maximum_duration),
            value = configuration.maximumArmDurationMs.toFloat(),
            range = 300f..3000f,
            formatter = { stringResource(R.string.value_ms, it) },
        ) { updated -> model.update { it.copy(maximumArmDurationMs = updated.toLong()) } }
    }

    SectionHeader(stringResource(R.string.section_feedback))
    GroupedPanel {
        ToggleRow(
            label = stringResource(R.string.label_haptics),
            checked = configuration.hapticFeedbackEnabled,
        ) { updated -> model.update { it.copy(hapticFeedbackEnabled = updated) } }
        RowDivider()
        BottomIndicatorChoice(configuration.bottomIndicatorStyle) { style ->
            model.update { it.copy(bottomIndicatorStyle = style) }
        }
    }

    val resetMessage = stringResource(R.string.snackbar_reset)
    val undo = stringResource(R.string.action_undo)
    TextButton(
        onClick = { model.resetGestureSettings(resetMessage, undo) },
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Text(stringResource(R.string.action_reset_defaults))
    }
}

@Composable
private fun BottomIndicatorChoice(selected: BottomIndicatorStyle, onSelect: (BottomIndicatorStyle) -> Unit) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(stringResource(R.string.label_bottom_indicator))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            BottomIndicatorStyle.entries.forEachIndexed { index, style ->
                SegmentedButton(
                    selected = style == selected,
                    onClick = { onSelect(style) },
                    shape = SegmentedButtonDefaults.itemShape(index, BottomIndicatorStyle.entries.size),
                ) {
                    Text(
                        stringResource(
                            when (style) {
                                BottomIndicatorStyle.OFF -> R.string.bottom_indicator_off
                                BottomIndicatorStyle.BULGE -> R.string.bottom_indicator_bulge
                                BottomIndicatorStyle.PILL -> R.string.bottom_indicator_pill
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** Only the gestures this configuration has, so a turned-off one is not advertised. */
@Composable
private fun CheatSheet(configuration: GestureConfiguration) {
    val back = when {
        configuration.leftEdgeBackEnabled && configuration.rightEdgeBackEnabled -> R.string.gesture_back_how
        configuration.leftEdgeBackEnabled -> R.string.gesture_back_left_how
        configuration.rightEdgeBackEnabled -> R.string.gesture_back_right_how
        else -> null
    }
    val entries = buildList {
        back?.let { add(R.string.gesture_back_name to it) }
        add(R.string.gesture_home_recents_name to R.string.gesture_home_recents_how)
        if (configuration.appSwitchEnabled) {
            add(R.string.gesture_switch_apps_name to R.string.gesture_switch_apps_how)
        }
        if (configuration.circleToSearchEnabled) {
            add(R.string.gesture_circle_to_search_name to R.string.gesture_circle_to_search_how)
        }
    }
    entries.forEachIndexed { index, (name, how) ->
        if (index > 0) RowDivider()
        InfoRow(title = stringResource(name), supporting = stringResource(how))
    }
}

@Composable
internal fun gestureSettingsSummary(configuration: GestureConfiguration): String {
    val leftDp = configuration.leftEdgeWidthDp.roundToInt()
    val rightDp = configuration.rightEdgeWidthDp.roundToInt()
    val sideDp = configuration.sideMinimumSwipeDistanceDp.roundToInt()
    val bottomDp = configuration.bottomMinimumSwipeDistanceDp.roundToInt()
    return if (leftDp == rightDp) {
        stringResource(R.string.gesture_settings_summary, leftDp, sideDp, bottomDp)
    } else {
        stringResource(R.string.gesture_settings_summary_asymmetric, leftDp, rightDp, sideDp, bottomDp)
    }
}
