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

import android.content.Context
import android.os.Build
import android.view.RoundedCorner
import android.view.WindowManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.gesture.ScreenEdge
import com.h3nc4.hypergesture.service.OverlayLayout
import com.h3nc4.hypergesture.service.ScreenGeometry
import com.h3nc4.hypergesture.service.calculateStripDimensions
import kotlin.math.hypot
import android.view.WindowInsets as AndroidWindowInsets

internal const val EDGE_WIDTH_MIN_DP = 8f
internal const val EDGE_WIDTH_MAX_DP = 64f
internal const val SIDE_SWIPE_MIN_DP = 8f
internal const val SIDE_SWIPE_MAX_DP = 80f
internal const val BOTTOM_SWIPE_MIN_DP = 4f
internal const val BOTTOM_SWIPE_MAX_DP = 60f

internal enum class EdgePreviewMode {
    LEFT_EDGE_WIDTH,
    RIGHT_EDGE_WIDTH,
    BOTTOM_EDGE_HEIGHT,
    SIDE_SWIPE,
    BOTTOM_SWIPE,
}

internal data class EdgePreviewState(
    val mode: EdgePreviewMode,
    val leftEdgeWidthDp: Float,
    val rightEdgeWidthDp: Float,
    val bottomEdgeWidthDp: Float,
    val sideSwipeDistanceDp: Float,
    val bottomSwipeDistanceDp: Float,
    val leftEdgeEnabled: Boolean,
    val rightEdgeEnabled: Boolean,
) {
    companion object {
        fun from(mode: EdgePreviewMode, configuration: GestureConfiguration): EdgePreviewState = EdgePreviewState(
            mode = mode,
            leftEdgeWidthDp = configuration.leftEdgeWidthDp,
            rightEdgeWidthDp = configuration.rightEdgeWidthDp,
            bottomEdgeWidthDp = configuration.edgeWidthDp,
            sideSwipeDistanceDp = configuration.sideMinimumSwipeDistanceDp,
            bottomSwipeDistanceDp = configuration.bottomMinimumSwipeDistanceDp,
            leftEdgeEnabled = configuration.leftEdgeBackEnabled,
            rightEdgeEnabled = configuration.rightEdgeBackEnabled,
        )
    }
}

internal data class RectBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

internal data class DisplayCornerRadii(
    val topLeftPx: Float = 0f,
    val topRightPx: Float = 0f,
    val bottomRightPx: Float = 0f,
    val bottomLeftPx: Float = 0f,
)

internal data class CornerRadiiPx(
    val topLeft: Float = 0f,
    val topRight: Float = 0f,
    val bottomRight: Float = 0f,
    val bottomLeft: Float = 0f,
)

internal data class DisplayCutoutInsets(
    val leftPx: Float = 0f,
    val topPx: Float = 0f,
    val rightPx: Float = 0f,
    val bottomPx: Float = 0f,
)

internal data class DisplayEdgeSpecs(
    val widthPx: Float,
    val heightPx: Float,
    val density: Float,
    val navLeftPx: Float = 0f,
    val navRightPx: Float = 0f,
    val navBottomPx: Float = 0f,
    val cutout: DisplayCutoutInsets = DisplayCutoutInsets(),
    val corners: DisplayCornerRadii = DisplayCornerRadii(),
)

internal data class EdgeOverlayGeometry(
    val leftStrip: RectBounds?,
    val rightStrip: RectBounds?,
    val bottomStrip: RectBounds,
    val leftSwipeDistancePx: Float,
    val rightSwipeDistancePx: Float,
    val bottomSwipeDistancePx: Float,
    val screenCorners: CornerRadiiPx,
    val cutout: DisplayCutoutInsets,
    val safeArea: RectBounds,
    val sideArrowY: Float,
    val bottomArrowX: Float,
)

private enum class StripOuterEdge {
    LEFT,
    RIGHT,
    BOTTOM,
}

/**
 * Proportionally clamps physical corner radii per CSS Backgrounds Level 3 §5.5 so adjacent
 * corners never overlap while preserving asymmetric shapes (such as a foldable hinge edge).
 */
internal fun clampCornerRadii(
    corners: DisplayCornerRadii,
    widthPx: Float,
    heightPx: Float,
): CornerRadiiPx {
    if (!widthPx.isFinite() || !heightPx.isFinite() || widthPx <= 0f || heightPx <= 0f) {
        return CornerRadiiPx()
    }
    val tl = sanitizeNonNegative(corners.topLeftPx)
    val tr = sanitizeNonNegative(corners.topRightPx)
    val br = sanitizeNonNegative(corners.bottomRightPx)
    val bl = sanitizeNonNegative(corners.bottomLeftPx)

    var scale = 1f
    val top = tl + tr
    val bottom = bl + br
    val left = tl + bl
    val right = tr + br
    if (top > widthPx) scale = minOf(scale, widthPx / top)
    if (bottom > widthPx) scale = minOf(scale, widthPx / bottom)
    if (left > heightPx) scale = minOf(scale, heightPx / left)
    if (right > heightPx) scale = minOf(scale, heightPx / right)

    return CornerRadiiPx(
        topLeft = tl * scale,
        topRight = tr * scale,
        bottomRight = br * scale,
        bottomLeft = bl * scale,
    )
}

/**
 * Computes exact screen-edge highlight bounds matching [calculateStripDimensions] used by the live
 * `EdgeTouchOverlay` strips so what the user sees while dragging matches what they touch.
 */
internal fun computeEdgeOverlayGeometry(
    specs: DisplayEdgeSpecs,
    state: EdgePreviewState,
    layout: OverlayLayout = OverlayLayout(),
): EdgeOverlayGeometry? {
    val widthPx = specs.widthPx
    val heightPx = specs.heightPx
    val density = specs.density
    if (!widthPx.isFinite() ||
        !heightPx.isFinite() ||
        !density.isFinite() ||
        widthPx < 1f ||
        heightPx < 1f ||
        density <= 0f
    ) {
        return null
    }

    val widthInt = widthPx.toInt()
    val heightInt = heightPx.toInt()
    if (widthInt <= 0 || heightInt <= 0) {
        return null
    }

    val safeNavLeft = sanitizeInset(specs.navLeftPx, widthPx)
    val safeNavRight = sanitizeInset(specs.navRightPx, widthPx)
    val safeNavBottom = sanitizeInset(specs.navBottomPx, heightPx)

    val safeCutout = DisplayCutoutInsets(
        leftPx = sanitizeInset(specs.cutout.leftPx, widthPx),
        topPx = sanitizeInset(specs.cutout.topPx, heightPx),
        rightPx = sanitizeInset(specs.cutout.rightPx, widthPx),
        bottomPx = sanitizeInset(specs.cutout.bottomPx, heightPx),
    )
    val safeArea = RectBounds(
        left = safeCutout.leftPx,
        top = safeCutout.topPx,
        right = (widthPx - safeCutout.rightPx).coerceAtLeast(safeCutout.leftPx),
        bottom = (heightPx - safeCutout.bottomPx).coerceAtLeast(safeCutout.topPx),
    )

    val leftEdgeDp = sanitizeDp(state.leftEdgeWidthDp, EDGE_WIDTH_MIN_DP, EDGE_WIDTH_MAX_DP)
    val rightEdgeDp = sanitizeDp(state.rightEdgeWidthDp, EDGE_WIDTH_MIN_DP, EDGE_WIDTH_MAX_DP)
    val bottomEdgeDp = sanitizeDp(state.bottomEdgeWidthDp, EDGE_WIDTH_MIN_DP, EDGE_WIDTH_MAX_DP)
    val sideDp = sanitizeDp(state.sideSwipeDistanceDp, SIDE_SWIPE_MIN_DP, SIDE_SWIPE_MAX_DP)
    val bottomDp = sanitizeDp(state.bottomSwipeDistanceDp, BOTTOM_SWIPE_MIN_DP, BOTTOM_SWIPE_MAX_DP)

    val screenGeometry = ScreenGeometry(
        widthPx = widthInt,
        heightPx = heightInt,
        density = density,
        navLeftPx = safeNavLeft.toInt(),
        navRightPx = safeNavRight.toInt(),
        navBottomPx = safeNavBottom.toInt(),
    )

    val leftDim = calculateStripDimensions(ScreenEdge.LEFT, leftEdgeDp, screenGeometry, layout)
    val rightDim = calculateStripDimensions(ScreenEdge.RIGHT, rightEdgeDp, screenGeometry, layout)
    val bottomDim = calculateStripDimensions(ScreenEdge.BOTTOM, bottomEdgeDp, screenGeometry, layout)

    val leftWidthPx = safeStripExtent(leftDim.widthPx, widthPx)
    val rightWidthPx = safeStripExtent(rightDim.widthPx, widthPx)
    val sideHeightPx = safeStripExtent(leftDim.heightPx, heightPx)
    val bottomWidthPx = safeStripExtent(bottomDim.widthPx, widthPx)
    val bottomHeightPx = safeStripExtent(bottomDim.heightPx, heightPx)

    val sideTop = (heightPx - sideHeightPx) / 2f
    val sideBottom = sideTop + sideHeightPx
    val bottomLeft = (widthPx - bottomWidthPx) / 2f
    val bottomRight = bottomLeft + bottomWidthPx

    val leftStrip = if (state.leftEdgeEnabled) {
        RectBounds(
            left = 0f,
            top = sideTop,
            right = leftWidthPx,
            bottom = sideBottom,
        )
    } else {
        null
    }

    val rightStrip = if (state.rightEdgeEnabled) {
        RectBounds(
            left = (widthPx - rightWidthPx).coerceAtLeast(0f),
            top = sideTop,
            right = widthPx,
            bottom = sideBottom,
        )
    } else {
        null
    }

    val bottomStrip = RectBounds(
        left = bottomLeft,
        top = (heightPx - bottomHeightPx).coerceAtLeast(0f),
        right = bottomRight,
        bottom = heightPx,
    )

    val safeSideTop = maxOf(sideTop, safeArea.top)
    val safeSideBottom = minOf(sideBottom, safeArea.bottom)
    val sideArrowY = if (safeSideBottom > safeSideTop) {
        (safeSideTop + safeSideBottom) / 2f
    } else {
        (sideTop + sideBottom) / 2f
    }

    val safeBottomLeft = maxOf(bottomLeft, safeArea.left)
    val safeBottomRight = minOf(bottomRight, safeArea.right)
    val bottomArrowX = if (safeBottomRight > safeBottomLeft) {
        (safeBottomLeft + safeBottomRight) / 2f
    } else {
        (bottomLeft + bottomRight) / 2f
    }

    val maxSideSwipePx = (widthPx * 0.45f).coerceAtLeast(0f)
    val sideSwipePx = (sideDp * density).coerceIn(0f, maxSideSwipePx)
    val bottomSwipePx = (bottomDp * density).coerceIn(0f, (heightPx * 0.45f).coerceAtLeast(0f))

    return EdgeOverlayGeometry(
        leftStrip = leftStrip,
        rightStrip = rightStrip,
        bottomStrip = bottomStrip,
        leftSwipeDistancePx = if (state.leftEdgeEnabled) sideSwipePx else 0f,
        rightSwipeDistancePx = if (state.rightEdgeEnabled) sideSwipePx else 0f,
        bottomSwipeDistancePx = bottomSwipePx,
        screenCorners = clampCornerRadii(specs.corners, widthPx, heightPx),
        cutout = safeCutout,
        safeArea = safeArea,
        sideArrowY = sideArrowY,
        bottomArrowX = bottomArrowX,
    )
}

private fun sanitizeDp(value: Float, min: Float, max: Float): Float = if (value.isFinite()) {
    value.coerceIn(min, max)
} else {
    min
}

private fun sanitizeNonNegative(value: Float): Float = if (value.isFinite()) {
    value.coerceAtLeast(0f)
} else {
    0f
}

private fun sanitizeInset(value: Float, limit: Float): Float = if (value.isFinite()) {
    value.coerceIn(0f, limit)
} else {
    0f
}

private fun safeStripExtent(rawPx: Int, maxPx: Float): Float = if (rawPx < 0) {
    maxPx
} else {
    rawPx.toFloat().coerceIn(1f, maxPx)
}

private fun readDisplayEdgeSpecs(context: Context): DisplayEdgeSpecs? {
    val windowManager = context.getSystemService(WindowManager::class.java) ?: return null
    val screen = ScreenGeometry.current(context, windowManager)
    val insets = windowManager.currentWindowMetrics.windowInsets
    val cutout = insets.getInsets(AndroidWindowInsets.Type.displayCutout())
    val corners = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisplayCornerRadii(
            topLeftPx = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f,
            topRightPx = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.toFloat() ?: 0f,
            bottomRightPx = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat() ?: 0f,
            bottomLeftPx = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f,
        )
    } else {
        DisplayCornerRadii()
    }
    return DisplayEdgeSpecs(
        widthPx = screen.widthPx.toFloat(),
        heightPx = screen.heightPx.toFloat(),
        density = screen.density,
        navLeftPx = screen.navLeftPx.toFloat(),
        navRightPx = screen.navRightPx.toFloat(),
        navBottomPx = screen.navBottomPx.toFloat(),
        cutout = DisplayCutoutInsets(
            leftPx = cutout.left.toFloat(),
            topPx = cutout.top.toFloat(),
            rightPx = cutout.right.toFloat(),
            bottomPx = cutout.bottom.toFloat(),
        ),
        corners = corners,
    )
}

/**
 * Full-screen, non-touchable translucent highlight drawn around the actual phone edges while
 * the user drags Edge width, Side swipe, or Bottom swipe in Gesture settings.
 */
@Composable
internal fun EdgeZonePreviewOverlay(
    state: EdgePreviewState?,
    modifier: Modifier = Modifier,
) {
    // Hold the last non-null state while fading out so releasing a slider dissolves smoothly.
    var lastState by remember { mutableStateOf(state) }
    SideEffect {
        if (state != null) {
            lastState = state
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (state != null) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (state != null) 120 else 240,
            easing = FastOutSlowInEasing,
        ),
        label = "edge_preview_alpha",
    )

    val activeState = state ?: lastState ?: return
    if (alpha <= 0.01f) return

    val primary = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val windowSpecs = remember(context, configuration, density, canvasSize) {
        readDisplayEdgeSpecs(context)
    }

    val fallbackNavLeftPx: Float
    val fallbackNavRightPx: Float
    val fallbackNavBottomPx: Float
    val fallbackCutout: DisplayCutoutInsets
    if (windowSpecs == null) {
        val navInsets = WindowInsets.navigationBars
        val cutoutInsets = WindowInsets.displayCutout
        fallbackNavLeftPx = navInsets.getLeft(density, layoutDirection).toFloat()
        fallbackNavRightPx = navInsets.getRight(density, layoutDirection).toFloat()
        fallbackNavBottomPx = navInsets.getBottom(density).toFloat()
        fallbackCutout = DisplayCutoutInsets(
            leftPx = cutoutInsets.getLeft(density, layoutDirection).toFloat(),
            topPx = cutoutInsets.getTop(density).toFloat(),
            rightPx = cutoutInsets.getRight(density, layoutDirection).toFloat(),
            bottomPx = cutoutInsets.getBottom(density).toFloat(),
        )
    } else {
        fallbackNavLeftPx = 0f
        fallbackNavRightPx = 0f
        fallbackNavBottomPx = 0f
        fallbackCutout = DisplayCutoutInsets()
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it },
    ) {
        val effectiveSpecs = windowSpecs?.copy(
            widthPx = size.width,
            heightPx = size.height,
        ) ?: DisplayEdgeSpecs(
            widthPx = size.width,
            heightPx = size.height,
            density = density.density,
            navLeftPx = fallbackNavLeftPx,
            navRightPx = fallbackNavRightPx,
            navBottomPx = fallbackNavBottomPx,
            cutout = fallbackCutout,
        )
        val geometry = computeEdgeOverlayGeometry(
            specs = effectiveSpecs,
            state = activeState,
        ) ?: return@Canvas

        val stripFillAlpha = when (activeState.mode) {
            EdgePreviewMode.LEFT_EDGE_WIDTH,
            EdgePreviewMode.RIGHT_EDGE_WIDTH,
            EdgePreviewMode.BOTTOM_EDGE_HEIGHT,
            -> 0.30f * alpha
            EdgePreviewMode.SIDE_SWIPE, EdgePreviewMode.BOTTOM_SWIPE -> 0.14f * alpha
        }
        val stripBorderAlpha = when (activeState.mode) {
            EdgePreviewMode.LEFT_EDGE_WIDTH,
            EdgePreviewMode.RIGHT_EDGE_WIDTH,
            EdgePreviewMode.BOTTOM_EDGE_HEIGHT,
            -> 0.90f * alpha
            EdgePreviewMode.SIDE_SWIPE, EdgePreviewMode.BOTTOM_SWIPE -> 0.45f * alpha
        }
        val borderPx = 2.dp.toPx()
        val innerCornerPx = 10.dp.toPx()
        val screenPath = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                    topLeftCornerRadius = CornerRadius(geometry.screenCorners.topLeft, geometry.screenCorners.topLeft),
                    topRightCornerRadius = CornerRadius(geometry.screenCorners.topRight, geometry.screenCorners.topRight),
                    bottomRightCornerRadius = CornerRadius(
                        geometry.screenCorners.bottomRight,
                        geometry.screenCorners.bottomRight,
                    ),
                    bottomLeftCornerRadius = CornerRadius(
                        geometry.screenCorners.bottomLeft,
                        geometry.screenCorners.bottomLeft,
                    ),
                ),
            )
        }

        clipPath(screenPath) {
            when (activeState.mode) {
                EdgePreviewMode.LEFT_EDGE_WIDTH -> {
                    geometry.leftStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.LEFT, primary, stripFillAlpha, stripBorderAlpha, borderPx, innerCornerPx)
                    }
                    geometry.rightStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.RIGHT, primary, 0.10f * alpha, 0.30f * alpha, borderPx, innerCornerPx)
                    }
                    drawEdgeBand(
                        geometry.bottomStrip,
                        screenPath,
                        StripOuterEdge.BOTTOM,
                        primary,
                        0.10f * alpha,
                        0.30f * alpha,
                        borderPx,
                        innerCornerPx,
                    )
                }
                EdgePreviewMode.RIGHT_EDGE_WIDTH -> {
                    geometry.leftStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.LEFT, primary, 0.10f * alpha, 0.30f * alpha, borderPx, innerCornerPx)
                    }
                    geometry.rightStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.RIGHT, primary, stripFillAlpha, stripBorderAlpha, borderPx, innerCornerPx)
                    }
                    drawEdgeBand(
                        geometry.bottomStrip,
                        screenPath,
                        StripOuterEdge.BOTTOM,
                        primary,
                        0.10f * alpha,
                        0.30f * alpha,
                        borderPx,
                        innerCornerPx,
                    )
                }
                EdgePreviewMode.BOTTOM_EDGE_HEIGHT -> {
                    geometry.leftStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.LEFT, primary, 0.10f * alpha, 0.30f * alpha, borderPx, innerCornerPx)
                    }
                    geometry.rightStrip?.let {
                        drawEdgeBand(it, screenPath, StripOuterEdge.RIGHT, primary, 0.10f * alpha, 0.30f * alpha, borderPx, innerCornerPx)
                    }
                    drawEdgeBand(
                        geometry.bottomStrip,
                        screenPath,
                        StripOuterEdge.BOTTOM,
                        primary,
                        stripFillAlpha,
                        stripBorderAlpha,
                        borderPx,
                        innerCornerPx,
                    )
                }
                EdgePreviewMode.SIDE_SWIPE -> {
                    geometry.leftStrip?.let { strip ->
                        val maxReach = maxOf(strip.right, size.width * 0.6f)
                        val reach = (strip.right + geometry.leftSwipeDistancePx).coerceIn(strip.right, maxReach)
                        val travelBand = RectBounds(0f, strip.top, reach, strip.bottom)
                        drawEdgeBand(travelBand, screenPath, StripOuterEdge.LEFT, primary, 0.16f * alpha, 0.5f * alpha, borderPx, innerCornerPx)
                        drawEdgeBand(strip, screenPath, StripOuterEdge.LEFT, primary, stripFillAlpha, stripBorderAlpha, borderPx, innerCornerPx)
                        drawThresholdArrow(
                            start = Offset(strip.right, geometry.sideArrowY),
                            end = Offset(reach, geometry.sideArrowY),
                            color = primary.copy(alpha = 0.95f * alpha),
                            strokeWidth = 2.6.dp.toPx(),
                        )
                    }
                    geometry.rightStrip?.let { strip ->
                        val minReach = minOf(strip.left, size.width * 0.4f)
                        val reach = (strip.left - geometry.rightSwipeDistancePx).coerceIn(minReach, strip.left)
                        val travelBand = RectBounds(reach, strip.top, size.width, strip.bottom)
                        drawEdgeBand(travelBand, screenPath, StripOuterEdge.RIGHT, primary, 0.16f * alpha, 0.5f * alpha, borderPx, innerCornerPx)
                        drawEdgeBand(strip, screenPath, StripOuterEdge.RIGHT, primary, stripFillAlpha, stripBorderAlpha, borderPx, innerCornerPx)
                        drawThresholdArrow(
                            start = Offset(strip.left, geometry.sideArrowY),
                            end = Offset(reach, geometry.sideArrowY),
                            color = primary.copy(alpha = 0.95f * alpha),
                            strokeWidth = 2.6.dp.toPx(),
                        )
                    }
                }
                EdgePreviewMode.BOTTOM_SWIPE -> {
                    val strip = geometry.bottomStrip
                    val minReach = minOf(strip.top, size.height * 0.35f)
                    val reach = (strip.top - geometry.bottomSwipeDistancePx).coerceIn(minReach, strip.top)
                    val travelBand = RectBounds(strip.left, reach, strip.right, size.height)
                    drawEdgeBand(travelBand, screenPath, StripOuterEdge.BOTTOM, primary, 0.16f * alpha, 0.5f * alpha, borderPx, innerCornerPx)
                    drawEdgeBand(strip, screenPath, StripOuterEdge.BOTTOM, primary, stripFillAlpha, stripBorderAlpha, borderPx, innerCornerPx)
                    drawThresholdArrow(
                        start = Offset(geometry.bottomArrowX, strip.top),
                        end = Offset(geometry.bottomArrowX, reach),
                        color = primary.copy(alpha = 0.95f * alpha),
                        strokeWidth = 2.6.dp.toPx(),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawEdgeBand(
    bounds: RectBounds,
    screenPath: Path,
    outerEdge: StripOuterEdge,
    color: Color,
    fillAlpha: Float,
    borderAlpha: Float,
    borderPx: Float,
    innerCornerPx: Float,
) {
    if (bounds.width <= 0f || bounds.height <= 0f) return
    val clampedInner = innerCornerPx.coerceIn(0f, minOf(bounds.width, bounds.height) / 2f)
    val innerRadius = CornerRadius(clampedInner, clampedInner)
    val stripRoundRect = when (outerEdge) {
        StripOuterEdge.LEFT -> RoundRect(
            left = bounds.left,
            top = bounds.top,
            right = bounds.right,
            bottom = bounds.bottom,
            topLeftCornerRadius = CornerRadius.Zero,
            topRightCornerRadius = innerRadius,
            bottomRightCornerRadius = innerRadius,
            bottomLeftCornerRadius = CornerRadius.Zero,
        )
        StripOuterEdge.RIGHT -> RoundRect(
            left = bounds.left,
            top = bounds.top,
            right = bounds.right,
            bottom = bounds.bottom,
            topLeftCornerRadius = innerRadius,
            topRightCornerRadius = CornerRadius.Zero,
            bottomRightCornerRadius = CornerRadius.Zero,
            bottomLeftCornerRadius = innerRadius,
        )
        StripOuterEdge.BOTTOM -> RoundRect(
            left = bounds.left,
            top = bounds.top,
            right = bounds.right,
            bottom = bounds.bottom,
            topLeftCornerRadius = innerRadius,
            topRightCornerRadius = innerRadius,
            bottomRightCornerRadius = CornerRadius.Zero,
            bottomLeftCornerRadius = CornerRadius.Zero,
        )
    }
    val stripPath = Path().apply { addRoundRect(stripRoundRect) }
    val clippedPath = Path().apply {
        op(stripPath, screenPath, PathOperation.Intersect)
    }
    drawPath(
        path = clippedPath,
        color = color.copy(alpha = fillAlpha),
    )
    drawPath(
        path = clippedPath,
        color = color.copy(alpha = borderAlpha),
        style = Stroke(width = borderPx),
    )
}

private fun DrawScope.drawThresholdArrow(
    start: Offset,
    end: Offset,
    color: Color,
    strokeWidth: Float,
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy)
    if (len < 6f) return
    val ux = dx / len
    val uy = dy / len
    val head = (7.dp.toPx()).coerceAtMost(len * 0.45f)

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
