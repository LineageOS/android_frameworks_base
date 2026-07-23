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

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for [SplitLayoutManager] pure geometric layout computations.
 *
 * Build/Install/Run: atest WMShellUnitTests:SplitLayoutManagerTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class SplitLayoutManagerTest : ShellTestCase() {

    private lateinit var layoutManager: SplitLayoutManager
    private val density = 2.5f
    private val dividerWidth = (25 * density).toInt() // 62 px

    @Before
    fun setUp() {
        context.resources.displayMetrics.density = density
        val hierarchy = com.android.wm.shell.hierarchy.ContainerHierarchy()
        val mockUpdateRequester = mock<com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester>()
        val containerManager = SplitHierarchyManager(context, mockUpdateRequester)
        layoutManager = SplitLayoutManager(context, hierarchy, containerManager, dividerWindowWidthDp = 25)
    }

    private fun initializePositions(rootBounds: Rect, splitVertically: Boolean) {
        if (splitVertically) {
            context.resources.configuration.windowConfiguration.setMaxBounds(Rect(0, 0, 2000, 1000))
        } else {
            context.resources.configuration.windowConfiguration.setMaxBounds(Rect(0, 0, 1000, 2000))
        }
        layoutManager = Mockito.spy(layoutManager)
        Mockito.doReturn(splitVertically).`when`(layoutManager).isLeftRightSplit(
            ArgumentMatchers.anyInt(),
            anyRect()
        )
        layoutManager.dividerController.verticalDividerPositions[0] = rootBounds.width() / 2f
        layoutManager.dividerController.horizontalDividerPositions[0] = rootBounds.height() / 2f
    }

    private fun anyRect(): Rect {
        ArgumentMatchers.any(Rect::class.java)
        return Rect()
    }

    @Test
    fun testInitialize_setsCorrectCenterPositions() {
        val rootBounds = Rect(0, 0, 1000, 2000)
        initializePositions(rootBounds, splitVertically = true)

        assertThat(layoutManager.dividerController.verticalDividerPositions[0]).isEqualTo(500f)
        assertThat(layoutManager.dividerController.horizontalDividerPositions[0]).isEqualTo(1000f)
    }

    @Test
    fun testCalculateLayout_countOne_returnsFullscreenBounds() {
        val rootBounds = Rect(0, 0, 1000, 2000)
        initializePositions(rootBounds, splitVertically = true)

        val result = layoutManager.calculateLayout(rootBounds, count = 1)

        assertThat(result.childBounds).hasSize(1)
        assertThat(result.childBounds[0]).isEqualTo(rootBounds)
        assertThat(result.shouldShowVerticalDivider).isFalse()
        assertThat(result.shouldShowHorizontalDivider).isFalse()
    }

    @Test
    fun testCalculateLayout_countTwoVertical_splitsLeftRight() {
        val rootBounds = Rect(0, 0, 1800, 2000)
        initializePositions(rootBounds, splitVertically = true) // vertical divider splits left/right

        val result = layoutManager.calculateLayout(rootBounds, count = 2)

        assertThat(result.childBounds).hasSize(2)
        // Left app: 0 to (900 - 31) = 869
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 869, 2000))
        // Right app: (900 + 31) = 931 to 1800
        assertThat(result.childBounds[1]).isEqualTo(Rect(931, 0, 1800, 2000))

        assertThat(result.shouldShowVerticalDivider).isTrue()
        assertThat(result.verticalDividerBounds).isEqualTo(Rect(869, 0, 931, 2000))
        assertThat(result.shouldShowHorizontalDivider).isFalse()
    }

    @Test
    fun testCalculateLayout_countTwoHorizontal_splitsTopBottom() {
        val rootBounds = Rect(0, 0, 1000, 2000)
        initializePositions(rootBounds, splitVertically = false) // horizontal divider splits top/bottom

        val result = layoutManager.calculateLayout(rootBounds, count = 2)

        assertThat(result.childBounds).hasSize(2)
        // Top app: 0 to (1000 - 31) = 969
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 1000, 969))
        // Bottom app: (1000 + 31) = 1031 to 2000
        assertThat(result.childBounds[1]).isEqualTo(Rect(0, 1031, 1000, 2000))

        assertThat(result.shouldShowHorizontalDivider).isTrue()
        assertThat(result.horizontalDividerBounds).isEqualTo(Rect(0, 969, 1000, 1031))
        assertThat(result.shouldShowVerticalDivider).isFalse()
    }

    @Test
    fun testCalculateLayout_countThreeVertical_splitsLeftTopBottomRight() {
        val rootBounds = Rect(0, 0, 1800, 2000)
        initializePositions(rootBounds, splitVertically = true)

        val result = layoutManager.calculateLayout(rootBounds, count = 3)

        assertThat(result.childBounds).hasSize(3)
        // Left column splits top/bottom:
        // Top-left: x=[0..869], y=[0..969]
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 869, 969))
        // Bottom-left: x=[0..869], y=[1031..2000]
        assertThat(result.childBounds[1]).isEqualTo(Rect(0, 1031, 869, 2000))
        // Right column: x=[931..1800], y=[0..2000]
        assertThat(result.childBounds[2]).isEqualTo(Rect(931, 0, 1800, 2000))

        assertThat(result.shouldShowVerticalDivider).isTrue()
        assertThat(result.verticalDividerBounds).isEqualTo(Rect(869, 0, 931, 2000))
        assertThat(result.shouldShowHorizontalDivider).isTrue()
        // Horizontal divider cropped to left column width
        assertThat(result.horizontalDividerBounds).isEqualTo(Rect(0, 969, 869, 1031))

        // Horizontal divider cropped to end at vertical divider position
        assertThat(result.horizontalDividerCrop).isEqualTo(Rect(0, 0, 870, dividerWidth))
        assertThat(result.verticalDividerCrop).isNull()
    }

    @Test
    fun testCalculateLayout_countThreeHorizontal_splitsTopLeftRightBottom() {
        val rootBounds = Rect(0, 0, 1000, 2000)
        initializePositions(rootBounds, splitVertically = false) // horizontal divider splits top/bottom first

        val result = layoutManager.calculateLayout(rootBounds, count = 3)

        assertThat(result.childBounds).hasSize(3)
        // Top-left: x=[0..469], y=[0..969]
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 469, 969))
        // Top-right: x=[531..1000], y=[0..969]
        assertThat(result.childBounds[1]).isEqualTo(Rect(531, 0, 1000, 969))
        // Bottom row: x=[0..1000], y=[1031..2000]
        assertThat(result.childBounds[2]).isEqualTo(Rect(0, 1031, 1000, 2000))

        assertThat(result.shouldShowHorizontalDivider).isTrue()
        assertThat(result.horizontalDividerBounds).isEqualTo(Rect(0, 969, 1000, 1031))
        assertThat(result.shouldShowVerticalDivider).isTrue()
        // Vertical divider cropped to top row height
        assertThat(result.verticalDividerBounds).isEqualTo(Rect(469, 0, 531, 969))

        // Vertical divider cropped to end at horizontal divider position
        assertThat(result.verticalDividerCrop).isEqualTo(Rect(0, 0, dividerWidth, 969))
        assertThat(result.horizontalDividerCrop).isNull()
    }

    @Test
    fun testCalculateLayout_threeAppVerticalColumns_splitsSideBySide() {
        val rootBounds = Rect(0, 0, 900, 1000)
        initializePositions(rootBounds, splitVertically = true)

        // Set 2 vertical divider positions:
        // Divider 0 at 300, Divider 1 at 600
        layoutManager.dividerController.verticalDividerPositions[0] = 300f
        layoutManager.dividerController.verticalDividerPositions[1] = 600f

        val tree = SplitLayoutNode.Branch(
            isLeftRight = true,
            children = listOf(
                SplitLayoutNode.Leaf(0),
                SplitLayoutNode.Leaf(1),
                SplitLayoutNode.Leaf(2)
            )
        )

        val result = layoutManager.calculateLayout(rootBounds, count = 3, customTree = tree)

        assertThat(result.childBounds).hasSize(3)
        // Col 0: 0 to (300 - 31) = 269
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 269, 1000))
        // Col 1: (300 + 31) = 331 to (600 - 31) = 569
        assertThat(result.childBounds[1]).isEqualTo(Rect(331, 0, 569, 1000))
        // Col 2: (600 + 31) = 631 to 900
        assertThat(result.childBounds[2]).isEqualTo(Rect(631, 0, 900, 1000))
    }

    @Test
    fun testCalculateLayout_threeAppHorizontalRows_splitsStacked() {
        val rootBounds = Rect(0, 0, 1000, 900)
        initializePositions(rootBounds, splitVertically = false)

        // Set 2 horizontal divider positions:
        // Divider 0 at 300, Divider 1 at 600
        layoutManager.dividerController.horizontalDividerPositions[0] = 300f
        layoutManager.dividerController.horizontalDividerPositions[1] = 600f

        val tree = SplitLayoutNode.Branch(
            isLeftRight = false,
            children = listOf(
                SplitLayoutNode.Leaf(0),
                SplitLayoutNode.Leaf(1),
                SplitLayoutNode.Leaf(2)
            )
        )

        val result = layoutManager.calculateLayout(rootBounds, count = 3, customTree = tree)

        assertThat(result.childBounds).hasSize(3)
        // Row 0: 0 to (300 - 31) = 269
        assertThat(result.childBounds[0]).isEqualTo(Rect(0, 0, 1000, 269))
        // Row 1: (300 + 31) = 331 to (600 - 31) = 569
        assertThat(result.childBounds[1]).isEqualTo(Rect(0, 331, 1000, 569))
        // Row 2: (600 + 31) = 631 to 900
        assertThat(result.childBounds[2]).isEqualTo(Rect(0, 631, 1000, 900))
    }

    @Test
    fun testUpdatePositionOnDrag_clampsToOffset() {
        val rootBounds = Rect(0, 0, 1000, 2000)
        initializePositions(rootBounds, splitVertically = true)

        val mockRoot = mock<Container>()
        val mockChild = mock<Container>()
        val mockProps = mock<TaskContainerProperties>()
        whenever(mockRoot.props).thenReturn(mockProps)
        whenever(mockProps.bounds).thenReturn(android.graphics.RectF(rootBounds))
        layoutManager.dividerController.setRootsForTest(mockRoot, listOf(mockChild, mockChild))

        // Drag past minPositionOffset (200)
        layoutManager.dividerController.onDrag(isVerticalDivider = true, delta = -400, finished = false)
        assertThat(layoutManager.dividerController.verticalDividerPositions[0]).isEqualTo(200f)

        // Drag past max offset (1000 - 200 = 800)
        layoutManager.dividerController.onDrag(isVerticalDivider = true, delta = 800, finished = false)
        assertThat(layoutManager.dividerController.verticalDividerPositions[0]).isEqualTo(800f)
    }
}
