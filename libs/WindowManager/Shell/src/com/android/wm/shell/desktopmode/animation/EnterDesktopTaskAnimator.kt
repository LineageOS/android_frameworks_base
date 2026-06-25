/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.wm.shell.desktopmode.animation

import android.animation.Keyframe
import android.animation.PropertyValuesHolder
import android.animation.RectEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.view.SurfaceControl
import android.view.animation.AnimationUtils
import android.window.TransitionInfo
import android.window.WindowAnimationState
import androidx.core.animation.addListener
import com.android.wm.shell.desktopmode.isVeilLessResizeAnimationEnabled
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.Interpolators
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener

/**
 * A animator util to animate a task moving to desktop that interpolates between the start and end
 * bounds.
 */
class EnterDesktopTaskAnimator(
    private val context: Context,
    private val animationConfig: DesktopModeAnimationConfig,
    private val desktopConfig: DesktopConfig,
    transactionSupplier: () -> SurfaceControl.Transaction,
    private val onTaskResizeAnimationListener: OnTaskResizeAnimationListener?,
) {
    private val rectEvaluator = RectEvaluator()
    private val enterDesktopTaskAnimatorInterpolator = Interpolators.EMPHASIZED
    val animState = WindowAnimationState()
    private val updateTransaction = transactionSupplier()
    private lateinit var anim: ValueAnimator

    /** Starts the animation of [change]. */
    private fun animateInner(
        change: TransitionInfo.Change,
        startTransaction: SurfaceControl.Transaction?,
        startBounds: Rect,
        onProgressUpdate: (progress: Float, bounds: Rect, tx: SurfaceControl.Transaction) -> Unit,
        onAnimationEnd: (() -> Unit)? = null,
    ) {
        val taskInfo = checkNotNull(change.taskInfo) { "Expected non-null taskInfo" }
        val taskId = taskInfo.taskId
        val displayId = taskInfo.displayId
        val leash = change.leash
        val endBounds = change.endAbsBounds

        val surfaceControlPropertyValuesHolder =
            onTaskResizeAnimationListener?.onAnimationCreate(taskId, startBounds, endBounds)

        if (onTaskResizeAnimationListener != null) {
            onTaskResizeAnimationListener.onAnimationStart(
                change = change,
                t = startTransaction ?: updateTransaction,
                bounds = startBounds,
            )
            (startTransaction ?: updateTransaction).apply()
        } else {
            startTransaction?.apply()
        }

        val boundsHolder =
            PropertyValuesHolder.ofKeyframe(
                    BOUNDS_PROPERTY,
                    Keyframe.ofObject(0f, startBounds),
                    Keyframe.ofObject(1f, endBounds).apply {
                        // Note: Keyframe interpolators are compounded with the base animator
                        // interpolator. The base animator must be set to LINEAR for this to
                        // behave as pure enterDesktopTaskAnimatorInterpolator.
                        interpolator = enterDesktopTaskAnimatorInterpolator
                    },
                )
                .apply { setEvaluator(rectEvaluator) }
        val holders =
            if (surfaceControlPropertyValuesHolder == null) arrayOf(boundsHolder)
            else arrayOf(boundsHolder, surfaceControlPropertyValuesHolder.propertyValuesHolder)
        var cancelled = false
        anim = ValueAnimator.ofPropertyValuesHolder(*holders)
        anim.apply {
            // Use a linear interpolator as the base so that keyframe-level interpolators do not
            // get compounded with the default AccelerateDecelerateInterpolator of ValueAnimator.
            interpolator = Interpolators.LINEAR
            duration = animationConfig.getToDesktopDuration(displayId)
            addListener(
                onEnd = {
                    if (!cancelled) {
                        onTaskResizeAnimationListener?.onAnimationEnd(taskId)
                        onAnimationEnd?.invoke()
                        updateTransaction.close()
                    }
                },
                onCancel = {
                    cancelled = true
                    updateTransaction.close()
                },
            )
            addUpdateListener { animation ->
                val rect = animation.getAnimatedValue(BOUNDS_PROPERTY) as Rect
                updateAnimState(rect, AnimationUtils.currentAnimationTimeMillis())
                updateTransaction
                    .setPosition(leash, rect.left.toFloat(), rect.top.toFloat())
                    .setWindowCrop(leash, rect.width(), rect.height())
                surfaceControlPropertyValuesHolder?.let {
                    val propertyName = it.propertyValuesHolder.propertyName
                    val value = animation.getAnimatedValue(propertyName)
                    it.propertyUpdater.invoke(updateTransaction, propertyName, value)
                }
                val interpolatedFraction =
                    enterDesktopTaskAnimatorInterpolator.getInterpolation(
                        animation.animatedFraction
                    )
                onProgressUpdate(interpolatedFraction, rect, updateTransaction)

                onTaskResizeAnimationListener?.onBoundsChange(
                    taskId = taskId,
                    t = updateTransaction,
                    bounds = rect,
                )
                updateTransaction.apply()
            }
            start()
        }
    }

    private fun updateAnimState(rect: Rect, timeMs: Long) {
        if (animState.timestamp != 0L) {
            val dt = timeMs - animState.timestamp
            // avoid divide-by-(almost-)zero to prevent degenerate velocities.
            if (dt < EPSILON) {
                animState.velocityPxPerMs.set(0f, 0f)
            } else {
                animState.velocityPxPerMs.set(
                    (rect.left.toFloat() - animState.bounds.left) / dt,
                    (rect.top.toFloat() - animState.bounds.top) / dt,
                )
            }
        }
        animState.bounds.set(rect)
        animState.scale = 1f
        animState.alpha = 1f
        animState.timestamp = timeMs
    }

    /** Starts the animation of [change]. Will apply [startTransaction]. */
    fun animate(
        change: TransitionInfo.Change,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        onEnd: (() -> Unit)? = null,
    ) {
        val leash = change.leash
        val startBounds = change.startAbsBounds
        val endBounds = change.endAbsBounds
        val endOffset = change.endRelOffset
        animState.bounds = RectF(startBounds)
        animState.velocityPxPerMs = PointF(0f, 0f)

        startTransaction
            .setPosition(leash, startBounds.left.toFloat(), startBounds.top.toFloat())
            .setWindowCrop(leash, startBounds.width(), startBounds.height())

        val isVeilLess = isVeilLessResizeAnimationEnabled(context, change.taskInfo!!, desktopConfig)
        val snapshot = change.snapshot
        val veilLessHelper =
            if (isVeilLess && snapshot != null) {
                // Enter Desktop is Scale-Down
                VeilLessResizeAnimationHelper(
                        context,
                        leash,
                        snapshot,
                        isScaleUp = false,
                        change.taskInfo!!,
                        animationConfig,
                    )
                    .apply { start(startTransaction, startBounds) }
            } else {
                null
            }

        animateInner(
            change,
            startTransaction,
            startBounds,
            { progress, bounds, tx -> veilLessHelper?.update(tx, progress, bounds) },
        ) {
            veilLessHelper?.cleanUp(finishTransaction)
            finishTransaction
                .setPosition(leash, endOffset.x.toFloat(), endOffset.y.toFloat())
                .setWindowCrop(leash, endBounds.width(), endBounds.height())
                .apply()
            finishCallback.onTransitionFinished(/* wct= */ null)
            onEnd?.invoke()
        }
    }

    /** Starts the animation of [change] from a given [fromState] */
    fun animate(
        change: TransitionInfo.Change,
        fromState: WindowAnimationState,
        onProgressUpdate: (progress: Float, bounds: Rect, tx: SurfaceControl.Transaction) -> Unit,
        onEnd: (() -> Unit)? = null,
    ) {
        TransitionUtil.copyState(animState, fromState)

        animateInner(
            change,
            startTransaction = null,
            Rect().also { animState.bounds.round(it) },
            onProgressUpdate,
            onEnd,
        )
    }

    /** Immediately jumps to the end of the animation. */
    fun end() {
        anim.end()
    }

    /** Immediately stop animating. Leaves everything in its current state. */
    fun cancel() {
        anim.cancel()
    }

    companion object {
        private const val BOUNDS_PROPERTY = "bounds"
        private const val EPSILON = 0.0001f
    }
}
