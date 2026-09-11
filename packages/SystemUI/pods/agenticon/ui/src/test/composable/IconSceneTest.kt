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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.graphics.imageLoader
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.util.time.timeSource
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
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

        setAgentIconContent()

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

        setAgentIconContent()

        assertThat(agentIconInteractor.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        composeTestRule.onNode(isElement(AgentIconStl.Elements.Icon)).run { assertHasClickAction() }
    }

    @Test
    fun icon_staticIcon_onIconAnimatedCalledImmediately() = kosmos.runTest {
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = false

        setAgentIconContent()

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

            setAgentIconContent(fakeAnimatableImageLoader)

            // Initially, animation is running, so it shouldn't be completed yet.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance midway through animation (500 ms) - still not completed.
            advanceTimeAndWaitForIdle(500)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance past animation duration (500 + 501ms > 1000ms) - completed.
            advanceTimeAndWaitForIdle(501)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        }

    @Test
    fun icon_animatedIcon_hasAnimatedOnce_doesNotAnimateAgain() = kosmos.runTest {
        val fakeAnimatableImageLoader = FakeImageLoader(AnimationDrawable())
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon) // Already animated once.

        setAgentIconContent(fakeAnimatableImageLoader)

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

        setAgentIconContent(fakeAnimatableImageLoader)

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

        setAgentIconContent(fakeAnimatableImageLoader)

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

        setAgentIconContent(fakeAnimatableImageLoader)

        // Initially, animation is running, so it shouldn't be completed yet.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past single loop duration (4_000 ms), looping icon should still be animating.
        advanceTimeAndWaitForIdle(4_000)
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60_000 ms).
        advanceTimeAndWaitForIdle(60_000 - 4_000 + 1)

        // Now it should be completed.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_loopingIcon_hasAnimatedOnce_doesNotAnimateAgain() = kosmos.runTest {
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true
        fakeIconSceneInteractor.onIconAnimated(defaultAgentIcon)

        setAgentIconContent(fakeAnimatableImageLoader)

        // When looping is true and the icon has animated once, it jumps to the last frame.
        assertThat(testDrawable.startCalled).isTrue()
        assertThat(testDrawable.stopCalled).isTrue()
    }

    @Test
    fun icon_loopingIcon_elapsedTimeExceedsMaxDuration_doesNotAnimateAgain() = kosmos.runTest {
        val testTimeSource = TestTimeSource()
        timeSource = testTimeSource
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        val startTime = testTimeSource.markNow()
        testTimeSource += AgentIconConfig.Icon.maxLoopingAnimationDuration + 1.seconds

        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.mockStartTime = startTime
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true

        setAgentIconContent(fakeAnimatableImageLoader, location = AgentIconLocation.TEST)

        assertThat(testDrawable.startCalled).isTrue()
        assertThat(testDrawable.stopCalled).isTrue()
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    fun icon_loopingIcon_elapsedTimeUnderMaxDuration_animatesForRemainingDuration() =
        kosmos.runTest {
            val testTimeSource = TestTimeSource()
            timeSource = testTimeSource
            val testDrawable = TestAnimatableDrawable()
            val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
            val startTime = testTimeSource.markNow()
            val elapsed = 5.seconds
            testTimeSource += elapsed
            val remainingDuration = AgentIconConfig.Icon.maxLoopingAnimationDuration - elapsed

            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.mockStartTime = startTime
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = true

            setAgentIconContent(fakeAnimatableImageLoader, location = AgentIconLocation.TEST)

            // Should still be animating for remaining duration.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()
            assertThat(testDrawable.startCalled).isTrue()
            assertThat(testDrawable.stopCalled).isFalse()

            // Advance past remaining duration.
            advanceTimeAndWaitForIdle(remainingDuration.inWholeMilliseconds + 1)

            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
            assertThat(testDrawable.stopCalled).isTrue()
        }

    /* Regression test for b/555908564 */
    @Test
    fun icon_loopingIcon_afterMaxDuration_openAndCloseShade_doesNotAnimateAgain() = kosmos.runTest {
        val testDrawable = TestAnimatableDrawable()
        val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
        iconSceneInteractor = fakeIconSceneInteractor
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeIconSceneInteractor.shouldPlayAnimation = true
        fakeIconSceneInteractor.shouldLoopAnimation = true

        var isVisible by mutableStateOf(true)
        setAgentIconContent(fakeAnimatableImageLoader, isVisible = { isVisible })

        // Let the loading icon play for max duration on the Status Bar.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()
        assertThat(testDrawable.startCalled).isTrue()
        assertThat(testDrawable.stopCalled).isFalse()

        advanceTimeAndWaitForIdle(
            AgentIconConfig.Icon.maxLoopingAnimationDuration.inWholeMilliseconds + 1
        )
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        assertThat(testDrawable.stopCalled).isTrue()

        // Open Shade: Status Bar icon un-composes completely.
        composeTestRule.runOnUiThread { isVisible = false }
        composeTestRule.waitForIdle()

        // Advancing time while Shade is open does not trigger animation cycles.
        advanceTimeAndWaitForIdle(
            AgentIconConfig.Icon.maxLoopingAnimationDuration.inWholeMilliseconds + 1
        )

        testDrawable.reset()
        assertThat(testDrawable.startCount).isEqualTo(0)

        // Close Shade: Status Bar icon re-composes.
        composeTestRule.runOnUiThread { isVisible = true }
        composeTestRule.waitForIdle()

        // On returning to Status Bar, the icon must not re-animate.
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
        assertThat(testDrawable.stopCalled).isTrue()

        testDrawable.reset()
        advanceTimeAndWaitForIdle(
            AgentIconConfig.Icon.maxLoopingAnimationDuration.inWholeMilliseconds + 1
        )
        assertThat(testDrawable.startCount).isEqualTo(0)
    }

    @Test
    fun icon_loopingIcon_openAndCloseShadeMidAnimation_animatesForRemainingDuration() =
        kosmos.runTest {
            val testTimeSource = TestTimeSource()
            timeSource = testTimeSource
            val testDrawable = TestAnimatableDrawable()
            val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = true

            var isVisible by mutableStateOf(true)
            setAgentIconContent(fakeAnimatableImageLoader, isVisible = { isVisible })

            // Play on Status Bar for 5 seconds.
            val elapsed1 = 5.seconds
            testTimeSource += elapsed1
            advanceTimeAndWaitForIdle(elapsed1.inWholeMilliseconds)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Open Shade mid-animation: Status Bar icon un-composes.
            composeTestRule.runOnUiThread { isVisible = false }
            composeTestRule.waitForIdle()

            // 10 seconds pass while Shade is open.
            val elapsed2 = 10.seconds
            testTimeSource += elapsed2

            testDrawable.reset()
            assertThat(testDrawable.startCount).isEqualTo(0)

            // Close Shade: Status Bar icon re-composes.
            composeTestRule.runOnUiThread { isVisible = true }
            composeTestRule.waitForIdle()

            // Resumes animating on Status Bar for remaining duration (60s - 15s = 45s).
            val remainingDuration =
                AgentIconConfig.Icon.maxLoopingAnimationDuration - (elapsed1 + elapsed2)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()
            assertThat(testDrawable.startCalled).isTrue()
            assertThat(testDrawable.stopCalled).isFalse()

            // Advance past remaining duration: animation completes and stops.
            advanceTimeAndWaitForIdle(remainingDuration.inWholeMilliseconds + 1)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
            assertThat(testDrawable.stopCalled).isTrue()

            testDrawable.reset()
            advanceTimeAndWaitForIdle(
                AgentIconConfig.Icon.maxLoopingAnimationDuration.inWholeMilliseconds + 1
            )
            assertThat(testDrawable.startCount).isEqualTo(0)
        }

    @Test
    fun icon_loopingIcon_openShadeMidAnimation_animationExpiresWhileShadeOpen_doesNotRestartOnClose() =
        kosmos.runTest {
            val testTimeSource = TestTimeSource()
            timeSource = testTimeSource
            val testDrawable = TestAnimatableDrawable()
            val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = true

            var isVisible by mutableStateOf(true)
            setAgentIconContent(fakeAnimatableImageLoader, isVisible = { isVisible })

            // Play on Status Bar for 5 seconds.
            val elapsed1 = 5.seconds
            testTimeSource += elapsed1
            advanceTimeAndWaitForIdle(elapsed1.inWholeMilliseconds)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Open Shade mid-animation: Status Bar icon un-composes.
            composeTestRule.runOnUiThread { isVisible = false }
            composeTestRule.waitForIdle()

            // Advance remaining duration while Shade is open (exceeding 60s total).
            val remainingDuration = AgentIconConfig.Icon.maxLoopingAnimationDuration - elapsed1
            testTimeSource += remainingDuration + 1.milliseconds
            advanceTimeAndWaitForIdle(remainingDuration.inWholeMilliseconds + 1)

            testDrawable.reset()
            assertThat(testDrawable.startCount).isEqualTo(0)

            // Close Shade: Status Bar icon re-composes.
            composeTestRule.runOnUiThread { isVisible = true }
            composeTestRule.waitForIdle()

            // Does not restart animation on Status Bar.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
            assertThat(testDrawable.stopCalled).isTrue()

            testDrawable.reset()
            advanceTimeAndWaitForIdle(
                AgentIconConfig.Icon.maxLoopingAnimationDuration.inWholeMilliseconds + 1
            )
            assertThat(testDrawable.startCount).isEqualTo(0)
        }

    @Test
    fun icon_finiteAnimation_openShadeMidAnimation_animatesRemainingDurationAndDoesNotRestartOnClose() =
        kosmos.runTest {
            val testTimeSource = TestTimeSource()
            timeSource = testTimeSource
            val testDrawable = TestAnimatableDrawable()
            val fakeAnimatableImageLoader = FakeImageLoader(testDrawable)
            iconSceneInteractor = fakeIconSceneInteractor
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeIconSceneInteractor.shouldPlayAnimation = true
            fakeIconSceneInteractor.shouldLoopAnimation = false

            var isVisible by mutableStateOf(true)
            setAgentIconContent(fakeAnimatableImageLoader, isVisible = { isVisible })

            // Animate midway through finite animation (1s of 3s).
            val elapsed1 = 1.seconds
            testTimeSource += elapsed1
            advanceTimeAndWaitForIdle(elapsed1.inWholeMilliseconds)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Open Shade mid-animation: Status Bar icon un-composes.
            composeTestRule.runOnUiThread { isVisible = false }
            composeTestRule.waitForIdle()

            // Advance remaining duration while Shade is open.
            val remainingDuration = AgentIconConfig.Icon.maxSingleLoopAnimationDuration - elapsed1
            testTimeSource += remainingDuration + 1.milliseconds
            advanceTimeAndWaitForIdle(remainingDuration.inWholeMilliseconds + 1)

            testDrawable.reset()
            assertThat(testDrawable.startCount).isEqualTo(0)

            // Close Shade: Status Bar icon re-composes.
            composeTestRule.runOnUiThread { isVisible = true }
            composeTestRule.waitForIdle()

            // Should not re-animate on Status Bar.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
            assertThat(testDrawable.stopCalled).isTrue()

            testDrawable.reset()
            advanceTimeAndWaitForIdle(
                AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds + 1
            )
            assertThat(testDrawable.startCount).isEqualTo(0)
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

            setAgentIconContent(fakeAvdImageLoader)

            // Initially not completed.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // The icon is only marked as having animated once after the minimum animation
            // duration for icons, which is 3s, irrespective of this icon having an animation
            // duration of 2s.
            advanceTimeAndWaitForIdle(
                AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds + 1
            )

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

        setAgentIconContent(fakeAvdImageLoader)

        // Advance past single loop duration (4000ms).
        advanceTimeAndWaitForIdle(4_000)
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60s).
        advanceTimeAndWaitForIdle(60_000 - 4_000 + 1)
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

            setAgentIconContent(fakeAnimatableImageLoader)

            // Initially not completed.
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance midway through animation (1500 ms) - still not completed.
            advanceTimeAndWaitForIdle(1_500)
            assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

            // Advance past animation duration (1500 + 2000ms > 3000 ms) - completed.
            advanceTimeAndWaitForIdle(
                AgentIconConfig.Icon.maxSingleLoopAnimationDuration.inWholeMilliseconds - 1_000
            )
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

        setAgentIconContent(fakeAnimatableImageLoader)

        // Advance past single loop duration (4000ms).
        advanceTimeAndWaitForIdle(4_000)
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isFalse()

        // Advance past total looping duration (60s).
        advanceTimeAndWaitForIdle(60_000 - 4_000 + 1)
        assertThat(fakeIconSceneInteractor.iconAnimatedAtLeastOnce).isTrue()
    }

    private fun Kosmos.setAgentIconContent(
        imageLoader: ImageLoader = this.imageLoader,
        location: AgentIconLocation = AgentIconLocation.TEST,
        isVisible: () -> Boolean = { true },
    ) {
        composeTestRule.setContent {
            if (isVisible()) {
                Box(Modifier.size(100.dp, 100.dp)) {
                    AgentIconImpl(
                            imageLoader = imageLoader,
                            uiBackgroundCoroutineContext = backgroundCoroutineContext,
                        )
                        .Content(
                            viewModel = agentIconViewModel,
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
        composeTestRule.runOnUiThread {
            agentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.Icon)
        }
        composeTestRule.waitForIdle()
    }

    private fun advanceTimeAndWaitForIdle(millis: Long) {
        composeTestRule.mainClock.advanceTimeBy(millis)
        composeTestRule.waitForIdle()
    }
}
