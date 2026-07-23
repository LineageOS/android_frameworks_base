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

package com.android.wm.shell.splitscreen

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@RunWith(AndroidJUnit4::class)
class SplitLayoutNodeTest {

    private lateinit var context: Context
    private lateinit var dividerController: SplitDividerController

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        dividerController = SplitDividerController(
            context,
            mock(SplitDividerController.LayoutDelegate::class.java)
        )
    }

    @Test
    fun deeplyNestedFlexibleSplit_mainChildIndex0_shouldCalculateCorrectBounds() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0)
        val leaf2 = SplitLayoutNode.Leaf(1)
        val leaf3 = SplitLayoutNode.Leaf(2)
        val leaf4 = SplitLayoutNode.Leaf(3)

        val b3 = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(leaf3, leaf4),
            layoutStrategy = FlexibleSplitBranchLayoutStrategy(0)
        )

        val b2 = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = listOf(leaf2, b3),
            layoutStrategy = FlexibleSplitBranchLayoutStrategy(0)
        )

        val rootNode = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(leaf1, b2),
            layoutStrategy = FlexibleSplitBranchLayoutStrategy(0)
        )

        val result = rootNode.computeLayout(
            RectF(0f, 0f, 1000f, 1000f),
            dividerController,
            dividerSize
        )

        val expectedLeaf1Bounds = RectF(0f, 0f, 891f, 1000f)
        val expectedLeaf2Bounds = RectF(901f, 0f, 1792f, 891f)
        val expectedLeaf3Bounds = RectF(901f, 901f, 1693.8999f, 1792f)
        val expectedLeaf4Bounds = RectF(1703.8999f, 901f, 2496.7998f, 1792f)

        val expectedDivider1Bounds = Rect(891, 0, 901, 1000)
        val expectedDivider2Bounds = Rect(901, 891, 1792, 901)
        val expectedDivider3Bounds = Rect(1693, 901, 1703, 1792)

        assertEquals(expectedLeaf1Bounds, result.leafBounds[0])
        assertEquals(expectedLeaf2Bounds, result.leafBounds[1])
        assertEquals(expectedLeaf3Bounds, result.leafBounds[2])
        assertEquals(expectedLeaf4Bounds, result.leafBounds[3])

        assertEquals(3, result.verticalDividers.size + result.horizontalDividers.size)
        assertTrue(result.verticalDividers.contains(expectedDivider1Bounds))
        assertTrue(result.horizontalDividers.contains(expectedDivider2Bounds))
        assertTrue(result.verticalDividers.contains(expectedDivider3Bounds))
    }

    @Test
    fun simpleHorizontalStandardSplit_shouldCalculateCorrectBounds() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0)
        val leaf2 = SplitLayoutNode.Leaf(1)
        val root = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = listOf(leaf1, leaf2),
            layoutStrategy = StandardSplitBranchLayoutStrategy()
        )

        val result = root.computeLayout(
            RectF(0f, 0f, 100f, 100f),
            dividerController,
            dividerSize
        )

        assertEquals(RectF(0f, 0f, 100f, 45f), result.leafBounds[0])
        assertEquals(RectF(0f, 55f, 100f, 100f), result.leafBounds[1])
        assertEquals(1, result.horizontalDividers.size)
        assertEquals(Rect(0, 45, 100, 55), result.horizontalDividers[0])
    }

    @Test
    fun verticalStandardSplit_withUnequalWeights_shouldCalculateProportionalBounds() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0, weight = 1f)
        val leaf2 = SplitLayoutNode.Leaf(1, weight = 3f)
        val root = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(leaf1, leaf2),
            layoutStrategy = StandardSplitBranchLayoutStrategy()
        )

        val result = root.computeLayout(
            RectF(0f, 0f, 100f, 100f),
            dividerController,
            dividerSize
        )

        assertEquals(RectF(0f, 0f, 22.5f, 100f), result.leafBounds[0])
        assertEquals(RectF(32.5f, 0f, 100f, 100f), result.leafBounds[1])
        assertEquals(1, result.verticalDividers.size)
        assertEquals(Rect(22, 0, 32, 100), result.verticalDividers[0])
    }

    @Test
    fun horizontalFlexibleSplit_withSecondChildDominant_shouldPositionCorrectly() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0)
        val leaf2 = SplitLayoutNode.Leaf(1)
        val root = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(leaf1, leaf2),
            layoutStrategy = FlexibleSplitBranchLayoutStrategy(1)
        )

        val result = root.computeLayout(
            RectF(0f, 0f, 100f, 100f),
            dividerController,
            dividerSize
        )

        assertEquals(RectF(-72f, 0f, 9f, 100f), result.leafBounds[0])
        assertEquals(RectF(19f, 0f, 100f, 100f), result.leafBounds[1])
        assertEquals(1, result.verticalDividers.size)
        assertEquals(Rect(9, 0, 19, 100), result.verticalDividers[0])
    }

    @Test
    fun mixedLayout_standardThenFlexible_shouldCalculateCorrectly() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0)
        val leaf2 = SplitLayoutNode.Leaf(1)
        val leaf3 = SplitLayoutNode.Leaf(2)

        val b2 = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(leaf2, leaf3),
            layoutStrategy = FlexibleSplitBranchLayoutStrategy(1)
        )

        val root = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = listOf(leaf1, b2),
            layoutStrategy = StandardSplitBranchLayoutStrategy()
        )

        val result = root.computeLayout(
            RectF(0f, 0f, 100f, 100f),
            dividerController,
            dividerSize
        )

        assertEquals(RectF(0f, 0f, 100f, 45f), result.leafBounds[0])
        assertEquals(RectF(-72f, 55f, 9f, 100f), result.leafBounds[1])
        assertEquals(RectF(19f, 55f, 100f, 100f), result.leafBounds[2])
    }

    @Test
    fun edgeCase_singleChild_shouldThrow() {
        val dividerSize = 10f
        val leaf1 = SplitLayoutNode.Leaf(0)
        val root = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = listOf(leaf1),
            layoutStrategy = StandardSplitBranchLayoutStrategy()
        )

        var caught = false
        try {
            root.computeLayout(
                RectF(0f, 0f, 100f, 100f),
                dividerController,
                dividerSize
            )
        } catch (e: IllegalArgumentException) {
            caught = true
        }
        assertTrue("A single child in a branch should throw IllegalArgumentException", caught)
    }

    @Test
    fun edgeCase_noChildren_shouldThrow() {
        val dividerSize = 10f
        val root = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = emptyList(),
            layoutStrategy = StandardSplitBranchLayoutStrategy()
        )

        var caught = false
        try {
            root.computeLayout(
                RectF(0f, 0f, 100f, 100f),
                dividerController,
                dividerSize
            )
        } catch (e: IllegalArgumentException) {
            caught = true
        }
        assertTrue("No children in a branch should throw IllegalArgumentException", caught)
    }
}
