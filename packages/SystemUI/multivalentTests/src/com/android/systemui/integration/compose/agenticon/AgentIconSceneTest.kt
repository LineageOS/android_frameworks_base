/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.integration.compose.agenticon

import android.graphics.drawable.Icon
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiDispatcher
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.initialSceneKey
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.sceneContainerSetup
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
@SystemUiIntegrationTest
class AgentIconSceneTest : IntegrationTestBase() {

    @Before
    fun setup() {
        kosmos.setAgentIconSupported(true)
        // Set device to LOCKED to prevent automatic transition to Gone scene.
        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
    }

    @Test
    fun agentIcon_visibleInLockScreenStatusBar() = kosmos.runTest {
        agentIconUiDispatcher = Dispatchers.Main
        initialSceneKey = Scenes.Lockscreen

        composeTestRule.runOnUiThread { enableAgentIconSetting() }
        runCurrent()

        composeTestRule.runOnUiThread {
            agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        }
        runCurrentAndIdle()
        composeTestRule.setContent { sceneContainerSetup.Content(Modifier) }
        composeTestRule.waitForIdle()

        // Verify we are on the Lockscreen scene.
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Lockscreen)

        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )

        val newIcon =
            UntrustedIconModel(
                Icon.createWithResource(FAKE_PACKAGE_NAME, android.R.drawable.ic_menu_delete),
                NEW_STATE_ICON_CONTENT_DESCRIPTION,
                FAKE_PACKAGE_NAME,
            )
        val newTaskState =
            AgentTaskStateModel(icon = newIcon, clickAction = null, shouldLoopAnimation = false)
        val update = AgentTaskUpdateModel(state = newTaskState, event = null)

        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.setAgentTask(update) }
        }
        runCurrentAndIdle()
        // Verify icon is shown in the Lockscreen status bar.
        assertAtLeastOneNodeIsDisplayed(NEW_STATE_ICON_CONTENT_DESCRIPTION)
    }

    private companion object {
        const val FAKE_PACKAGE_NAME = "android"
        const val NEW_STATE_ICON_CONTENT_DESCRIPTION = "New State Icon"
    }
}
