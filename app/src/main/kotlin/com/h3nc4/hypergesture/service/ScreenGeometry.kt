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

package com.h3nc4.hypergesture.service

import android.content.Context
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import com.h3nc4.hypergesture.gesture.ScreenEdge

/**
 * Read from `currentWindowMetrics`, never `resources.displayMetrics`: the latter can
 * report only the app-usable area, while the `rawX/rawY` the recognizer compares against
 * are full-display coordinates, and mixing the two breaks bottom-edge detection.
 */
internal data class ScreenGeometry(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val navLeftPx: Int,
    val navRightPx: Int,
    val navBottomPx: Int,
) {

    /** From the window bounds, which swap on every rotation the display goes through. */
    val landscape: Boolean get() = widthPx > heightPx

    companion object {
        fun current(context: Context, windowManager: WindowManager): ScreenGeometry {
            val metrics = windowManager.currentWindowMetrics
            val nav = metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars())
            return ScreenGeometry(
                widthPx = metrics.bounds.width(),
                heightPx = metrics.bounds.height(),
                density = context.resources.displayMetrics.density,
                navLeftPx = nav.left,
                navRightPx = nav.right,
                navBottomPx = nav.bottom,
            )
        }
    }
}

/**
 * Strips stop short of each edge's full length so the status bar, app bar controls and
 * the bottom corners stay natively touchable.
 */
internal data class OverlayLayout(
    val sideLengthPercent: Int = 80,
    val bottomLengthPercent: Int = 90,
)

internal const val MIN_SIDE_STRIP_HEIGHT_DP = 48f

internal data class StripDimensions(
    val widthPx: Int,
    val heightPx: Int,
    val gravity: Int,
    val yOffsetPx: Int = 0,
)

private fun scaledPercent(valuePx: Int, percent: Int): Int = ((valuePx.toLong() * percent.toLong()) / 100L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

internal fun calculateStripDimensions(
    edge: ScreenEdge,
    edgeWidthDp: Float,
    geometry: ScreenGeometry,
    layout: OverlayLayout = OverlayLayout(),
    imeBottomPx: Int = 0,
    minSideHeightDp: Float = MIN_SIDE_STRIP_HEIGHT_DP,
): StripDimensions {
    val thicknessPx = (edgeWidthDp * geometry.density).toInt().coerceAtLeast(1)
    return when (edge) {
        ScreenEdge.LEFT -> sideStripDimensions(
            widthPx = thicknessPx + geometry.navLeftPx,
            horizontalGravity = Gravity.START,
            geometry = geometry,
            layout = layout,
            imeBottomPx = imeBottomPx,
            minSideHeightDp = minSideHeightDp,
        )
        ScreenEdge.RIGHT -> sideStripDimensions(
            widthPx = thicknessPx + geometry.navRightPx,
            horizontalGravity = Gravity.END,
            geometry = geometry,
            layout = layout,
            imeBottomPx = imeBottomPx,
            minSideHeightDp = minSideHeightDp,
        )
        ScreenEdge.BOTTOM -> StripDimensions(
            widthPx = scaledPercent(geometry.widthPx, layout.bottomLengthPercent),
            heightPx = thicknessPx + geometry.navBottomPx,
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        )
    }
}

private fun sideStripDimensions(
    widthPx: Int,
    horizontalGravity: Int,
    geometry: ScreenGeometry,
    layout: OverlayLayout,
    imeBottomPx: Int,
    minSideHeightDp: Float,
): StripDimensions {
    val defaultHeightPx = scaledPercent(geometry.heightPx, layout.sideLengthPercent)
    if (imeBottomPx <= 0) {
        return StripDimensions(
            widthPx = widthPx,
            heightPx = defaultHeightPx,
            gravity = horizontalGravity or Gravity.CENTER_VERTICAL,
        )
    }
    val defaultTopPx = (geometry.heightPx - defaultHeightPx) / 2
    val defaultBottomPx = defaultTopPx + defaultHeightPx
    val keyboardTopPx = (geometry.heightPx - imeBottomPx).coerceAtLeast(0)
    val availableHeightPx = minOf(defaultBottomPx, keyboardTopPx) - defaultTopPx
    val minHeightPx = (minSideHeightDp * geometry.density).toInt().coerceAtLeast(1)
    return StripDimensions(
        widthPx = widthPx,
        heightPx = if (availableHeightPx < minHeightPx) 0 else availableHeightPx,
        gravity = horizontalGravity or Gravity.TOP,
        yOffsetPx = defaultTopPx,
    )
}
