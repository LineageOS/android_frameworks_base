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

import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentIconModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class AgentIconViewModelImpl
@AssistedInject
constructor(
    private val interactor: AgentIconInteractor,
    private val iconSceneViewModelImpl: IconSceneViewModelImpl,
    private val whisperSceneViewModelImpl: WhisperSceneViewModelImpl,
) : AgentIconViewModel {
    override val agentIconState: AgentIconModel
        get() = interactor.agentIconState

    override val stlState: HoistedSceneTransitionLayoutState
        get() = interactor.stlState

    override val iconSceneViewModel: IconSceneViewModel
        get() = iconSceneViewModelImpl

    override val whisperSceneViewModel: WhisperSceneViewModel
        get() = whisperSceneViewModelImpl

    @AssistedFactory
    interface Factory : AgentIconViewModel.Factory {
        override fun create(): AgentIconViewModelImpl
    }
}
