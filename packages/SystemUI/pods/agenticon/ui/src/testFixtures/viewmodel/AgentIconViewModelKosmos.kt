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

import android.content.applicationContext
import com.android.systemui.agenticon.domain.interactor.agentEgressInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiStateInteractor
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.agentIconLogger
import com.android.systemui.agenticon.shared.metrics.agentIconEventLogger
import com.android.systemui.classifier.falsingManager
import com.android.systemui.display.data.repository.testDisplayId
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.plugins.activityStarter
import com.android.systemui.wallpaper.wallpaperColorsWrapper

val Kosmos.agentIconViewModelHelper by Kosmos.Fixture {
    AgentIconViewModelHelper(activityStarter = activityStarter, falsingManager = falsingManager)
}
val Kosmos.iconSceneViewModelImpl by Kosmos.Fixture {
    IconSceneViewModelImpl(
        interactor = iconSceneInteractor,
        agentIconViewModelHelper = agentIconViewModelHelper,
        egressInteractor = agentEgressInteractor,
        eventLogger = agentIconEventLogger,
        logBuffer = agentIconLogger,
    )
}

val Kosmos.shortWhisperSceneViewModelImpl by Kosmos.Fixture {
    ShortWhisperSceneViewModelImpl(
        agentIconInteractor = agentIconInteractor,
        interactor = shortWhisperSceneInteractor,
        agentIconViewModelHelper = agentIconViewModelHelper,
        imageLoader = imageLoader,
        wallpaperColorsWrapper = wallpaperColorsWrapper,
        uiBackgroundCoroutineContext = backgroundCoroutineContext,
        logBuffer = agentIconLogger,
        context = applicationContext,
    )
}

val Kosmos.agentIconViewModel: AgentIconViewModel by Kosmos.Fixture {
    AgentIconViewModelImpl(
        interactor = agentIconInteractor,
        agentIconUiStateInteractor = agentIconUiStateInteractor,
        iconSceneViewModel = iconSceneViewModelImpl,
        shortWhisperSceneViewModel = shortWhisperSceneViewModelImpl,
    )
}

var Kosmos.iconSceneViewModel: IconSceneViewModel by Kosmos.Fixture { iconSceneViewModelImpl }

val Kosmos.fakeAgentIconSuppressionViewModel by Kosmos.Fixture {
    FakeAgentIconSuppressionViewModel()
}

val Kosmos.realAgentIconSuppressionViewModel: AgentIconSuppressionViewModel by Kosmos.Fixture {
    AgentIconSuppressionViewModelImpl(
        thisDisplayId = testDisplayId,
        agentIconInteractor = agentIconInteractor,
    )
}

var Kosmos.agentIconSuppressionViewModel: AgentIconSuppressionViewModel by Kosmos.Fixture {
    fakeAgentIconSuppressionViewModel
}
