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
        assertEquals(30f, state.riseDp, 0f)
    }

    @Test
    fun `a sideways swipe never shows it, and hides one already shown`() {
        state.follow(TrackerAction.Armed(scheduleHoldMs = null), 0f)
        assertFalse(state.visible)

        state.follow(armedUp, 12f)
        state.follow(TrackerAction.Armed(scheduleHoldMs = null), 12f)

        assertFalse(state.visible)
    }

    @Test
    fun `the pill stops rising at its limit`() {
        state.follow(armedUp, 500f)

        assertEquals(BottomIndicator.MAX_PILL_RISE_DP, state.pillRiseDp, 0f)
        assertEquals(1f, state.bulgeScale, 0.001f)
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
