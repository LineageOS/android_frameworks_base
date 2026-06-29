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

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertFailsWith
import org.junit.runner.RunWith
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.drawable.toDrawable

@SmallTest
@RunWith(AndroidJUnit4::class)
class DrawableToBitmapUtilTest : SysuiTestCase() {

    @Test
    fun convertToBitmap_bitmapDrawable_returnsSameBitmap() {
        val originalBitmap = createBitmap(10, 10)
        val drawable = originalBitmap.toDrawable(mContext.resources)

        val result = DrawableToBitmapUtil.convertToBitmap(drawable)

        assertThat(result).isSameInstanceAs(originalBitmap)
    }

    @Test
    fun convertToBitmap_colorDrawable_withSize_returnsCorrectBitmap() {
        val drawable = Color.RED.toDrawable()

        val result = DrawableToBitmapUtil.convertToBitmap(drawable, 10)

        assertThat(result.width).isEqualTo(10)
        assertThat(result.height).isEqualTo(10)
        assertThat(result[0, 0]).isEqualTo(Color.RED)
    }

    @Test(expected = java.lang.IllegalArgumentException::class)
    fun convertToBitmap_noIntrinsicSize_noTargetSize_throws() {
        val drawable = Color.RED.toDrawable()

        DrawableToBitmapUtil.convertToBitmap(drawable)
    }

    @Test
    fun convertToBitmap_customDrawable_preservesBounds() {
        val drawable = Color.BLUE.toDrawable()
        val initialBounds = Rect(1, 2, 3, 4)
        drawable.bounds = initialBounds

        DrawableToBitmapUtil.convertToBitmap(drawable, 10)

        // Verify bounds were restored
        assertThat(drawable.bounds).isEqualTo(initialBounds)
    }

    @Test
    fun convertToBitmap_bitmapDrawable_largerThanMax_returnsScaledBitmap() {
        val originalBitmap = createBitmap(100, 50)
        val drawable = originalBitmap.toDrawable(mContext.resources)

        val result = DrawableToBitmapUtil.convertToBitmap(drawable, 50)

        assertThat(result.width).isEqualTo(50)
        assertThat(result.height).isEqualTo(25)
        assertThat(result).isNotSameInstanceAs(originalBitmap)
    }

    @Test
    fun convertToBitmap_bitmapDrawable_smallerThanMax_returnsSameBitmap() {
        val originalBitmap = createBitmap(30, 40)
        val drawable = originalBitmap.toDrawable(mContext.resources)

        val result = DrawableToBitmapUtil.convertToBitmap(drawable, 50)

        assertThat(result).isSameInstanceAs(originalBitmap)
    }

    @Test
    fun convertToBitmap_nonSquareDrawable_preservesAspectRatio() {
        val drawable = object : ColorDrawable(Color.GREEN) {
            override fun getIntrinsicWidth() = 120
            override fun getIntrinsicHeight() = 60
        }

        val result = DrawableToBitmapUtil.convertToBitmap(drawable, 40)

        assertThat(result.width).isEqualTo(40)
        assertThat(result.height).isEqualTo(20)
    }

    @Test
    fun convertToBitmap_withIntrinsicSize_noMax_returnsIntrinsicSize() {
        val drawable = object : ColorDrawable(Color.GREEN) {
            override fun getIntrinsicWidth() = 24
            override fun getIntrinsicHeight() = 12
        }

        val result = DrawableToBitmapUtil.convertToBitmap(drawable)

        assertThat(result.width).isEqualTo(24)
        assertThat(result.height).isEqualTo(12)
    }

    @Test
    fun convertToBitmap_withIntrinsicSize_smallerThanMax_returnsIntrinsicSize() {
        val drawable = object : ColorDrawable(Color.GREEN) {
            override fun getIntrinsicWidth() = 24
            override fun getIntrinsicHeight() = 12
        }

        val result = DrawableToBitmapUtil.convertToBitmap(drawable, 50)

        assertThat(result.width).isEqualTo(24)
        assertThat(result.height).isEqualTo(12)
    }

    @Test
    fun convertToBitmap_drawThrows_stillRestoresBounds() {
        val initialBounds = Rect(1, 2, 3, 4)
        val drawable = object : ColorDrawable(Color.GREEN) {
            override fun getIntrinsicWidth() = 10
            override fun getIntrinsicHeight() = 10
            override fun draw(canvas: Canvas) {
                throw RuntimeException("Simulated draw failure")
            }
        }
        drawable.bounds = initialBounds

        assertFailsWith<RuntimeException> {
            DrawableToBitmapUtil.convertToBitmap(drawable)
        }

        assertThat(drawable.bounds).isEqualTo(initialBounds)
    }
}