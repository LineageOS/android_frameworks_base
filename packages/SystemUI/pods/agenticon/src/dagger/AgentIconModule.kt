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

package com.android.systemui.agenticon

import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.domain.interactor.AgentIconDemoCommandInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractorImpl
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractorImpl
import com.android.systemui.agenticon.domain.interactor.WhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.WhisperSceneInteractorImpl
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface AgentIconModule {
    @Binds fun bindInteractor(impl: AgentIconInteractorImpl): AgentIconInteractor

    @Binds fun bindIconSceneInteractor(impl: IconSceneInteractorImpl): IconSceneInteractor

    @Binds fun bindWhisperSceneInteractor(impl: WhisperSceneInteractorImpl): WhisperSceneInteractor

    @Binds
    @IntoMap
    @ClassKey(AgentIconDemoCommandInteractor::class)
    fun bindDemoCommandAsCoreStartable(impl: AgentIconDemoCommandInteractor): CoreStartable
}
