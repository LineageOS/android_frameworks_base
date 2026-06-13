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

package com.android.systemui.agenticon.domain.interactor

import android.agenticon.AgentTaskOutcome
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel

/**
 * Interactor for the agent icon state in the status bar, which shows the status of agentic
 * processes.
 */
interface AgentIconInteractor {
    /** State for the SceneTransitionLayout of the agent icon. */
    val stlState: HoistedSceneTransitionLayoutState

    /** Sets the next agent task update. */
    // TODO: b/514310130 - Convert AgentTaskOutcome to an internal model.
    fun setAgentTask(request: AgentTaskUpdateModel): AgentTaskOutcome

    /** Clears the current agent task state and transitions the icon to Gone. */
    fun clearAgentTask()
}
