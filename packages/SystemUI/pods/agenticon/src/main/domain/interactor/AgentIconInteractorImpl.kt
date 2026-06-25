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
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.data.repository.WhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskOutcomeModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SysUISingleton
class AgentIconInteractorImpl
@Inject
constructor(
    private val agentIconRepository: AgentIconRepository,
    private val iconSceneRepository: IconSceneRepository,
    private val whisperSceneRepository: WhisperSceneRepository,
    @Application private val applicationScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
) : AgentIconInteractor {
    private var defaultState by agentIconRepository::defaultState

    private var whisperTimeoutJob by agentIconRepository::whisperTimeoutJob

    override val stlState: HoistedSceneTransitionLayoutState
        get() = agentIconRepository.stlState

    override fun setDefaultAgentState(newDefaultState: AgentDefaultStateModel?) {
        StatusBarAgentIcon.expectInNewMode()

        defaultState = newDefaultState
        // TODO: b/515407627 - Use the defaultState correctly.
    }

    override fun setAgentTask(request: AgentTaskUpdateModel): AgentTaskOutcomeModel {
        StatusBarAgentIcon.expectInNewMode()

        // TODO: b/515409127 - If the state is only shown after a whisper is hidden, delay sending
        // `stateChanged` until the whisper hides.
        val stateChanged = processState(request.state)
        // TODO: b/514311839 - The event may not always be shown if Headline is showing a
        // privacy-sensitive event, in which case `eventShown` should be false.
        val eventShown = processEvent(request.event)

        return AgentTaskOutcomeModel(wasStateChanged = stateChanged, wasEventShown = eventShown)
    }

    private fun processEvent(event: AgentTaskEventModel?): Boolean {
        if (event == null) return false
        whisperSceneRepository.text = event.text
        whisperSceneRepository.background = event.background
        whisperSceneRepository.clickIntent = event.clickAction

        whisperTimeoutJob?.cancel()
        whisperTimeoutJob =
            applicationScope.launch(mainDispatcher) {
                transitionToScene(AgentIconStl.Scenes.Whisper)

                delay(5.seconds)

                val targetScene =
                    if (iconSceneRepository.icon != null) {
                        AgentIconStl.Scenes.Icon
                    } else {
                        AgentIconStl.Scenes.Gone
                    }
                transitionToScene(targetScene)

                whisperTimeoutJob = null
            }
        return true
    }

    private fun processState(state: AgentTaskStateModel?): Boolean {
        if (state == null) return false
        iconSceneRepository.icon = state.icon
        iconSceneRepository.clickIntent = state.clickAction

        if (whisperTimeoutJob == null) {
            launchTransitionToScene(AgentIconStl.Scenes.Icon)
        }
        return true
    }

    private suspend fun transitionToScene(scene: SceneKey) {
        withContext(mainDispatcher) {
            agentIconRepository.stlState.uiBoundState?.setTargetScene(scene)
                ?: agentIconRepository.stlState.snapTo(scene)
        }
    }

    private fun launchTransitionToScene(scene: SceneKey) {
        applicationScope.launch(mainDispatcher) { transitionToScene(scene) }
    }

    override fun clearAgentTask() {
        iconSceneRepository.icon = null
        iconSceneRepository.clickIntent = null
        whisperSceneRepository.text = null
        whisperSceneRepository.background = null
        whisperSceneRepository.clickIntent = null
        whisperTimeoutJob?.cancel()
        whisperTimeoutJob = null
        launchTransitionToScene(AgentIconStl.Scenes.Gone)
    }
}
