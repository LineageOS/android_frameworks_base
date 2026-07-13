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

package com.android.systemui.selectiontoolbar.ui.session

import android.content.Context
import android.os.Handler
import android.os.LocaleList
import android.service.selectiontoolbar.SelectionToolbarRenderCallback
import android.view.selectiontoolbar.ShowInfo
import android.view.selectiontoolbar.ToolbarMenuItem
import com.android.systemui.selectiontoolbar.app.ui.RemoteSelectionToolbar
import com.android.systemui.selectiontoolbar.app.ui.RemoteSelectionToolbarLegacy
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbar
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbarActionInflater
import com.android.systemui.selectiontoolbar.domain.interactor.SelectionToolbarInteractor
import com.android.systemui.selectiontoolbar.shared.model.ToolbarMenuItemModel
import com.android.systemui.selectiontoolbar.shared.model.ToolbarModel
import com.android.systemui.selectiontoolbar.ui.viewmodel.SelectionToolbarViewModel
import java.io.PrintWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Manages a single selection toolbar session. */
class SelectionToolbarSession(
    context: Context,
    uiHandler: Handler,
    val hostUid: Int,
    showInfo: ShowInfo,
    callbackWrapper: SelectionToolbarRenderCallback,
    onPasteAction: (uid: Int) -> Unit,
    private val interactor: SelectionToolbarInteractor,
    viewModelFactory: SelectionToolbarViewModel.Factory,
    private val selectionToolbarActionInflater: SelectionToolbarActionInflater,
) {
    internal val toolbar: SelectionToolbar
    private val viewModel: SelectionToolbarViewModel

    // The thread that the RemoteSelectionToolbar is initially shown on effectively becomes its UI
    // thread so we need a dedicated single threaded scope for this thread.
    private val scope =
        CoroutineScope(SupervisorJob() + uiHandler.asCoroutineDispatcher("SelectionToolbar"))

    init {
        // Initialize Interactor with initial state
        interactor.onShow(hostUid, showInfo.toModel())
        viewModel = viewModelFactory.create(hostUid)

        // Create Toolbar
        val useNewToolbar = android.view.flags.Flags.forwardTextSelectionToSystemui()
        toolbar =
            if (useNewToolbar) {
                RemoteSelectionToolbar(
                    hostUid,
                    context,
                    showInfo,
                    callbackWrapper,
                    { uid ->
                        viewModel.onPasteAction(uid)
                        onPasteAction.invoke(uid)
                    },
                    selectionToolbarActionInflater,
                )
            } else {
                RemoteSelectionToolbarLegacy(
                    hostUid,
                    context,
                    showInfo,
                    callbackWrapper,
                    { uid ->
                        viewModel.onPasteAction(uid)
                        onPasteAction.invoke(uid)
                    },
                )
            }

        scope.launch {
            viewModel.showInfo.collect { updatedShowInfo ->
                if (updatedShowInfo != null) {
                    toolbar.show(updatedShowInfo)
                }
            }
        }
    }

    fun onUpdate(showInfo: ShowInfo) {
        interactor.onUpdate(hostUid, showInfo.toModel())
    }

    fun onHide() {
        scope.launch { toolbar.hide(hostUid) }
    }

    fun onSelectText(text: CharSequence, start: Int, end: Int, locales: LocaleList) {
        scope.launch { toolbar.selectText(text, start, end, locales) }
    }

    fun onClearTextSelection() {
        scope.launch { toolbar.clearTextSelection() }
    }

    fun onDismiss() {
        interactor.onDismiss(hostUid)
        scope.launch {
            toolbar.dismiss(hostUid)
            scope.cancel()
        }
    }

    fun dump(pw: PrintWriter) {
        toolbar.dump("", pw)
    }

    private fun ShowInfo.toModel(): ToolbarModel =
        ToolbarModel(
            layoutRequired = layoutRequired,
            menuItems = menuItems.map { it.toModel() },
            contentRect = contentRect,
            suggestedWidth = suggestedWidth,
            viewPortOnScreen = viewPortOnScreen,
            hostInputToken = hostInputToken,
            isLightTheme = isLightTheme,
            configuration = configuration,
        )

    private fun ToolbarMenuItem.toModel(): ToolbarMenuItemModel =
        ToolbarMenuItemModel(
            itemId = itemId,
            itemIndex = itemIndex,
            title = title,
            contentDescription = contentDescription,
            groupId = groupId,
            icon = icon,
            tooltipText = tooltipText,
            priority = priority,
            extras = extras,
        )
}
