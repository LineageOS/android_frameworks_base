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

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.window.TransitionInfo.Change
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_MINIMIZE_WINDOW
import com.android.internal.jank.InteractionJankMonitor
import com.android.wm.shell.shared.animation.WindowAnimator.BoundsAnimationParams.AnimationTiming
import java.time.Duration

/** Creates minimization animation */
object MinimizeAnimator {

    private const val MINIMIZE_ANIM_ALPHA_DURATION_MS = 100L

    private val minimizeBoundsAnimationDef =
        WindowAnimator.BoundsAnimationParams(
            durationMs = 200,
            targetOffsetYDp = 12f,
            targetScale = 0.97f,
            interpolator = Interpolators.STANDARD_ACCELERATE,
            // In some cases, nav-back on the last desktop task may cause it to be
            // reparented into a fullscreen TDA before being minimized back into a desk by
            // [DesktopBackNavTransitionObserver]. The minimize animation would then occur
            // when the task is still fullscreen, which means it should use the start
            // bounds for the minimize animation.
            windowPositionTiming = AnimationTiming.START,
        )

    private val fullOpacityMinimizeBoundsAnimationDef =
        WindowAnimator.BoundsAnimationParams(
            durationMs = 250,
            targetOffsetYDp = -10f,
            targetScale = 0.2f,
            interpolator = Interpolators.EMPHASIZED_ACCELERATE,
            windowPositionTiming = AnimationTiming.START,
        )

    /**
     * Creates a minimize animator for given task [Change].
     *
     * @param onAnimFinish finish-callback for the animation, note that this is called on the same
     *   thread as the animation itself.
     * @param animationHandler the Handler that the animation is running on.
     * @param targetPosition the target position to animate (the bottom of) the task towards. When
     *   this parameter is set the returned animator does not include an alpha animation.
     */
    @JvmStatic
    @JvmOverloads
    fun create(
        context: Context,
        change: Change,
        transaction: Transaction,
        onAnimFinish: (Animator) -> Unit,
        interactionJankMonitor: InteractionJankMonitor,
        animationHandler: Handler,
        startAnimDelay: Duration = Duration.ZERO,
        targetPosition: PointF? = null,
        durationOverrideMs: Long? = null,
    ): Animator {
        val useFullOpacityAnimation = targetPosition != null
        val boundsAnimDef = getBoundsAnimDef(useFullOpacityAnimation, durationOverrideMs)
        val boundsAnimator =
            WindowAnimator.createBoundsAnimator(
                context.resources.displayMetrics,
                boundsAnimDef,
                change,
                transaction,
                targetBottomPosition = targetPosition,
            )
        val listener =
            object : Animator.AnimatorListener {
                override fun onAnimationStart(animator: Animator) {
                    interactionJankMonitor.begin(
                        change.leash,
                        context,
                        animationHandler,
                        CUJ_DESKTOP_MODE_MINIMIZE_WINDOW,
                    )
                }

                override fun onAnimationCancel(animator: Animator) {
                    interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_MINIMIZE_WINDOW)
                }

                override fun onAnimationRepeat(animator: Animator) = Unit

                override fun onAnimationEnd(animator: Animator) {
                    interactionJankMonitor.end(CUJ_DESKTOP_MODE_MINIMIZE_WINDOW)
                    onAnimFinish(animator)
                }
            }
        return AnimatorSet().apply {
            startDelay = startAnimDelay.toMillis()
            if (useFullOpacityAnimation) {
                play(boundsAnimator)
            } else {
                playTogether(boundsAnimator, createAlphaAnimator(change, transaction))
            }
            addListener(listener)
        }
    }

    private fun createAlphaAnimator(change: Change, transaction: SurfaceControl.Transaction) =
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = MINIMIZE_ANIM_ALPHA_DURATION_MS
            interpolator = Interpolators.LINEAR
            addUpdateListener { animation ->
                transaction
                    .setAlpha(change.leash, animation.animatedValue as Float)
                    .setFrameTimeline(Choreographer.getInstance().vsyncId)
                    .apply()
            }
        }

    private fun getBoundsAnimDef(
        useFullOpacity: Boolean,
        durationOverrideMs: Long?,
    ): WindowAnimator.BoundsAnimationParams {
        val base =
            if (useFullOpacity) {
                fullOpacityMinimizeBoundsAnimationDef
            } else {
                minimizeBoundsAnimationDef
            }
        return if (durationOverrideMs != null) {
            base.copy(durationMs = durationOverrideMs)
        } else {
            base
        }
    }
}
