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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.gesture.BackBelly
import com.h3nc4.hypergesture.gesture.BottomIndicator
import com.h3nc4.hypergesture.gesture.BottomIndicatorState
import com.h3nc4.hypergesture.gesture.BottomIndicatorStyle
import com.h3nc4.hypergesture.gesture.TrackerAction
import kotlin.math.ceil

// Feedback for a swipe up. Shown only once that swipe arms, since an armed bottom swipe always
// fires and never replays a touch underneath this window.
internal class BottomIndicatorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val style: BottomIndicatorStyle,
    private val geometry: ScreenGeometry,
) {

    private val view = IndicatorView(context, style, geometry.density)

    private val state = BottomIndicatorState()

    private var attached = false

    private var release: ValueAnimator? = null

    fun install(): Boolean {
        val params = WindowManager.LayoutParams(
            geometry.widthPx,
            ceil(HEIGHT_DP * geometry.density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            fitInsetsTypes = 0
            alpha = 0f
        }
        runCatching {
            windowManager.addView(view, params)
            attached = true
        }.onFailure {
            Log.e(TAG, "Could not add bottom indicator", it)
            FailureLog.record(context, "add bottom indicator", it)
        }
        return attached
    }

    fun remove() {
        hide()
        if (attached) runCatching { windowManager.removeView(view) }
        attached = false
    }

    /** Moves with the finger at display x [fingerX], [risePx] above where it went down. */
    fun follow(action: TrackerAction, fingerX: Float, risePx: Float) {
        val wasVisible = state.visible
        state.follow(action, risePx / geometry.density)
        if (!state.visible) {
            if (wasVisible) hide()
            return
        }
        if (!wasVisible) {
            release?.cancel()
            view.dark = isNightMode()
            view.held = false
            view.opacity = 1f
            setWindowVisible(true)
        }
        view.centreX = fingerX
        view.risePx = state.pillRiseDp * geometry.density
        view.scale = state.bulgeScale
        view.invalidate()
    }

    /** The hold reached Recents: show the second shape briefly, then leave. */
    fun hold() {
        if (!state.visible) return
        view.held = true
        view.invalidate()
        fadeOut(HELD_MS)
    }

    fun collapse() {
        if (!state.visible) return
        fadeOut(0L)
    }

    /** Immediate, for a new touch: a replay must never land under a visible window. */
    fun hide() {
        state.hide()
        release?.cancel()
        release = null
        view.opacity = 0f
        setWindowVisible(false)
    }

    private fun fadeOut(delayMs: Long) {
        state.hide()
        release?.cancel()
        release = ValueAnimator.ofFloat(1f, 0f).apply {
            startDelay = delayMs
            duration = FADE_OUT_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                view.opacity = it.animatedValue as Float
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) setWindowVisible(false)
                }
            })
            start()
        }
    }

    // Read on each show, since a theme switch does not rebuild the overlay.
    private fun isNightMode(): Boolean = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    private fun setWindowVisible(visible: Boolean) {
        if (!attached) return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val alpha = if (visible) 1f else 0f
        if (params.alpha == alpha) return
        params.alpha = alpha
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    @SuppressLint("ViewConstructor")
    private class IndicatorView(
        context: Context,
        private val style: BottomIndicatorStyle,
        private val density: Float,
    ) : View(context) {

        var centreX = 0f
        var risePx = 0f
        var scale = 0f
        var opacity = 0f
        var held = false
        var dark = false

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val path = Path()

        private val bounds = RectF()

        init {
            // Decorative only: keep it out of accessibility traversal.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (opacity <= 0f) return
            when (style) {
                BottomIndicatorStyle.BULGE -> drawBulge(canvas)
                BottomIndicatorStyle.PILL -> drawPill(canvas)
                BottomIndicatorStyle.OFF -> Unit
            }
        }

        // The back belly turned on its side, with its arrow pointing up.
        private fun drawBulge(canvas: Canvas) {
            if (scale <= 0f) return
            val length = BackBelly.HEIGHT_DP * density
            val depth = BackBelly.WIDTH_DP * density * scale
            val left = centreX - length / 2
            path.rewind()
            path.moveTo(left, height.toFloat())
            for (step in 0..STEPS) {
                val t = step.toFloat() / STEPS
                path.lineTo(left + t * length, height - BackBelly.profile(t) * depth)
            }
            path.close()
            fill.color = Color.argb((BULGE_ALPHA * opacity).toInt(), 0, 0, 0)
            canvas.drawPath(path, fill)
            if (scale <= BackBelly.ARROW_MINIMUM_SCALE) return
            line.strokeWidth = BackBelly.ARROW_STROKE_DP * density
            line.color = Color.argb((MARK_ALPHA * opacity).toInt(), 255, 255, 255)
            drawMark(canvas, height - depth / 2)
        }

        // An up arrow for Home, a square once the hold has reached Recents.
        private fun drawMark(canvas: Canvas, centreY: Float) {
            val halfLong = (BackBelly.ARROW_HEIGHT_DP * density - line.strokeWidth) / 2
            val halfShort = (BackBelly.ARROW_WIDTH_DP * density - line.strokeWidth) / 2
            if (held) {
                bounds.set(centreX - halfShort * 2, centreY - halfShort * 2, centreX + halfShort * 2, centreY + halfShort * 2)
                canvas.drawRoundRect(bounds, density, density, line)
                return
            }
            path.rewind()
            path.moveTo(centreX - halfLong, centreY + halfShort)
            path.lineTo(centreX, centreY - halfShort)
            path.lineTo(centreX + halfLong, centreY + halfShort)
            canvas.drawPath(path, line)
        }

        // Light on a dark theme and dark on a light one, ringed in the other, as the confirm pill is.
        private fun drawPill(canvas: Canvas) {
            val widthScale = if (held) BottomIndicator.PILL_HELD_WIDTH_SCALE else 1f
            val heightScale = if (held) BottomIndicator.PILL_HELD_HEIGHT_SCALE else 1f
            val halfWidth = BottomIndicator.PILL_WIDTH_DP * density * widthScale / 2
            val pillHeight = BottomIndicator.PILL_HEIGHT_DP * density * heightScale
            val bottom = height - PILL_GAP_DP * density - risePx
            bounds.set(centreX - halfWidth, bottom - pillHeight, centreX + halfWidth, bottom)
            val ink = if (dark) 255 else 0
            val ring = 255 - ink
            line.strokeWidth = 2 * density
            line.color = Color.argb((RING_ALPHA * opacity).toInt(), ring, ring, ring)
            fill.color = Color.argb((MARK_ALPHA * opacity).toInt(), ink, ink, ink)
            canvas.drawRoundRect(bounds, pillHeight / 2, pillHeight / 2, line)
            canvas.drawRoundRect(bounds, pillHeight / 2, pillHeight / 2, fill)
        }

        private companion object {
            const val STEPS = 64
            const val BULGE_ALPHA = 204
            const val MARK_ALPHA = 230
            const val RING_ALPHA = 90
            const val PILL_GAP_DP = 6f
        }
    }

    private companion object {
        const val TAG = "HyperGesture"

        /** Room for the pill at its highest. */
        const val HEIGHT_DP = 64f
        const val HELD_MS = 180L
        const val FADE_OUT_MS = 100L
    }
}
