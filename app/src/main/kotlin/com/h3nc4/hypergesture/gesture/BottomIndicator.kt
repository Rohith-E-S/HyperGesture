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

/** Sizes and motion curves of what follows a swipe up. */
object BottomIndicator {
    /** Asymptotic ceiling for how far the pill rises above its resting gap. */
    const val MAX_PILL_RISE_DP = 40f

    /** Distance at which the rubber-band curve reaches half of [MAX_PILL_RISE_DP]. */
    const val PILL_RESISTANCE_DP = 40f
    const val PILL_WIDTH_DP = 108f
    const val PILL_HEIGHT_DP = 4f

    /** The pill grows by these once the hold reaches Recents. */
    const val PILL_HELD_WIDTH_SCALE = 1.4f
    const val PILL_HELD_HEIGHT_SCALE = 2f

    /** Fraction of horizontal drift from screen center applied to the pill. */
    const val PILL_DRIFT_FACTOR = 0.12f

    /** Maximum horizontal offset from center so corner swipes stay anchored like an OEM handle. */
    const val PILL_MAX_DRIFT_DP = 18f

    /** Rubber-band rise curve: responsive near the edge, slowing smoothly as the user pulls up. */
    fun pillRise(riseDp: Float): Float {
        if (riseDp <= 0f) return 0f
        return MAX_PILL_RISE_DP * (riseDp / (riseDp + PILL_RESISTANCE_DP))
    }

    /** Anchors the pill at bottom center with subtle damped horizontal drift. */
    fun pillCentreX(fingerX: Float, screenWidth: Float, density: Float): Float {
        val centre = screenWidth / 2f
        val maxDriftPx = PILL_MAX_DRIFT_DP * density
        val drift = ((fingerX - centre) * PILL_DRIFT_FACTOR).coerceIn(-maxDriftPx, maxDriftPx)
        return centre + drift
    }

    /** Keeps the bulge wings inside the display width when swiping near a bottom corner. */
    fun bulgeCentreX(fingerX: Float, screenWidth: Float, density: Float): Float {
        val halfLengthPx = BackBelly.HEIGHT_DP * density / 2f
        if (halfLengthPx * 2f >= screenWidth) return screenWidth / 2f
        return fingerX.coerceIn(halfLengthPx, screenWidth - halfLengthPx)
    }
}

// Where one swipe's indicator is headed, kept off Android so its lifecycle is testable.
class BottomIndicatorState {
    var visible = false
        private set

    var markShown = false
        private set

    var riseDp = 0f
        private set

    /** The back gesture's growth curve, so both bulges swell alike. */
    val bulgeScale: Float get() = if (visible) BackBelly.scale(riseDp) else 0f

    val pillRiseDp: Float get() = BottomIndicator.pillRise(riseDp)

    /**
     * Applies one move verdict. Only a swipe armed with a hold is heading up to Home: a
     * sideways one carries none, and hides the indicator. Fire is left to the caller.
     */
    fun follow(action: TrackerAction, riseDp: Float) {
        when (action) {
            is TrackerAction.Armed -> {
                if (action.scheduleHoldMs != null) {
                    visible = true
                    markShown = true
                    this.riseDp = riseDp
                } else {
                    hide()
                }
            }
            is TrackerAction.Disarmed -> {
                markShown = false
                if (visible) this.riseDp = riseDp
            }
            is TrackerAction.None, is TrackerAction.RearmHold -> if (visible) this.riseDp = riseDp
            is TrackerAction.Reverted, is TrackerAction.Unused -> hide()
            is TrackerAction.Fire, is TrackerAction.ScheduleLongPress -> Unit
        }
    }

    fun hide() {
        visible = false
        markShown = false
        riseDp = 0f
    }
}
