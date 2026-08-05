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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.isElement
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIconState
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.clock.ClockModernization
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.integration.FoldBehavior
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.simulateFold
import com.android.systemui.integration.simulateUnfold
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSplitShade
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(StatusBarAgentIcon.FLAG_NAME, ClockModernization.FLAG_NAME)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@SystemUiIntegrationTest
@OptIn(ExperimentalCoroutinesApi::class)
class AgentIconFoldableTest : AgentIconTestBase() {

    @Test
    fun taskWhisper_inSplitShade_isNotVisible() = kosmos.runTest {
        enableSplitShade()
        setupAgentIconOnScenes(initialScene = Scenes.Shade)

        // Verify default agent icon is present in the Shade header.
        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )

        // Inject a Task Whisper.
        val taskWhisper =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        setAgentTask(event = taskWhisper, async = true)

        // Verify that the Task Whisper is not visible in the Split Shade header,
        // and the default Agent Icon continues to be displayed.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertDoesNotExist()

        assertAtLeastOneNodeIsDisplayed(
            requireNotNull(defaultAgentIconState.icon.contentDescription)
        )
    }

    @Test
    fun taskWhisper_foldToUnfold_remainsVisible() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)

        // Inject a Task Whisper.
        val taskWhisper =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        setAgentTask(event = taskWhisper, async = true)

        // Assert the Task Whisper is visible.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Perform unfolding.
        simulateUnfold(composeTestRule)
        runCurrentAndIdle()

        // Assert the Task Whisper remains visible after unfolding.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()
    }

    @Test
    fun taskWhisper_unfoldToFold_remainsVisible() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)
        simulateUnfold(composeTestRule)
        runCurrentAndIdle()

        // Inject a Task Whisper.
        val taskWhisper =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        setAgentTask(event = taskWhisper, async = true)

        // Assert the Task Whisper is visible.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Perform folding.
        simulateFold(composeTestRule, FoldBehavior.ALWAYS)
        runCurrentAndIdle()

        // Assert the Task Whisper remains visible after folding.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()
    }

    @Test
    fun screenWhisper_foldToUnfold_remainsVisible() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)

        // Inject a Screen Whisper (contextual event).
        val screenWhisper =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.publishContextualEvent(screenWhisper) }
        }
        runCurrentAndIdle()

        // Assert the Screen Whisper is visible.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Perform unfolding.
        simulateUnfold(composeTestRule)
        runCurrentAndIdle()

        // Assert the Screen Whisper remains visible after unfolding.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()
    }

    @Test
    fun screenWhisper_unfoldToFold_remainsVisible() = kosmos.runTest {
        setupAgentIconOnScenes(initialScene = Scenes.Gone)
        simulateUnfold(composeTestRule)
        runCurrentAndIdle()

        // Inject a Screen Whisper (contextual event).
        val screenWhisper =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = WHISPER_TEXT),
                contentDescription = WHISPER_DESCRIPTION,
            )
        composeTestRule.runOnUiThread {
            backgroundScope.launch { agentIconInteractor.publishContextualEvent(screenWhisper) }
        }
        runCurrentAndIdle()

        // Assert the Screen Whisper is visible.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()

        // Perform folding.
        simulateFold(composeTestRule, FoldBehavior.ALWAYS)
        runCurrentAndIdle()

        // Assert the Screen Whisper remains visible after folding.
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).assertIsDisplayed()
    }
}
