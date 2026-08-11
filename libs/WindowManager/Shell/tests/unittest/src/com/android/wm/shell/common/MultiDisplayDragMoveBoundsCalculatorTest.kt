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
package com.android.wm.shell.common

import android.content.res.Configuration
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableResources
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.MultiDisplayTestUtil.TestDisplay
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Tests for [MultiDisplayDragMoveBoundsCalculator].
 *
 * Build/Install/Run: atest WMShellUnitTests:MultiDisplayDragMoveBoundsCalculatorTest
 */
class MultiDisplayDragMoveBoundsCalculatorTest : ShellTestCase() {
    @get:Rule val mSetFlagsRule = SetFlagsRule()

    private lateinit var resources: TestableResources
    private val ASPECT_RATIO_TOLERANCE = 0.05f
    private var originalConfiguration: Configuration? = null

    @Before
    fun setUp() {
        resources = mContext.getOrCreateTestableResources()
        originalConfiguration = Configuration(resources.resources.configuration)
        val configuration = Configuration()
        configuration.uiMode = 0
        resources.overrideConfiguration(configuration)
    }

    @After
    fun tearDown() {
        if (originalConfiguration != null) {
            resources.overrideConfiguration(originalConfiguration)
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun testCalculateGlobalDpBoundsForDrag() {
        val repositionStartPoint = PointF(20f, 40f)
        val boundsAtDragStart = Rect(10, 20, 110, 120)
        val x = 300f
        val y = 400f
        val displayLayout0 = TestDisplay.DISPLAY_0.getSpyDisplayLayout(resources.resources)
        val displayLayout1 = TestDisplay.DISPLAY_1.getSpyDisplayLayout(resources.resources)

        val actualBoundsDp =
            MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                displayLayout0,
                repositionStartPoint,
                boundsAtDragStart,
                displayLayout1,
                x,
                y,
            )

        val expectedBoundsDp = RectF(240f, -820f, 340f, -720f)
        assertEquals(expectedBoundsDp, actualBoundsDp)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun testConvertGlobalDpToLocalPxForRect() {
        val displayLayout = TestDisplay.DISPLAY_1.getSpyDisplayLayout(resources.resources)

        val rectDp = RectF(150f, -350f, 300f, -250f)

        val actualBoundsPx =
            MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                rectDp,
                displayLayout,
            )

        val expectedBoundsPx = Rect(100, 1300, 400, 1500)
        assertEquals(expectedBoundsPx, actualBoundsPx)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nullDisplayLayout_returnsOriginalBounds() {
        val originalBounds = Rect(10, 20, 110, 120)
        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout = null,
                isResizeable = false,
                pointerX = 50f,
                captionInsets = 0,
            )
        assertEquals(originalBounds, result)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_fullyContained_returnsOriginalBounds() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // Fits well within DISPLAY + overhang
        val originalBounds = Rect(10, 20, 110, 120)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = true,
                pointerX = 50f,
                captionInsets = 0,
            )

        assertEquals(originalBounds, result)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizeableFullyContained_returnsOriginalBounds() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // Fits well within DISPLAY + overhang
        val originalBounds = Rect(10, 20, 110, 120)
        val captionInsetsPx = 10

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 50f,
                captionInsets = captionInsetsPx,
            )

        assertEquals(originalBounds, result)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_resizableExceedsOverhang_returnsIntersection() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // Window bounds exceeds right and bottom of overhang
        val originalBounds = Rect(10, 20, 250, 400)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = true,
                pointerX = 10f,
                captionInsets = 0,
            )

        val expectedBounds = Rect(10, 20, 124, 324)
        assertEquals(expectedBounds, result)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizableTopEdgeContained_scaleBasedOnPointer() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // width=50, height=100, exceeding bottom.
        val originalBounds = Rect(10, 254, 60, 354)
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 40f,
                captionInsets = captionInsetsPx,
            )

        // width=34, height=70
        val expectedBounds = Rect(20, 254, 54, 324)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizableTopLeftCornerInside_scaleBasedOnTopLeftCorner() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // width=88, height=100, exceeding right.
        val originalBounds = Rect(80, 100, 168, 200)
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 100f,
                captionInsets = captionInsetsPx,
            )

        // width=44, height=55
        val expectedBounds = Rect(80, 100, 124, 155)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizableTopRightCornerInside_scaleBasedOnTopRightCorner() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // width=106, height=200, exceeding left and bottom.
        val originalBounds = Rect(-30, 224, 76, 424)
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 100f,
                captionInsets = captionInsetsPx,
            )

        // width=50, height=100
        val expectedBounds = Rect(26, 224, 76, 324)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizableBothTopCornersOutsideHeightLimited_scaleBasedOnPointer() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // width=180, height=200, exceeding left, right and bottom.
        val originalBounds = Rect(-30, 224, 150, 424)
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 40f,
                captionInsets = captionInsetsPx,
            )

        // width=86, height=100
        val expectedBounds = Rect(7, 224, 93, 324)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizableBothTopCornersOutsideWidthLimited_scaleToFitDisplay() {
        // displayBounds: (0, 0, 100, 300), displayBoundsOverhang: (-24, -24, 124, 324)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        // width=296, height=100, exceeding left, right and bottom.
        val originalBounds = Rect(-30, 54, 266, 154)
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 40f,
                captionInsets = captionInsetsPx,
            )

        // width=148, height=55
        val expectedBounds = Rect(-24, 54, 124, 109)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_resizableLargerThanDisplay_capsSizeOnly() {
        // displayBounds: (0, 0, 100, 300)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        val originalBounds = Rect(10, 20, 210, 420) // width=200, height=400
        val pointerX = 110f // center of original window

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = true,
                pointerX = pointerX,
                captionInsets = 10,
            )

        // newWidth = min(200, maxWidth=100) = 100
        // newHeight = min(400, maxHeight=stableBounds.height())
        // relativePointerX = (110 - 10) / 200 = 0.5
        // newLeft = 110 - (100 * 0.5) = 60
        // newTop = oldTop = 20
        val stableBounds = Rect()
        displayLayout.getStableBounds(stableBounds)
        val expectedBounds = Rect(60, 20, 160, 20 + stableBounds.height())
        assertEquals(expectedBounds, result)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_resizableSmallerThanDisplay_returnsOriginal() {
        // displayBounds: (0, 0, 100, 300)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        val originalBounds = Rect(10, 20, 90, 120) // width=80, height=100, fits display
        val pointerX = 50f

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = true,
                pointerX = pointerX,
                captionInsets = 10,
            )

        // fits dimensions, return original bounds even if partially off-screen (though here it's
        // on-screen)
        assertEquals(originalBounds, result)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHRINK_WINDOW_TO_DISPLAY_SIZE_ON_DRAG)
    fun constrainBoundsForDisplay_nonResizable_scalesSizeOnly() {
        // displayBounds: (0, 0, 100, 300)
        val displayLayout = TestDisplay.DISPLAY_3.getSpyDisplayLayout(resources.resources)
        val originalBounds = Rect(10, 20, 210, 420) // width=200, height=400
        val captionInsetsPx = 10
        val originalAspectRatio = calculateAspectRatio(originalBounds, captionInsetsPx)

        val result =
            MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                originalBounds,
                displayLayout,
                isResizeable = false,
                pointerX = 110f,
                captionInsets = captionInsetsPx,
            )

        // Non-resizable should scale to fit while preserving aspect ratio.
        // Scaling factor: min(100/200, 290/390) = 0.5
        // Result: width=100, height = 10 + (390 * 0.5) = 205
        // relativePointerX = 0.5
        // newLeft = 110 - (100 * 0.5) = 60
        // newTop = 20
        val expectedBounds = Rect(60, 20, 160, 225)
        assertEquals(expectedBounds, result)
        assertEquals(
            originalAspectRatio,
            calculateAspectRatio(expectedBounds, captionInsetsPx),
            ASPECT_RATIO_TOLERANCE,
        )
    }

    private fun calculateAspectRatio(bounds: Rect, captionInsets: Int): Float {
        val appBounds = Rect(bounds).apply { top += captionInsets }
        return maxOf(appBounds.height(), appBounds.width()) /
            minOf(appBounds.height(), appBounds.width()).toFloat()
    }
}
