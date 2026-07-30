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

package com.android.systemui.wallpaper

import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class WallpaperColorsWrapperTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val Kosmos.underTest by Fixture { realWallpaperColorsWrapper }

    @Test
    fun fromDrawableOptimized_bitmapDrawable() = kosmos.runTest {
        val drawable = createBitmap(10, 10).toDrawable(context.resources)

        val wallpaperColors = underTest.fromDrawableOptimized(drawable)

        assertThat(wallpaperColors).isNotNull()
    }

    @Test
    fun fromDrawableOptimized_colorDrawable() = kosmos.runTest {
        val drawable = Color.RED.toDrawable()

        val wallpaperColors = underTest.fromDrawableOptimized(drawable)

        assertThat(wallpaperColors).isNotNull()
    }
}
