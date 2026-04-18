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
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class SharedSystemStatusIconCacheTest : SysuiTestCase() {

    @Mock private lateinit var context: Context
    @Mock private lateinit var drawable: Drawable

    private lateinit var cache: SharedSystemStatusIconCache

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        `when`(context.getDrawable(123)).thenReturn(drawable)
        `when`(drawable.intrinsicWidth).thenReturn(10)
        `when`(drawable.intrinsicHeight).thenReturn(10)

        cache = SharedSystemStatusIconCache(context)
    }

    @Test
    fun getIconBitmap_cachesResult() {
        val bitmap1 = cache.getIconBitmap(123)
        val bitmap2 = cache.getIconBitmap(123)

        assertThat(bitmap1).isSameInstanceAs(bitmap2)
    }

    @Test
    fun getIconBitmap_differentResources_differentBitmaps() {
        val drawable2 = mock(Drawable::class.java)
        `when`(context.getDrawable(456)).thenReturn(drawable2)
        `when`(drawable2.intrinsicWidth).thenReturn(20)
        `when`(drawable2.intrinsicHeight).thenReturn(20)

        val bitmap1 = cache.getIconBitmap(123)
        val bitmap2 = cache.getIconBitmap(456)

        assertThat(bitmap1).isNotSameInstanceAs(bitmap2)
    }
}
