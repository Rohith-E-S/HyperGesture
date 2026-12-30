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

import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.gesture.ScreenEdge
import com.h3nc4.hypergesture.service.ScreenGeometry
import com.h3nc4.hypergesture.service.calculateStripDimensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeZonePreviewTest {

    @Test
    fun `invalid dimensions or density return null`() {
        val state = EdgePreviewState.from(EdgePreviewMode.LEFT_EDGE_WIDTH, GestureConfiguration())
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(0f, 2400f, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(0.5f, 2400f, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, -10f, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, 0.9f, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(Float.NaN, 2400f, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, Float.POSITIVE_INFINITY, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, Float.NEGATIVE_INFINITY, 3f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, 2400f, 0f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, 2400f, -2f), state))
        assertNull(computeEdgeOverlayGeometry(DisplayEdgeSpecs(1080f, 2400f, Float.NaN), state))
    }

    @Test
    fun `hyperos portrait profile matches calculateStripDimensions 1 to 1`() {
        val edgeDp = 24f
        val state = EdgePreviewState.from(
            EdgePreviewMode.LEFT_EDGE_WIDTH,
            GestureConfiguration(edgeWidthDp = edgeDp),
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 1220f,
            heightPx = 2712f,
            density = 3.0f,
            navLeftPx = 0f,
            navRightPx = 0f,
            navBottomPx = 60f,
            cutout = DisplayCutoutInsets(topPx = 110f),
            corners = DisplayCornerRadii(132f, 132f, 132f, 132f),
        )
        val screen = ScreenGeometry(
            widthPx = 1220,
            heightPx = 2712,
            density = 3.0f,
            navLeftPx = 0,
            navRightPx = 0,
            navBottomPx = 60,
        )
        val leftDim = calculateStripDimensions(ScreenEdge.LEFT, edgeDp, screen)
        val rightDim = calculateStripDimensions(ScreenEdge.RIGHT, edgeDp, screen)
        val bottomDim = calculateStripDimensions(ScreenEdge.BOTTOM, edgeDp, screen)

        val geometry = computeEdgeOverlayGeometry(specs, state)!!

        assertEquals(leftDim.widthPx.toFloat(), geometry.leftStrip!!.width, 0.01f)
        assertEquals(leftDim.heightPx.toFloat(), geometry.leftStrip.height, 0.01f)
        assertEquals(0f, geometry.leftStrip.left, 0.01f)
        assertEquals(rightDim.widthPx.toFloat(), geometry.rightStrip!!.width, 0.01f)
        assertEquals(1220f, geometry.rightStrip.right, 0.01f)
        assertEquals(bottomDim.widthPx.toFloat(), geometry.bottomStrip.width, 0.01f)
        assertEquals(bottomDim.heightPx.toFloat(), geometry.bottomStrip.height, 0.01f)
        assertEquals(2712f, geometry.bottomStrip.bottom, 0.01f)
        assertEquals(132f, geometry.screenCorners.bottomLeft, 0.01f)
        assertEquals(132f, geometry.screenCorners.bottomRight, 0.01f)
        assertEquals(110f, geometry.safeArea.top, 0.01f)
        assertEquals(geometry.leftStrip.centerY, geometry.sideArrowY, 0.01f)
        assertEquals(geometry.bottomStrip.centerX, geometry.bottomArrowX, 0.01f)
    }

    @Test
    fun `pixel portrait profile matches fractional density strip sizing`() {
        val edgeDp = 22f
        val state = EdgePreviewState.from(
            EdgePreviewMode.LEFT_EDGE_WIDTH,
            GestureConfiguration(edgeWidthDp = edgeDp),
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 1080f,
            heightPx = 2400f,
            density = 2.625f,
            navBottomPx = 63f,
            cutout = DisplayCutoutInsets(topPx = 136f),
            corners = DisplayCornerRadii(104f, 104f, 104f, 104f),
        )
        val screen = ScreenGeometry(
            widthPx = 1080,
            heightPx = 2400,
            density = 2.625f,
            navLeftPx = 0,
            navRightPx = 0,
            navBottomPx = 63,
        )
        val leftDim = calculateStripDimensions(ScreenEdge.LEFT, edgeDp, screen)
        val bottomDim = calculateStripDimensions(ScreenEdge.BOTTOM, edgeDp, screen)

        val geometry = computeEdgeOverlayGeometry(specs, state)!!

        // 22 * 2.625 = 57.75 -> toInt() = 57 in ScreenGeometry.
        assertEquals(57f, leftDim.widthPx.toFloat(), 0.01f)
        assertEquals(leftDim.widthPx.toFloat(), geometry.leftStrip!!.width, 0.01f)
        assertEquals(1920f, geometry.leftStrip.height, 0.01f)
        assertEquals(240f, geometry.leftStrip.top, 0.01f)
        assertEquals(972f, geometry.bottomStrip.width, 0.01f)
        assertEquals(bottomDim.heightPx.toFloat(), geometry.bottomStrip.height, 0.01f)
        assertEquals(120f, geometry.bottomStrip.height, 0.01f)
        assertEquals(104f, geometry.screenCorners.topLeft, 0.01f)
    }

    @Test
    fun `landscape with right 3-button nav bar and left cutout expands right strip only`() {
        val state = EdgePreviewState.from(
            EdgePreviewMode.SIDE_SWIPE,
            GestureConfiguration(edgeWidthDp = 24f),
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 2712f,
            heightPx = 1220f,
            density = 3.0f,
            navLeftPx = 0f,
            navRightPx = 126f,
            navBottomPx = 0f,
            cutout = DisplayCutoutInsets(leftPx = 114f),
            corners = DisplayCornerRadii(132f, 132f, 132f, 132f),
        )

        val geometry = computeEdgeOverlayGeometry(specs, state)!!

        assertEquals(72f, geometry.leftStrip!!.width, 0.01f)
        assertEquals(198f, geometry.rightStrip!!.width, 0.01f)
        assertEquals(2514f, geometry.rightStrip.left, 0.01f)
        assertEquals(2712f, geometry.rightStrip.right, 0.01f)
        assertEquals(72f, geometry.bottomStrip.height, 0.01f)
        assertEquals(2440f, geometry.bottomStrip.width, 0.01f)
        assertEquals(114f, geometry.cutout.leftPx, 0.01f)
        assertEquals(114f, geometry.safeArea.left, 0.01f)
    }

    @Test
    fun `landscape with left 3-button nav bar and right cutout expands left strip only`() {
        val state = EdgePreviewState.from(
            EdgePreviewMode.SIDE_SWIPE,
            GestureConfiguration(edgeWidthDp = 24f),
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 2712f,
            heightPx = 1220f,
            density = 3.0f,
            navLeftPx = 126f,
            navRightPx = 0f,
            navBottomPx = 0f,
            cutout = DisplayCutoutInsets(rightPx = 114f),
            corners = DisplayCornerRadii(132f, 132f, 132f, 132f),
        )

        val geometry = computeEdgeOverlayGeometry(specs, state)!!

        assertEquals(198f, geometry.leftStrip!!.width, 0.01f)
        assertEquals(72f, geometry.rightStrip!!.width, 0.01f)
        assertEquals(2640f, geometry.rightStrip.left, 0.01f)
        assertEquals(114f, geometry.cutout.rightPx, 0.01f)
        assertEquals(2598f, geometry.safeArea.right, 0.01f)
    }

    @Test
    fun `cutout overlapping strip centers swipe arrow in safe region`() {
        val state = EdgePreviewState.from(
            EdgePreviewMode.SIDE_SWIPE,
            GestureConfiguration(edgeWidthDp = 20f),
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 1080f,
            heightPx = 900f,
            density = 3.0f,
            cutout = DisplayCutoutInsets(leftPx = 120f, topPx = 150f),
        )

        val geometry = computeEdgeOverlayGeometry(specs, state)!!

        // Side strip spans 90..810; safe vertical span inside strip is 150..810 -> midpoint 480.
        assertEquals(90f, geometry.leftStrip!!.top, 0.01f)
        assertEquals(810f, geometry.leftStrip.bottom, 0.01f)
        assertEquals(480f, geometry.sideArrowY, 0.01f)

        // Bottom strip spans 54..1026; safe horizontal span inside strip is 120..1026 -> midpoint 573.
        assertEquals(54f, geometry.bottomStrip.left, 0.01f)
        assertEquals(1026f, geometry.bottomStrip.right, 0.01f)
        assertEquals(573f, geometry.bottomArrowX, 0.01f)
    }

    @Test
    fun `clampCornerRadii preserves asymmetric corners and scales down oversized radii`() {
        // Foldable half-screen: flat hinge edge on left, rounded outer edge on right.
        val foldable = clampCornerRadii(
            corners = DisplayCornerRadii(topLeftPx = 0f, topRightPx = 160f, bottomRightPx = 160f, bottomLeftPx = 0f),
            widthPx = 200f,
            heightPx = 800f,
        )
        assertEquals(CornerRadiiPx(0f, 160f, 160f, 0f), foldable)

        // Square window where top/bottom sums exceed width: scale proportionally by 100/160 = 0.625.
        val clamped = clampCornerRadii(
            corners = DisplayCornerRadii(topLeftPx = 80f, topRightPx = 80f, bottomRightPx = 80f, bottomLeftPx = 80f),
            widthPx = 100f,
            heightPx = 100f,
        )
        assertEquals(50f, clamped.topLeft, 0.01f)
        assertEquals(50f, clamped.topRight, 0.01f)
        assertEquals(50f, clamped.bottomRight, 0.01f)
        assertEquals(50f, clamped.bottomLeft, 0.01f)

        // Invalid corner entries become 0f without corrupting valid neighbors.
        val sanitized = clampCornerRadii(
            corners = DisplayCornerRadii(
                topLeftPx = 64f,
                topRightPx = Float.NaN,
                bottomRightPx = Float.POSITIVE_INFINITY,
                bottomLeftPx = -20f,
            ),
            widthPx = 1080f,
            heightPx = 2400f,
        )
        assertEquals(CornerRadiiPx(64f, 0f, 0f, 0f), sanitized)

        // Invalid dimensions collapse all radii to 0f.
        assertEquals(
            CornerRadiiPx(),
            clampCornerRadii(DisplayCornerRadii(80f, 80f, 80f, 80f), Float.NaN, 2400f),
        )
    }

    @Test
    fun `disabling left, right, or both edges omits strips and collapses swipe distance`() {
        val leftOff = computeEdgeOverlayGeometry(
            DisplayEdgeSpecs(1080f, 2400f, 3f),
            EdgePreviewState.from(
                EdgePreviewMode.SIDE_SWIPE,
                GestureConfiguration(leftEdgeBackEnabled = false, rightEdgeBackEnabled = true),
            ),
        )!!
        assertNull(leftOff.leftStrip)
        assertEquals(0f, leftOff.leftSwipeDistancePx, 0f)
        assertNotNull(leftOff.rightStrip)
        assertTrue(leftOff.rightSwipeDistancePx > 0f)
        assertTrue(leftOff.bottomSwipeDistancePx > 0f)

        val rightOff = computeEdgeOverlayGeometry(
            DisplayEdgeSpecs(1080f, 2400f, 3f),
            EdgePreviewState.from(
                EdgePreviewMode.SIDE_SWIPE,
                GestureConfiguration(leftEdgeBackEnabled = true, rightEdgeBackEnabled = false),
            ),
        )!!
        assertNotNull(rightOff.leftStrip)
        assertTrue(rightOff.leftSwipeDistancePx > 0f)
        assertNull(rightOff.rightStrip)
        assertEquals(0f, rightOff.rightSwipeDistancePx, 0f)

        val bothOff = computeEdgeOverlayGeometry(
            DisplayEdgeSpecs(1080f, 2400f, 3f),
            EdgePreviewState.from(
                EdgePreviewMode.SIDE_SWIPE,
                GestureConfiguration(leftEdgeBackEnabled = false, rightEdgeBackEnabled = false),
            ),
        )!!
        assertNull(bothOff.leftStrip)
        assertNull(bothOff.rightStrip)
        assertEquals(0f, bothOff.leftSwipeDistancePx, 0f)
        assertEquals(0f, bothOff.rightSwipeDistancePx, 0f)
        assertTrue(bothOff.bottomSwipeDistancePx > 0f)
    }

    @Test
    fun `edge width and swipe distances grow monotonically and handle non-finite and extreme inputs`() {
        val specs = DisplayEdgeSpecs(1080f, 2400f, 3f)
        val min = computeEdgeOverlayGeometry(
            specs,
            EdgePreviewState(
                mode = EdgePreviewMode.LEFT_EDGE_WIDTH,
                leftEdgeWidthDp = EDGE_WIDTH_MIN_DP,
                rightEdgeWidthDp = EDGE_WIDTH_MIN_DP,
                bottomEdgeWidthDp = EDGE_WIDTH_MIN_DP,
                sideSwipeDistanceDp = SIDE_SWIPE_MIN_DP,
                bottomSwipeDistanceDp = BOTTOM_SWIPE_MIN_DP,
                leftEdgeEnabled = true,
                rightEdgeEnabled = true,
            ),
        )!!
        val max = computeEdgeOverlayGeometry(
            specs,
            EdgePreviewState(
                mode = EdgePreviewMode.RIGHT_EDGE_WIDTH,
                leftEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                rightEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                bottomEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                sideSwipeDistanceDp = SIDE_SWIPE_MAX_DP,
                bottomSwipeDistanceDp = BOTTOM_SWIPE_MAX_DP,
                leftEdgeEnabled = true,
                rightEdgeEnabled = true,
            ),
        )!!
        assertTrue(min.leftStrip!!.width < max.leftStrip!!.width)
        assertTrue(min.rightStrip!!.width < max.rightStrip!!.width)
        assertTrue(min.bottomStrip.height < max.bottomStrip.height)
        assertTrue(min.leftSwipeDistancePx < max.leftSwipeDistancePx)
        assertTrue(min.bottomSwipeDistancePx < max.bottomSwipeDistancePx)

        val nan = computeEdgeOverlayGeometry(
            DisplayEdgeSpecs(
                widthPx = 1080f,
                heightPx = 2400f,
                density = 3f,
                navLeftPx = Float.NaN,
                navRightPx = Float.POSITIVE_INFINITY,
                navBottomPx = -50f,
                cutout = DisplayCutoutInsets(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, -10f),
                corners = DisplayCornerRadii(Float.NaN, -5f, Float.POSITIVE_INFINITY, 100f),
            ),
            EdgePreviewState(
                mode = EdgePreviewMode.LEFT_EDGE_WIDTH,
                leftEdgeWidthDp = Float.NaN,
                rightEdgeWidthDp = Float.POSITIVE_INFINITY,
                bottomEdgeWidthDp = Float.NEGATIVE_INFINITY,
                sideSwipeDistanceDp = Float.POSITIVE_INFINITY,
                bottomSwipeDistanceDp = Float.NEGATIVE_INFINITY,
                leftEdgeEnabled = true,
                rightEdgeEnabled = true,
            ),
        )!!
        assertTrue(nan.leftStrip!!.width.isFinite() && nan.leftStrip.width > 0f)
        assertTrue(nan.rightStrip!!.width.isFinite() && nan.rightStrip.width > 0f)
        assertTrue(nan.bottomStrip.height.isFinite() && nan.bottomStrip.height > 0f)
        assertEquals(100f, nan.screenCorners.bottomLeft, 0.01f)
        assertEquals(0f, nan.screenCorners.topLeft, 0.01f)
        assertEquals(0f, nan.cutout.leftPx, 0.01f)
        assertEquals(0f, nan.cutout.rightPx, 0.01f)

        val hugeDensity = computeEdgeOverlayGeometry(
            DisplayEdgeSpecs(widthPx = 1080f, heightPx = 2400f, density = 1e9f, navLeftPx = 500f),
            EdgePreviewState(
                mode = EdgePreviewMode.RIGHT_EDGE_WIDTH,
                leftEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                rightEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                bottomEdgeWidthDp = EDGE_WIDTH_MAX_DP,
                sideSwipeDistanceDp = SIDE_SWIPE_MAX_DP,
                bottomSwipeDistanceDp = BOTTOM_SWIPE_MAX_DP,
                leftEdgeEnabled = true,
                rightEdgeEnabled = true,
            ),
        )!!
        assertEquals(1080f, hugeDensity.leftStrip!!.width, 0.01f)
        assertEquals(1080f, hugeDensity.rightStrip!!.width, 0.01f)
        assertEquals(2400f, hugeDensity.bottomStrip.height, 0.01f)
    }

    @Test
    fun `asymmetric left and right edge widths match calculateStripDimensions independently`() {
        val config = GestureConfiguration(
            edgeWidthDp = 22f,
            leftEdgeWidthDp = 16f,
            rightEdgeWidthDp = 34f,
        )
        val specs = DisplayEdgeSpecs(
            widthPx = 1080f,
            heightPx = 2400f,
            density = 3.0f,
            navLeftPx = 0f,
            navRightPx = 0f,
            navBottomPx = 48f,
        )
        val screen = ScreenGeometry(
            widthPx = 1080,
            heightPx = 2400,
            density = 3.0f,
            navLeftPx = 0,
            navRightPx = 0,
            navBottomPx = 48,
        )

        val leftPreview = computeEdgeOverlayGeometry(
            specs,
            EdgePreviewState.from(EdgePreviewMode.LEFT_EDGE_WIDTH, config),
        )!!
        val rightPreview = computeEdgeOverlayGeometry(
            specs,
            EdgePreviewState.from(EdgePreviewMode.RIGHT_EDGE_WIDTH, config),
        )!!

        val expectedLeft = calculateStripDimensions(ScreenEdge.LEFT, 16f, screen).widthPx.toFloat()
        val expectedRight = calculateStripDimensions(ScreenEdge.RIGHT, 34f, screen).widthPx.toFloat()
        val expectedBottom = calculateStripDimensions(ScreenEdge.BOTTOM, 22f, screen).heightPx.toFloat()

        assertEquals(expectedLeft, leftPreview.leftStrip!!.width, 0.01f)
        assertEquals(expectedRight, leftPreview.rightStrip!!.width, 0.01f)
        assertEquals(expectedBottom, leftPreview.bottomStrip.height, 0.01f)
        assertEquals(expectedLeft, rightPreview.leftStrip!!.width, 0.01f)
        assertEquals(expectedRight, rightPreview.rightStrip!!.width, 0.01f)
        assertEquals(expectedBottom, rightPreview.bottomStrip.height, 0.01f)
    }
}
