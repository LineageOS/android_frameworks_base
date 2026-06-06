/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.shared.animation

import android.animation.PointFEvaluator
import android.animation.ValueAnimator
import android.graphics.PointF
import android.graphics.Rect
import android.util.DisplayMetrics
import android.util.SizeF
import android.util.TypedValue
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.animation.Interpolator
import android.window.TransitionInfo
import com.android.wm.shell.shared.animation.WindowAnimator.BoundsAnimationParams.AnimationTiming
import com.android.wm.shell.shared.animation.WindowAnimator.BoundsAnimationParams.AnimationTiming.END
import com.android.wm.shell.shared.animation.WindowAnimator.BoundsAnimationParams.AnimationTiming.START

/** Creates animations that can be applied to windows/surfaces. */
object WindowAnimator {

    /**
     * Parameters defining a window bounds animation.
     *
     * The animation has two reference points:
     * <li> the stable window position (the window position before or after the animation), and
     * <li> a target position to animate to/from (only used in the animation itself).
     */
    data class BoundsAnimationParams(
        val durationMs: Long,
        /** Y-axis offset for the target position (not the stable window position). */
        val targetOffsetYDp: Float = 0f,
        /** Scale for the target position (not the stable window position). */
        val targetScale: Float = 1f,
        val interpolator: Interpolator,
        /** The timing at which the window should assume its stable position. */
        val windowPositionTiming: AnimationTiming = END,
    ) {
        /** Refers to a certain time in the animation. */
        enum class AnimationTiming {
            START,
            END,
        }
    }

    /**
     * Creates an animator to reposition and scale the bounds of the leash of the given change.
     *
     * @param displayMetrics the metrics of the display where the animation plays in
     * @param boundsAnimDef the parameters for the animation itself (duration, scale, position)
     * @param change the change to which the animation should be applied
     * @param transaction the transaction to apply the animation to
     */
    fun createBoundsAnimator(
        displayMetrics: DisplayMetrics,
        boundsAnimDef: BoundsAnimationParams,
        change: TransitionInfo.Change,
        transaction: SurfaceControl.Transaction,
        targetBottomPosition: PointF? = null,
        alphaOverride: Float? = null,
    ): ValueAnimator {
        val startPos =
            getPositionForTiming(displayMetrics, boundsAnimDef, change, targetBottomPosition, START)
        val endPos =
            getPositionForTiming(displayMetrics, boundsAnimDef, change, targetBottomPosition, END)
        val leash = change.leash
        return ValueAnimator.ofObject(PointFEvaluator(), startPos, endPos).apply {
            duration = boundsAnimDef.durationMs
            interpolator = boundsAnimDef.interpolator
            addUpdateListener { animation ->
                val animPos = animation.animatedValue as PointF
                val animScale =
                    interpolate(
                        getScaleForTiming(boundsAnimDef, START),
                        getScaleForTiming(boundsAnimDef, END),
                        animation.animatedFraction,
                    )
                alphaOverride?.let { transaction.setAlpha(leash, it) }
                transaction
                    .setPosition(leash, animPos.x, animPos.y)
                    .setScale(leash, animScale, animScale)
                    .setFrameTimeline(Choreographer.getInstance().vsyncId)
                    .apply()
            }
        }
    }

    private fun interpolate(startVal: Float, endVal: Float, fraction: Float): Float {
        require(fraction in 0.0f..1.0f)
        return startVal + (endVal - startVal) * fraction
    }

    /** Returns the scale to use for the animation at the given time. */
    private fun getScaleForTiming(boundsAnimDef: BoundsAnimationParams, timing: AnimationTiming) =
        if (boundsAnimDef.windowPositionTiming == timing) 1f else boundsAnimDef.targetScale

    /**
     * Returns the position of the window at the given [timing].
     *
     * If [timing] is not the same as the stable-window-size timing declared in [boundsAnimDef] the
     * window is scaled, moved to match [targetBottomPosition], and an offset is applied.
     */
    private fun getPositionForTiming(
        displayMetrics: DisplayMetrics,
        boundsAnimDef: BoundsAnimationParams,
        change: TransitionInfo.Change,
        targetBottomPosition: PointF?,
        timing: AnimationTiming,
    ): PointF {
        val originalWindowBounds =
            when (boundsAnimDef.windowPositionTiming) {
                START -> change.startAbsBounds
                END -> change.endAbsBounds
            }
        if (boundsAnimDef.windowPositionTiming == timing) {
            return PointF(originalWindowBounds.left.toFloat(), originalWindowBounds.top.toFloat())
        }
        return getPositionScaledAndMoved(
                originalWindowBounds,
                boundsAnimDef.targetScale,
                targetBottomPosition,
            )
            .apply { offset(0f, getOffsetYPx(displayMetrics, boundsAnimDef)) }
    }

    private fun getOffsetYPx(
        displayMetrics: DisplayMetrics,
        boundsAnimDef: BoundsAnimationParams,
    ): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            boundsAnimDef.targetOffsetYDp,
            displayMetrics,
        )

    private fun getPositionScaledAndMoved(
        windowBounds: Rect,
        scale: Float,
        targetBottomPosition: PointF?,
    ): PointF {
        if (targetBottomPosition == null) {
            return getRectPositionScaleAroundCentre(windowBounds, scale)
        }
        val scaledWindowSize =
            SizeF(windowBounds.width().toFloat() * scale, windowBounds.height().toFloat() * scale)
        return calculateWindowPos(targetBottomPosition, scaledWindowSize)
    }

    private fun getRectPositionScaleAroundCentre(windowBounds: Rect, scale: Float): PointF =
        PointF(windowBounds.left.toFloat(), windowBounds.top.toFloat()).apply {
            offset(windowBounds.width() * (1 - scale) / 2, windowBounds.height() * (1 - scale) / 2)
        }

    private fun calculateWindowPos(windowBottomCentrePos: PointF, windowSize: SizeF): PointF =
        PointF(
            windowBottomCentrePos.x - windowSize.width / 2,
            windowBottomCentrePos.y - windowSize.height,
        )
}
