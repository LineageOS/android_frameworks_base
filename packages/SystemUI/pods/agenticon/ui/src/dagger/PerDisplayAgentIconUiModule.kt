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

package com.android.systemui.agenticon.ui

import com.android.systemui.agenticon.ui.viewmodel.AgentIconSuppressionViewModel
import com.android.systemui.agenticon.ui.viewmodel.AgentIconSuppressionViewModelImpl
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModelImpl
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModelImpl
import com.android.systemui.agenticon.ui.viewmodel.ShortWhisperSceneViewModel
import com.android.systemui.agenticon.ui.viewmodel.ShortWhisperSceneViewModelImpl
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.display.dagger.PerDisplaySingleton
import dagger.Binds
import dagger.Module

@Module
interface PerDisplayAgentIconUiModule {
    @Binds
    @DisplayAware
    fun bindAgentIconViewModel(impl: AgentIconViewModelImpl): AgentIconViewModel

    @Binds fun bindIconSceneViewModel(impl: IconSceneViewModelImpl): IconSceneViewModel

    @Binds
    fun bindShortWhisperSceneViewModel(
        impl: ShortWhisperSceneViewModelImpl
    ): ShortWhisperSceneViewModel

    @Binds
    @PerDisplaySingleton
    @DisplayAware
    fun bindAgentIconSuppressionViewModel(
        impl: AgentIconSuppressionViewModelImpl
    ): AgentIconSuppressionViewModel
}
