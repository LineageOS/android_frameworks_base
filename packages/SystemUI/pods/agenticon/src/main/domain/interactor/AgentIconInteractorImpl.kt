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

import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.data.repository.AgentIconDemoCommandRepository
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.data.repository.WhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.demomode.domain.interactor.DemoModeInteractor
import javax.inject.Inject

@SysUISingleton
class AgentIconInteractorImpl
@Inject
constructor(
    private val demoModeInteractor: DemoModeInteractor,
    private val agentIconDemoCommandRepository: AgentIconDemoCommandRepository,
    private val agentIconRepository: AgentIconRepository,
    private val iconSceneRepository: IconSceneRepository,
    private val whisperSceneRepository: WhisperSceneRepository,
) : AgentIconInteractor {

    override val agentIconState: AgentIconModel
        get() {
            return if (!StatusBarAgentIcon.isEnabled) {
                AgentIconModel.Gone
            } else if (demoModeInteractor.isInDemoMode) {
                agentIconDemoCommandRepository.demoAgentIconState
            } else {
                // TODO: b/512445704 - Implement real agent icon support.
                AgentIconModel.Gone
            }
        }

    override val stlState: HoistedSceneTransitionLayoutState
        get() = agentIconRepository.stlState
}
