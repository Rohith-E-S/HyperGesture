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

/** Sizes of what follows a swipe up. */
object BottomIndicator {
    /** How far the pill can be carried above the edge. */
    const val MAX_PILL_RISE_DP = 40f
    const val PILL_WIDTH_DP = 108f
    const val PILL_HEIGHT_DP = 4f

    /** The pill grows by these once the hold reaches Recents. */
    const val PILL_HELD_WIDTH_SCALE = 1.4f
    const val PILL_HELD_HEIGHT_SCALE = 2f
}

// Where one swipe's indicator is headed, kept off Android so its lifecycle is testable.
class BottomIndicatorState {
    var visible = false
        private set

    var riseDp = 0f
        private set

    /** The back gesture's growth curve, so both bulges swell alike. */
    val bulgeScale: Float get() = BackBelly.scale(riseDp)

    val pillRiseDp: Float get() = riseDp.coerceIn(0f, BottomIndicator.MAX_PILL_RISE_DP)

    /**
     * Applies one move verdict. Only a swipe armed with a hold is heading up to Home: a
     * sideways one carries none, and hides the indicator. Fire is left to the caller.
     */
    fun follow(action: TrackerAction, riseDp: Float) {
        when (action) {
            is TrackerAction.Armed -> {
                visible = action.scheduleHoldMs != null
                this.riseDp = riseDp
            }
            is TrackerAction.None, is TrackerAction.RearmHold -> if (visible) this.riseDp = riseDp
            else -> Unit
        }
    }

    fun hide() {
        visible = false
    }
}
