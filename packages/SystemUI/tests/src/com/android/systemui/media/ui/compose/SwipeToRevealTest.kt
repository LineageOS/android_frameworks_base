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

package com.android.systemui.media.ui.compose

import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.MotionTest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.android.compose.gesture.effect.rememberOffsetOverscrollEffect
import com.android.systemui.Flags.FLAG_MEDIA_CONTROLS_IN_COMPOSE
import com.android.systemui.Flags.FLAG_SCENE_CONTAINER
import com.android.systemui.Flags.FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT
import com.android.systemui.Flags.FLAG_STL_FLING_DYNAMIC_SPRING
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.remedia.ui.compose.SwipeToReveal
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.motion.compose.ComposeFeatureCaptures.x as xPositionInRoot
import platform.test.motion.compose.ComposeRecordingSpec
import platform.test.motion.compose.MotionControlFn
import platform.test.motion.compose.createFixedConfigurationComposeMotionTestRule
import platform.test.motion.compose.feature
import platform.test.motion.compose.motionTestValueOfNode
import platform.test.motion.compose.recordMotion
import platform.test.motion.compose.runTest
import platform.test.motion.compose.values.MotionTestValueKey
import platform.test.motion.compose.values.motionTestValues
import platform.test.motion.golden.DataPointTypes
import platform.test.motion.golden.FeatureCapture
import platform.test.motion.testing.createGoldenPathManager

@RunWith(AndroidJUnit4::class)
@LargeTest
@MotionTest
@EnableFlags(
    FLAG_SCENE_CONTAINER,
    FLAG_MEDIA_CONTROLS_IN_COMPOSE,
    FLAG_STL_FLING_DYNAMIC_SPRING,
    FLAG_STL_FLING_ANIMATION_CONSUME_OVERSHOOT,
)
class SwipeToRevealTest : SysuiTestCase() {
    private val RevealContentHeight = 100.dp
    private val RevealContentWidth = 50.dp
    private val PagerHeight = 100.dp
    private val PagerWidth = 120.dp
    private val revealAmountValue = MotionTestValueKey<Float>("revealAmount")
    private val revealSide =
        FeatureCapture<SemanticsNode, String>("RevealSide", DataPointTypes.string) { node ->
            val x =
                with(node.layoutInfo.density) {
                    node.layoutInfo.coordinates.positionInParent().x.toDp()
                }
            when (x) {
                0.dp -> "Left"
                PagerWidth - RevealContentWidth -> "Right"
                else -> "Unknown"
            }
        }

    private val goldenPathManager =
        createGoldenPathManager("frameworks/base/packages/SystemUI/tests/goldens")

    @get:Rule val motionTestRule = createFixedConfigurationComposeMotionTestRule(goldenPathManager)

    @Test
    fun swipeFromLeftToRightEdgeOfRevealContent_revealContentReveals() =
        swipeToRevealMotionGoldenTest(revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + RevealContentWidth.toPx(),
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromLeftToLessThanHalfWidthOfRevealContent_revealContentHidesAfterBrieflyShowing() =
        swipeToRevealMotionGoldenTest(revealed = false) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + (RevealContentWidth.toPx() / 2) - 1.dp.toPx(),
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromRightToLessThanHalfWidthOfRevealContent_revealContentHidesAfterBrieflyShowing() =
        swipeToRevealMotionGoldenTest(revealed = false) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - (RevealContentWidth.toPx() / 2) + 1.dp.toPx(),
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromRightToLeftEdgeOfRevealContent_revealContentReveals() =
        swipeToRevealMotionGoldenTest(revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - RevealContentWidth.toPx(),
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromLeftToOverscroll_revealContentReveals_foregroundOverscroll() =
        swipeToRevealMotionGoldenTest(revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + RevealContentWidth.toPx() * 2,
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromRightToOverscroll_revealContentReveals_foregroundOverscroll() =
        swipeToRevealMotionGoldenTest(revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - RevealContentWidth.toPx() * 2,
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromRightWithMultipleChildInPager_revealContentReveals_foregroundOverscroll() =
        swipeToRevealMotionGoldenTest(pageCount = 2, revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(startX = right, endX = left, durationMillis = 50)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - RevealContentWidth.toPx() * 2,
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromRightWithMultipleChildInPager_revealContentHidesAgain_noForegroundOverscroll() =
        swipeToRevealMotionGoldenTest(pageCount = 2, revealed = false) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(startX = right, endX = left)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - (RevealContentWidth.toPx() / 2) + 1.dp.toPx(),
                )
            }
        }

    @Test
    fun swipeFromLeftWithMultipleChildInPager_revealContentReveals_foregroundOverscroll() =
        swipeToRevealMotionGoldenTest(pageCount = 2, revealed = true) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                // first reach end of the pager, then swipe left
                swipeLeft(startX = right, endX = left, durationMillis = 50)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(startX = left, endX = right, durationMillis = 50)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + RevealContentWidth.toPx() * 2,
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromLeftWithMultipleChildInPager_revealContentHidesAgain_noForegroundOverscroll() =
        swipeToRevealMotionGoldenTest(pageCount = 2, revealed = false) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                // first reach end of the pager, then swipe left
                swipeLeft(startX = right, endX = left, durationMillis = 50)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(startX = left, endX = right, durationMillis = 50)
            }
            awaitIdle()
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + (RevealContentWidth.toPx() / 2) - 1.dp.toPx(),
                    durationMillis = 50,
                )
            }
        }

    @Test
    fun swipeFromLeftToReveal_thenSetCanShowMediaSettings_revealContentHides() {
        val canShowRevealContent = mutableStateOf(true)
        swipeToRevealMotionGoldenTest(
            revealed = false,
            canShowRevealContent = canShowRevealContent,
        ) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + RevealContentWidth.toPx(),
                    durationMillis = 50,
                )
            }
            awaitIdle()
            canShowRevealContent.value = false
        }
    }

    @Test
    fun swipeToReveal_thenImmediatelySwipePagerInOppositeDirection_revealContentClosesCleanly() =
        swipeToRevealMotionGoldenTest(pageCount = 2, revealed = false) {
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeRight(
                    startX = left,
                    endX = left + RevealContentWidth.toPx(),
                    durationMillis = 50,
                )
            }
            performTouchInputAsync(onNodeWithTag("foreground")) {
                swipeLeft(
                    startX = right,
                    endX = right - RevealContentWidth.toPx(),
                    durationMillis = 50,
                )
            }
            awaitIdle()
        }

    private fun swipeToRevealMotionGoldenTest(
        pageCount: Int = 1,
        revealed: Boolean,
        canShowRevealContent: MutableState<Boolean> = mutableStateOf(true),
        recordingFn: MotionControlFn,
    ) {
        motionTestRule.runTest {
            val motion =
                recordMotion(
                    content = {
                        UnderTest(
                            pageCount = pageCount,
                            canShowRevealContent = canShowRevealContent.value,
                        )
                    },
                    recordingSpec =
                        ComposeRecordingSpec(
                            recording = {
                                recordingFn()
                                awaitIdle()
                            }
                        ) {
                            feature(hasTestTag("foreground"), xPositionInRoot, "foreground")
                            feature(hasTestTag("revealed"), revealSide)
                            feature(revealAmountValue, DataPointTypes.float)
                        },
                )

            assertThat(motion).timeSeriesMatchesGolden()
            with(
                motionTestRule.toolkit.composeContentTestRule.motionTestValueOfNode(
                    revealAmountValue
                )
            ) {
                assertThat(this == 1f || this == -1f).isEqualTo(revealed)
            }
        }
    }

    @Composable
    private fun UnderTest(
        modifier: Modifier = Modifier,
        initialPage: Int = 0,
        pageCount: Int = 1,
        isSwipingEnabled: Boolean = true,
        canShowRevealContent: Boolean = true,
    ) {
        val foregroundContentEffect = rememberOffsetOverscrollEffect()
        SwipeToReveal(
            foregroundContent = {
                HorizontalPager(
                    state = rememberPagerState(initialPage) { pageCount },
                    userScrollEnabled = isSwipingEnabled,
                    key = { it },
                    modifier = Modifier.height(PagerHeight).width(PagerWidth).testTag("foreground"),
                ) { _ ->
                    Box(modifier = Modifier.fillMaxSize().background(Color.Red))
                }
            },
            foregroundContentEffect = foregroundContentEffect,
            revealedContent = { revealAmount ->
                Box(
                    modifier =
                        Modifier.background(Color.Green)
                            .width(RevealContentWidth)
                            .height(RevealContentHeight)
                            .motionTestValues { revealAmount() exportAs revealAmountValue }
                            .testTag("revealed")
                )
            },
            isSwipingEnabled = true,
            canShowRevealContent = { canShowRevealContent },
        )
    }
}
