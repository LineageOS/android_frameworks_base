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

import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Drawable
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel

/**
 * View model for the agent icon state in the status bar, which shows the status of agentic
 * processes.
 */
interface AgentIconViewModel {
    /** The current state of the agent icon. */
    val agentIconState: AgentIconModel

    /** State for the SceneTransitionLayout of the agent icon. */
    val stlState: HoistedSceneTransitionLayoutState

    /** Loads the given icon on the correct CoroutineContext & Android Context. */
    suspend fun loadDrawable(icon: UntrustedIconModel, context: Context): Drawable?

    /**
     * Launches the given intent, which should show the agent UI.
     *
     * TODO: b/514310130 - Send on-screen coordinates of clicked agent icon/whisper.
     */
    fun launchAgentIntent(intent: PendingIntent)

    interface Factory {
        fun create(): AgentIconViewModel
    }
}
