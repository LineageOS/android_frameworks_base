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

package com.android.systemui.agenticon.data.repository

import android.content.res.Resources
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import javax.inject.Inject
import kotlinx.coroutines.Deferred

@SysUISingleton
class AgentIconRepository @Inject constructor(@Main resources: Resources) {
    /** SceneTransitionLayoutState of the AgentIcon STL. For scene see [AgentIconStl.Scenes]. */
    val stlState = HoistedSceneTransitionLayoutState(AgentIconStl.Scenes.Gone)

    /**
     * Represents the default state that should be used if no on-demand agent tasks have been sent.
     *
     * If null, then the agent icon UI will be effectively disabled, since an agent needs to set up
     * a default state in order to support on-demand task states.
     */
    var defaultState: AgentDefaultStateModel? = null

    /**
     * An interruptable job that holds a timer that will trigger a transition back from the Whisper
     * scene after the timer has run out.
     *
     * This job should be completed with the correct result value based on whether the whisper
     * and/or state was shown.
     */
    var whisperTimeoutJob: Deferred<SetAgentTaskResultModel>? = null

    /** Whether the feature supports clicks. This is not expected to change during runtime. */
    val doesAgentIconSupportClicks =
        resources.getBoolean(
            com.android.internal.R.bool.config_doesAgentTaskFeatureSupportLaunching
        )
}
