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
// fires or reverts and never replays a touch underneath this window.
internal class BottomIndicatorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val style: BottomIndicatorStyle,
    private val geometry: ScreenGeometry,
) {

    private val view = IndicatorView(context, style, geometry.density)

    private val state = BottomIndicatorState()

    private var attached = false

    private var fadeIn: ValueAnimator? = null
    private var markFade: ValueAnimator? = null
    private var holdMorph: ValueAnimator? = null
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
        val hadMark = state.markShown
        state.follow(action, risePx / geometry.density)
        when {
            !state.visible && wasVisible -> {
                if (action is TrackerAction.Reverted) {
                    animateCollapse(0L)
                } else {
                    hide()
                }
                return
            }
            !state.visible -> return
            !wasVisible -> appear()
            hadMark != state.markShown -> animateMark(if (state.markShown) 1f else 0f)
        }
        val screenWidth = geometry.widthPx.toFloat()
        view.centreX = when (style) {
            BottomIndicatorStyle.PILL -> BottomIndicator.pillCentreX(fingerX, screenWidth, geometry.density)
            BottomIndicatorStyle.BULGE -> BottomIndicator.bulgeCentreX(fingerX, screenWidth, geometry.density)
            BottomIndicatorStyle.OFF -> fingerX
        }
        view.risePx = state.pillRiseDp * geometry.density
        view.scale = state.bulgeScale
        view.invalidate()
    }

    /** The hold reached Recents: morph into the held shape briefly, then collapse. */
    fun hold() {
        if (!state.visible) return
        state.hide()
        animateHoldMorph()
        animateCollapse(HELD_MS)
    }

    fun collapse() {
        if (!state.visible) return
        state.hide()
        animateCollapse(0L)
    }

    /** Immediate, for a new touch or handoff: a replay must never land under a visible window. */
    fun hide() {
        state.hide()
        cancelAnimators()
        view.reset()
        setWindowVisible(false)
    }

    private fun appear() {
        cancelAnimators()
        view.dark = isNightMode()
        view.holdProgress = 0f
        view.opacity = 0f
        view.markAlpha = 0f
        setWindowVisible(true)
        fadeIn = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_IN_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                view.opacity = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
        animateMark(1f)
    }

    private fun animateMark(target: Float) {
        markFade?.cancel()
        val durationMs = if (target > view.markAlpha) MARK_IN_MS else MARK_OUT_MS
        markFade = ValueAnimator.ofFloat(view.markAlpha, target).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(MARK_EASING)
            addUpdateListener {
                view.markAlpha = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    private fun animateHoldMorph() {
        holdMorph?.cancel()
        holdMorph = ValueAnimator.ofFloat(view.holdProgress, 1f).apply {
            duration = HOLD_MORPH_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                view.holdProgress = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    private fun animateCollapse(delayMs: Long) {
        fadeIn?.cancel()
        release?.cancel()
        val startOpacity = view.opacity
        val startScale = view.scale
        val startRisePx = view.risePx
        val durationMs = if (style == BottomIndicatorStyle.BULGE) BULGE_COLLAPSE_MS else PILL_COLLAPSE_MS
        if (delayMs == 0L && style == BottomIndicatorStyle.BULGE) {
            animateMark(0f)
        }
        release = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = delayMs
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val remaining = 1f - t
                if (style == BottomIndicatorStyle.BULGE) {
                    view.scale = startScale * remaining
                    view.opacity = startOpacity * remaining
                } else {
                    view.risePx = startRisePx * remaining
                    view.opacity = startOpacity * remaining
                }
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        view.reset()
                        setWindowVisible(false)
                    }
                }
            })
            start()
        }
    }

    private fun cancelAnimators() {
        fadeIn?.cancel()
        fadeIn = null
        markFade?.cancel()
        markFade = null
        holdMorph?.cancel()
        holdMorph = null
        release?.cancel()
        release = null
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
        var markAlpha = 0f
        var holdProgress = 0f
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

        fun reset() {
            risePx = 0f
            scale = 0f
            opacity = 0f
            markAlpha = 0f
            holdProgress = 0f
            invalidate()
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
            if (scale <= BackBelly.ARROW_MINIMUM_SCALE || markAlpha <= 0f) return
            line.strokeWidth = BackBelly.ARROW_STROKE_DP * density
            drawMark(canvas, height - depth / 2)
        }

        // Cross-fade and gently scale from the up arrow (Home) to the rounded square (Recents).
        private fun drawMark(canvas: Canvas, centreY: Float) {
            val baseAlpha = MARK_ALPHA * opacity * markAlpha
            val halfLong = (BackBelly.ARROW_HEIGHT_DP * density - line.strokeWidth) / 2
            val halfShort = (BackBelly.ARROW_WIDTH_DP * density - line.strokeWidth) / 2

            val arrowAlpha = baseAlpha * (1f - holdProgress)
            if (arrowAlpha > 1f) {
                val s = 1f - MORPH_SCALE_DELTA * holdProgress
                line.color = Color.argb(arrowAlpha.toInt(), 255, 255, 255)
                path.rewind()
                path.moveTo(centreX - halfLong * s, centreY + halfShort * s)
                path.lineTo(centreX, centreY - halfShort * s)
                path.lineTo(centreX + halfLong * s, centreY + halfShort * s)
                canvas.drawPath(path, line)
            }

            val squareAlpha = baseAlpha * holdProgress
            if (squareAlpha > 1f) {
                val s = (1f - MORPH_SCALE_DELTA) + MORPH_SCALE_DELTA * holdProgress
                val halfSquare = halfShort * 2f * s
                line.color = Color.argb(squareAlpha.toInt(), 255, 255, 255)
                bounds.set(
                    centreX - halfSquare,
                    centreY - halfSquare,
                    centreX + halfSquare,
                    centreY + halfSquare,
                )
                canvas.drawRoundRect(bounds, density, density, line)
            }
        }

        // Light on a dark theme and dark on a light one, ringed in the other, as the confirm pill is.
        private fun drawPill(canvas: Canvas) {
            val widthScale = 1f + (BottomIndicator.PILL_HELD_WIDTH_SCALE - 1f) * holdProgress
            val heightScale = 1f + (BottomIndicator.PILL_HELD_HEIGHT_SCALE - 1f) * holdProgress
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
            const val MORPH_SCALE_DELTA = 0.25f
        }
    }

    private companion object {
        const val TAG = "HyperGesture"

        /** Room for the pill at its highest, including held height and stroke. */
        const val HEIGHT_DP = 64f
        const val FADE_IN_MS = 100L
        const val MARK_IN_MS = 100L
        const val MARK_OUT_MS = 50L
        const val MARK_EASING = 1.5f
        const val HOLD_MORPH_MS = 140L
        const val HELD_MS = 240L
        const val BULGE_COLLAPSE_MS = 100L
        const val PILL_COLLAPSE_MS = 150L
    }
}
