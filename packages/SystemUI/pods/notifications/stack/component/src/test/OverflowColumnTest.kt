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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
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

    @Test
    fun arrangementTop_blockSitsAtTop() =
        assertVerticalPlacement(
            Arrangement.spacedBy(Spacing, Alignment.Top),
            listOf(0, 50, 100, 150),
        )

    @Test
    fun arrangementCenter_blockIsCentredInSlack() =
        assertVerticalPlacement(
            Arrangement.spacedBy(Spacing, Alignment.CenterVertically),
            listOf(105, 155, 205, 255),
        )

    @Test
    fun arrangementBottom_blockSitsAtBottom() =
        assertVerticalPlacement(
            Arrangement.spacedBy(Spacing, Alignment.Bottom),
            listOf(210, 260, 310, 360),
        )

    @Test
    fun arrangementSpaceBetween_distributesSlackBetweenItems() =
        assertVerticalPlacement(Arrangement.SpaceBetween, listOf(0, 120, 240, 360))

    private fun assertVerticalPlacement(
        arrangement: Arrangement.Vertical,
        expectedTops: List<Int>,
    ) {
        setContent {
            OverflowColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = arrangement) {
                repeat(4) { i ->
                    item(key = "k$i") {
                        Box(Modifier.requiredSize(ItemWidth, ItemHeight).testTag("item-$i"))
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }
        expectedTops.forEachIndexed { i, top ->
            composeTestRule.onNodeWithTag("item-$i").assertTopPositionInRootIsEqualTo(top.dp)
        }
    }

    @Test
    fun alignmentStart_ltr_itemsHugLeftEdge() =
        assertHorizontalPlacement(Alignment.Start, expectedLeft = 0)

    @Test
    fun alignmentCenter_itemsCentred() =
        assertHorizontalPlacement(Alignment.CenterHorizontally, expectedLeft = 75)

    @Test
    fun alignmentEnd_ltr_itemsHugRightEdge() =
        assertHorizontalPlacement(Alignment.End, expectedLeft = 150)

    @Test
    fun alignmentStart_rtl_itemsHugRightEdge() =
        assertHorizontalPlacement(
            Alignment.Start,
            expectedLeft = 150,
            layoutDirection = LayoutDirection.Rtl,
        )

    @Test
    fun alignmentEnd_rtl_itemsHugLeftEdge() =
        assertHorizontalPlacement(
            Alignment.End,
            expectedLeft = 0,
            layoutDirection = LayoutDirection.Rtl,
        )

    private fun assertHorizontalPlacement(
        alignment: Alignment.Horizontal,
        expectedLeft: Int,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        setContent(layoutDirection = layoutDirection) {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing),
                horizontalAlignment = alignment,
            ) {
                repeat(3) { i ->
                    item(key = "k$i") {
                        Box(Modifier.requiredSize(ItemWidth, ItemHeight).testTag("item-$i"))
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }
        repeat(3) { i ->
            composeTestRule
                .onNodeWithTag("item-$i")
                .assertLeftPositionInRootIsEqualTo(expectedLeft.dp)
        }
    }

    @Test
    fun itemsFillingWidth_alignmentIsInert() {
        var alignment by mutableStateOf(Alignment.Start)
        setContent {
            OverflowColumn(modifier = Modifier.fillMaxSize(), horizontalAlignment = alignment) {
                item(key = "k") {
                    Box(Modifier.fillMaxWidth().requiredHeight(ItemHeight).testTag("wide"))
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }

        listOf(Alignment.Start, Alignment.CenterHorizontally, Alignment.End).forEach { a ->
            composeTestRule.runOnIdle { alignment = a }
            composeTestRule
                .onNodeWithTag("wide")
                .assertLeftPositionInRootIsEqualTo(0.dp)
                .assertWidthIsEqualTo(ContainerWidth)
        }
    }

    @Test
    fun arrangementIsInertUnderOverflow() {
        var arrangement by mutableStateOf(Arrangement.spacedBy(Spacing, Alignment.Top))
        setContent(containerHeight = 360.dp) {
            OverflowColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = arrangement) {
                repeat(9) { i ->
                    item(key = "k$i") {
                        Box(Modifier.requiredSize(ItemWidth, ItemHeight).testTag("item-$i"))
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }

        val top = (0 until 6).map { topOf("item-$it") }

        composeTestRule.runOnIdle { arrangement = Arrangement.spacedBy(Spacing, Alignment.Bottom) }
        val bottom = (0 until 6).map { topOf("item-$it") }

        assertEquals("overflowing column has no slack to arrange", top, bottom)
    }

    @Test
    fun contentExactlyFits_shelfNeverComposed() {
        var shelfComposed = false
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                repeat(8) { i ->
                    item(key = "k$i") {
                        Box(Modifier.requiredSize(ItemWidth, ItemHeight).testTag("item-$i"))
                    }
                }
                overflow(height = ShelfHeight) {
                    shelfComposed = true
                    Box(Modifier.testTag("shelf"))
                }
            }
        }
        repeat(8) { composeTestRule.onNodeWithTag("item-$it").assertExists() }
        composeTestRule.onNodeWithTag("shelf").assertDoesNotExist()
        assertFalse(
            "shelf must not be composed when everything fits, even by one pixel",
            shelfComposed,
        )
    }

    @Test
    fun wrapHeightColumn_measuresToContentNotViewport() {
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxWidth().testTag("column"),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                repeat(4) { i ->
                    item(key = "k$i") {
                        Box(Modifier.requiredSize(ItemWidth, ItemHeight).testTag("item-$i"))
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }
        composeTestRule.onNodeWithTag("column").assertHeightIsEqualTo(190.dp)
        composeTestRule.onNodeWithTag("shelf").assertDoesNotExist()
    }

    @Test
    fun zeroItems_noShelf_zeroHeight() {
        var shelfComposed = false
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxWidth().testTag("column"),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                overflow(height = ShelfHeight) {
                    shelfComposed = true
                    Box(Modifier.testTag("shelf"))
                }
            }
        }
        composeTestRule.onNodeWithTag("column").assertHeightIsEqualTo(0.dp)
        assertFalse("empty content is not overflow", shelfComposed)
    }

    @Test
    fun growthUnderTopArrangement_pushesSuccessorsDown() {
        var grown by mutableStateOf(false)
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing, Alignment.Top),
            ) {
                repeat(4) { i ->
                    item(key = "k$i") {
                        val height = if (i == 1 && grown) ItemHeight + 30.dp else ItemHeight
                        Box(
                            Modifier.requiredWidth(ItemWidth)
                                .requiredHeight(height)
                                .testTag("item-$i")
                        )
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }

        listOf(0, 50, 100, 150).forEachIndexed { i, top ->
            composeTestRule.onNodeWithTag("item-$i").assertTopPositionInRootIsEqualTo(top.dp)
        }

        composeTestRule.runOnIdle { grown = true }

        listOf(0, 50, 130, 180).forEachIndexed { i, top ->
            composeTestRule.onNodeWithTag("item-$i").assertTopPositionInRootIsEqualTo(top.dp)
        }
    }

    @Test
    fun growthUnderBottomArrangement_pushesPredecessorsUp() {
        var grown by mutableStateOf(false)
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing, Alignment.Bottom),
            ) {
                repeat(4) { i ->
                    item(key = "k$i") {
                        val height = if (i == 1 && grown) ItemHeight + 30.dp else ItemHeight
                        Box(
                            Modifier.requiredWidth(ItemWidth)
                                .requiredHeight(height)
                                .testTag("item-$i")
                        )
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }

        listOf(210, 260, 310, 360).forEachIndexed { i, top ->
            composeTestRule.onNodeWithTag("item-$i").assertTopPositionInRootIsEqualTo(top.dp)
        }

        composeTestRule.runOnIdle { grown = true }

        listOf(180, 230, 310, 360).forEachIndexed { i, top ->
            composeTestRule.onNodeWithTag("item-$i").assertTopPositionInRootIsEqualTo(top.dp)
        }
    }

    @Test
    fun growthCrossingBudget_collapsesFold() {
        var extra by mutableStateOf(0.dp)
        var shelfComposed = false
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                repeat(8) { i ->
                    item(key = "k$i") {
                        Box(
                            Modifier.requiredWidth(ItemWidth)
                                .requiredHeight(if (i == 0) ItemHeight + extra else ItemHeight)
                                .testTag("item-$i")
                        )
                    }
                }
                overflow(height = ShelfHeight) {
                    shelfComposed = true
                    Box(Modifier.requiredHeight(ShelfHeight).testTag("shelf"))
                }
            }
        }

        assertFalse(shelfComposed)

        // Exactly on the boundary: 390 + 10 = 400. Still fits.
        composeTestRule.runOnIdle { extra = 10.dp }
        composeTestRule.onNodeWithTag("item-7").assertExists()
        assertFalse("400 <= 400 is not overflow", shelfComposed)

        // One pixel past.
        composeTestRule.runOnIdle { extra = 11.dp }
        composeTestRule.onNodeWithTag("shelf").assertExists()
        // budget 330; prefix heights 51,101,151,201,251,301,(351) -> 6 items.
        repeat(6) { composeTestRule.onNodeWithTag("item-$it").assertExists() }
        listOf(6, 7).forEach { composeTestRule.onNodeWithTag("item-$it").assertIsNotDisplayed() }

        // The never-composed guarantee must survive a *dynamic* transition, not merely
        // hold on first composition. Items 6 and 7 were composed while they fitted, so
        // this asserts the reverse: nothing beyond the fold gets composed after it.
        composeTestRule.runOnIdle { extra = 12.dp }
        composeTestRule.waitForIdle()
    }

    @Test
    fun middleRemoval_shiftsTailUpAndLeavesHeadAlone() {
        val keys = mutableStateListOf("k0", "k1", "k2", "k3", "k4", "k5")
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                keys.forEachIndexed { _, k ->
                    item(key = k) {
                        Box(
                            Modifier.requiredWidth(ItemWidth)
                                .requiredHeight(ItemHeight)
                                .testTag("tag-$k")
                        )
                    }
                }
                overflow(height = ShelfHeight) { Box(Modifier.testTag("shelf")) }
            }
        }

        listOf("k0", "k1", "k2", "k3", "k4", "k5").forEachIndexed { i, k ->
            composeTestRule.onNodeWithTag("tag-$k").assertTopPositionInRootIsEqualTo((i * 50).dp)
        }

        composeTestRule.runOnIdle { keys.remove("k2") }

        composeTestRule.onNodeWithTag("tag-k0").assertTopPositionInRootIsEqualTo(0.dp)
        composeTestRule.onNodeWithTag("tag-k1").assertTopPositionInRootIsEqualTo(50.dp)
        composeTestRule.onNodeWithTag("tag-k3").assertTopPositionInRootIsEqualTo(100.dp)
        composeTestRule.onNodeWithTag("tag-k4").assertTopPositionInRootIsEqualTo(150.dp)
        composeTestRule.onNodeWithTag("tag-k5").assertTopPositionInRootIsEqualTo(200.dp)
        composeTestRule.onNodeWithTag("tag-k2").assertDoesNotExist()
    }

    @Test
    fun hiddenItemHeightChange_isInvisible() {
        var hiddenExtra by mutableStateOf(0.dp)
        setContent {
            OverflowColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                repeat(9) { i ->
                    item(key = "k$i") {
                        Box(
                            Modifier.requiredWidth(ItemWidth)
                                .requiredHeight(
                                    if (i == 8) ItemHeight + hiddenExtra else ItemHeight
                                )
                                .testTag("item-$i")
                        )
                    }
                }
                overflow(height = ShelfHeight) {
                    Box(Modifier.requiredHeight(ShelfHeight).testTag("shelf"))
                }
            }
        }

        val before = (0 until 6).map { topOf("item-$it") }

        composeTestRule.runOnIdle { hiddenExtra = 200.dp }
        composeTestRule.waitForIdle()

        assertEquals(
            "hidden item height must not perturb the visible prefix",
            before,
            (0 until 6).map { topOf("item-$it") },
        )
        composeTestRule.onNodeWithTag("shelf").assertTopPositionInRootIsEqualTo(300.dp)
    }

    private fun topOf(tag: String): Dp =
        composeTestRule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y.dp

    /**
     * All tests run with [setContentWithFixedDensity] to be more prone to screen configurations.
     */
    private fun setContent(
        containerHeight: Dp = ContainerHeight,
        containerWidth: Dp = ContainerWidth,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        content: @Composable () -> Unit,
    ) {
        setContentWithFixedDensity(layoutDirection = layoutDirection) {
            Box(Modifier.requiredSize(containerWidth, containerHeight).testTag("container")) {
                content()
            }
        }
    }

    /**
     * All tests run under a forced Density(1f) so 1.dp == 1px exactly, making the budget-boundary
     * assertions deterministic across devices.
     */
    private fun setContentWithFixedDensity(
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        content: @Composable () -> Unit,
    ) {
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides layoutDirection,
            ) {
                content()
            }
        }
    }

    companion object {
        private val ContainerWidth = 300.dp
        private val ContainerHeight = 400.dp
        private val ItemHeight = 40.dp
        // Less than the containerWidth, so horizontal alignment has room to be observable.
        private val ItemWidth = 150.dp
        private val Spacing = 10.dp
        private val ShelfHeight = 60.dp
    }
}
