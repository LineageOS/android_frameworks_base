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

package com.android.systemui.qs.panels.ui.viewmodel

import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering

/** Viewmodel for the Edit mode Layout tab. */
interface EditModeLayoutTabViewModel {

    /** List of [QsShadeComponent] to display. */
    val components: QsShadeComponentOrdering

    /** Current state of a drag movement. */
    val dragState: DragState?

    /**
     * Component currently selected for move.
     *
     * Null if no component is selected. This does not track the component being actively dragged,
     * which is tracked by [dragState] instead.
     */
    val selectedComponentForMove: QsShadeComponent?

    /** Callback when a movement is started on [component]. */
    fun onStartMove(component: QsShadeComponent)

    /** Callback when a movement is ended on [component]. */
    fun onEndMove(component: QsShadeComponent)

    /** Callback to cancel an ongoing move. */
    fun cancelMove()

    /** Callback when [source] is moved to [target]'s position. */
    fun onMove(source: QsShadeComponent, target: QsShadeComponent?)

    /**
     * Callback when a drag is started on [component].
     *
     * @param component The [QsShadeComponent] being dragged
     * @param offset The offset of the y-axis, in pixels, of the component at the start of the drag
     *   relative to the column.
     */
    fun onDragStart(component: QsShadeComponent, offset: Int)

    /**
     * Callback on drag movement
     *
     * @param dragAmount Delta of the drag
     * @param idleOffset Idle position for the dragged component.
     */
    fun onDrag(dragAmount: Int, idleOffset: Int)

    /** Callback when the drag is stopped. */
    fun onDragEnd()

    /** Holds the current state of a drag gesture. */
    data class DragState(
        /** [QsShadeComponent] being dragged. */
        val component: QsShadeComponent,

        /** Vertical offset in pixels of the drag in the root composable. */
        val offset: Int,

        /**
         * Vertical offset for the idle position of the item.
         *
         * Used to animate back into position after the drag is released
         */
        val idleOffset: Int = offset,
    )

    interface Factory {
        fun create(isDualShade: Boolean): EditModeLayoutTabViewModel
    }
}
