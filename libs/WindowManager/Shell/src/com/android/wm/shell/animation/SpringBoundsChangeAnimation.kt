/*
 * Copyright (C) 2026 The Android Open Source Project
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
package com.android.wm.shell.animation

import android.animation.ValueAnimator
import android.graphics.PointF
import android.graphics.Rect
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.WindowAnimationState
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.shared.animation.UpdateMap
import com.android.window.flags.Flags
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener

/**
 * A spring-based animation which moves a change from an arbitrary start state to its end bounds.
 */
class SpringBoundsChangeAnimation(
    private val change: TransitionInfo.Change,
    startState: WindowAnimationState,
    transactionSupplier: () -> SurfaceControl.Transaction,
    private val onTaskResizeAnimationListener: OnTaskResizeAnimationListener?,
    private val positionSpringConfig: PhysicsAnimator.SpringConfig,
    private val sizeSpringConfig: PhysicsAnimator.SpringConfig,
    private val onProgressUpdate:
        (progress: Float, bounds: Rect, tx: SurfaceControl.Transaction) -> Unit,
    private val onEnd: () -> Unit,
) {
    val animState = TransitionUtil.copyOfState(startState)
    private val updateTransaction = transactionSupplier()
    private val liveBounds = Rect().also { startState.bounds!!.round(it) }
    private lateinit var onFrame: PhysicsAnimator.UpdateListener<Rect>
    private lateinit var anim: PhysicsAnimator<Rect>
    private val endBounds = change.endAbsBounds
    private val taskId: Int = change.taskInfo!!.taskId

    /** Starts playing this animation. If [startTransaction] is provided, it will be applied. */
    fun start(startTransaction: SurfaceControl.Transaction?) {
        val startScale = animState.scale
        val startAlpha = animState.alpha
        val startBoundsInt = Rect(liveBounds)

        val surfaceControlPropertyValueHolder =
            onTaskResizeAnimationListener?.onAnimationCreate(taskId, liveBounds, endBounds)
        // This valueAnimator is used as an interface to sync the property's value to the
        // physics-based animation fraction rather than an independently-playing animation, hence
        // we don't start it, but instead, set the fraction on each-frame from the physics update.
        val valueAnimator =
            surfaceControlPropertyValueHolder?.let {
                ValueAnimator.ofPropertyValuesHolder(
                    surfaceControlPropertyValueHolder.propertyValuesHolder
                )
            }

        if (onTaskResizeAnimationListener != null) {
            onTaskResizeAnimationListener.onAnimationStart(
                change,
                (startTransaction ?: updateTransaction),
                liveBounds,
            )
            (startTransaction ?: updateTransaction).apply()
        } else {
            startTransaction?.apply()
        }

        onFrame =
            PhysicsAnimator.UpdateListener<Rect>() { animBounds, props ->
                val animFraction =
                    getAnimationFraction(
                        startBounds = startBoundsInt,
                        endBounds = endBounds,
                        animBounds = animBounds,
                    )
                val animScale = startScale + animFraction * (1 - startScale)
                val animAlpha = startAlpha + animFraction * (1 - startAlpha)
                animState.scale = animScale
                animState.bounds.set(animBounds)
                animState.alpha = animAlpha
                animState.velocityPxPerMs.x =
                    props[FloatProperties.RECT_X]?.let { it.velocity / 1000.0f } ?: 0f
                animState.velocityPxPerMs.y =
                    props[FloatProperties.RECT_Y]?.let { it.velocity / 1000.0f } ?: 0f
                animState.timestamp = System.currentTimeMillis()
                updateTransaction.apply {
                    // Update dragged task
                    setScale(change.leash, animScale, animScale)
                    setPosition(change.leash, animBounds.left.toFloat(), animBounds.top.toFloat())
                    // We need to set crop for the dragged task because the system transition player
                    // crops the leash to the end bounds by default.
                    if (Flags.enableVeilLessWindowMaximizationForListedApps()) {
                        setWindowCrop(change.leash, animBounds.width(), animBounds.height())
                    }
                    setAlpha(change.leash, animAlpha)
                }
                valueAnimator?.let {
                    valueAnimator.setCurrentFraction(animFraction)
                    val propertyName =
                        surfaceControlPropertyValueHolder.propertyValuesHolder.propertyName
                    val value = valueAnimator.getAnimatedValue(propertyName)
                    surfaceControlPropertyValueHolder.propertyUpdater.invoke(
                        updateTransaction,
                        propertyName,
                        value,
                    )
                }
                onProgressUpdate.invoke(animFraction, animBounds, updateTransaction)
                onTaskResizeAnimationListener?.onBoundsChange(taskId, updateTransaction, animBounds)
                updateTransaction.apply()
            }
        startAnimation()
    }

    private fun startAnimation() {
        val currentVelocity = PointF(animState.velocityPxPerMs!!)
        anim =
            PhysicsAnimator.getInstance(liveBounds)
                .spring(
                    FloatProperties.RECT_X,
                    endBounds.left.toFloat(),
                    // PhysicsAnimator velocity unit is seconds
                    currentVelocity.x * 1000.0f,
                    positionSpringConfig,
                )
                .spring(
                    FloatProperties.RECT_Y,
                    endBounds.top.toFloat(),
                    // PhysicsAnimator velocity unit is seconds
                    currentVelocity.y * 1000.0f,
                    positionSpringConfig,
                )
                .spring(FloatProperties.RECT_WIDTH, endBounds.width().toFloat(), sizeSpringConfig)
                .spring(FloatProperties.RECT_HEIGHT, endBounds.height().toFloat(), sizeSpringConfig)
                .addUpdateListener(onFrame)
                .withEndOrCancelActions({ updateTransaction.close() })
                .withEndActions({
                    onTaskResizeAnimationListener?.onAnimationEnd(taskId)
                    onEnd.invoke()
                })
        anim.start()
    }

    /** Immediately jumps to the end of the animation. */
    fun end() {
        if (!anim.isRunning()) return
        // spring animator doesn't support "jump to end", so implement it manually
        onFrame.onAnimationUpdateForProperty(endBounds, UpdateMap())
        onTaskResizeAnimationListener?.onAnimationEnd(taskId)
        anim.cancel()
        onEnd.invoke()
    }

    /** Immediately stop animating. Leaves everything in its current state. */
    fun cancel() {
        if (!anim.isRunning()) return
        anim.cancel()
    }

    companion object {
        /**
         * Calculates the approximate interpolation progress of [animBounds] from [startBounds] to
         * [endBounds] (range 0.0 - 1.0). If [startBounds] and [endBounds] are the same, then this
         * will return [noChange].
         */
        fun getAnimationFraction(
            startBounds: Rect,
            endBounds: Rect,
            animBounds: Rect,
            noChange: Float = 1f,
        ): Float {
            if (startBounds.width() != endBounds.width()) {
                return (animBounds.width() - startBounds.width()).toFloat() /
                    (endBounds.width() - startBounds.width())
            }
            if (startBounds.height() != endBounds.height()) {
                return (animBounds.height() - startBounds.height()).toFloat() /
                    (endBounds.height() - startBounds.height())
            }
            return noChange
        }
    }
}
