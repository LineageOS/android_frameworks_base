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
package com.android.wm.shell.windowdecor

import android.animation.PropertyValuesHolder
import android.graphics.Rect
import android.view.SurfaceControl
import com.android.wm.shell.transition.Transitions.TransitionHandler

/**
 * Listener that allows implementations of [TransitionHandler] to notify when an animation that is
 * resizing a task is starting, updating, and finishing the animation.
 */
interface OnTaskResizeAnimationListener {
    /**
     * Notifies that a transition animation is about to be created from [startBounds] to
     * [endBounds].
     *
     * @param taskId a task that's being animated
     * @param startBounds task bounds on the animation start
     * @param endBounds task bounds on the animation end
     * @return a [SurfaceControlPropertyValuesHolder] if the callee would like to animate additional
     *   properties of [SurfaceControl] synchronously, or `null` if not
     */
    fun onAnimationCreate(
        taskId: Int,
        startBounds: Rect,
        endBounds: Rect,
    ): SurfaceControlPropertyValuesHolder? {
        return null
    }

    /**
     * Notifies that a transition animation is about to be started with the given bounds.
     *
     * @param taskId a task that's being animated.
     * @param t a start animation [SurfaceControl.Transaction] to apply operations to.
     * @param bounds task bounds on the animation start.
     * @param shouldShowVeil whether to show the solid resize veil.
     */
    fun onAnimationStart(
        taskId: Int,
        t: SurfaceControl.Transaction,
        bounds: Rect,
        shouldShowVeil: Boolean = true,
    )

    /**
     * Notifies that a transition animation is expanding or shrinking the task to the given bounds.
     *
     * @param taskId a task that's being animated.
     * @param t an ongoing animation [SurfaceControl.Transaction] to apply operations to.
     * @param bounds task's changed bounds while animations is progressing.
     * @return `true` when [SurfaceControl.Transaction.apply] on the [t] was called, otherwise
     *   `false`.
     */
    fun onBoundsChange(taskId: Int, t: SurfaceControl.Transaction, bounds: Rect)

    /**
     * Notifies that a transition animation is about to be finished.
     *
     * @param taskId a task that's being animated.
     */
    fun onAnimationEnd(taskId: Int)

    /**
     * Notifies that a transition was consumed/aborted before the animation started.
     *
     * @param taskId a task that was undergoing transition.
     */
    fun onTransitionConsumed(taskId: Int) {}
}

/**
 * Holds [PropertyValuesHolder] to be added to an animation. [propertyUpdater] will be called when
 * the animator receives an update with a [SurfaceControl.Transaction] that is used to update the
 * task bounds, the property name (i.e. [PropertyValuesHolder.propertyName] of
 * [propertyValuesHolder]) and the value. The [propertyUpdater] shouldn't apply the given
 * transaction.
 */
data class SurfaceControlPropertyValuesHolder(
    val propertyValuesHolder: PropertyValuesHolder,
    val propertyUpdater: (SurfaceControl.Transaction, String, Any) -> Unit,
)
