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

package com.android.wm.shell.windowdecor

import android.animation.Keyframe
import android.animation.PropertyValuesHolder
import android.view.SurfaceControl
import android.view.animation.Interpolator

/**
 * Animator of a property controlled through [SurfaceControl.Transaction] by [WindowDecoration2],
 * e.g. rounded corners. This class provides the basic functionality to animate that property
 * synchronously with animations orchestrated by various transition handlers.
 *
 * <p>This class doesn't provide any thread-safety.
 */
class TaskSurfacePropertyAnimator<T : Any>
private constructor(
    private val taskId: Int,
    private val propertyName: String,
    private val keyframeInterpolator: Interpolator,
    private val propertyUpdater: (SurfaceControl.Transaction, T) -> Unit,
    defaultValue: T,
    private val keyframeSupplier: (Float, T) -> Keyframe,
) {
    private lateinit var currentValue: T

    /**
     * The target value of the property in the next animation. It could also be committed directly
     * to a transaction without animation by calling [commitToTransaction] with `skipAnimation =
     * true`.
     */
    var targetValue = defaultValue
        set(v) {
            if (!::currentValue.isInitialized) {
                currentValue = v
            }
            if (field == v) {
                return
            }
            lastSequencedPropertyUpdater = null
            field = v
            onTargetValueChangeListeners.forEach { it.onTaskCornerRadiusChanged(taskId) }
        }

    private var lastSequencedPropertyUpdater: SequencedPropertyUpdater? = null

    private val onTargetValueChangeListeners = ArrayList<OnTaskCornerRadiusChangeListener>()

    /** Adds a listener to listen for changes on [targetValue]. */
    fun addOnTargetValueChangeListener(listener: OnTaskCornerRadiusChangeListener) {
        onTargetValueChangeListeners.addLast(listener)
    }

    /** Removes a listener added to listen for changes on [targetValue]. */
    fun removeTargetValueChangeListener(listener: OnTaskCornerRadiusChangeListener) {
        onTargetValueChangeListeners.removeIf { it == listener }
    }

    /**
     * Commits the target value to [t], and skips the next animation if [skipAnimation] is `true`.
     * Unlike [createPropertyValuesHolder], this function commits the target value to [t]
     * unconditionally so that the finish transactions of transitions have the correct value
     * unconditionally.
     */
    fun commitToTransaction(
        t: SurfaceControl.Transaction,
        onlyCommitWhenChanged: Boolean,
        skipAnimation: Boolean = false,
    ) {
        if (onlyCommitWhenChanged && currentValue == targetValue) {
            return
        }
        propertyUpdater.invoke(t, targetValue)
        if (skipAnimation) {
            lastSequencedPropertyUpdater = null
            currentValue = targetValue
        }
    }

    /**
     * Creates [SurfaceControlPropertyValuesHolder] for synchronous animations.
     *
     * @return a [SurfaceControlPropertyValuesHolder] if the current value is different from the
     *   target value, or `null` if they are the same or this animator is not initialized
     */
    fun createPropertyValuesHolder(): SurfaceControlPropertyValuesHolder? {
        if (currentValue == targetValue) {
            return null
        }

        lastSequencedPropertyUpdater = SequencedPropertyUpdater()

        return SurfaceControlPropertyValuesHolder(
            propertyValuesHolder =
                PropertyValuesHolder.ofKeyframe(
                    propertyName,
                    keyframeSupplier.invoke(0f, currentValue),
                    keyframeSupplier.invoke(1f, targetValue).apply {
                        interpolator = keyframeInterpolator
                    },
                ),
            propertyUpdater = requireNotNull(lastSequencedPropertyUpdater),
        )
    }

    private inner class SequencedPropertyUpdater :
        (SurfaceControl.Transaction, String, Any) -> Unit {
        @Suppress("UNCHECKED_CAST")
        override fun invoke(t: SurfaceControl.Transaction, propertyName: String, newValue: Any) {
            if (this !== lastSequencedPropertyUpdater) {
                // Either someone committed the target value and chose to skip the animation, a
                // new target value is set, or a new animation is about to begin
                return
            }

            if (newValue == targetValue) {
                currentValue = targetValue
                lastSequencedPropertyUpdater = null
            }
            propertyUpdater.invoke(t, newValue as T)
        }
    }

    companion object {
        /**
         * Creates a [TaskSurfacePropertyAnimator] for a Float property.
         *
         * @param taskId the ID of the task whose property this animator animates
         * @param propertyName The property name used to create [PropertyValuesHolder]
         * @param interpolator The [Interpolator] used in the animation of this property
         * @param propertyUpdater The callback called when the given property value should be
         *   committed to the given [SurfaceControl.Transaction] during animations or explicit
         *   commits
         */
        fun ofFloat(
            taskId: Int,
            propertyName: String,
            interpolator: Interpolator,
            propertyUpdater: (SurfaceControl.Transaction, Float) -> Unit,
        ): TaskSurfacePropertyAnimator<Float> =
            TaskSurfacePropertyAnimator(
                taskId,
                propertyName,
                interpolator,
                propertyUpdater,
                0f,
                Keyframe::ofFloat,
            )
    }
}
