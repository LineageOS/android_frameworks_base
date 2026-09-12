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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconUiStateInteractor
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.display.dagger.PerDisplaySingleton
import javax.inject.Inject

@PerDisplaySingleton
class AgentIconViewModelImpl
@Inject
constructor(
    private val interactor: AgentIconInteractor,
    private val agentIconUiStateInteractor: AgentIconUiStateInteractor,
    override val iconSceneViewModel: IconSceneViewModel,
    override val shortWhisperSceneViewModel: ShortWhisperSceneViewModel,
) : AgentIconViewModel {

    override val stlState: HoistedSceneTransitionLayoutState
        get() = interactor.stlState

    override val contentDescription: String?
        get() =
            when (stlState.transitionState.currentScene) {
                AgentIconStl.Scenes.ShortWhisper ->
                    shortWhisperSceneViewModel.contentDescription?.toString()
                AgentIconStl.Scenes.Icon -> iconSceneViewModel.contentDescription
                else -> null
            }

    override var startSideContainerBounds by mutableStateOf(Rect())

    override fun updateAgentStateIconBounds(displayId: Int, bounds: Rect?) {
        interactor.updateAgentStateIconBounds(displayId, bounds)
    }

    override fun restingScene(): SceneKey =
        if (iconSceneViewModel.icon != null) {
            AgentIconStl.Scenes.Icon
        } else {
            AgentIconStl.Scenes.Gone
        }

    override fun registerSurface(location: AgentIconLocation) {
        agentIconUiStateInteractor.registerSurface(location)
    }

    override fun unregisterSurface(location: AgentIconLocation) {
        agentIconUiStateInteractor.unregisterSurface(location)
    }
}
