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
import androidx.compose.foundation.layout.IntrinsicSize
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
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LimitWidthToCutoutTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun limitWidthToCutout_capsWidthAtCenteredCutout_ltr() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                // Use 1f density so that the DisplayCutout px values match the Composable dp values
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToCutout_capsWidthAtCenteredCutout_rtl() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val bounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToCutout_smallerThanCutoutLocation_ltr() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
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
    fun limitWidthToCutout_smallerThanCutoutLocation_rtl() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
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
    fun limitWidthToCutout_noCutout_doesNotCapWidth() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.NONE,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(end = 20.dp)
                            .limitWidthToCutout { mockCutout }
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
    fun limitWidthToCutout_cutoutLocationLeft_doesNotCapWidth() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.LEFT,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(end = 20.dp)
                            .limitWidthToCutout { mockCutout }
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
    fun limitWidthToCutout_cutoutLocationRight_doesNotCapWidth() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.RIGHT,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(end = 20.dp)
                            .limitWidthToCutout { mockCutout }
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
    fun limitWidthToCutout_capsWidthWithIntrinsicMax() {
        val mockCutout =
            DisplayCutout(
                left = 100,
                top = 0,
                right = 200,
                bottom = 50,
                location = CutoutLocation.CENTER,
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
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
        assertThat(widthDp).isEqualTo(80.dp)
    }

    @Test
    fun limitWidthToCutout_centerCutoutLeftChanges_recalculatesWidth() {
        var mockCutout by
            mutableStateOf(
                DisplayCutout(
                    left = 100,
                    top = 0,
                    right = 200,
                    bottom = 50,
                    location = CutoutLocation.CENTER,
                )
            )

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalDisplayCutout provides { mockCutout },
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(300.dp)) {
                    Box(
                        Modifier.padding(start = 20.dp)
                            .align(Alignment.CenterStart)
                            .limitWidthToCutout { mockCutout }
                            .width(200.dp)
                            .testTag(TEST_TAG)
                    )
                }
            }
        }

        val initialBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val initialWidth = initialBounds.right - initialBounds.left
        assertThat(initialWidth).isEqualTo(80.dp)

        composeTestRule.runOnUiThread {
            mockCutout =
                DisplayCutout(
                    left = 150,
                    top = 0,
                    right = 250,
                    bottom = 50,
                    location = CutoutLocation.CENTER,
                )
        }
        composeTestRule.waitForIdle()

        val updatedBounds = composeTestRule.onNodeWithTag(TEST_TAG).getUnclippedBoundsInRoot()
        val updatedWidth = updatedBounds.right - updatedBounds.left
        assertThat(updatedWidth).isEqualTo(130.dp)
    }

    companion object {
        private const val TEST_TAG = "whisper_test_tag"
    }
}
