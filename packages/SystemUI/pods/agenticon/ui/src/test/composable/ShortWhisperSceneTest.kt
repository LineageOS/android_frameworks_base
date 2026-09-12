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
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.isElement
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runTest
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
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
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

        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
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
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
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
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
            assertHasClickAction()
            assertHasNoLongClickAction()

            performClick()
        }

        assertThat(callback.called).isTrue()
        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperNotClickableLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val attributionCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = null
        fakeShortWhisperSceneInteractor.attributionCallback = attributionCallback

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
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
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
            assertHasNoClickAction()
            assertHasLongClickAction()

            performTouchInput { longClick() }
        }

        assertThat(attributionCallback.called).isTrue()
        assertThat(fakeShortWhisperSceneInteractor.loggedLongPresses).isEqualTo(1)
    }

    @Test
    fun whisperClickableAndLongPressable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val clickCallback = TestableCallback()
        val attributionCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback(clickCallback)
        fakeShortWhisperSceneInteractor.attributionCallback = attributionCallback

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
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
        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
            assertHasClickAction()
            assertHasLongClickAction()

            // Perform longClick first, since clicking will dismiss the whisper
            performTouchInput { longClick() }
            assertThat(attributionCallback.called).isTrue()
            assertThat(clickCallback.called).isFalse()

            performClick()
        }

        assertThat(clickCallback.called).isTrue()
        assertThat(fakeShortWhisperSceneInteractor.loggedClicks).isEqualTo(1)
        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperContentDescription_setsFromViewModel() = kosmos.runTest {
        val expectedContentDescription = "Expected whisper description"
        fakeShortWhisperSceneInteractor.contentDescription = expectedContentDescription

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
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

        composeTestRule
            .onNode(isElement(AgentIconStl.Elements.ShortWhisper))
            .assertContentDescriptionEquals(expectedContentDescription)
    }

    @Test
    fun calculateMaxTrailingIcons_1leading_hasText() {
        // leading(20dp) + gap(8dp) + text(min=0dp) + gap(8dp) + 2 trailing(42dp) = 78dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 78.dp, leadingIconCount = 1, hasText = true)
        assertThat(count).isEqualTo(2)
    }

    @Test
    fun calculateMaxTrailingIcons_2leading_hasText() {
        // 2 leading(42dp) + gap(8dp) + text(min=0dp) + gap(8dp) + trailing(20dp) = 78dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 78.dp, leadingIconCount = 2, hasText = true)
        assertThat(count).isEqualTo(1)
    }

    @Test
    fun calculateMaxTrailingIcons_1leading_noText() {
        // leading(20dp) + gap(8dp) + 3 trailing(20+2+20+2+20dp) = 92dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 92.dp, leadingIconCount = 1, hasText = false)
        assertThat(count).isEqualTo(3)
    }

    @Test
    fun calculateMaxTrailingIcons_2leading_noText() {
        // 2 leading(42dp) + gap(8dp) + trailing(20dp) = 70dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 70.dp, leadingIconCount = 2, hasText = false)
        assertThat(count).isEqualTo(1)
    }

    @Test
    fun calculateMaxTrailingIcons_noLeading_hasText() {
        // text(min=0dp) + gap(8dp) + 3 trailing(64dp) = 72dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 72.dp, leadingIconCount = 0, hasText = true)
        assertThat(count).isEqualTo(3)
    }

    @Test
    fun calculateMaxTrailingIcons_noLeading_noText() {
        // trailing 2 icons = 42dp
        val count =
            calculateMaxTrailingIcons(availableWidth = 42.dp, leadingIconCount = 0, hasText = false)
        assertThat(count).isEqualTo(2)
    }

    @Test
    fun whisperDismissable() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        fakeShortWhisperSceneInteractor.clickAction = null
        fakeShortWhisperSceneInteractor.attributionCallback = null

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()

        val dismissNode =
            composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        dismissNode.assertExists()

        dismissNode.performSemanticsAction(SemanticsActions.Dismiss)

        composeTestRule.waitForIdle()

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperClickableAndDismissable_dismissHidesWhisper() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val clickCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback(clickCallback)
        fakeShortWhisperSceneInteractor.attributionCallback = null

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
            assertExists()
            assertHasClickAction()
            assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))

            performSemanticsAction(SemanticsActions.Dismiss)
        }

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperClickableAndDismissable_clickHidesWhisper() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        val clickCallback = TestableCallback()
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback(clickCallback)
        fakeShortWhisperSceneInteractor.attributionCallback = null

        composeTestRule.setContent {
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.TEST,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }

        composeTestRule.runOnUiThread {
            fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNode(isElement(AgentIconStl.Elements.ShortWhisper)).run {
            assertExists()
            assertHasClickAction()
            assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))

            performClick()
        }

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(clickCallback.called).isTrue()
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
