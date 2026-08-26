/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class VisualizerLayoutEngineTest : SysuiTestCase() {

    private lateinit var layoutEngine: VisualizerLayoutEngine

    @Before
    fun setUp() {
        layoutEngine = VisualizerLayoutEngine()
    }

    @Test
    fun computeLayout_shortContent_bounded_sizesToNaturalHeight() {
        val width = 400
        val height = 160
        val maxHeight = 300

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = height,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isFalse()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_shortContent_unbounded_sizesToNaturalHeight() {
        val width = 400
        val height = 160

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = height,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isFalse()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_longContent_bounded_capsAtMaxHeight() {
        val width = 400
        val naturalHeight = 600
        val maxHeight = 300

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = naturalHeight,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = naturalHeight,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(maxHeight)
        assertThat(result.needsHorizontalScroll).isFalse()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_longContent_unbounded_expandsToFullNaturalHeight() {
        val width = 400
        val height = 600

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = height,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = height,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isFalse()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_scrollingContent_bounded_matchParentHeight_sizesToMaxHeight() {
        val width = 400
        val maxHeight = 300

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = 160,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = ViewGroup.LayoutParams.MATCH_PARENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(maxHeight)
        assertThat(result.needsHorizontalScroll).isFalse()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_fixedWidthOverflow_enablesHorizontalScrollAndPreservesWidth() {
        val contentWidth = 1000
        val maxWidth = 400
        val height = 500

        val view =
            createCustomView(
                naturalWidth = contentWidth,
                naturalHeight = height,
                widthParam = contentWidth,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(maxWidth)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isTrue()
        assertThat(result.childLayoutParams.width).isEqualTo(contentWidth)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_wrapContentWidthOverflow_enablesHorizontalScroll() {
        val contentWidth = 800
        val maxWidth = 400
        val height = 400

        val view =
            createCustomView(
                naturalWidth = contentWidth,
                naturalHeight = height,
                widthParam = ViewGroup.LayoutParams.WRAP_CONTENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(maxWidth)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isTrue()
        assertThat(result.childLayoutParams.width).isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(result.childLayoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun computeLayout_unspecifiedWidth_doesNotEnableHorizontalScroll() {
        val width = 1000
        val height = 500

        val view =
            createCustomView(
                naturalWidth = width,
                naturalHeight = height,
                widthParam = width,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(width)
        assertThat(result.surfaceHeight).isEqualTo(height)
        assertThat(result.needsHorizontalScroll).isFalse()
    }

    @Test
    fun computeLayout_emptyView_unspecifiedSpecs_sizesToNaturalSize() {
        val expectedSize = 0

        val view =
            createCustomView(
                naturalWidth = expectedSize,
                naturalHeight = expectedSize,
                widthParam = ViewGroup.LayoutParams.WRAP_CONTENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(350, MeasureSpec.UNSPECIFIED),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(200, MeasureSpec.UNSPECIFIED),
            )

        assertThat(result.surfaceWidth).isEqualTo(expectedSize)
        assertThat(result.surfaceHeight).isEqualTo(expectedSize)
    }

    @Test
    fun computeLayout_emptyView_boundedSpecs_sizesToNaturalZeroSize() {
        val expectedSize = 0
        val maxWidth = 350
        val maxHeight = 200

        val view =
            createCustomView(
                naturalWidth = expectedSize,
                naturalHeight = expectedSize,
                widthParam = ViewGroup.LayoutParams.WRAP_CONTENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            layoutEngine.computeLayout(
                view = view,
                clientWidthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                clientHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST),
            )

        assertThat(result.surfaceWidth).isEqualTo(expectedSize)
        assertThat(result.surfaceHeight).isEqualTo(expectedSize)
    }

    private fun createCustomView(
        naturalWidth: Int,
        naturalHeight: Int,
        widthParam: Int,
        heightParam: Int,
    ): View {
        return object : View(mContext) {
            init {
                layoutParams = FrameLayout.LayoutParams(widthParam, heightParam)
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(naturalWidth, naturalHeight)
            }
        }
    }
}
