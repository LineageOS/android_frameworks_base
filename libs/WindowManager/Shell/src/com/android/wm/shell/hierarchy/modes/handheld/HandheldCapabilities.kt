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
package com.android.wm.shell.hierarchy.modes.handheld

import android.annotation.UiContext
import android.content.Context
import com.android.wm.shell.Flags
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.experimental.AlwaysOnTopMode
import com.android.wm.shell.hierarchy.experimental.MultiContainerMode
import com.android.wm.shell.splitscreen.SplitMode
import com.android.wm.shell.hierarchy.experimental.testsplit.PipMode
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.PresentationState
import com.android.wm.shell.hierarchy.updates.FormFactorHierarchyUpdaterCallback
import com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester
import com.android.wm.shell.hierarchy.updates.HierarchyUpdater
import com.android.wm.shell.sysui.ShellInit

/** Manages modes that are handheld-specific. */
class HandheldCapabilities(
    @UiContext context: Context,
    hierarchy: ContainerHierarchy,
    hierarchyUpdateRequester: HierarchyUpdateRequester,
    private val hierarchyUpdater: HierarchyUpdater,
    shellInit: ShellInit,
) : FormFactorCapabilities {

    val alwaysOnTopMode = AlwaysOnTopMode(context, hierarchy, hierarchyUpdateRequester)
    val multiContainerMode = MultiContainerMode(context, hierarchy, hierarchyUpdateRequester)
    val pipMode = PipMode(context, hierarchy, hierarchyUpdateRequester)
    val splitMode = SplitMode(context, hierarchy, hierarchyUpdateRequester)

    @Suppress("UNCHECKED_CAST")
    override fun <T : Mode> getMode(modeClass: Class<T>): T? {
        return when (modeClass) {
            SplitMode::class.java -> splitMode as T
            PipMode::class.java -> pipMode as T
            AlwaysOnTopMode::class.java -> alwaysOnTopMode as T
            MultiContainerMode::class.java -> multiContainerMode as T
            else -> null
        }
    }

    init {
        if (Flags.enableShellModes()) {
            shellInit.addInitCallback(this::onInit, this)
        }
    }

    private fun onInit() {
        // Bind the root mode
        hierarchyUpdater.hierarchyUpdatedCallback = FormFactorHierarchyUpdaterCallback(this)
        pipMode.createSplitRequest = { displayId, container ->
            splitMode.createEnterModeTransaction(Mode.EnterModeParams(displayId, listOf(container)))
        }
    }

    /** @see FormFactorCapabilities.getAvailableModesForDisplay */
    override fun getAvailableModesForDisplay(displayId: Int): List<Mode> {
        return listOf(alwaysOnTopMode, multiContainerMode, splitMode, pipMode)
    }

    /** @see FormFactorCapabilities.getAvailableStatesForDisplay */
    override fun getAvailableStatesForDisplay(displayId: Int): List<PresentationState> {
        return emptyList()
    }

    /** @see FormFactorCapabilities.enterState */
    override fun enterState(
        state: PresentationState,
        request: PresentationState.EnterStateParams,
    ) {}

    /** @see FormFactorCapabilities.exitState */
    override fun exitState(state: PresentationState, request: PresentationState.ExitStateParams) {}
}
