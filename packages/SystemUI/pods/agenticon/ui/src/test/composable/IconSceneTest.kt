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

import android.graphics.drawable.AnimationDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.isElement
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIcon
import com.android.systemui.agenticon.domain.interactor.fakeIconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.agenticon.shared.createPendingIntent
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.viewmodel.agentIconViewModel
import com.android.systemui.graphics.FakeImageLoader
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class IconSceneTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos = testKosmosNew()

    @Test
    fun icon_noClickIntent_notClickable() = kosmos.runTest {
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.clickIntent = null

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()
        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        composeTestRule.onNode(isElement(AgentIconStl.Elements.Icon)).run {
            assertHasNoClickAction()
        }
    }

    @Test
    fun icon_withClickIntent_isClickable() = kosmos.runTest {
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.clickIntent = createPendingIntent(context)

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()
        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        composeTestRule.onNode(isElement(AgentIconStl.Elements.Icon)).run { assertHasClickAction() }
    }

    @Test
    fun icon_staticIcon_onIconAnimatedCalledImmediately() = kosmos.runTest {
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = false

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = imageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // For static icon, it is called immediately.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_animationDrawable_shouldLoopAnimationFalse_onIconAnimatedCalledAfterAnimationFinished() =
        kosmos.runTest {
            val animationDrawable =
                AnimationDrawable().apply {
                    addFrame(android.graphics.Color.RED.toDrawable(), 500)
                    addFrame(android.graphics.Color.BLUE.toDrawable(), 500)
                    isOneShot = true
                }
            val fakeAnimatableImageLoader = FakeImageLoader(animationDrawable)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = false

            composeTestRule.setContent {
                Box(Modifier.size(100.dp, 100.dp)) {
                    AgentIconImpl(
                            imageLoader = fakeAnimatableImageLoader,
                            uiBackgroundCoroutineContext = backgroundCoroutineContext,
                        )
                        .Content(
                            viewModel = agentIconViewModel,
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
                agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
            }
            composeTestRule.waitForIdle()

            // Initially, animation is running, so it shouldn't be completed yet.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance midway through animation (500 ms) - still not completed.
            composeTestRule.mainClock.advanceTimeBy(500)
            composeTestRule.waitForIdle()
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance past animation duration (500 + 501ms > 1000ms) - completed.
            composeTestRule.mainClock.advanceTimeBy(501)
            composeTestRule.waitForIdle()
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        }

    @Test
    fun icon_animatedIcon_hasAnimatedOnce_doesNotAnimateAgain() = kosmos.runTest {
        val fakeAnimatableImageLoader = FakeImageLoader(AnimationDrawable())
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon) // Already animated once.

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // It should remain true.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_hasAnimatedOnce_startsAndStopsImmediately() = kosmos.runTest {
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon)

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        assertThat(testDrawable.startCalled).isTrue()
        assertThat(testDrawable.stopCalled).isTrue()
    }

    @Test
    fun icon_animationDrawable_hasAnimatedOnce_selectsLastFrame() = kosmos.runTest {
        val animationDrawable =
            AnimationDrawable().apply {
                addFrame(android.graphics.Color.RED.toDrawable(), 100)
                addFrame(android.graphics.Color.BLUE.toDrawable(), 100)
                isOneShot = true
            }
        val fakeAnimatableImageLoader = FakeImageLoader(animationDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon)

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        assertThat(animationDrawable.currentIndex).isEqualTo(1)
    }

    @Test
    fun icon_loopingIcon_onIconAnimatedCalledAfterLoopingDurationFinished() = kosmos.runTest {
        val animationDrawable =
            AnimationDrawable().apply {
                addFrame(android.graphics.Color.RED.toDrawable(), 500)
                addFrame(android.graphics.Color.BLUE.toDrawable(), 500)
            }
        val fakeAnimatableImageLoader = FakeImageLoader(animationDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // Initially, animation is running, so it shouldn't be completed yet.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past single loop duration (4_000 ms), looping icon should still be animating.
        composeTestRule.mainClock.advanceTimeBy(4_000)
        composeTestRule.waitForIdle()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60_000 ms).
        composeTestRule.mainClock.advanceTimeBy(60_000 - 4_000 + 1)
        composeTestRule.waitForIdle()

        // Now it should be completed.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_loopingIcon_hasAnimatedOnce_stillAnimates() = kosmos.runTest {
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon)

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // When looping is true, starting again does not immediately stop/jump to last frame.
        assertThat(testDrawable.startCalled).isTrue()
        assertThat(testDrawable.stopCalled).isFalse()
    }

    @Test
    fun icon_animatedVectorDrawable_shouldLoopAnimationFalse_onIconAnimatedCalledAfterAnimationFinished() =
        kosmos.runTest {
            val fakeAvd = FakeAnimatedVectorDrawable(fakeTotalDuration = 2000L)
            val fakeAvdImageLoader = FakeImageLoader(fakeAvd)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = false

            composeTestRule.setContent {
                Box(Modifier.size(100.dp, 100.dp)) {
                    AgentIconImpl(
                            imageLoader = fakeAvdImageLoader,
                            uiBackgroundCoroutineContext = backgroundCoroutineContext,
                        )
                        .Content(
                            viewModel = agentIconViewModel,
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
                agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
            }
            composeTestRule.waitForIdle()

            // Initially not completed.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // The icon is only marked as having animated once after the minimum animation
            // duration for icons, which is 3s, irrespective of this icon having an animation
            // duration of 2s.
            composeTestRule.mainClock.advanceTimeBy(
                AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds + 1
            )
            composeTestRule.waitForIdle()

            // Completed after animation end.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        }

    @Test
    fun icon_animatedVectorDrawable_looping_continuesAnimatingPastCycleDuration() = kosmos.runTest {
        val fakeAvd = FakeAnimatedVectorDrawable(fakeTotalDuration = 4000L)
        val fakeAvdImageLoader = FakeImageLoader(fakeAvd)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAvdImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // Advance past single loop duration (4000ms).
        composeTestRule.mainClock.advanceTimeBy(4_000)
        composeTestRule.waitForIdle()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60s).
        composeTestRule.mainClock.advanceTimeBy(60_000 - 4_000 + 1)
        composeTestRule.waitForIdle()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_animatable_shouldLoopAnimationFalse_onIconAnimatedCalledAfterAnimationFinished() =
        kosmos.runTest {
            val testDrawable = TestAnimatableDrawable()
            val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = false

            composeTestRule.setContent {
                Box(Modifier.size(100.dp, 100.dp)) {
                    AgentIconImpl(
                            imageLoader = fakeAnimatableImageLoader,
                            uiBackgroundCoroutineContext = backgroundCoroutineContext,
                        )
                        .Content(
                            viewModel = agentIconViewModel,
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
                agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
            }
            composeTestRule.waitForIdle()

            // Initially not completed.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance midway through animation (1500 ms) - still not completed.
            composeTestRule.mainClock.advanceTimeBy(1_500)
            composeTestRule.waitForIdle()
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance past animation duration (1500 + 2000ms > 3000 ms) - completed.
            composeTestRule.mainClock.advanceTimeBy(
                AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds - 1_000
            )
            composeTestRule.waitForIdle()
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        }

    @Test
    fun icon_animatable_looping_continuesAnimatingPastCycleDuration() = kosmos.runTest {
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true

        composeTestRule.setContent {
            Box(Modifier.size(100.dp, 100.dp)) {
                AgentIconImpl(
                        imageLoader = fakeAnimatableImageLoader,
                        uiBackgroundCoroutineContext = backgroundCoroutineContext,
                    )
                    .Content(
                        viewModel = agentIconViewModel,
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
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()

        // Advance past single loop duration (4000ms).
        composeTestRule.mainClock.advanceTimeBy(4_000)
        composeTestRule.waitForIdle()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60s).
        composeTestRule.mainClock.advanceTimeBy(60_000 - 4_000 + 1)
        composeTestRule.waitForIdle()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }
}
