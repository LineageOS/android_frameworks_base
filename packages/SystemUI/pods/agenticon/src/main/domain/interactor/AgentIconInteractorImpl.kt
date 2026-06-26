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
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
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

        val oldDefaultState = defaultState
        defaultState = newDefaultState

        if (newDefaultState == null) {
            // Without a default state, the agent UI isn't supported at all, so clear it.
            clearAgentTask()
            launchTransitionToScene(AgentIconStl.Scenes.Gone)
        } else if (oldDefaultState == null) {
            // The agent newly supports the agent UI; show the default state.
            setIconToDefaultState()
        } else if (oldDefaultState.packageName != newDefaultState.packageName) {
            // The current agent app has changed; clear any old on-demand tasks.
            clearAgentTask()
            setIconToDefaultState()
        } else {
            // The agent app itself hasn't changed, but the default state has. Show the default if:
            // 1. We're showing nothing
            // 2. We're showing the default state and need to update to the new one
            if (
                agentIconRepository.stlState.currentScene == AgentIconStl.Scenes.Gone ||
                    iconSceneRepository.isShowingDefaultState
            ) {
                setIconToDefaultState()
            }
        }
    }

    override fun setAgentTask(request: AgentTaskUpdateModel): SetAgentTaskResultModel {
        StatusBarAgentIcon.expectInNewMode()

        if (defaultState == null) {
            return SetAgentTaskResultModel.Error(
                "No default state was provided in manifest; " +
                    "see `StatusBarManager.ACTION_AGENT_TASK_MAIN`."
            )
        }

        // TODO: b/515407627 - Support API that lets apps go back to the default icon if they
        // provide a null update.

        // TODO: b/515409127 - If the state is only shown after a whisper is hidden, delay sending
        // `stateChanged` until the whisper hides.
        val stateChanged = processTaskState(request.state)
        // TODO: b/514311839 - The event may not always be shown if Headline is showing a
        // privacy-sensitive event, in which case `eventShown` should be false.
        val eventShown = processTaskEvent(request.event)

        return SetAgentTaskResultModel.Outcome(
            wasStateChanged = stateChanged,
            wasEventShown = eventShown,
        )
    }

    private fun processTaskEvent(event: AgentTaskEventModel?): Boolean {
        if (event == null) return false
        whisperSceneRepository.text = event.text
        whisperSceneRepository.background = event.background
        whisperSceneRepository.startIcon = event.startIcon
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

    private fun processTaskState(state: AgentTaskStateModel?): Boolean {
        if (state == null) return false
        iconSceneRepository.icon = state.icon
        iconSceneRepository.clickIntent = state.clickAction
        iconSceneRepository.isShowingDefaultState = false
        transitionToIconIfNoWhisper()
        return true
    }

    private fun setIconToDefaultState() {
        val currentDefaultState =
            defaultState
                ?: throw IllegalStateException(
                    "#setIconToDefaultState invoked when default state is null"
                )

        iconSceneRepository.icon = currentDefaultState.icon
        iconSceneRepository.clickIntent = currentDefaultState.clickAction
        iconSceneRepository.isShowingDefaultState = true
        transitionToIconIfNoWhisper()
    }

    private fun transitionToIconIfNoWhisper() {
        if (whisperTimeoutJob == null) {
            launchTransitionToScene(AgentIconStl.Scenes.Icon)
        }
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
        clearTaskWhisper()

        if (defaultState != null) {
            setIconToDefaultState()
        } else {
            iconSceneRepository.icon = null
            iconSceneRepository.clickIntent = null
            launchTransitionToScene(AgentIconStl.Scenes.Gone)
        }
    }

    private fun clearTaskWhisper() {
        whisperSceneRepository.text = null
        whisperSceneRepository.background = null
        whisperSceneRepository.startIcon = null
        whisperSceneRepository.clickIntent = null
        whisperTimeoutJob?.cancel()
        whisperTimeoutJob = null
    }
}
