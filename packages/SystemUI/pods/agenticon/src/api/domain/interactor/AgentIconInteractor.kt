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

import android.annotation.UserIdInt
import android.graphics.Rect
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Interactor for the agent icon state in the status bar, which shows the status of agentic
 * processes.
 */
interface AgentIconInteractor {
    /** State for the SceneTransitionLayout of the agent icon. */
    val stlState: HoistedSceneTransitionLayoutState

    /** Whether the agent icon is currently showing a whisper. */
    val isAgentWhispering: Boolean

    /**
     * Whether the feature is supported by this device and build. This is not expected to change
     * during runtime.
     */
    val isFeatureSupported: Boolean

    /**
     * Updates the on-screen bounds of the agent state icon UI in screen pixels for the given
     * display. Use `null` for [bounds] if the agent state icon UI is completely disabled on the
     * given display.
     */
    fun updateAgentStateIconBounds(displayId: Int, bounds: Rect?)

    /**
     * Sets the default state that should be used if no on-demand agent tasks have been sent.
     *
     * If null, then the agent icon UI will be effectively disabled, since an agent needs to set up
     * a default state in order to support on-demand task states.
     */
    fun setDefaultAgentState(newDefaultState: AgentDefaultStateModel?)

    /**
     * Sets the next agent task update. Returns the outcome of the set operation.
     *
     * The return value may often be delayed. For example, if the agent sends both a new state & new
     * event at the same time, we will only return once the event has shown for a few seconds and
     * then the state has been updated afterwards.
     *
     * Pass a non-`null` userId to verify that it's the current user. If it's not the current user,
     * the result will be [SetAgentTaskResultModel.Error]
     */
    suspend fun setAgentTask(
        request: AgentTaskUpdateModel?,
        @UserIdInt userId: Int? = null,
    ): SetAgentTaskResultModel

    /** Publish a contextual event and returns whether the event was shown. */
    suspend fun publishContextualEvent(event: AgentContextualEventModel): Boolean

    /**
     * Clears any custom task state and whispers received from setAgentTask, and transitions the UI
     * back to the default state (which could be the default agent icon, or the Gone scene if the
     * setting is disabled).
     */
    fun goBackToDefaultState(reason: String = "")

    companion object {
        val TASK_WHISPER_DURATION: Duration = 5.seconds
        val CONTEXTUAL_WHISPER_DURATION: Duration = 30.seconds
        val CONTEXTUAL_MIN_WHISPER_DURATION: Duration = TASK_WHISPER_DURATION

        private val WHISPER_TIMEOUT_DURATION: Duration = 5.seconds

        fun Duration.withWhisperTimeout() = this + WHISPER_TIMEOUT_DURATION
    }
}
