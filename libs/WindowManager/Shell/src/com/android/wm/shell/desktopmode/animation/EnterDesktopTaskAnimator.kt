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
import android.graphics.Rect
import android.view.SurfaceControl
import android.window.TransitionInfo
import androidx.core.animation.addListener
import com.android.wm.shell.desktopmode.isVeilLessResizeAnimationEnabled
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
    private val transactionSupplier: () -> SurfaceControl.Transaction,
    private val onTaskResizeAnimationListener: OnTaskResizeAnimationListener?,
) {
    private val rectEvaluator = RectEvaluator()
    private val enterDesktopTaskAnimatorInterpolator = Interpolators.EMPHASIZED

    /** Starts the animation of [change]. */
    fun animate(
        change: TransitionInfo.Change,
        rootLeash: SurfaceControl,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        onAnimationEnd: (() -> Unit)? = null,
    ) {
        val taskInfo = checkNotNull(change.taskInfo) { "Expected non-null taskInfo" }
        val taskId = taskInfo.taskId
        val displayId = taskInfo.displayId
        val leash = change.leash
        val startBounds = change.startAbsBounds
        val endBounds = change.endAbsBounds
        val endOffset = change.endRelOffset

        val surfaceControlPropertyValuesHolder =
            onTaskResizeAnimationListener?.onAnimationCreate(taskId, startBounds, endBounds)

        val isVeilLess = isVeilLessResizeAnimationEnabled(context, taskInfo, desktopConfig)
        val snapshot = change.snapshot
        val veilLessHelper =
            if (isVeilLess && snapshot != null) {
                // Enter Desktop is Scale-Down
                VeilLessResizeAnimationHelper(
                        context,
                        leash,
                        snapshot,
                        isScaleUp = false,
                        taskInfo,
                        animationConfig,
                    )
                    .apply { start(startTransaction, rootLeash, startBounds) }
            } else {
                null
            }

        startTransaction
            .setPosition(leash, startBounds.left.toFloat(), startBounds.top.toFloat())
            .setWindowCrop(leash, startBounds.width(), startBounds.height())

        onTaskResizeAnimationListener?.onAnimationStart(
            taskId = taskId,
            t = startTransaction,
            bounds = startBounds,
            shouldShowVeil = veilLessHelper == null,
        )
        startTransaction.apply()

        val updateTransaction = transactionSupplier()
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
        ValueAnimator.ofPropertyValuesHolder(*holders).apply {
            // Use a linear interpolator as the base so that keyframe-level interpolators do not
            // get compounded with the default AccelerateDecelerateInterpolator of ValueAnimator.
            interpolator = Interpolators.LINEAR
            duration = animationConfig.getToDesktopDuration(displayId)
            addListener(
                onEnd = {
                    veilLessHelper?.cleanUp(finishTransaction)

                    finishTransaction
                        .setPosition(leash, endOffset.x.toFloat(), endOffset.y.toFloat())
                        .setWindowCrop(leash, endBounds.width(), endBounds.height())
                        .apply()
                    onTaskResizeAnimationListener?.onAnimationEnd(taskId)
                    finishCallback.onTransitionFinished(/* wct= */ null)
                    onAnimationEnd?.invoke()
                }
            )
            addUpdateListener { animation ->
                val rect = animation.getAnimatedValue(BOUNDS_PROPERTY) as Rect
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
                veilLessHelper?.update(updateTransaction, interpolatedFraction, rect)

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

    companion object {
        private const val BOUNDS_PROPERTY = "bounds"
    }
}
