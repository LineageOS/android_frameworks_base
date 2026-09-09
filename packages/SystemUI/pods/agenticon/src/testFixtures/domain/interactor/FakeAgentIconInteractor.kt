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

import android.graphics.Rect
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.internal.logging.InstanceId
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason

class FakeAgentIconInteractor : AgentIconInteractor {
    override val stlState: HoistedSceneTransitionLayoutState by lazy {
        HoistedSceneTransitionLayoutState(initialScene = AgentIconStl.Scenes.Icon)
    }

    override val isFeatureSupported: Boolean = true

    override fun updateAgentStateIconBounds(displayId: Int, bounds: Rect?) {}

    override fun setDefaultAgentState(newDefaultState: AgentDefaultStateModel?) {}

    override suspend fun setAgentTask(
        request: AgentTaskUpdateModel?,
        userId: Int?,
    ): SetAgentTaskResultModel {
        return SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
    }

    override suspend fun publishContextualEvent(event: AgentContextualEventModel): Boolean {
        return false
    }

    override fun resetAndTransitionToDefaultState() {}

    override fun dismissWhisper(reason: WhisperDismissReason) {
        stlState.snapTo(AgentIconStl.Scenes.Icon)
    }

    override fun generateInstanceId(): InstanceId {
        return InstanceId.fakeInstanceId(0)
    }
}
