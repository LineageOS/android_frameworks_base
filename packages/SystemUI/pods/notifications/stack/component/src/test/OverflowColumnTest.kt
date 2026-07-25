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

package com.android.systemui.notifications.stack.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertSame
import junit.framework.TestCase.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class OverflowColumnTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun allItemsFit_allDisplayed_overflowNeverComposed_slotNotReserved() {
        var overflowContentCompositions = 0
        // 4 x 50 = 200 fits exactly in 200 — even though 200 - slot(60) would only fit 2.
        // If the slot were wrongly reserved up front, the last two items would disappear.
        setContent(containerHeight = 200.dp) {
            OverflowColumn {
                items(count = 4, key = { "task-$it" }) { i ->
                    Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-$i")) {
                        BasicText("Task $i")
                    }
                }
                overflow(height = 60.dp) { foldIndex ->
                    overflowContentCompositions++
                    BasicText("+${4 - foldIndex}", Modifier.testTag("overflow-content"))
                }
            }
        }

        repeat(4) { composeTestRule.onNodeWithTag("item-$it").assertIsDisplayed() }
        composeTestRule.onNodeWithTag("overflow-content").assertDoesNotExist()
        assertEquals(
            "overflow must not be composed when everything fits",
            0,
            overflowContentCompositions,
        )
    }

    @Test
    fun itemsDontFit_showOverflow() {
        // Container 200, items 50 each, 6 items, slot 50, spacing 0.
        // All-fit: 300 > 200 -> overflow.
        // foldIndex: h + 50 + 0(gap) + 50(slot) <= 200 -> fits for h in {0,50,100} -> foldIndex =
        // 3.
        var reportedFoldIndex = -1
        setContent(containerHeight = 200.dp) {
            OverflowColumn {
                items(count = 6, key = { "task-$it" }) { i ->
                    Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-$i")) {
                        BasicText("Task $i")
                    }
                }
                overflow(height = 50.dp) { foldIndex ->
                    reportedFoldIndex = foldIndex
                    BasicText("+${6 - foldIndex} more", Modifier.testTag("overflow-content"))
                }
            }
        }

        composeTestRule.onNodeWithTag("item-0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-3").assertIsNotDisplayed() // still measured
        composeTestRule.onNodeWithTag("item-4").assertIsNotDisplayed() // still measured
        composeTestRule.onNodeWithTag("item-5").assertDoesNotExist() // not composed
        assertEquals(3, reportedFoldIndex)
        composeTestRule.onNodeWithText("+3 more").assertIsDisplayed()
    }

    @Test
    fun itemsOverflow_spacedBy_placementBudgetCalculatedCorrectly() {
        // Container 210, items 50, spacing 10, slot 40.
        // Candidate item-2: h=110, needed=60, +gap(10)+slot(40) = 220 > 210 -> folds.
        // WITHOUT charging the gap it would be 210 <= 210 and item-2 would fit.
        // This pins the "use the budget" decision for the item<->overflow gap.
        var reportedFoldIndex = -1
        setContent(containerHeight = 210.dp) {
            OverflowColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(count = 5, key = { "task-$it" }) { i ->
                    Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-$i")) {
                        BasicText("Task $i")
                    }
                }
                overflow(height = 40.dp) { foldIndex ->
                    reportedFoldIndex = foldIndex
                    BasicText("overflow-content", Modifier.testTag("overflow-content"))
                }
            }
        }

        assertEquals("item<->overflow gap must be charged against the budget", 2, reportedFoldIndex)
        composeTestRule.onNodeWithTag("item-0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-2").assertIsNotDisplayed() // still measured
        composeTestRule.onNodeWithTag("item-3").assertIsNotDisplayed() // still measured
        composeTestRule.onNodeWithTag("item-4").assertDoesNotExist() // not composed
    }

    @Test
    fun overflowRememberedState_survivesFoldIndexChange() {
        var containerHeightState by mutableStateOf(200.dp)
        val tokens = mutableListOf<Any>()
        val foldIndices = mutableListOf<Int>()

        setContentWithFixedDensity {
            Box(Modifier.requiredSize(300.dp, containerHeightState)) {
                OverflowColumn {
                    items(count = 5, key = { "task-$it" }) { i ->
                        Box(Modifier.fillMaxWidth().requiredHeight(50.dp)) { BasicText("Task $i") }
                    }
                    overflow(height = 50.dp) { foldIndex ->
                        val token = remember { Any() }
                        tokens += token
                        foldIndices += foldIndex
                        BasicText("overflow-content", Modifier.testTag("overflow-content"))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("overflow-content").assertIsDisplayed()

        containerHeightState = 150.dp // 200 -> 150: foldIndex 3 -> 2
        composeTestRule.waitForIdle()

        assertTrue("overflow should have recomposed with a new foldIndex", foldIndices.size >= 2)
        assertEquals(3, foldIndices.first())
        assertEquals(2, foldIndices.last())
        assertSame(
            "remembered state inside the overflow must survive foldIndex changes",
            tokens.first(),
            tokens.last(),
        )
    }

    @Test
    fun firstItemTallerThanBudget_showsOverflowOnly_foldIndexZero() {
        var reportedFoldIndex = -1
        setContent(containerHeight = 200.dp) {
            OverflowColumn {
                item("giant") {
                    Box(Modifier.fillMaxWidth().requiredHeight(300.dp).testTag("item-0"))
                }
                item("second") {
                    Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-1"))
                }
                overflow(height = 50.dp) { foldIndex ->
                    reportedFoldIndex = foldIndex
                    BasicText("overflow-content", Modifier.testTag("overflow-content"))
                }
            }
        }

        composeTestRule.onNodeWithTag("item-0").assertIsNotDisplayed()
        composeTestRule.onNodeWithTag("item-1").assertIsNotDisplayed()
        composeTestRule.onNodeWithTag("overflow-content").assertIsDisplayed()
        assertEquals(0, reportedFoldIndex)
    }

    @Test
    fun itemsDontFit_noOverflowSet_dropsOverflowingItems() {
        setContent(containerHeight = 120.dp) {
            OverflowColumn {
                items(count = 4, key = { "task-$it" }) { i ->
                    Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-$i")) {
                        BasicText("Task $i")
                    }
                }
                // no overflow declared
            }
        }

        composeTestRule.onNodeWithTag("item-0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-2").assertIsNotDisplayed()
        composeTestRule.onNodeWithTag("item-3").assertIsNotDisplayed()
    }

    @Test
    fun emptyContent_doesNotCrash() {
        setContent(containerHeight = 200.dp) {
            OverflowColumn {
                // no content
            }
        }
        composeTestRule.onNodeWithTag("container").assertExists()
    }

    @Test
    fun duplicateKeys_throw() {
        var thrown: Throwable? = null
        try {
            setContent(containerHeight = 200.dp) {
                OverflowColumn {
                    item("same") { BasicText("a") }
                    item("same") { BasicText("b") }
                }
            }
            composeTestRule.waitForIdle()
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(
            "duplicate keys must fail fast",
            generateSequence(thrown) { it.cause }.any { it is IllegalStateException },
        )
    }

    @Test
    fun multipleOverflows_throw() {
        var thrown: Throwable? = null
        try {
            setContent(containerHeight = 200.dp) {
                OverflowColumn {
                    overflow(10.dp) { BasicText("a") }
                    overflow(10.dp) { BasicText("b") }
                }
            }
            composeTestRule.waitForIdle()
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(
            "only one overflow slot should be allowed",
            generateSequence(thrown) { it.cause }.any { it is IllegalStateException },
        )
    }

    @Test
    fun boundaryShrink_discontinuousFoldIsValid() {
        // At 250 everything fits (5 x 50 = 250) -> no overflow.
        // At 249 overflow starts and the FULL slot (50) is deducted:
        // foldIndex jumps from 5 straight to 3 (h + 50 + 50 <= 249 -> 3 items).
        var containerHeightState by mutableStateOf(250.dp)
        var reportedFoldIndex = -1
        setContentWithFixedDensity {
            Box(Modifier.requiredSize(300.dp, containerHeightState)) {
                OverflowColumn {
                    items(count = 5, key = { "task-$it" }) { i ->
                        Box(Modifier.fillMaxWidth().requiredHeight(50.dp).testTag("item-$i")) {
                            BasicText("Task $i")
                        }
                    }
                    overflow(height = 50.dp) { foldIndex ->
                        reportedFoldIndex = foldIndex
                        BasicText("overflow-content", Modifier.testTag("overflow-content"))
                    }
                }
            }
        }
        repeat(5) { composeTestRule.onNodeWithTag("item-$it").assertIsDisplayed() }
        composeTestRule.onNodeWithTag("overflow-content").assertDoesNotExist()

        containerHeightState = 249.dp
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("overflow-content").assertIsDisplayed()
        assertEquals(3, reportedFoldIndex) // jumped past 4: full slot deducted at once
        composeTestRule.onNodeWithTag("item-2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item-3").assertIsNotDisplayed()
    }

    /**
     * All tests run under a forced Density(1f) so 1.dp == 1px exactly, making the budget-boundary
     * assertions deterministic across devices.
     */
    private fun setContentWithFixedDensity(content: @Composable () -> Unit) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) { content() }
        }
    }

    private fun setContent(
        containerHeight: Dp,
        containerWidth: Dp = 300.dp,
        content: @Composable () -> Unit,
    ) {
        setContentWithFixedDensity {
            Box(Modifier.requiredSize(containerWidth, containerHeight).testTag("container")) {
                content()
            }
        }
    }
}
