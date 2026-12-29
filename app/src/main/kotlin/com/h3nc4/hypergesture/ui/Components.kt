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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.ui.theme.onSuccessContainer
import com.h3nc4.hypergesture.ui.theme.onWarningContainer
import com.h3nc4.hypergesture.ui.theme.successContainer
import com.h3nc4.hypergesture.ui.theme.warning
import com.h3nc4.hypergesture.ui.theme.warningContainer
import kotlin.math.roundToInt

internal val CONTENT_MAX_WIDTH = 600.dp
internal val PANEL_CORNER_RADIUS = 18.dp
internal val BUTTON_CORNER_RADIUS = 12.dp
internal const val STACKED_FONT_SCALE = 1.4f

internal fun Modifier.tagged(tag: String?): Modifier = if (tag != null) testTag(tag) else this

/** Flat tonal surface container shared across the walkthrough and every app screen. */
@Composable
internal fun GroupedPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(PANEL_CORNER_RADIUS),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Hairline separator inset to align cleanly with row text inside a [GroupedPanel]. */
@Composable
internal fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
internal fun StatusDot(color: Color, size: Dp = 8.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

/** Quiet left-accent notice strip used for cautions without flooding the screen in amber. */
@Composable
internal fun NoticeStrip(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    accentColor: Color = warning,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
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
                    .background(accentColor),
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
                    tint = accentColor,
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

@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
    )
}

@Composable
internal fun FootNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

/** Green for done, amber for something to do, neutral for a fact or a wait. */
internal enum class Tone { GOOD, ATTENTION, NEUTRAL }

@Composable
internal fun StatusChip(label: String, tone: Tone, modifier: Modifier = Modifier) {
    val (background, foreground) = toneColors(tone)
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = foreground,
        modifier = modifier
            .background(background, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
internal fun toneColors(tone: Tone): Pair<Color, Color> = when (tone) {
    Tone.GOOD -> successContainer to onSuccessContainer
    Tone.ATTENTION -> warningContainer to onWarningContainer
    Tone.NEUTRAL ->
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun SupportingText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

private val transparentItem
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
internal fun ToggleRow(
    label: String,
    checked: Boolean,
    supporting: String? = null,
    tag: String? = null,
    onChange: (Boolean) -> Unit,
) {
    // One toggleable node for the whole row: the label is merged into it for TalkBack, and
    // the Switch is visual only (null handler adds no second toggle target). Its testTag
    // stays on the Switch node in the unmerged tree for e2e.
    ListItem(
        headlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = supporting?.let { { SupportingText(it) } },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null, modifier = Modifier.tagged(tag))
        },
        colors = transparentItem,
        modifier = Modifier
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .semantics(mergeDescendants = true) {},
    )
}

/** A label that opens a screen beside a switch that toggles in place, as AOSP Settings does. */
@Composable
internal fun SplitSwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    rowTag: String,
    switchTag: String,
    onOpen: () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ListItem(
            headlineContent = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            supportingContent = { SupportingText(supporting) },
            colors = transparentItem,
            modifier = Modifier
                .weight(1f)
                .testTag(rowTag)
                .clickable(onClick = onOpen),
        )
        VerticalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.height(28.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .testTag(switchTag),
        )
    }
}

@Composable
internal fun NavigationRow(
    title: String,
    supporting: String? = null,
    tag: String? = null,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = supporting?.let { { SupportingText(it) } },
        trailingContent = {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = transparentItem,
        modifier = Modifier
            .tagged(tag)
            .clickable(onClick = onClick),
    )
}

/** A row with an optional trailing element and actions laid under its text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InfoRow(
    title: String,
    supporting: String? = null,
    supportingTag: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    // A large font leaves the title a word per line beside a chip, so it is drawn below the title.
    val stacked = trailing != null && LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    val under = trailing.takeIf { stacked }
    ListItem(
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = if (supporting == null && actions == null && under == null) {
            null
        } else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    under?.let { Box(Modifier.padding(vertical = 4.dp)) { it() } }
                    supporting?.let { SupportingText(it, Modifier.tagged(supportingTag)) }
                    actions?.let {
                        // Wraps onto a second line rather than squeezing a button at a large font.
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 6.dp),
                        ) { it() }
                    }
                }
            }
        },
        trailingContent = trailing.takeUnless { stacked },
        colors = transparentItem,
    )
}

/** Label and value stacked cleanly for key/value diagnostics and metadata rows. */
@Composable
internal fun ValueRow(label: String, value: String, valueTag: String? = null) {
    ListItem(
        headlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.tagged(valueTag),
            )
        },
        colors = transparentItem,
    )
}

// Commits on release only, since every write re-emits the config flow and rebuilds all three
// overlay windows, which visibly stutters on HyperOS.
@Composable
internal fun ThresholdSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    formatter: @Composable (Int) -> String,
    onPreviewChange: ((Float) -> Unit)? = null,
    onCommit: (Float) -> Unit,
) {
    var dragging by rememberSaveable { mutableStateOf(false) }
    var local by rememberSaveable { mutableFloatStateOf(value) }
    LaunchedEffect(value) { if (!dragging) local = value }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            )
            Text(
                text = formatter(local.roundToInt()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = local,
            valueRange = range,
            onValueChange = {
                dragging = true
                local = it
                onPreviewChange?.invoke(it)
            },
            onValueChangeFinished = {
                dragging = false
                onCommit(local)
            },
        )
    }
}

@Composable
internal fun LastProblem(failure: String?) {
    ValueRow(
        label = stringResource(R.string.label_last_problem),
        value = failure ?: stringResource(R.string.diag_none),
    )
}
