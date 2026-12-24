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

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.ui.theme.success
import com.h3nc4.hypergesture.ui.theme.successContainer

/**
 * Stylized phone illustration highlighting the three edge gesture zones
 * (left/right Back swipes and bottom Home/Recents swipe) with a gentle pulse.
 */
@Composable
internal fun GesturePhoneHero(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val surface = MaterialTheme.colorScheme.surface
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val outline = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceMuted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)

    val transition = rememberInfiniteTransition(label = "hero_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "swipe_progress",
    )

    Canvas(modifier = modifier.size(width = 216.dp, height = 228.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)

        // Soft ambient glow behind the phone
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryContainer.copy(alpha = 0.85f), Color.Transparent),
                center = center,
                radius = size.minDimension * 0.56f,
            ),
            radius = size.minDimension * 0.56f,
            center = center,
        )

        val phoneW = size.width * 0.52f
        val phoneH = size.height * 0.88f
        val phoneLeft = (size.width - phoneW) / 2f
        val phoneTop = (size.height - phoneH) / 2f
        val corner = CornerRadius(24.dp.toPx(), 24.dp.toPx())

        // Phone shell
        drawRoundRect(
            color = surface,
            topLeft = Offset(phoneLeft, phoneTop),
            size = Size(phoneW, phoneH),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(phoneLeft, phoneTop),
            size = Size(phoneW, phoneH),
            cornerRadius = corner,
            style = Stroke(width = 2.dp.toPx()),
        )

        // Minimal camera notch pill
        val pillW = 26.dp.toPx()
        val pillH = 5.dp.toPx()
        drawRoundRect(
            color = outline.copy(alpha = 0.65f),
            topLeft = Offset(center.x - pillW / 2f, phoneTop + 10.dp.toPx()),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
        )

        // Subtle mock content lines inside screen
        val contentLeft = phoneLeft + 18.dp.toPx()
        val contentW = phoneW - 36.dp.toPx()
        drawRoundRect(
            color = surfaceHigh,
            topLeft = Offset(contentLeft, phoneTop + 34.dp.toPx()),
            size = Size(contentW, 38.dp.toPx()),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )
        drawRoundRect(
            color = onSurfaceMuted,
            topLeft = Offset(contentLeft, phoneTop + 86.dp.toPx()),
            size = Size(contentW * 0.72f, 8.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        )
        drawRoundRect(
            color = onSurfaceMuted.copy(alpha = 0.16f),
            topLeft = Offset(contentLeft, phoneTop + 102.dp.toPx()),
            size = Size(contentW * 0.9f, 8.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        )
        drawRoundRect(
            color = surfaceHigh.copy(alpha = 0.7f),
            topLeft = Offset(contentLeft, phoneTop + 124.dp.toPx()),
            size = Size(contentW, 30.dp.toPx()),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )

        // Active edge strips (left, right, bottom)
        val stripThickness = 4.dp.toPx()
        val sideStripTop = phoneTop + phoneH * 0.34f
        val sideStripH = phoneH * 0.34f
        drawRoundRect(
            color = primary.copy(alpha = 0.35f),
            topLeft = Offset(phoneLeft + 2.dp.toPx(), sideStripTop),
            size = Size(stripThickness, sideStripH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        drawRoundRect(
            color = primary.copy(alpha = 0.35f),
            topLeft = Offset(phoneLeft + phoneW - stripThickness - 2.dp.toPx(), sideStripTop),
            size = Size(stripThickness, sideStripH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        val handleW = phoneW * 0.42f
        drawRoundRect(
            color = primary,
            topLeft = Offset(center.x - handleW / 2f, phoneTop + phoneH - 12.dp.toPx()),
            size = Size(handleW, 3.5.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )

        // Gentle inward swipe arrow (left edge)
        val sideAlpha = (1f - kotlin.math.abs(pulse * 2f - 1f)).coerceIn(0.3f, 1f)
        val leftY = sideStripTop + sideStripH / 2f
        val travel = 14.dp.toPx() * (0.35f + 0.65f * pulse)
        val leftStart = Offset(phoneLeft - 14.dp.toPx(), leftY)
        val leftTip = Offset(phoneLeft + 8.dp.toPx() + travel, leftY)
        drawLine(
            color = primary.copy(alpha = sideAlpha),
            start = leftStart,
            end = leftTip,
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawPath(
            path = Path().apply {
                moveTo(leftTip.x - 6.dp.toPx(), leftTip.y - 6.dp.toPx())
                lineTo(leftTip.x, leftTip.y)
                lineTo(leftTip.x - 6.dp.toPx(), leftTip.y + 6.dp.toPx())
            },
            color = primary.copy(alpha = sideAlpha),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Gentle inward swipe arrow (right edge)
        val rightStart = Offset(phoneLeft + phoneW + 14.dp.toPx(), leftY)
        val rightTip = Offset(phoneLeft + phoneW - 8.dp.toPx() - travel, leftY)
        drawLine(
            color = primary.copy(alpha = sideAlpha),
            start = rightStart,
            end = rightTip,
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawPath(
            path = Path().apply {
                moveTo(rightTip.x + 6.dp.toPx(), rightTip.y - 6.dp.toPx())
                lineTo(rightTip.x, rightTip.y)
                lineTo(rightTip.x + 6.dp.toPx(), rightTip.y + 6.dp.toPx())
            },
            color = primary.copy(alpha = sideAlpha),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Gentle upward swipe arrow (bottom edge)
        val upStart = Offset(center.x, phoneTop + phoneH - 16.dp.toPx())
        val upTip = Offset(center.x, phoneTop + phoneH - 28.dp.toPx() - travel * 0.85f)
        drawLine(
            color = primary.copy(alpha = sideAlpha),
            start = upStart,
            end = upTip,
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawPath(
            path = Path().apply {
                moveTo(upTip.x - 6.dp.toPx(), upTip.y + 6.dp.toPx())
                lineTo(upTip.x, upTip.y)
                lineTo(upTip.x + 6.dp.toPx(), upTip.y + 6.dp.toPx())
            },
            color = primary.copy(alpha = sideAlpha),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** Clean badge illustration for the reliability / keep-running step. */
@Composable
internal fun ReliabilityShieldBadge(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer

    Canvas(modifier = modifier.size(72.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = primaryContainer.copy(alpha = 0.5f), radius = size.minDimension * 0.5f, center = center)
        drawCircle(color = primaryContainer, radius = size.minDimension * 0.36f, center = center)

        val w = size.width * 0.32f
        val h = size.height * 0.36f
        val top = center.y - h * 0.48f
        val shield = Path().apply {
            moveTo(center.x, top)
            lineTo(center.x + w * 0.62f, top + h * 0.18f)
            lineTo(center.x + w * 0.52f, top + h * 0.66f)
            cubicTo(
                center.x + w * 0.42f,
                top + h * 0.86f,
                center.x + w * 0.16f,
                top + h * 0.96f,
                center.x,
                top + h,
            )
            cubicTo(
                center.x - w * 0.16f,
                top + h * 0.96f,
                center.x - w * 0.42f,
                top + h * 0.86f,
                center.x - w * 0.52f,
                top + h * 0.66f,
            )
            lineTo(center.x - w * 0.62f, top + h * 0.18f)
            close()
        }
        drawPath(
            path = shield,
            color = primary,
            style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
        )
        // Check inside shield
        val check = Path().apply {
            moveTo(center.x - 5.dp.toPx(), center.y + 0.5.dp.toPx())
            lineTo(center.x - 1.dp.toPx(), center.y + 4.5.dp.toPx())
            lineTo(center.x + 6.dp.toPx(), center.y - 3.5.dp.toPx())
        }
        drawPath(
            path = check,
            color = onPrimaryContainer,
            style = Stroke(width = 2.4.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
        )
    }
}

/** Clean celebration badge shown once gestures are active. */
@Composable
internal fun SuccessCheckBadge(modifier: Modifier = Modifier) {
    val fg = success
    val bg = successContainer

    Canvas(modifier = modifier.size(72.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = bg.copy(alpha = 0.55f), radius = size.minDimension * 0.5f, center = center)
        drawCircle(color = bg, radius = size.minDimension * 0.36f, center = center)
        drawPath(
            path = Path().apply {
                moveTo(center.x - 11.dp.toPx(), center.y + 1.dp.toPx())
                lineTo(center.x - 3.dp.toPx(), center.y + 9.dp.toPx())
                lineTo(center.x + 12.dp.toPx(), center.y - 7.dp.toPx())
            },
            color = fg,
            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** Minimal bolt badge for automatic Shizuku setup. */
@Composable
internal fun AutoSetupBadge(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer

    Canvas(modifier = modifier.size(72.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = primaryContainer.copy(alpha = 0.5f), radius = size.minDimension * 0.5f, center = center)
        drawCircle(color = primaryContainer, radius = size.minDimension * 0.36f, center = center)
        val bolt = Path().apply {
            moveTo(center.x + 2.dp.toPx(), center.y - 13.dp.toPx())
            lineTo(center.x - 8.dp.toPx(), center.y + 1.dp.toPx())
            lineTo(center.x - 1.dp.toPx(), center.y + 1.dp.toPx())
            lineTo(center.x - 2.dp.toPx(), center.y + 13.dp.toPx())
            lineTo(center.x + 8.dp.toPx(), center.y - 1.dp.toPx())
            lineTo(center.x + 1.dp.toPx(), center.y - 1.dp.toPx())
            close()
        }
        drawPath(path = bolt, color = primary)
    }
}

/** Small icon showing a single gesture direction cleanly inside the reference card. */
@Composable
internal fun MiniGestureIcon(kind: MiniGestureKind, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.primaryContainer

    Canvas(modifier = modifier.size(36.dp)) {
        drawRoundRect(
            color = track,
            size = size,
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )
        val c = Offset(size.width / 2f, size.height / 2f)
        when (kind) {
            MiniGestureKind.BACK -> {
                drawLine(
                    color = primary,
                    start = Offset(7.dp.toPx(), c.y),
                    end = Offset(size.width - 10.dp.toPx(), c.y),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawPath(
                    path = Path().apply {
                        moveTo(size.width - 15.dp.toPx(), c.y - 5.dp.toPx())
                        lineTo(size.width - 10.dp.toPx(), c.y)
                        lineTo(size.width - 15.dp.toPx(), c.y + 5.dp.toPx())
                    },
                    color = primary,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            MiniGestureKind.HOME -> {
                drawLine(
                    color = primary,
                    start = Offset(c.x, size.height - 8.dp.toPx()),
                    end = Offset(c.x, 10.dp.toPx()),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawPath(
                    path = Path().apply {
                        moveTo(c.x - 5.dp.toPx(), 15.dp.toPx())
                        lineTo(c.x, 10.dp.toPx())
                        lineTo(c.x + 5.dp.toPx(), 15.dp.toPx())
                    },
                    color = primary,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            MiniGestureKind.RECENTS -> {
                drawLine(
                    color = primary,
                    start = Offset(c.x, size.height - 8.dp.toPx()),
                    end = Offset(c.x, 13.dp.toPx()),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = primary,
                    radius = 4.dp.toPx(),
                    center = Offset(c.x, 12.dp.toPx()),
                )
            }
        }
    }
}

internal enum class MiniGestureKind { BACK, HOME, RECENTS }
