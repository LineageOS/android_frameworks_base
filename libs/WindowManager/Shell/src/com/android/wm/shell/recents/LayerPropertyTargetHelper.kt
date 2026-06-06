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

package com.android.wm.shell.recents

import android.view.SurfaceControl
import com.android.window.flags.Flags
import com.android.wm.shell.windowdecor.OnTaskCornerRadiusChangeListener
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTarget
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTargetById

/**
 * Helper class with [TaskLayerPropertyHandoverTargetById] to isolate the listener registration
 * state due to Dagger dependency complexity.
 */
class LayerPropertyTargetHelper(
    private val onTaskCornerRadiusChangeListener: OnTaskCornerRadiusChangeListener
) {
    var taskLayerPropertyHandoverTargetById: TaskLayerPropertyHandoverTargetById? = null
        set(value) {
            if (!Flags.enableRectMaximizedWindows()) {
                return
            }
            requireNotNull(value)
                .addOnTaskCornerRadiusChangeListener(onTaskCornerRadiusChangeListener)
            field = value
        }

    private fun getTarget(taskId: Int): TaskLayerPropertyHandoverTarget? {
        if (!Flags.enableRectMaximizedWindows()) {
            return null
        }
        return taskLayerPropertyHandoverTargetById?.getTarget(taskId)
    }

    /** Gets the target corner radius of the task. */
    fun getCornerRadius(taskId: Int): Float {
        return getTarget(taskId)?.targetCornerRadius ?: 0f
    }

    /** Sets the latest target corner radius to the given finish transaction. */
    fun setCornerRadiusToFinishTransaction(
        taskId: Int,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        getTarget(taskId)?.setTaskCornerRadiusAndHandOver(finishTransaction)
    }
}

interface LayerPropertyTargetHelperFactory {
    fun createHelper(
        onTaskCornerRadiusChangeListener: OnTaskCornerRadiusChangeListener
    ): LayerPropertyTargetHelper = LayerPropertyTargetHelper(onTaskCornerRadiusChangeListener)
}
