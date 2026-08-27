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

import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.createPendingIntent
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.scene.shared.model.Scenes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(StatusBarAgentIcon.FLAG_NAME)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@SystemUiIntegrationTest
@OptIn(ExperimentalCoroutinesApi::class)
class AgentIconJourneyTest : AgentIconTestBase() {

    @Test
    fun stateTransition_idleToWorking() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Verify default idle icon is shown.
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()

        // Inject active/working state update (state only, without whisper).
        val customTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = null,
                shouldLoopAnimation = false,
            )
        setAgentTask(state = customTaskState, async = true)

        // Verify the working state icon is displayed and default icon is gone.
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertDoesNotExist()
    }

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

        // Prepare task update with event (whisper) and new state icon.
        val customTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = null,
                shouldLoopAnimation = false,
            )
        val customTaskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                background = null,
                clickAction = null,
                contentDescription = WHISPER_DESCRIPTION,
            )

        setAgentTask(state = customTaskState, event = customTaskEvent, async = true)

        // Verify whisper is displayed.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // Fast-forward virtual clock past the whisper duration.
        advanceTestTime(AgentIconConfig.Whisper.Task.defaultDuration + 1.seconds)

        // Verify whisper is gone and the new state icon is displayed.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertIsDisplayed()
    }

    @Test
    fun clearAgentTask_revertsToDefaultIcon() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Set active task with custom icon.
        val customTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = null,
                shouldLoopAnimation = false,
            )
        setAgentTask(state = customTaskState, async = true)
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertIsDisplayed()

        // Clear agent task.
        clearAgentTask()

        // Verify custom icon is gone and default icon is restored.
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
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

        val customTaskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                background = null,
                clickAction = null,
                contentDescription = WHISPER_DESCRIPTION,
            )

        // Dispatch whisper task asynchronously.
        setAgentTask(event = customTaskEvent, async = true)

        // Verify whisper text is actively displayed on screen.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // Clear the task while the whisper is still displayed mid-flight.
        clearAgentTask()

        // Verify whisper and custom state icon are immediately cleared, restoring default icon.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()
    }

    @Test
    fun taskWhisper_tapTriggersIntent() = kosmos.runTest {
        setupAgentIconComposer()
        val pendingIntent = createPendingIntent(context)

        // Send task whisper with click action PendingIntent.
        val customTaskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                background = null,
                clickAction = EventClickAction.PendingIntent(pendingIntent),
                contentDescription = WHISPER_DESCRIPTION,
            )
        setAgentTask(event = customTaskEvent, async = true)

        // Verify whisper is displayed.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // Tap the whisper.
        composeTestRule.onNodeWithText(WHISPER_TEXT).performTouchInput { click() }
        runCurrentAndIdle()

        // Verify that the PendingIntent was triggered via ActivityStarter.
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(pendingIntent), anyOrNull<Intent>())
    }

    @Test
    fun agentIcon_tapTriggersIntent() = kosmos.runTest {
        setupAgentIconComposer()
        val pendingIntent = createPendingIntent(context)

        // Send task state with icon and click action PendingIntent.
        val customTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = pendingIntent,
                shouldLoopAnimation = false,
            )
        setAgentTask(state = customTaskState, async = true)

        // Verify the icon is displayed.
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .assertIsDisplayed()

        // Tap the agent icon.
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
            .performTouchInput { click() }
        runCurrentAndIdle()

        // Verify that the PendingIntent was triggered via ActivityStarter.
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(pendingIntent), anyOrNull<Intent>())
    }

    @Test
    fun screenWhisper_30sPersistence() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        val screenWhisperDefaultDuration = AgentIconConfig.Whisper.Contextual.defaultDuration

        // Verify default icon is shown.
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()

        // Publish internal Contextual / Screen whisper.
        val screenWhisper =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = SCREEN_WHISPER_TEXT),
                contentDescription = SCREEN_WHISPER_DESCRIPTION,
            )
        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.publishContextualEvent(screenWhisper) }
        }
        runCurrentAndIdle()

        // Verify whisper is visible initially.
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertIsDisplayed()

        // Checkpoint 1 (10s): verify whisper still persists.
        val checkpoint1 = 10.seconds
        advanceTestTime(checkpoint1)
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertIsDisplayed()

        // Checkpoint 2 (2s before default duration): verify boundary check.
        val checkpoint2 = screenWhisperDefaultDuration - 2.seconds
        advanceTestTime(checkpoint2 - checkpoint1)
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertIsDisplayed()

        // Checkpoint 3 (1s after default duration): verify whisper is dismissed.
        val checkpoint3 = screenWhisperDefaultDuration + 1.seconds
        advanceTestTime(checkpoint3 - checkpoint2)

        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()
    }

    @Test
    fun screenWhisper_horizontalSwipeDismiss() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // Publish internal Contextual / Screen whisper.
        val screenWhisper =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = SCREEN_WHISPER_TEXT),
                contentDescription = SCREEN_WHISPER_DESCRIPTION,
            )
        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.publishContextualEvent(screenWhisper) }
        }
        runCurrentAndIdle()

        // Verify whisper is displayed.
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertIsDisplayed()

        // Perform a horizontal swipe to dismiss the whisper immediately.
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).performTouchInput { swipeLeft() }
        runCurrentAndIdle()

        // Verify whisper is immediately dismissed and default icon is restored.
        composeTestRule.onNodeWithText(SCREEN_WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                requireNotNull(defaultAgentIconState.icon.contentDescription)
            )
            .assertIsDisplayed()
    }

    @Test
    fun concurrentUpdate_stateUpdateDuringActiveWhisper() = kosmos.runTest {
        setupAgentIconComposer()
        composeTestRule.waitForIdle()

        // 1. Inject an initial task whisper.
        val initialWhisper =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        setAgentTask(event = initialWhisper, async = true)

        // Verify whisper is visible on screen.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // 2. Advance the virtual clock partially (2 seconds into whisper).
        val checkpoint1 = 2.seconds
        advanceTestTime(checkpoint1)

        // 3. Inject a second update containing a new state icon while whisper is active.
        val customTaskState =
            AgentTaskStateModel(
                icon = customStateIcon,
                clickAction = null,
                shouldLoopAnimation = false,
            )
        setAgentTask(state = customTaskState, async = true)

        // 4. Assert that the initial whisper is still visible and uninterrupted.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertIsDisplayed()

        // 5. Advance the virtual clock past the remaining whisper duration.
        val checkpoint2 = AgentIconConfig.Whisper.Task.defaultDuration + 1.seconds
        advanceTestTime(checkpoint2 - checkpoint1)

        // 6. Assert the whisper collapses and the new state icon is shown.
        composeTestRule.onNodeWithText(WHISPER_TEXT).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(requireNotNull(customStateIcon.contentDescription))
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
