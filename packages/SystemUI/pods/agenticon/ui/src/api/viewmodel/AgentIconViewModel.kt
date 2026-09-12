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

package com.android.systemui.agenticon.ui.viewmodel

import android.graphics.Rect
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.agenticon.shared.model.AgentIconLocation

/**
 * View model for the agent icon state in the status bar, which shows the status of agentic
 * processes.
 */
interface AgentIconViewModel {
    /** State for the SceneTransitionLayout of the agent icon. */
    val stlState: HoistedSceneTransitionLayoutState

    /** View model for the [AgentIconStl.Scenes.Icon] scene. */
    val iconSceneViewModel: IconSceneViewModel

    /** View model for the [AgentIconStl.Scenes.ShortWhisper] scene. */
    val shortWhisperSceneViewModel: ShortWhisperSceneViewModel

    /** The active content description for the agent icon UI based on the current scene. */
    val contentDescription: String?
        get() = null

    /** The bounds of the home status bar's start side container. Backed by snapshot state. */
    var startSideContainerBounds: Rect

    /**
     * Updates the on-screen bounds of the agent state icon UI in screen pixels for the given
     * display. Use `null` for [bounds] if the agent state icon UI is completely disabled on the
     * given display.
     */
    fun updateAgentStateIconBounds(displayId: Int, bounds: Rect?)

    /** Returns the resting scene to transition to when dismissing a whisper. */
    fun restingScene(): SceneKey

    /** Registers that an agent icon UI surface at [location] is currently active/attached. */
    fun registerSurface(location: AgentIconLocation)

    /** Unregisters an agent icon UI surface at [location] when it is detached or destroyed. */
    fun unregisterSurface(location: AgentIconLocation)
}
