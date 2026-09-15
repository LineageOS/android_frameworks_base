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

import android.graphics.drawable.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.SceneKey
import com.android.internal.policy.SystemBarUtils
import com.android.systemui.agenticon.data.repository.setAgentIconClickable
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiDispatcher
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockSource
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.sceneContainerSetup
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.layout.fakeStatusBarContentInsetsProvider
import com.android.systemui.statusbar.layout.statusBarContentInsetsProvider
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StatusBarRoot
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
            userId = 0, // Use 0 as these tests will always run in user 0.
        )

    protected open val newTaskEvent =
        AgentTaskEventModel(
            mainContent =
                EventMainContentModel(text = WHISPER_TEXT, leadingIcons = listOf(customStateIcon)),
            contentDescription = WHISPER_DESCRIPTION,
        )

    @Before
    open fun setup() {
        // Set device to LOCKED to prevent automatic transition to Gone scene.
        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
        kosmos.enableSingleShade()
        // Entering QS scene renders the security footer, which requires a fake SecurityController.
        kosmos.securityController = kosmos.fakeSecurityController

        // Avoid unexpected insets on devices caused by private framework resource ID skew.
        kosmos.statusBarContentInsetsProvider = kosmos.fakeStatusBarContentInsetsProvider
    }

    @After
    open fun tearDown() {
        cleanupComposeContent()
    }

    private fun Kosmos.initAgentIconTest(initialScene: SceneKey) {
        agentIconUiDispatcher = Dispatchers.Main
        initialSceneKey = initialScene

        if (initialScene == Scenes.Lockscreen) {
            fakeKeyguardRepository.setKeyguardShowing(true)
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
        } else {
            // Set Lockscreen unlocked.
            fakeKeyguardRepository.setKeyguardShowing(false)
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(
                    isUnlocked = true,
                    deviceUnlockSource = DeviceUnlockSource.BouncerInput,
                )
        }

        composeTestRule.runOnUiThread {
            setAgentIconSupported(true)
            setAgentIconClickable(true)
            enableAgentIconSetting()
            agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        }
    }

    /** Sets up the standalone AgentIcon composable on screen for journey and lifecycle testing. */
    protected fun Kosmos.setupAgentIconComposer(
        initialScene: SceneKey = Scenes.Gone,
        location: AgentIconLocation = AgentIconLocation.STATUS_BAR,
    ) {
        initAgentIconTest(initialScene)
        setContentWithDisplay {
            agentIconComposer.Content(
                viewModel = agentIconViewModel,
                location = location,
                iconColor = Color.Black,
                insetStart = 0.dp,
                onAgentIconWidthChangedForStatusBar = {},
                onAgentIconBoundsChangedForExternalApp = {},
                modifier = Modifier.padding(start = 36.dp, top = 16.dp),
            )
        }
        runCurrentAndIdle()
    }

    /**
     * Sets up the full SystemUI Scene Container and Home status bar for scene integration testing.
     */
    protected fun Kosmos.setupAgentIconOnScenes(initialScene: SceneKey) {
        initAgentIconTest(initialScene)
        if (initialScene == Scenes.Lockscreen) {
            fakeKeyguardRepository.setKeyguardShowing(true)
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
        } else {
            fakeKeyguardRepository.setKeyguardShowing(false)
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(
                    isUnlocked = true,
                    deviceUnlockSource = DeviceUnlockSource.BouncerInput,
                )
        }
        setContentWithDisplay {
            val context = LocalContext.current
            val statusBarHeight =
                with(LocalDensity.current) { SystemBarUtils.getStatusBarHeight(context).toDp() }
            Column(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxWidth().height(statusBarHeight).background(Color.Black)) {
                    StatusBarRoot(agentIconComposer = agentIconComposer)
                }
                sceneContainerSetup.Content(Modifier.weight(1f))
            }
        }
        runCurrentAndIdle()
    }

    /**
     * Updates the agent task state and optionally dispatches events asynchronously without waiting
     * for whisper timeout.
     */
    protected suspend fun Kosmos.setAgentTask(
        state: AgentTaskStateModel? = null,
        event: AgentTaskEventModel? = null,
        async: Boolean = true,
    ) {
        val update = AgentTaskUpdateModel(state = state, event = event)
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
        const val SCREEN_WHISPER_TEXT = "Screen Whisper Text"
        const val SCREEN_WHISPER_DESCRIPTION = "Screen Whisper Description"
    }
}
