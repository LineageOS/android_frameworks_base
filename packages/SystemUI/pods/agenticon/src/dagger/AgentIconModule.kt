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
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.domain.interactor.AgentEgressInteractor
import com.android.systemui.agenticon.domain.interactor.AgentEgressInteractorImpl
import com.android.systemui.agenticon.domain.interactor.AgentIconApiInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconDemoCommandInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractorImpl
import com.android.systemui.agenticon.domain.interactor.AgentIconUiStateInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconUiStateInteractorImpl
import com.android.systemui.agenticon.domain.interactor.CurrentAssistantInteractor
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractorImpl
import com.android.systemui.agenticon.domain.interactor.ShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.ShortWhisperSceneInteractorImpl
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.metrics.AgentIconConfigLogger
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLogger
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLoggerImpl
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.LogBufferFactory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface AgentIconModule {
    @Binds
    @IntoMap
    @ClassKey(CurrentAssistantInteractor::class)
    fun bindAssistantInteractorAsCoreStartable(impl: CurrentAssistantInteractor): CoreStartable

    @Binds
    @IntoMap
    @ClassKey(AgentIconApiInteractor::class)
    fun bindApiInteractorAsCoreStartable(impl: AgentIconApiInteractor): CoreStartable

    @Binds
    @IntoMap
    @ClassKey(AgentIconRepository::class)
    fun bindRepositoryAsCoreStartable(impl: AgentIconRepository): CoreStartable

    @Binds
    fun bindAgentIconUiStateInteractor(
        impl: AgentIconUiStateInteractorImpl
    ): AgentIconUiStateInteractor

    @Binds
    @IntoMap
    @ClassKey(AgentIconInteractorImpl::class)
    fun bindInteractorAsCoreStartable(impl: AgentIconInteractorImpl): CoreStartable

    @Binds fun bindInteractor(impl: AgentIconInteractorImpl): AgentIconInteractor

    @Binds fun bindIconSceneInteractor(impl: IconSceneInteractorImpl): IconSceneInteractor

    @Binds
    fun bindShortWhisperSceneInteractor(
        impl: ShortWhisperSceneInteractorImpl
    ): ShortWhisperSceneInteractor

    @Binds fun bindAgentEgressInteractor(impl: AgentEgressInteractorImpl): AgentEgressInteractor

    @Binds
    @IntoMap
    @ClassKey(AgentIconDemoCommandInteractor::class)
    fun bindDemoCommandAsCoreStartable(impl: AgentIconDemoCommandInteractor): CoreStartable

    @Binds fun bindAgentIconEventLogger(impl: AgentIconEventLoggerImpl): AgentIconEventLogger

    @Binds
    @IntoMap
    @ClassKey(AgentIconConfigLogger::class)
    fun bindAgentIconConfigLoggerAsCoreStartable(impl: AgentIconConfigLogger): CoreStartable

    companion object {
        @Provides
        @SysUISingleton
        @AgentIconLog
        fun providesLogBuffer(factory: LogBufferFactory): LogBuffer {
            return factory.create("AgentIcon", 200)
        }
    }
}
