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
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiDispatcher
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.domain.interactor.enableAgentIconSetting
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@SystemUiIntegrationTest
@OptIn(ExperimentalCoroutinesApi::class)
class AgentIconJourneyTest : IntegrationTestBase() {
    @Test
    fun updateAgentIcon() = kosmos.runTest {
        setAgentIconSupported(true)
        agentIconUiDispatcher = Dispatchers.Main
        composeTestRule.runOnUiThread { enableAgentIconSetting() }
        runCurrent()

        composeTestRule.runOnUiThread {
            agentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        }
        runCurrentAndIdle()

        composeTestRule.setContent {
            agentIconComposer.Content(
                viewModel = agentIconViewModel,
                iconColor = Color.Black,
                insetStart = 0.dp,
                onAgentIconWidthChangedForStatusBar = {},
                onAgentIconBoundsChangedForExternalApp = {},
                modifier = Modifier.padding(start = 36.dp, top = 16.dp),
            )
        }
        composeTestRule.waitForIdle()

        // Verify default icon is shown.
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()

        // Prepare task update with event (whisper) and new state icon.
        val newIcon =
            UntrustedIconModel(
                Icon.createWithResource(FAKE_PACKAGE_NAME, android.R.drawable.ic_menu_delete),
                NEW_STATE_ICON_DESCRIPTION,
                FAKE_PACKAGE_NAME,
            )
        val newTaskState =
            AgentTaskStateModel(icon = newIcon, clickAction = null, shouldLoopAnimation = false)
        val newTaskEvent =
            AgentTaskEventModel(
                mainContent =
                    EventMainContentModel(
                        text = WHISPER_TEXT,
                        leadingIcons = listOf(newIcon),
                        trailingIcons = emptyList(),
                    ),
                background = null,
                clickAction = null,
                contentDescription = WHISPER_DESCRIPTION,
            )
        val update = AgentTaskUpdateModel(state = newTaskState, event = newTaskEvent)

        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.setAgentTask(update) }
        }
        composeTestRule.waitForIdle()

        // Verify whisper is shown.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // Fast-forward virtual clock past the whisper duration.
        composeTestRule.runOnUiThread {
            testScope.testScheduler.advanceTimeBy(
                (AgentIconConfig.Whisper.Task.defaultDuration + 1.seconds).inWholeMilliseconds
            )
        }
        runCurrentAndIdle()

        // Verify new state icon is shown and whisper is gone.
        composeTestRule.onNodeWithContentDescription(NEW_STATE_ICON_DESCRIPTION).assertIsDisplayed()
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()
    }

    companion object {
        private const val FAKE_PACKAGE_NAME = "android"
        private const val NEW_STATE_ICON_DESCRIPTION = "New State Icon"
        private const val WHISPER_TEXT = "Whisper Text"
        private const val WHISPER_DESCRIPTION = "Whisper Description"
    }
}
