/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.compose.gesture.effect

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.systemui.Flags
import com.android.systemui.Flags.FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT
import com.google.common.truth.Truth.assertThat
import kotlin.properties.Delegates
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.compose.createComposeRule

@RunWith(AndroidJUnit4::class)
class OffsetOverscrollEffectTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val setFlagsRule = SetFlagsRule()

    @OptIn(ExperimentalComposeUiApi::class)
    private inline fun <T> withVelocityTrackerMinSampleSizeFixDisabled(block: () -> T): T {
        val previousValue = ComposeUiFlags.isVelocityTrackerMinSampleSizeFixEnabled
        ComposeUiFlags.isVelocityTrackerMinSampleSizeFixEnabled = false
        try {
            return block()
        } finally {
            ComposeUiFlags.isVelocityTrackerMinSampleSizeFixEnabled = previousValue
        }
    }

    private val BOX_TAG = "box"

    private data class LayoutInfo(
        val layoutSize: Dp,
        val touchSlop: Float,
        val density: Density,
        val scrollableState: ScrollableState,
        val overscrollEffect: OverscrollEffect,
    ) {
        fun expectedOffset(currentOffset: Dp): Dp {
            return with(density) {
                with(TanhOverscrollDistanceConverter()) {
                    val rawDistance = RawDistance(currentOffset.toPx())
                    rawDistance.toVisual.value.toDp()
                }
            }
        }
    }

    private fun setupOverscrollableBox(
        scrollableOrientation: Orientation,
        canScroll: () -> Boolean,
    ): LayoutInfo {
        val layoutSize: Dp = 200.dp
        var touchSlop: Float by Delegates.notNull()
        // The draggable touch slop, i.e. the min px distance a touch pointer must move before it is
        // detected as a drag event.
        lateinit var density: Density
        lateinit var scrollableState: ScrollableState
        lateinit var overscrollEffect: OverscrollEffect

        rule.setContent {
            density = LocalDensity.current
            touchSlop = LocalViewConfiguration.current.touchSlop
            scrollableState = rememberScrollableState { if (canScroll()) it else 0f }
            overscrollEffect = rememberOffsetOverscrollEffect()

            Box(
                Modifier.overscroll(overscrollEffect)
                    // A scrollable that does not consume the scroll gesture.
                    .scrollable(
                        state = scrollableState,
                        orientation = scrollableOrientation,
                        overscrollEffect = overscrollEffect,
                    )
                    .size(layoutSize)
                    .testTag(BOX_TAG)
            )
        }
        return LayoutInfo(layoutSize, touchSlop, density, scrollableState, overscrollEffect)
    }

    @Test
    fun applyVerticalOffset_duringVerticalOverscroll() {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { false },
            )

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx()), delayMillis = 1_000)
        }

        rule
            .onNodeWithTag(BOX_TAG)
            .assertTopPositionInRootIsEqualTo(info.expectedOffset(info.layoutSize))
    }

    @Test
    fun applyNoOffset_duringHorizontalOverscroll() {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { false },
            )

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(info.touchSlop + info.layoutSize.toPx(), 0f), delayMillis = 1_000)
        }

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)
    }

    @Test
    fun backToZero_afterOverscroll() {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { false },
            )

        rule.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx()), delayMillis = 1_000)
        }

        rule
            .onNodeWithTag(BOX_TAG)
            .assertTopPositionInRootIsEqualTo(info.expectedOffset(info.layoutSize))

        rule.onRoot().performTouchInput { up() }

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)
    }

    @Test
    fun offsetOverscroll_followTheTouchPointer() {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { false },
            )

        // First gesture, drag down.
        rule.onRoot().performTouchInput {
            down(center)
            // A full screen scroll.
            moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx()), delayMillis = 1_000)
        }
        rule
            .onNodeWithTag(BOX_TAG)
            .assertTopPositionInRootIsEqualTo(info.expectedOffset(info.layoutSize))

        rule.onRoot().performTouchInput {
            // Reduced by half.
            moveBy(Offset(0f, -info.layoutSize.toPx() / 2), delayMillis = 1_000)
        }
        rule
            .onNodeWithTag(BOX_TAG)
            .assertTopPositionInRootIsEqualTo(info.expectedOffset(info.layoutSize / 2))

        rule.onRoot().performTouchInput { up() }
        // Animate back to 0.
        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

        // Second gesture, drag up.
        rule.onRoot().performTouchInput {
            down(center)
            // A full screen scroll.
            moveBy(Offset(0f, -info.touchSlop - info.layoutSize.toPx()), delayMillis = 1_000)
        }
        rule
            .onNodeWithTag(BOX_TAG)
            .assertTopPositionInRootIsEqualTo(info.expectedOffset(-info.layoutSize))
    }

    @Test
    fun isScrollInProgress_overscroll() = runTest {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { false },
            )

        // Start a swipe gesture, and swipe down to start an overscroll.
        rule.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx() / 2))
        }

        assertThat(info.scrollableState.isScrollInProgress).isTrue()
        assertThat(info.overscrollEffect.isInProgress).isTrue()

        // Finish the swipe gesture.
        rule.onRoot().performTouchInput { up() }

        assertThat(info.scrollableState.isScrollInProgress).isFalse()
        assertThat(info.overscrollEffect.isInProgress).isTrue()

        // Wait until the overscroll returns to idle.
        rule.awaitIdle()

        assertThat(info.scrollableState.isScrollInProgress).isFalse()
        assertThat(info.overscrollEffect.isInProgress).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT)
    fun isScrollInProgress_scroll() = runTest {
        withVelocityTrackerMinSampleSizeFixDisabled {
            val info =
                setupOverscrollableBox(
                    scrollableOrientation = Orientation.Vertical,
                    canScroll = { true },
                )

            rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

            // Start a swipe gesture, and swipe down to scroll.
            rule.onRoot().performTouchInput {
                down(center)
                moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx() / 2))
            }

            assertThat(info.scrollableState.isScrollInProgress).isTrue()
            assertThat(info.overscrollEffect.isInProgress).isFalse()

            // Finish the swipe gesture.
            rule.onRoot().performTouchInput { up() }

            // Scrolling is complete, no overshoot expected
            assertThat(info.scrollableState.isScrollInProgress).isFalse()
            assertThat(info.overscrollEffect.isInProgress).isFalse()
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT)
    fun isScrollInProgress_withoutAnimationFix_scroll() = runTest {
        withVelocityTrackerMinSampleSizeFixDisabled {
            val info =
                setupOverscrollableBox(
                    scrollableOrientation = Orientation.Vertical,
                    canScroll = { true },
                )

            rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

            // Start a swipe gesture, and swipe down to scroll.
            rule.onRoot().performTouchInput {
                down(center)
                moveBy(Offset(0f, info.touchSlop + info.layoutSize.toPx() / 2))
            }

            assertThat(info.scrollableState.isScrollInProgress).isTrue()
            assertThat(info.overscrollEffect.isInProgress).isFalse()

            // Finish the swipe gesture.
            rule.onRoot().performTouchInput { up() }

            assertThat(info.scrollableState.isScrollInProgress).isFalse()
            assertThat(info.overscrollEffect.isInProgress).isTrue()

            // Wait until the overscroll returns to idle.
            rule.awaitIdle()

            // Scrolling is complete, no overshoot expected
            assertThat(info.scrollableState.isScrollInProgress).isFalse()
            assertThat(info.overscrollEffect.isInProgress).isFalse()
        }
    }

    @Test
    fun isScrollInProgress_flingToScroll() = runTest {
        val info =
            setupOverscrollableBox(
                scrollableOrientation = Orientation.Vertical,
                canScroll = { true },
            )

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

        // Swipe down and leave some velocity to start a fling.
        rule.onRoot().performTouchInput {
            swipeWithVelocity(
                Offset.Zero,
                Offset(0f, info.touchSlop + info.layoutSize.toPx() / 2),
                endVelocity = 100f,
            )
        }

        assertThat(info.scrollableState.isScrollInProgress).isTrue()
        assertThat(info.overscrollEffect.isInProgress).isFalse()

        // Wait until the fling is finished.
        rule.awaitIdle()

        assertThat(info.scrollableState.isScrollInProgress).isFalse()
        assertThat(info.overscrollEffect.isInProgress).isFalse()
    }

    @Test
    fun isScrollInProgress_flingToOverscroll() = runTest {
        // Start with a scrollable state.
        var canScroll by mutableStateOf(true)
        val info =
            setupOverscrollableBox(scrollableOrientation = Orientation.Vertical) { canScroll }

        rule.onNodeWithTag(BOX_TAG).assertTopPositionInRootIsEqualTo(0.dp)

        // Swipe down and leave some velocity to start a fling.
        rule.onRoot().performTouchInput {
            swipeWithVelocity(
                Offset.Zero,
                Offset(0f, info.touchSlop + info.layoutSize.toPx() / 2),
                endVelocity = 200f,
            )
        }

        assertThat(info.scrollableState.isScrollInProgress).isTrue()
        assertThat(info.overscrollEffect.isInProgress).isFalse()

        // The fling reaches the end of the scrollable region, and an overscroll starts.
        canScroll = false
        rule.mainClock.advanceTimeUntil { !info.scrollableState.isScrollInProgress }

        assertThat(info.scrollableState.isScrollInProgress).isFalse()
        assertThat(info.overscrollEffect.isInProgress).isTrue()

        // Wait until the overscroll returns to idle.
        rule.awaitIdle()

        assertThat(info.scrollableState.isScrollInProgress).isFalse()
        assertThat(info.overscrollEffect.isInProgress).isFalse()
    }

    @Test
    fun applyToScroll_doesNotConsumeFlingScrolls() = runTest {
        val effect = OffsetOverscrollEffect(animationScope = this, animationSpec = spring())
        assertThat(
                effect.applyToScroll(Offset(0f, 20f), source = NestedScrollSource.SideEffect) {
                    scroll ->
                    assertThat(scroll).isEqualTo(Offset(0f, 20f))

                    // Consume some of the delta during scroll.
                    Offset(0f, 15f)
                }
            )
            // The remaining offset was not consumed to overscroll given that the source is a fling.
            .isEqualTo(Offset(0f, 15f))
    }

    @Test
    @EnableFlags(FLAG_STL_FLING_DELEGATE_USE_TARGET_CONTENT)
    fun applyToFling_zeroVelocityOnly_invokesPerformFling() = runTest {
        val effect = OffsetOverscrollEffect(animationScope = this, animationSpec = spring())

        var performFlingInvoked = false
        effect.applyToFling(Velocity.Zero) {
            performFlingInvoked = true
            Velocity.Zero
        }
        assertThat(performFlingInvoked).isTrue()
    }
}
