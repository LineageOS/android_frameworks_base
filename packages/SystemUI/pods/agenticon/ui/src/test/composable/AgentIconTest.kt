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

import android.graphics.drawable.Icon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModelFactory
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runCurrent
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
class AgentIconTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos = testKosmosNew()

    @Before
    fun setup() {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        kosmos.shortWhisperSceneInteractor = kosmos.fakeShortWhisperSceneInteractor
    }

    @Test
    fun whisperScene_swipeStart_transitionsToIconScene() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")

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
        assertThat(agentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        composeTestRule.onRoot().performTouchInput {
            swipeWithVelocity(
                start = Offset(300f, 50f),
                end = Offset(50f, 50f),
                endVelocity = 1000f,
            )
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        runCurrent()

        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperScene_swipeEnd_transitionsToIconScene() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")

        composeTestRule.setContent {
            val viewModel =
                rememberViewModel("AgentIconTest") { agentIconViewModelFactory.create() }
            Box(Modifier.size(400.dp, 100.dp)) {
                AgentIconImpl(uiBackgroundCoroutineContext = backgroundCoroutineContext)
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
        assertThat(agentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        composeTestRule.onRoot().performTouchInput {
            swipeWithVelocity(
                start = Offset(50f, 50f),
                end = Offset(300f, 50f),
                endVelocity = 1000f,
            )
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        runCurrent()

        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperScene_swipeStartInRtl_transitionsToIconScene() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()
        assertThat(agentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        composeTestRule.onRoot().performTouchInput {
            swipeWithVelocity(
                start = Offset(50f, 50f),
                end = Offset(300f, 50f),
                endVelocity = 1000f,
            )
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        runCurrent()

        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun whisperScene_swipeEndInRtl_transitionsToIconScene() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val viewModel =
                    rememberViewModel("AgentIconTest") { agentIconViewModelFactory.create() }
                Box(Modifier.size(400.dp, 100.dp)) {
                    AgentIconImpl(uiBackgroundCoroutineContext = backgroundCoroutineContext)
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
        }

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }

        composeTestRule.waitForIdle()
        assertThat(agentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        composeTestRule.onRoot().performTouchInput {
            swipeWithVelocity(
                start = Offset(300f, 50f),
                end = Offset(50f, 50f),
                endVelocity = 1000f,
            )
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        runCurrent()

        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
    }
}
