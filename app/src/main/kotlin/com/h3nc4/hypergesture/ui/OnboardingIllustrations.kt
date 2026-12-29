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

import android.content.ContentResolver
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

internal enum class PreviewGesture { LEFT_BACK, RIGHT_BACK, HOME, RECENTS }

/**
 * Architectural edge-gesture diagram echoing HyperGesture's launcher mark (crisp vertical edge bar
 * plus geometric directional arrow). Supports real touch swipes so users can feel Back, Home, and
 * Recents right inside the walkthrough without leaving the screen.
 */
@Composable
internal fun GestureEdgeCanvas(
    interactive: Boolean,
    height: Dp,
    modifier: Modifier = Modifier,
    showIdleCue: Boolean = false,
    showHintCaption: Boolean = false,
) {
    val context = LocalContext.current
    val animationsEnabled = remember(context) { animationsEnabled(context.contentResolver) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val surface = MaterialTheme.colorScheme.surface
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var activeTouchStart by remember { mutableStateOf<Offset?>(null) }
    var activeTouchCurrent by remember { mutableStateOf<Offset?>(null) }
    var lastTriggered by remember { mutableStateOf<PreviewGesture?>(null) }
    var holdingForRecents by remember { mutableStateOf(false) }
    val feedbackAlpha = remember { Animatable(0f) }

    val backLabel = stringResource(R.string.gesture_back_name)
    val homeLabel = stringResource(R.string.value_home_label)
    val recentsLabel = stringResource(R.string.value_recents_label)
    val tryHint = stringResource(R.string.onboarding_try_pad_hint)

    val labelFor: (PreviewGesture) -> String = { gesture ->
        when (gesture) {
            PreviewGesture.LEFT_BACK, PreviewGesture.RIGHT_BACK -> backLabel
            PreviewGesture.HOME -> homeLabel
            PreviewGesture.RECENTS -> recentsLabel
        }
    }

    // Gentle single-gesture cue cycle when idle (skipped when reduced motion is active).
    val cueProgress = if (showIdleCue && animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "edge_cue")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5_400, easing = { it }),
                repeatMode = RepeatMode.Restart,
            ),
            label = "edge_cue_phase",
        )
        value
    } else {
        -1f
    }

    LaunchedEffect(lastTriggered) {
        if (lastTriggered != null) {
            feedbackAlpha.snapTo(1f)
            delay(900L)
            feedbackAlpha.animateTo(0f, tween(320, easing = FastOutSlowInEasing))
            lastTriggered = null
        }
    }

    val swipeThresholdPx = with(density) { 42.dp.toPx() }
    val edgeBandPx = with(density) { 48.dp.toPx() }

    val interactionModifier = if (interactive) {
        Modifier.pointerInput(swipeThresholdPx, edgeBandPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                val fromLeft = start.x <= edgeBandPx
                val fromRight = start.x >= w - edgeBandPx
                val fromBottom = start.y >= h - edgeBandPx

                if (!fromLeft && !fromRight && !fromBottom) return@awaitEachGesture

                activeTouchStart = start
                activeTouchCurrent = start
                holdingForRecents = false
                var triggered: PreviewGesture? = null
                var holdJob: Job? = null

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        holdJob?.cancel()
                        if (triggered == null && fromBottom && (start.y - change.position.y) >= swipeThresholdPx) {
                            triggered = PreviewGesture.HOME
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        break
                    }
                    change.consume()
                    val pos = change.position
                    activeTouchCurrent = pos
                    val dx = pos.x - start.x
                    val dy = start.y - pos.y

                    if (triggered == null) {
                        when {
                            fromLeft && dx >= swipeThresholdPx && abs(dx) > abs(dy) -> {
                                triggered = PreviewGesture.LEFT_BACK
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            fromRight && -dx >= swipeThresholdPx && abs(dx) > abs(dy) -> {
                                triggered = PreviewGesture.RIGHT_BACK
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            fromBottom && dy >= swipeThresholdPx && abs(dy) >= abs(dx) && holdJob == null -> {
                                holdJob = scope.launch {
                                    delay(HOLD_FOR_RECENTS_MS)
                                    holdingForRecents = true
                                    triggered = PreviewGesture.RECENTS
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                        }
                    }
                }

                activeTouchStart = null
                activeTouchCurrent = null
                holdingForRecents = false
                if (triggered != null) {
                    lastTriggered = triggered
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
            .background(surfaceLow)
            .then(interactionModifier),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = 14.dp.toPx()
            val frameLeft = inset
            val frameTop = inset
            val frameW = size.width - inset * 2f
            val frameH = size.height - inset * 2f
            val frameRight = frameLeft + frameW
            val frameBottom = frameTop + frameH
            val frameCorner = CornerRadius(14.dp.toPx(), 14.dp.toPx())

            // Clean inner plane — no fake wallpaper or skeleton content blocks.
            drawRoundRect(
                color = surface,
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameW, frameH),
                cornerRadius = frameCorner,
            )
            drawRoundRect(
                color = outlineVariant,
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameW, frameH),
                cornerRadius = frameCorner,
                style = Stroke(width = 1.dp.toPx()),
            )

            // Active edge strips (the three real HyperGesture touch zones).
            val sideStripH = frameH * 0.44f
            val sideStripTop = frameTop + (frameH - sideStripH) / 2f
            val stripW = 3.5.dp.toPx()
            val handleW = frameW * 0.28f
            val centerX = frameLeft + frameW / 2f
            val centerY = frameTop + frameH / 2f

            val idle = activeTouchStart == null && lastTriggered == null
            val activePhase = if (cueProgress >= 0f && idle) cueProgress.toInt() else -1
            val localPhase = if (cueProgress >= 0f && idle) cueProgress - activePhase else 0f
            // Smooth travel with gentle fade in/out so nothing snaps harshly.
            val easedTravel = FastOutSlowInEasing.transform((localPhase / 0.72f).coerceIn(0f, 1f))
            val phaseAlpha = when {
                cueProgress < 0f || !idle -> 1f
                localPhase < 0.14f -> localPhase / 0.14f
                localPhase < 0.68f -> 1f
                localPhase < 0.88f -> 1f - (localPhase - 0.68f) / 0.20f
                else -> 0f
            }.coerceIn(0f, 1f)

            val leftStripColor = if (lastTriggered == PreviewGesture.LEFT_BACK || activePhase == 0) {
                primary
            } else {
                primary.copy(alpha = 0.42f)
            }
            val rightStripColor = if (lastTriggered == PreviewGesture.RIGHT_BACK || activePhase == 1) {
                primary
            } else {
                primary.copy(alpha = 0.42f)
            }
            val bottomStripColor = if (
                lastTriggered == PreviewGesture.HOME ||
                lastTriggered == PreviewGesture.RECENTS ||
                activePhase == 2
            ) {
                primary
            } else {
                primary.copy(alpha = if (interactive) 0.72f else 0.52f)
            }

            // Left edge bar (launcher-icon anchor)
            drawRoundRect(
                color = leftStripColor,
                topLeft = Offset(frameLeft + 4.dp.toPx(), sideStripTop),
                size = Size(stripW, sideStripH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            // Right edge bar
            drawRoundRect(
                color = rightStripColor,
                topLeft = Offset(frameRight - stripW - 4.dp.toPx(), sideStripTop),
                size = Size(stripW, sideStripH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            // Bottom gesture handle
            drawRoundRect(
                color = bottomStripColor,
                topLeft = Offset(centerX - handleW / 2f, frameBottom - 10.dp.toPx()),
                size = Size(handleW, 3.5.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )

            // Crisp architectural baseline arrow cues.
            val stroke = 2.6.dp.toPx()
            val arrowLen = 30.dp.toPx()
            val arrowOffset = 18.dp.toPx()
            val midY = sideStripTop + sideStripH / 2f

            if (idle && cueProgress >= 0f) {
                // Calm sequential cue: one arrow travels per beat.
                val slide = arrowOffset * easedTravel
                when (activePhase) {
                    0 -> {
                        val sx = frameLeft + 14.dp.toPx()
                        drawArrow(
                            start = Offset(sx, midY),
                            end = Offset(sx + 18.dp.toPx() + slide, midY),
                            color = primary.copy(alpha = phaseAlpha),
                            strokeWidth = stroke,
                        )
                    }
                    1 -> {
                        val sx = frameRight - 14.dp.toPx()
                        drawArrow(
                            start = Offset(sx, midY),
                            end = Offset(sx - 18.dp.toPx() - slide, midY),
                            color = primary.copy(alpha = phaseAlpha),
                            strokeWidth = stroke,
                        )
                    }
                    2 -> {
                        val sy = frameBottom - 18.dp.toPx()
                        drawArrow(
                            start = Offset(centerX, sy),
                            end = Offset(centerX, sy - 20.dp.toPx() - slide),
                            color = primary.copy(alpha = phaseAlpha),
                            strokeWidth = stroke,
                        )
                    }
                }
            } else if (idle) {
                // Static restrained directional markers (used on Finish pad and with reduced motion).
                drawArrow(
                    start = Offset(frameLeft + 16.dp.toPx(), midY),
                    end = Offset(frameLeft + 16.dp.toPx() + arrowLen * 0.75f, midY),
                    color = primary.copy(alpha = 0.6f),
                    strokeWidth = stroke,
                )
                drawArrow(
                    start = Offset(frameRight - 16.dp.toPx(), midY),
                    end = Offset(frameRight - 16.dp.toPx() - arrowLen * 0.75f, midY),
                    color = primary.copy(alpha = 0.6f),
                    strokeWidth = stroke,
                )
                drawArrow(
                    start = Offset(centerX, frameBottom - 20.dp.toPx()),
                    end = Offset(centerX, frameBottom - 20.dp.toPx() - arrowLen * 0.75f),
                    color = primary.copy(alpha = 0.7f),
                    strokeWidth = stroke,
                )
            }

            // Live user finger trail inside the frame.
            val start = activeTouchStart
            val current = activeTouchCurrent
            if (start != null && current != null) {
                val clampedCurrent = Offset(
                    current.x.coerceIn(frameLeft + 8.dp.toPx(), frameRight - 8.dp.toPx()),
                    current.y.coerceIn(frameTop + 8.dp.toPx(), frameBottom - 8.dp.toPx()),
                )
                drawLine(
                    color = primaryContainer,
                    start = start,
                    end = clampedCurrent,
                    strokeWidth = 10.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawArrow(
                    start = start,
                    end = clampedCurrent,
                    color = primary,
                    strokeWidth = 3.dp.toPx(),
                )
                if (holdingForRecents) {
                    drawCircle(
                        color = primary.copy(alpha = 0.25f),
                        radius = 18.dp.toPx(),
                        center = clampedCurrent,
                    )
                }
            }

            // Subtle confirmation ring when a gesture fires.
            if (lastTriggered != null && feedbackAlpha.value > 0.01f) {
                drawCircle(
                    color = primaryContainer.copy(alpha = feedbackAlpha.value * 0.7f),
                    radius = 28.dp.toPx() + (1f - feedbackAlpha.value) * 14.dp.toPx(),
                    center = Offset(centerX, centerY),
                )
            }
        }

        // Centered status readout inside the interactive pad (quiet until triggered).
        val centerText = lastTriggered?.let(labelFor) ?: if (showHintCaption && activeTouchStart == null) {
            tryHint
        } else {
            null
        }
        if (centerText != null) {
            val isTriggered = lastTriggered != null
            Text(
                text = centerText,
                style = if (isTriggered) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                fontWeight = if (isTriggered) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isTriggered) onSurface else onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 36.dp),
            )
        }
    }
}

/** Concise 3-column inline legend beneath the gesture diagram (no pill soup). */
@Composable
internal fun GestureKeyRow(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GestureKeyCell(
            label = stringResource(R.string.gesture_back_name),
            detail = stringResource(R.string.onboarding_key_back),
            modifier = Modifier.weight(1f),
        )
        GestureKeyCell(
            label = stringResource(R.string.value_home_label),
            detail = stringResource(R.string.onboarding_key_home),
            modifier = Modifier.weight(1f),
        )
        GestureKeyCell(
            label = stringResource(R.string.value_recents_label),
            detail = stringResource(R.string.onboarding_key_recents),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GestureKeyCell(label: String, detail: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun DrawScope.drawArrow(
    start: Offset,
    end: Offset,
    color: Color,
    strokeWidth: Float,
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy)
    if (len < 4f) return
    val ux = dx / len
    val uy = dy / len
    val head = (6.dp.toPx()).coerceAtMost(len * 0.45f)

    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    val left = Offset(end.x - ux * head - uy * head * 0.72f, end.y - uy * head + ux * head * 0.72f)
    val right = Offset(end.x - ux * head + uy * head * 0.72f, end.y - uy * head - ux * head * 0.72f)
    drawPath(
        path = Path().apply {
            moveTo(left.x, left.y)
            lineTo(end.x, end.y)
            lineTo(right.x, right.y)
        },
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun animationsEnabled(resolver: ContentResolver): Boolean = runCatching {
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
}.getOrDefault(true)

private const val HOLD_FOR_RECENTS_MS = 320L
