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

import android.graphics.Rect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LimitWidthToContainerTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun limitWidthToContainer_capsWidthAtcontainerBounds_ltr() {
        // Choose a non-0 left value to verify that the left value isn't taken into account
        val containerBounds = Rect(10, 0, 90, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        // 20dp (padding) --> 90dp (container bounds right) = 70.dp
        assertThat(widthDp).isEqualTo(70.dp)
    }

    @Test
    fun limitWidthToContainer_capsWidthAtcontainerBounds_rtl() {
        val outerWidth = 300.dp
        // Choose a right value < 300 to verify that the right value isn't taken into account
        val containerBounds = Rect(200, 0, 290, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(outerWidth)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        // 280dp (300dp - 20dp padding) --> 200dp (container bounds left) = 80.dp
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToContainer_initialTransitionOffset_capsWidthAtContainerBounds_rtl() {
        val outerWidth = 300.dp
        // Choose a right value < 300 to verify that the right value isn't taken into account
        val containerBounds = Rect(200, 0, 290, 50)
        var transitionOffset by mutableStateOf(50.dp)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(outerWidth)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .offset(x = transitionOffset)
                            .limitWidthToContainer(containerBounds)
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        // Simulate entrance transition settling to resting position
        composeTestRule.runOnUiThread { transitionOffset = 0.dp }
        composeTestRule.waitForIdle()

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        // 280dp (300dp - 20dp padding) --> 200dp (container bounds left) = 80.dp
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToContainer_smallerThanContainerBounds_ltr() {
        val containerBounds = Rect(0, 0, 200, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(50.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(50.dp)
    }

    @Test
    fun limitWidthToContainer_smallerThanContainerBounds_rtl() {
        val containerBounds = Rect(0, 0, 200, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(50.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(50.dp)
    }

    @Test
    fun limitWidthToContainer_emptyBounds_doesNotCapWidth_ltr() {
        val emptyBounds = Rect()

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(end = 20.dp)
                            .limitWidthToContainer(emptyBounds)
                            .width(150.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(150.dp)
    }

    @Test
    fun limitWidthToContainer_emptyBounds_doesNotCapWidth_rtl() {
        val emptyBounds = Rect()

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(end = 20.dp)
                            .limitWidthToContainer(emptyBounds)
                            .width(150.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(150.dp)
    }

    @Test
    fun limitWidthToContainer_capsWidthWithIntrinsicMax_ltr() {
        // Choose a non-0 left value to verify that the left value isn't taken into account
        val containerBounds = Rect(10, 0, 100, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(IntrinsicSize.Max)
                            .testTag(TEST_TAG)
                    ) {
                        Box(Modifier.width(200.dp))
                    }
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        // 100dp (container bounds right) - 20dp (padding start) = 80.dp, even though inner Box is
        // larger
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToContainer_capsWidthWithIntrinsicMax_rtl() {
        val outerWidth = 300.dp
        // Choose a right value < 300 to verify that the right value isn't taken into account
        val containerBounds = Rect(230, 0, 290, 50)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(outerWidth)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(IntrinsicSize.Max)
                            .testTag(TEST_TAG)
                    ) {
                        Box(Modifier.width(200.dp))
                    }
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        // 280dp (300dp - 20dp padding start) - 230dp (container bounds left) = 50.dp, even though
        // inner Box is larger
        assertThat(widthDp).isEqualTo(50.dp)
    }

    @Test
    fun limitWidthToContainer_containerBoundsRightChanges_recalculatesWidth_ltr() {
        var containerBounds by mutableStateOf(Rect(0, 0, 100, 50))

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val initialBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val initialWidth = initialBounds.right - initialBounds.left
        assertThat(initialWidth).isEqualTo(80.dp)

        // WHEN the right side gets 50dp smaller
        composeTestRule.runOnUiThread { containerBounds = Rect(0, 0, 150, 50) }
        composeTestRule.waitForIdle()

        // THEN the composable's width also increases by 50dp
        val updatedBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val updatedWidth = updatedBounds.right - updatedBounds.left
        assertThat(updatedWidth).isEqualTo(130.dp)
    }

    @Test
    fun limitWidthToContainer_containerBoundsLeftChanges_recalculatesWidth_rtl() {
        val itemWidth = 300.dp
        var containerBounds by mutableStateOf(Rect(100, 0, 300, 50))

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(itemWidth)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToContainer(containerBounds)
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val initialBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val initialWidth = initialBounds.right - initialBounds.left
        assertThat(initialWidth).isEqualTo(180.dp)

        // WHEN the left side gets 50dp bigger
        composeTestRule.runOnUiThread { containerBounds = Rect(150, 0, 300, 50) }
        composeTestRule.waitForIdle()

        // THEN the composable's width also decreases by 50dp
        val updatedBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val updatedWidth = updatedBounds.right - updatedBounds.left
        assertThat(updatedWidth).isEqualTo(130.dp)
    }

    companion object {
        private const val TEST_TAG = "inner_box_test_tag"
    }
}
