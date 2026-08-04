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

package com.android.systemui.agenticon.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.model.TestTags.ShortWhisperContent
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModelFactory
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runTest
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShortWhisperSceneTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos = testKosmosNew()

    @Before
    fun setup() {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        kosmos.shortWhisperSceneInteractor = kosmos.fakeShortWhisperSceneInteractor
    }

    @Test
    fun whisperNotClickableOrLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        fakeShortWhisperSceneInteractor.clickAction = null
        fakeShortWhisperSceneInteractor.attributionCallback = null

        composeTestRule.setContent {
            val viewModel =
                rememberViewModel("AgentIconTest") { kosmos.agentIconViewModelFactory.create() }
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = viewModel,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ShortWhisperContent).run {
            assertHasNoClickAction()
            assertHasNoLongClickAction()
        }
    }

    @Test
    fun whisperClickableNotLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val callback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback(callback)
        fakeShortWhisperSceneInteractor.attributionCallback = null

        composeTestRule.setContent {
            val viewModel =
                rememberViewModel("AgentIconTest") { kosmos.agentIconViewModelFactory.create() }
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = viewModel,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ShortWhisperContent).run {
            assertHasClickAction()
            assertHasNoLongClickAction()

            performClick()
        }

        assertThat(callback.called).isTrue()
    }

    @Test
    fun whisperNotClickableLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val attributionCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = null
        fakeShortWhisperSceneInteractor.attributionCallback = attributionCallback

        composeTestRule.setContent {
            val viewModel =
                rememberViewModel("AgentIconTest") { kosmos.agentIconViewModelFactory.create() }
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = viewModel,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ShortWhisperContent).run {
            assertHasNoClickAction()
            assertHasLongClickAction()

            performTouchInput { longClick() }
        }

        assertThat(attributionCallback.called).isTrue()
    }

    @Test
    fun whisperClickableAndLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val clickCallback = TestableCallback()
        val attributionCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback(clickCallback)
        fakeShortWhisperSceneInteractor.attributionCallback = attributionCallback

        composeTestRule.setContent {
            val viewModel =
                rememberViewModel("AgentIconTest") { kosmos.agentIconViewModelFactory.create() }
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = viewModel,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ShortWhisperContent).run {
            assertHasClickAction()
            assertHasLongClickAction()

            performClick()
            assertThat(clickCallback.called).isTrue()
            assertThat(attributionCallback.called).isFalse()

            performTouchInput { longClick() }
            assertThat(attributionCallback.called).isTrue()
        }
    }

    private class TestableCallback : () -> Unit {
        var called = false

        override fun invoke() {
            called = true
        }
    }

    private companion object {
        fun SemanticsNodeInteraction.assertHasLongClickAction() =
            assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))

        fun SemanticsNodeInteraction.assertHasNoLongClickAction() =
            assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
    }
}
