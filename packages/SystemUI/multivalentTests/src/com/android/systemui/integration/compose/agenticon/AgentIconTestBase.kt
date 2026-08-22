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

package com.android.systemui.integration.compose.agenticon

import android.app.PendingIntent
import android.graphics.drawable.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.agenticon.data.repository.setAgentIconClickable
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiDispatcher
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.startAgentIconUiRepositories
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.ui.composable.sceneContainerSetup
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.policy.fakeSecurityController
import com.android.systemui.statusbar.policy.securityController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before

@OptIn(ExperimentalCoroutinesApi::class)
open class AgentIconTestBase : IntegrationTestBase() {

    protected open val customStateIcon =
        UntrustedIconModel(
            Icon.createWithResource(FAKE_PACKAGE_NAME, android.R.drawable.ic_menu_delete),
            NEW_STATE_ICON_CONTENT_DESCRIPTION,
            FAKE_PACKAGE_NAME,
        )

    @Before
    open fun setup() {
        // Set device to LOCKED to prevent automatic transition to Gone scene.
        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
        kosmos.enableSingleShade()
        // Entering QS scene renders the security footer, which requires a fake SecurityController.
        kosmos.securityController = kosmos.fakeSecurityController
    }

    @After
    open fun tearDown() {
        cleanupComposeContent()
    }

    protected fun Kosmos.setupAgentIconContent(
        initialScene: SceneKey,
        content: (@Composable () -> Unit)? = null,
    ) {
        agentIconUiDispatcher = Dispatchers.Main
        initialSceneKey = initialScene

        composeTestRule.runOnUiThread {
            setAgentIconSupported(true)
            setAgentIconClickable(true)
            startAgentIconUiRepositories()
            agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        }
        setContentWithDisplay { content?.invoke() ?: sceneContainerSetup.Content(Modifier) }
        runCurrentAndIdle()
    }

    /**
     * Updates the agent task state and optionally dispatches events asynchronously without waiting
     * for whisper timeout.
     */
    protected suspend fun Kosmos.setAgentTask(
        clickAction: PendingIntent? = null,
        event: AgentTaskEventModel? = null,
        async: Boolean = true,
    ) {
        val newTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = clickAction,
                shouldLoopAnimation = false,
            )
        val update = AgentTaskUpdateModel(state = newTaskState, event = event)
        if (async) {
            composeTestRule.runOnUiThread {
                backgroundScope.launch { agentIconInteractor.setAgentTask(update) }
            }
            runCurrentAndIdle()
        } else {
            agentIconInteractor.setAgentTask(update)
            runCurrentAndIdle()
        }
    }

    /** Clears the active agent task and reverts the icon state to default. */
    protected suspend fun Kosmos.clearAgentTask() {
        agentIconInteractor.setAgentTask(null)
        composeTestRule.runOnUiThread {
            runCurrent()
            testScope.testScheduler.advanceTimeBy(500)
            runCurrent()
        }
        composeTestRule.waitForIdle()
    }

    protected companion object {
        const val FAKE_PACKAGE_NAME = "android"
        const val NEW_STATE_ICON_CONTENT_DESCRIPTION = "New State Icon"
        const val WHISPER_TEXT = "Whisper Text"
        const val WHISPER_DESCRIPTION = "Whisper Description"
    }
}
