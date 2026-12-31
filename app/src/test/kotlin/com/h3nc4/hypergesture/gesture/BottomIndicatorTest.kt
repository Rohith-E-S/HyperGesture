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

package com.h3nc4.hypergesture.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomIndicatorTest {

    private val state = BottomIndicatorState()

    private val armedUp = TrackerAction.Armed(scheduleHoldMs = 100L)

    @Test
    fun `shows once a swipe up arms and follows the finger`() {
        state.follow(TrackerAction.None, 5f)
        assertFalse(state.visible)

        state.follow(armedUp, 12f)
        state.follow(TrackerAction.RearmHold(100L), 30f)

        assertTrue(state.visible)
        assertTrue(state.markShown)
        assertEquals(30f, state.riseDp, 0f)
    }

    @Test
    fun `a sideways swipe never shows it, and hides one already shown`() {
        state.follow(TrackerAction.Armed(scheduleHoldMs = null), 0f)
        assertFalse(state.visible)

        state.follow(armedUp, 12f)
        state.follow(TrackerAction.Armed(scheduleHoldMs = null), 12f)

        assertFalse(state.visible)
        assertFalse(state.markShown)
    }

    @Test
    fun `disarm hides the mark while keeping rise tracking, and revert or unused hides it`() {
        state.follow(armedUp, 24f)
        state.follow(TrackerAction.Disarmed, 10f)

        assertTrue(state.visible)
        assertFalse(state.markShown)
        assertEquals(10f, state.riseDp, 0f)

        state.follow(TrackerAction.Reverted, 0f)
        assertFalse(state.visible)
        assertEquals(0f, state.riseDp, 0f)

        state.follow(armedUp, 20f)
        state.follow(TrackerAction.Unused(RejectionReason.TOO_SLOW_TO_ARM), 20f)
        assertFalse(state.visible)
        assertFalse(state.markShown)
    }

    @Test
    fun `the pill follows a rubber-band curve toward its limit`() {
        assertEquals(0f, BottomIndicator.pillRise(-10f), 0f)
        assertEquals(0f, BottomIndicator.pillRise(0f), 0f)
        assertEquals(
            BottomIndicator.MAX_PILL_RISE_DP / 2f,
            BottomIndicator.pillRise(BottomIndicator.PILL_RESISTANCE_DP),
            0.001f,
        )

        state.follow(armedUp, 500f)
        assertTrue(state.pillRiseDp < BottomIndicator.MAX_PILL_RISE_DP)
        assertTrue(state.pillRiseDp > BottomIndicator.MAX_PILL_RISE_DP * 0.9f)
        assertEquals(1f, state.bulgeScale, 0.001f)
    }

    @Test
    fun `the pill stays near center with capped drift on corner swipes`() {
        val width = 1200f
        val density = 3f
        val maxDriftPx = BottomIndicator.PILL_MAX_DRIFT_DP * density

        assertEquals(width / 2f, BottomIndicator.pillCentreX(width / 2f, width, density), 0.001f)
        assertEquals(width / 2f - maxDriftPx, BottomIndicator.pillCentreX(0f, width, density), 0.001f)
        assertEquals(width / 2f + maxDriftPx, BottomIndicator.pillCentreX(width, width, density), 0.001f)
        assertEquals(width / 2f + 12f, BottomIndicator.pillCentreX(width / 2f + 100f, width, density), 0.001f)
    }

    @Test
    fun `the bulge stays inside the display width when swiping near a corner`() {
        val width = 1200f
        val density = 3f
        val halfLengthPx = BackBelly.HEIGHT_DP * density / 2f

        assertEquals(halfLengthPx, BottomIndicator.bulgeCentreX(20f, width, density), 0.001f)
        assertEquals(width - halfLengthPx, BottomIndicator.bulgeCentreX(width - 20f, width, density), 0.001f)
        assertEquals(width / 2f, BottomIndicator.bulgeCentreX(width / 2f, width, density), 0.001f)
        assertEquals(300f, BottomIndicator.bulgeCentreX(10f, 600f, density), 0.001f)
    }

    @Test
    fun `stays hidden after hide until the next arm`() {
        state.follow(armedUp, 12f)
        state.hide()
        state.follow(TrackerAction.None, 40f)

        assertFalse(state.visible)
    }

    @Test
    fun `stored ids read back and unknown ones are refused`() {
        BottomIndicatorStyle.entries.forEach { assertEquals(it, BottomIndicatorStyle.fromId(it.id)) }
        assertEquals(null, BottomIndicatorStyle.fromId("sparkles"))
    }
}
