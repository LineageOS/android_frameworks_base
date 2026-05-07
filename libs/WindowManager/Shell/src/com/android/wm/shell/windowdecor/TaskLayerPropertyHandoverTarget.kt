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

import android.view.SurfaceControl

/**
 * Represents a target to which task layer properties (i.e. rounded corners) are handed over after a
 * transition into desktop mode. Used to drive proper animations of these task layer properties
 * during such transitions.
 */
interface TaskLayerPropertyHandoverTarget {
    /** The corner radius value when the transition ends. */
    val targetCornerRadius: Float

    /**
     * Sets the corner radius to the given transaction, and finishes the handover process. The
     * caller is responsible for applying the transaction.
     *
     * @param t the transaction to which the target corner radius is committed
     */
    fun setTaskCornerRadiusAndHandOver(t: SurfaceControl.Transaction)
}

/**
 * The interface that obtains the [TaskLayerPropertyHandoverTarget] for the given task ID if it
 * exists.
 */
interface TaskLayerPropertyHandoverTargetById {
    fun getTarget(taskId: Int): TaskLayerPropertyHandoverTarget?

    /**
     * Adds a listener to listen for changes of [targetCornerRadius]. The listener receives one and
     * only parameter indicating the ID of the task whose target corner radius has changed.
     */
    fun addOnTaskCornerRadiusChangeListener(listener: OnTaskCornerRadiusChangeListener)

    /**
     * Removes a listener added that listens for changes of [targetCornerRadius]. There is no need
     * for explicit removals when the handover target disappears.
     */
    fun removeOnTaskCornerRadiusChangeListener(listener: OnTaskCornerRadiusChangeListener)
}

/** Callback interface used to monitor task corner radius changes */
interface OnTaskCornerRadiusChangeListener {
    fun onTaskCornerRadiusChanged(taskId: Int)
}
