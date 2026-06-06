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

package com.android.systemui.selectiontoolbar.ui.viewmodel

import android.view.selectiontoolbar.ShowInfo
import android.view.selectiontoolbar.ToolbarMenuItem
import com.android.systemui.selectiontoolbar.domain.interactor.SelectionToolbarInteractor
import com.android.systemui.selectiontoolbar.shared.model.ToolbarMenuItemModel
import com.android.systemui.selectiontoolbar.shared.model.ToolbarModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * ViewModel for the Selection Toolbar UI.
 *
 * This class exposes data from the [SelectionToolbarInteractor] to the UI layer.
 *
 * @property interactor The interactor providing the toolbar state.
 * @property uid The unique identifier for the toolbar instance.
 */
class SelectionToolbarViewModel
@AssistedInject
constructor(private val interactor: SelectionToolbarInteractor, @Assisted private val uid: Int) {

    val showInfo: Flow<ShowInfo?> = interactor.getToolbarState(uid).map { it?.toShowInfo() }

    fun onPasteAction(uid: Int) {
        // Forward input to interactor if needed
    }

    private fun ToolbarModel.toShowInfo(): ShowInfo {
        return ShowInfo().also { showInfo ->
            showInfo.layoutRequired = layoutRequired
            showInfo.menuItems = menuItems.map { it.toToolbarMenuItem() }
            showInfo.contentRect = contentRect
            showInfo.suggestedWidth = suggestedWidth
            showInfo.viewPortOnScreen = viewPortOnScreen
            showInfo.hostInputToken = hostInputToken
            showInfo.isLightTheme = isLightTheme
            showInfo.configuration = configuration
        }
    }

    private fun ToolbarMenuItemModel.toToolbarMenuItem(): ToolbarMenuItem =
        ToolbarMenuItem().also { toolbarMenuItem ->
            toolbarMenuItem.itemId = itemId
            toolbarMenuItem.itemIndex = itemIndex
            toolbarMenuItem.title = title
            toolbarMenuItem.contentDescription = contentDescription
            toolbarMenuItem.groupId = groupId
            toolbarMenuItem.icon = icon
            toolbarMenuItem.tooltipText = tooltipText
            toolbarMenuItem.priority = priority
        }

    @AssistedFactory
    interface Factory {
        fun create(uid: Int): SelectionToolbarViewModel
    }
}
