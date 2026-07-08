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

package com.android.wm.shell.desktopmode

import android.content.Context
import android.graphics.Rect
import android.os.SystemProperties
import android.view.Choreographer
import android.view.SurfaceControl.Transaction
import android.window.TransitionInfo.Change
import androidx.core.util.Supplier
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.dynamicanimation.animation.SpringForce
import com.android.wm.shell.animation.FloatProperties
import com.android.wm.shell.animation.SpringBoundsChangeAnimation.Companion.getAnimationFraction
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import javax.inject.Inject

/**
 * Helper class for creating and managing animations related to drag and drop operations in Desktop
 * Mode. This class provides methods to create different types of animations, for example, covers
 * different animations for tab tearing.
 *
 * <p>It utilizes {@link PhysicsAnimator} for physics-based animations and {@link ValueAnimator} for
 * simpler animations like fade-in.</p>
 */
class DesktopModeDragAndDropAnimatorHelper
@Inject
constructor(val context: Context, val transactionSupplier: Supplier<Transaction>) {

    /**
     * Creates an animator for a given change, incorporating start and finish callbacks.
     *
     * This function is responsible for creating an animator that handles the visual changes defined
     * by the provided [Change] object. It leverages a transaction supplier to manage the transition
     * and provides callbacks to be executed when the animation starts and finishes.
     *
     * @param change The [Change] object describing the desired visual transition. It should contain
     *   information like the view that should be animated (leash) and the start/end values.
     * @param finishCallback A [TransitionFinishCallback] that will be invoked when the animation
     *   completes. It will inform the caller that the transition is finished.
     * @return An [DesktopModeDragAndDropAnimator] instance configured to perform the change
     *   described by the `change` parameter.
     */
    fun createAnimator(
        change: Change,
        draggedTaskBounds: Rect,
        finishCallback: TransitionFinishCallback,
    ): DesktopModeDragAndDropAnimator {
        val transaction = transactionSupplier.get()

        val animatorStartedCallback: () -> Unit = {
            transaction.show(change.leash)
            transaction.apply()
        }
        val animatorFinishedCallback: () -> Unit = { finishCallback.onTransitionFinished(null) }

        return createSpringAnimator(
            change,
            draggedTaskBounds,
            animatorStartedCallback,
            animatorFinishedCallback,
        )
    }

    private fun createSpringAnimator(
        change: Change,
        draggedTaskBounds: Rect,
        onStart: () -> Unit,
        onFinish: () -> Unit,
    ): DesktopModeDragAndDropAnimator {
        val transaction = transactionSupplier.get()

        val positionSpringConfig =
            PhysicsAnimator.SpringConfig(POSITION_SPRING_STIFFNESS, POSITION_SPRING_DAMPING_RATIO)
        val sizeSpringConfig =
            PhysicsAnimator.SpringConfig(SIZE_SPRING_STIFFNESS, SIZE_SPRING_DAMPING_RATIO)
        val endBounds = change.endAbsBounds

        var hasCalledStart = false
        return DesktopModeDragAndDropSpringAnimator(
            PhysicsAnimator.getInstance(Rect(draggedTaskBounds))
                // TODO(b/412571881): Add velocity to tab tearing animation
                .spring(FloatProperties.RECT_X, endBounds.left.toFloat(), positionSpringConfig)
                .spring(FloatProperties.RECT_Y, endBounds.top.toFloat(), positionSpringConfig)
                .spring(FloatProperties.RECT_WIDTH, endBounds.width().toFloat(), sizeSpringConfig)
                .spring(FloatProperties.RECT_HEIGHT, endBounds.height().toFloat(), sizeSpringConfig)
                .addUpdateListener { animBounds, _ ->
                    if (!hasCalledStart) {
                        onStart.invoke()
                        hasCalledStart = true
                    }
                    val animFraction =
                        getAnimationFraction(
                            startBounds = draggedTaskBounds,
                            endBounds = endBounds,
                            animBounds = animBounds,
                            noChange = 0f,
                        )
                    transaction.apply {
                        setAlpha(change.leash, animFraction)
                        setScale(change.leash, animFraction, animFraction)
                        setPosition(
                            change.leash,
                            animBounds.left.toFloat(),
                            animBounds.top.toFloat(),
                        )
                        setFrameTimeline(Choreographer.getInstance().vsyncId)
                        apply()
                    }
                }
                .withEndActions({ onFinish.invoke() })
        )
    }

    companion object {
        /** The spring force stiffness used to place the window into the final position. */
        val POSITION_SPRING_STIFFNESS =
            propertyValue("position_stiffness", default = SpringForce.STIFFNESS_LOW)

        /** The spring force damping ratio used to place the window into the final position. */
        val POSITION_SPRING_DAMPING_RATIO =
            propertyValue(
                "position_damping_ratio",
                scale = 100f,
                default = SpringForce.DAMPING_RATIO_LOW_BOUNCY,
            )

        /** The spring force stiffness used to resize the window into the final bounds. */
        val SIZE_SPRING_STIFFNESS =
            propertyValue("size_stiffness", default = SpringForce.STIFFNESS_LOW)

        /** The spring force damping ratio used to resize the window into the final bounds. */
        val SIZE_SPRING_DAMPING_RATIO =
            propertyValue(
                "size_damping_ratio",
                scale = 100f,
                default = SpringForce.DAMPING_RATIO_NO_BOUNCY,
            )

        /** Drag to desktop transition system properties group. */
        @VisibleForTesting
        const val SYSTEM_PROPERTIES_GROUP = "persist.wm.debug.desktop_transitions.drag_to_desktop"

        /**
         * Drag to desktop transition system property value with [name].
         *
         * @param scale an optional scale to apply to the value read from the system property.
         * @param default a default value to return if the system property isn't set.
         */
        fun propertyValue(name: String, scale: Float = 1f, default: Float = 0f): Float =
            SystemProperties.getInt(
                /* key= */ "$SYSTEM_PROPERTIES_GROUP.$name",
                /* def= */ (default * scale).toInt(),
            ) / scale
    }
}

/**
 * Abstract base class defining the contract for animations related to drag-and-drop operations
 * within a Desktop Mode feature.
 *
 * This abstract class serves as a necessary wrapper to provide compatibility between different
 * types of animators used in specific drag-and-drop scenarios. Subclasses might use standard
 * Android `Animator` instances or more specialized animators like `PhysicsAnimator`.
 */
abstract class DesktopModeDragAndDropAnimator {
    /** Starts the specific drag-and-drop animation sequence. */
    abstract fun start()
}

/**
 * A concrete implementation of [DesktopModeDragAndDropAnimator] specifically designed for spring
 * animations of different properties of the window (position, size etc.)
 *
 * @param animator The `PhysicsAnimator<Rect>` instance responsible for the spring animation.
 */
class DesktopModeDragAndDropSpringAnimator(val animator: PhysicsAnimator<Rect>) :
    DesktopModeDragAndDropAnimator() {

    override fun start() = animator.start()
}
