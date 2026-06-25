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

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.logging.UiEventLogger
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.qs.panels.ui.metrics.QSLayoutEvent
import com.android.systemui.qs.panels.ui.viewmodel.EditModeLayoutTabViewModel.DragState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.StateFlow

class EditModeLayoutTabViewModelImpl
@AssistedInject
constructor(
    shadeComponentsViewModelFactory: QsShadeComponentsViewModel.Factory,
    private val uiEventLogger: UiEventLogger,
    private val hapticsViewModel: EditModeHapticsViewModel,
    @Assisted private val hideMedia: StateFlow<Boolean>,
    @Assisted private val isDualShade: Boolean,
) : HydratedActivatable(), EditModeLayoutTabViewModel {
    private val shadeComponentsViewModel: QsShadeComponentsViewModel =
        shadeComponentsViewModelFactory.create(isDualShade)

    private val hideMediaState by hideMedia.hydratedStateOf()

    private val hiddenComponents: Set<QsShadeComponent> by derivedStateOf {
        if (hideMediaState) {
            setOf(QsShadeComponent.MEDIA)
        } else {
            emptySet()
        }
    }

    override val components: List<QsShadeComponent> by derivedStateOf {
        shadeComponentsViewModel.qsShadeComponents.elements.filterNot { it in hiddenComponents }
    }

    override var dragState: DragState? by mutableStateOf(null)

    override var selectedComponentForMove: QsShadeComponent? by mutableStateOf(null)
        private set

    override fun onStartMove(component: QsShadeComponent) {
        if (selectedComponentForMove == null) {
            selectedComponentForMove = component
        }
    }

    override fun onEndMove(component: QsShadeComponent) {
        selectedComponentForMove?.let { source ->
            if (source != component) {
                onMove(source, component)
            }
            selectedComponentForMove = null
        }
    }

    override fun cancelMove() {
        selectedComponentForMove = null
    }

    override fun onMove(source: QsShadeComponent, target: QsShadeComponent?) {
        if (target == null || source == target) return

        val fullList = shadeComponentsViewModel.qsShadeComponents.elements

        // Compute the new order for the visible components
        val visibleList = components
        val targetIndex = visibleList.indexOf(target)
        if (targetIndex < 0 || !visibleList.contains(source)) return

        val newVisibleList =
            visibleList.toMutableList().apply {
                remove(source)
                add(targetIndex, source)
            }

        // Reconstruct the full list, preserving the position of hidden components
        val visibleIterator = newVisibleList.iterator()
        val newOrdering =
            fullList.map { element ->
                if (element in hiddenComponents) {
                    element
                } else {
                    if (visibleIterator.hasNext()) visibleIterator.next() else element
                }
            }

        uiEventLogger.logWithPosition(
            QSLayoutEvent.QS_LAYOUT_COMPONENT_MOVED,
            0,
            source.name,
            targetIndex,
        )

        shadeComponentsViewModel.setQsShadeComponents(QsShadeComponentOrdering(newOrdering))
        hapticsViewModel.onReorder()
    }

    override fun onDragStart(component: QsShadeComponent, offset: Int) {
        hapticsViewModel.onLongPress()
        selectedComponentForMove = null
        dragState = DragState(component, offset)
    }

    override fun onDrag(dragAmount: Int, idleOffset: Int) {
        dragState =
            dragState?.let { it.copy(offset = it.offset + dragAmount, idleOffset = idleOffset) }
    }

    override fun onDragEnd() {
        dragState = null
    }

    override suspend fun onActivated() {
        shadeComponentsViewModel.activate()
    }

    @AssistedFactory
    interface Factory : EditModeLayoutTabViewModel.Factory {
        override fun create(
            isDualShade: Boolean,
            hideMedia: StateFlow<Boolean>,
        ): EditModeLayoutTabViewModelImpl
    }
}
