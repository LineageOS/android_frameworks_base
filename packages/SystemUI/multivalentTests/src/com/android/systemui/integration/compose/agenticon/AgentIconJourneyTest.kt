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
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.shared.model.Scenes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(StatusBarAgentIcon.FLAG_NAME)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@SystemUiIntegrationTest
@OptIn(ExperimentalCoroutinesApi::class)
class AgentIconJourneyTest : AgentIconTestBase() {
    private val newTaskEvent =
        AgentTaskEventModel(
            mainContent =
                EventMainContentModel(
                    text = WHISPER_TEXT,
                    leadingIcons = listOf(customStateIcon),
                    trailingIcons = emptyList(),
                ),
            background = null,
            clickAction = null,
            contentDescription = WHISPER_DESCRIPTION,
        )

    @Test
    fun updateAgentIcon() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Verify default icon is shown.
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()

        setAgentTask(event = newTaskEvent, async = true)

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
        composeTestRule
            .onNodeWithContentDescription(NEW_STATE_ICON_CONTENT_DESCRIPTION)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()

        cleanupComposeContent()
    }

    @Test
    fun clearAgentTask_revertsToDefaultIcon() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Set active task with custom icon.
        setAgentTask()
        composeTestRule
            .onNodeWithContentDescription(NEW_STATE_ICON_CONTENT_DESCRIPTION)
            .assertIsDisplayed()

        // Clear agent task.
        clearAgentTask()

        // Verify custom icon is gone and default icon is restored.
        composeTestRule
            .onNodeWithContentDescription(NEW_STATE_ICON_CONTENT_DESCRIPTION)
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()
    }

    @Test
    fun clearAgentTask_whileWhisperActive_clearsWhisperAndIcon() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Dispatch whisper task asynchronously.
        setAgentTask(event = newTaskEvent, async = true)

        // Verify whisper text is actively displayed on screen.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // Clear the task while the whisper is still displayed mid-flight.
        clearAgentTask()

        // Verify whisper and custom state icon are immediately cleared, restoring default icon.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(NEW_STATE_ICON_CONTENT_DESCRIPTION)
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()
    }

    private fun Kosmos.setupAgentIconComposer() {
        setupAgentIconContent(initialScene = Scenes.Gone) {
            agentIconComposer.Content(
                viewModel = agentIconViewModel,
                iconColor = Color.Black,
                insetStart = 0.dp,
                onAgentIconWidthChangedForStatusBar = {},
                onAgentIconBoundsChangedForExternalApp = {},
                modifier = Modifier.padding(start = 36.dp, top = 16.dp),
            )
        }
    }
}
