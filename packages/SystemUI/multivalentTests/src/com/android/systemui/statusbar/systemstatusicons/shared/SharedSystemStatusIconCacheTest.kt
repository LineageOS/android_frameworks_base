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

package com.android.systemui.statusbar.systemstatusicons.shared

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class SharedSystemStatusIconCacheTest : SysuiTestCase() {

    private val context: Context = mock()
    private val drawable: Drawable = mock()

    private lateinit var cache: SharedSystemStatusIconCache

    @Before
    fun setUp() {
        whenever(context.getDrawable(123)).doReturn(drawable)
        whenever(drawable.intrinsicWidth).doReturn(10)
        whenever(drawable.intrinsicHeight).doReturn(10)

        cache = SharedSystemStatusIconCache(context)
    }

    @Test
    fun getIconBitmap_cachesResult() {
        val bitmap1 = cache.getIconBitmap(123, 10)
        val bitmap2 = cache.getIconBitmap(123, 10)

        assertThat(bitmap1).isSameInstanceAs(bitmap2)
    }

    @Test
    fun getIconBitmap_differentResources_differentBitmaps() {
        val drawable2: Drawable = mock()
        whenever(context.getDrawable(456)).doReturn(drawable2)
        whenever(drawable2.intrinsicWidth).doReturn(20)
        whenever(drawable2.intrinsicHeight).doReturn(20)

        val bitmap1 = cache.getIconBitmap(123, 10)
        val bitmap2 = cache.getIconBitmap(456, 20)

        assertThat(bitmap1).isNotSameInstanceAs(bitmap2)
    }
}
