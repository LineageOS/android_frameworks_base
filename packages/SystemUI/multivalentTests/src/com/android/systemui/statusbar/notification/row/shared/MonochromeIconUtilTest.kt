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

package com.android.systemui.statusbar.notification.row.shared

import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.VectorDrawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MonochromeIconUtilTest : SysuiTestCase() {

    @Test
    fun extractMonochromeDrawable_nullInput_returnsNull() {
        assertThat(MonochromeIconUtil.extractMonochromeDrawable(null)).isNull()
    }

    @Test
    fun extractMonochromeDrawable_adaptiveIconWithMonochrome_returnsMonochrome() {
        val background = Color.RED.toDrawable()
        val foreground = Color.BLUE.toDrawable()
        val monochrome = Color.GREEN.toDrawable()
        val adaptive = AdaptiveIconDrawable(background, foreground, monochrome)
        val result = MonochromeIconUtil.extractMonochromeDrawable(adaptive)
        assertThat(result).isSameInstanceAs(monochrome)
    }

    @Test
    fun extractMonochromeDrawable_adaptiveIconWithoutMonochrome_returnsNull() {
        val background = Color.RED.toDrawable()
        val foreground = Color.BLUE.toDrawable()
        val adaptive = AdaptiveIconDrawable(background, foreground, null)
        val result = MonochromeIconUtil.extractMonochromeDrawable(adaptive)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_wrappedAdaptiveIconWithMonochrome_returnsMonochrome() {
        val background = Color.RED.toDrawable()
        val foreground = Color.BLUE.toDrawable()
        val monochrome = Color.GREEN.toDrawable()
        val adaptive = AdaptiveIconDrawable(background, foreground, monochrome)
        val wrapper = InsetDrawable(adaptive, 0)
        val result = MonochromeIconUtil.extractMonochromeDrawable(wrapper)
        assertThat(result).isSameInstanceAs(monochrome)
    }

    @Test
    fun extractMonochromeDrawable_layerDrawableEmpty_returnsNull() {
        val layer = LayerDrawable(arrayOf())
        val result = MonochromeIconUtil.extractMonochromeDrawable(layer)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_preservesOriginalDrawableBounds() {
        val drawable = mContext.getDrawable(R.drawable.ic_access_time)!!
        val initialBounds = android.graphics.Rect(drawable.bounds)

        MonochromeIconUtil.extractMonochromeDrawable(drawable)

        assertThat(drawable.bounds).isEqualTo(initialBounds)
    }

    @Test
    fun extractMonochromeDrawable_wrappedNull_returnsNull() {
        val wrapper = InsetDrawable(null, 0)
        val result = MonochromeIconUtil.extractMonochromeDrawable(wrapper)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_layerDrawableMultiLayer_returnsNull() {
        val vector1 = VectorDrawable()
        val vector2 = VectorDrawable()
        val layer = LayerDrawable(arrayOf(vector1, vector2))
        val result = MonochromeIconUtil.extractMonochromeDrawable(layer)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_bitmapDrawableMonochrome_returnsDrawable() {
        val bitmapDrawable = createMonochromeBitmapDrawable()
        val result = MonochromeIconUtil.extractMonochromeDrawable(bitmapDrawable)
        assertThat(result).isSameInstanceAs(bitmapDrawable)
    }

    @Test
    fun extractMonochromeDrawable_bitmapDrawableNonMonochrome_returnsNull() {
        val bitmapDrawable = createNonMonochromeBitmapDrawable()
        val result = MonochromeIconUtil.extractMonochromeDrawable(bitmapDrawable)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_wrappedBitmapDrawableMonochrome_returnsWrapper() {
        val bitmapDrawable = createMonochromeBitmapDrawable()
        val wrapper = InsetDrawable(bitmapDrawable, 0)
        val result = MonochromeIconUtil.extractMonochromeDrawable(wrapper)
        assertThat(result).isSameInstanceAs(wrapper)
    }

    @Test
    fun extractMonochromeDrawable_unsupportedDrawable_returnsNull() {
        val drawable = Color.RED.toDrawable()
        val result = MonochromeIconUtil.extractMonochromeDrawable(drawable)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_vectorDrawableMonochrome_returnsDrawable() {
        val vector = mContext.getDrawable(R.drawable.ic_access_time)
        val result = MonochromeIconUtil.extractMonochromeDrawable(vector)
        assertThat(result).isSameInstanceAs(vector)
    }

    @Test
    fun extractMonochromeDrawable_nestedWrapperMonochrome_returnsWrapper() {
        val bitmapDrawable = createMonochromeBitmapDrawable()
        val wrapper1 = InsetDrawable(bitmapDrawable, 0)
        val wrapper2 = InsetDrawable(wrapper1, 0)
        val wrapper3 = InsetDrawable(wrapper2, 0)
        val result = MonochromeIconUtil.extractMonochromeDrawable(wrapper3)
        assertThat(result).isSameInstanceAs(wrapper3)
    }

    @Test
    fun extractMonochromeDrawable_deeplyNestedWrapperExceedsMaxDepth_returnsNull() {
        val bitmapDrawable = createMonochromeBitmapDrawable()
        var current: Drawable = bitmapDrawable
        repeat(10) { current = InsetDrawable(current, 0) }
        val result = MonochromeIconUtil.extractMonochromeDrawable(current)
        assertThat(result).isNull()
    }

    @Test
    fun extractMonochromeDrawable_nestedWrappedNull_returnsNull() {
        val wrapper = InsetDrawable(InsetDrawable(null, 0), 0)
        val result = MonochromeIconUtil.extractMonochromeDrawable(wrapper)
        assertThat(result).isNull()
    }

    private fun createMonochromeBitmapDrawable(): BitmapDrawable {
        val bitmap = createBitmap(64, 64)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint().apply { color = Color.RED }
        canvas.drawRect(12f, 12f, 52f, 52f, paint)
        return bitmap.toDrawable(mContext.resources)
    }

    private fun createNonMonochromeBitmapDrawable(): BitmapDrawable {
        val bitmap = createBitmap(64, 64)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint()
        paint.color = Color.RED
        canvas.drawRect(12f, 12f, 52f, 32f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(12f, 32f, 52f, 52f, paint)
        return bitmap.toDrawable(mContext.resources)
    }
}
