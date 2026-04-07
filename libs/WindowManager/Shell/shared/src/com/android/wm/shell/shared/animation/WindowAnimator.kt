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
    ): ValueAnimator {
        val startPos = getPositionForTiming(displayMetrics, boundsAnimDef, change, START)
        val endPos = getPositionForTiming(displayMetrics, boundsAnimDef, change, END)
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

    private fun getPositionForTiming(
        displayMetrics: DisplayMetrics,
        boundsAnimDef: BoundsAnimationParams,
        change: TransitionInfo.Change,
        timing: AnimationTiming,
    ): PointF {
        val bounds =
            when (boundsAnimDef.windowPositionTiming) {
                START -> change.startAbsBounds
                END -> change.endAbsBounds
            }
        val offsetYDp =
            if (boundsAnimDef.windowPositionTiming == timing) 0f else boundsAnimDef.targetOffsetYDp
        val scale = getScaleForTiming(boundsAnimDef, timing)
        return getPosition(displayMetrics, bounds, scale, offsetYDp)
    }

    private fun getPosition(
        displayMetrics: DisplayMetrics,
        bounds: Rect,
        scale: Float,
        offsetYDp: Float,
    ) =
        PointF(bounds.left.toFloat(), bounds.top.toFloat()).apply {
            check(scale in 0.0f..1.0f)
            // Scale the bounds down with an anchor in the center
            offset(
                (bounds.width().toFloat() * (1 - scale) / 2),
                (bounds.height().toFloat() * (1 - scale) / 2),
            )
            val offsetYPx =
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, offsetYDp, displayMetrics)
                    .toInt()
            offset(/* dx= */ 0f, offsetYPx.toFloat())
        }
}
