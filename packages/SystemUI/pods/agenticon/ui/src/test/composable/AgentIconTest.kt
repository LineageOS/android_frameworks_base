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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.agentIconUiStateInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIcon
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeIconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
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
        kosmos.iconSceneInteractor = kosmos.fakeIconSceneInteractor
        kosmos.fakeIconSceneInteractor.icon = kosmos.defaultAgentIcon
        // Start test with clean state (no surfaces registered)
        kosmos.agentIconUiStateInteractor.unregisterSurface(AgentIconLocation.TEST)
    }

    @Test
    fun content_registersAndUnregistersStatusBarSurface() = kosmos.runTest {
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)

        composeTestRule.setContent {
            AgentIconImpl(
                    imageLoader = imageLoader,
                    uiBackgroundCoroutineContext = backgroundCoroutineContext,
                )
                .Content(
                    viewModel = kosmos.agentIconViewModel,
                    location = AgentIconLocation.STATUS_BAR,
                    iconColor = Color.Black,
                    insetStart = 0.dp,
                    onAgentIconWidthChangedForStatusBar = {},
                    onAgentIconBoundsChangedForExternalApp = {},
                    modifier = Modifier.fillMaxSize(),
                )
        }
        composeTestRule.waitForIdle()

        assertThat(agentIconUiStateInteractor.availableUi.value)
            .isEqualTo(AvailableUi.SHORT_WHISPER)
    }

    @Test
    fun content_inAlwaysComposedScene_unregistersWhenLifecycleBelowStarted() = kosmos.runTest {
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)

        val lifecycleOwner = composeTestRule.runOnUiThread {
            object : LifecycleOwner {
                override val lifecycle =
                    LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = kosmos.agentIconViewModel,
                        location = AgentIconLocation.STATUS_BAR,
                        iconColor = Color.Black,
                        insetStart = 0.dp,
                        onAgentIconWidthChangedForStatusBar = {},
                        onAgentIconBoundsChangedForExternalApp = {},
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }
        composeTestRule.waitForIdle()

        // When lifecycle is CREATED, surface is NOT registered.
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)

        // When lifecycle becomes STARTED / RESUMED, surface registers.
        composeTestRule.runOnUiThread {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        composeTestRule.waitForIdle()
        assertThat(agentIconUiStateInteractor.availableUi.value)
            .isEqualTo(AvailableUi.SHORT_WHISPER)

        // When lifecycle drops back to CREATED, surface unregisters.
        composeTestRule.runOnUiThread {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED
        }
        composeTestRule.waitForIdle()
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)
    }

    @Test
    fun stateIconOnlyContent_registersAndUnregistersShadeSurface() = kosmos.runTest {
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)

        val location = AgentIconLocation.SHADE
        composeTestRule.setContent {
            AgentIconImpl(
                    imageLoader = imageLoader,
                    uiBackgroundCoroutineContext = backgroundCoroutineContext,
                )
                .StateIconOnlyContent(
                    viewModel = kosmos.agentIconViewModel,
                    location = location,
                    iconColor = Color.Black,
                    modifier = Modifier.fillMaxSize(),
                )
        }
        composeTestRule.waitForIdle()

        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(location.supportedUi)
    }

    @Test
    fun whisperScene_swipeStart_transitionsToIconScene() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Test Whisper")
        setAgentIconContent()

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
        setAgentIconContent()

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
        setAgentIconContent(layoutDirection = LayoutDirection.Rtl)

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
        setAgentIconContent(layoutDirection = LayoutDirection.Rtl)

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
    fun iconScene_hasPoliteLiveRegionWithIconContentDescription() = kosmos.runTest {
        fakeIconSceneInteractor.icon = defaultAgentIcon
        setAgentIconContent()

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasLiveRegion(LiveRegionMode.Polite))
            .assert(hasContentDescription(defaultAgentIcon.contentDescription!!))
    }

    @Test
    fun whisperScene_hasPoliteLiveRegionWithWhisperContentDescription() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.contentDescription = "Test Whisper"
        setAgentIconContent()

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasLiveRegion(LiveRegionMode.Polite))
            .assert(hasContentDescription("Test Whisper"))
    }

    @Test
    fun whisperScene_withTextOnly_hasPoliteLiveRegionWithTextContentDescription() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.contentDescription = null
        fakeShortWhisperSceneInteractor.mainContent =
            EventMainContentModel(text = "Test Whisper Text")
        setAgentIconContent()

        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasLiveRegion(LiveRegionMode.Polite))
            .assert(hasContentDescription("Test Whisper Text"))
    }

    @Test
    fun stateIconOnlyContent_setsContentDescriptionFromIconSceneViewModel() = kosmos.runTest {
        kosmos.fakeIconSceneInteractor.icon = kosmos.defaultAgentIcon

        composeTestRule.setContent {
            AgentIconImpl(
                    imageLoader = kosmos.imageLoader,
                    uiBackgroundCoroutineContext = kosmos.backgroundCoroutineContext,
                )
                .StateIconOnlyContent(
                    viewModel = kosmos.agentIconViewModel,
                    location = AgentIconLocation.LOCK_SCREEN,
                    iconColor = Color.Black,
                    modifier = Modifier.fillMaxSize(),
                )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasContentDescription(kosmos.defaultAgentIcon.contentDescription!!))
            .assertExists()
            .assert(hasLiveRegion(LiveRegionMode.Polite))
    }

    private fun setAgentIconContent(
        location: AgentIconLocation = AgentIconLocation.TEST,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(Modifier.size(400.dp, 100.dp)) {
                    AgentIconImpl(
                            imageLoader = kosmos.imageLoader,
                            uiBackgroundCoroutineContext = kosmos.backgroundCoroutineContext,
                        )
                        .Content(
                            viewModel = kosmos.agentIconViewModel,
                            location = location,
                            iconColor = Color.Black,
                            insetStart = 0.dp,
                            onAgentIconWidthChangedForStatusBar = {},
                            onAgentIconBoundsChangedForExternalApp = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                }
            }
        }
    }

    private fun hasLiveRegion(mode: LiveRegionMode) =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, mode)

    private fun hasContentDescription(description: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(description))
}
