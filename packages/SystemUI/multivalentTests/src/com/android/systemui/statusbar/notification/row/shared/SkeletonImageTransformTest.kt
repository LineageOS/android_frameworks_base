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
 * distributed under the License is distributed on an "AS License" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.notification.row.shared

import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.VectorDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.core.graphics.drawable.toDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SkeletonImageTransformTest : SysuiTestCase() {

    private lateinit var mTransform: SkeletonImageTransform

    @Before
    fun setUp() {
        mTransform = SkeletonImageTransform(context)
    }

    // --- Legacy Path Tests (Flag Disabled) ---

    @Test
    @DisableFlags(Flags.FLAG_AOD_MONOCHROME_ICON_REFACTOR)
    fun transformDrawable_flagDisabled_whenGrayscale_returnsNotNull() {
        val vector = VectorDrawable()
        val result = mTransform.transformDrawable(vector)
        assertThat(result).isSameInstanceAs(vector)
    }

    @Test
    @DisableFlags(Flags.FLAG_AOD_MONOCHROME_ICON_REFACTOR)
    fun transformDrawable_flagDisabled_whenNotGrayscale_returnsNull() {
        val colorDrawable = Color.RED.toDrawable()
        val result = mTransform.transformDrawable(colorDrawable)
        assertThat(result).isNull()
    }

    // --- New Path Tests (Flag Enabled) ---

    @Test
    @EnableFlags(Flags.FLAG_AOD_MONOCHROME_ICON_REFACTOR)
    fun transformDrawable_flagEnabled_returnsMonochromeFromAdaptiveDrawable() {
        val background = Color.RED.toDrawable()
        val foreground = Color.BLUE.toDrawable()
        val monochrome = Color.GREEN.toDrawable()
        val adaptive = AdaptiveIconDrawable(background, foreground, monochrome)
        val result = mTransform.transformDrawable(adaptive)
        assertThat(result).isSameInstanceAs(monochrome)
    }

    @Test
    @EnableFlags(Flags.FLAG_AOD_MONOCHROME_ICON_REFACTOR)
    fun transformDrawable_sequentialCallsOnSharedResource_doesNotPolluteSharedConstantState() {
        val drawable1 = context.getDrawable(R.drawable.ic_access_time)!!
        val drawable2 = context.getDrawable(R.drawable.ic_access_time)!!

        val result1 = mTransform.transformDrawable(drawable1)
        assertThat(result1).isNotNull()
        val result2 = mTransform.transformDrawable(drawable2)
        assertThat(result2).isNotNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_AOD_MONOCHROME_ICON_REFACTOR)
    fun transformDrawable_flagEnabled_whenNoTransparency_returnsNull() {
        val background = Color.RED.toDrawable()
        val foreground = context.getDrawable(R.drawable.ic_access_time)
        val adaptive = AdaptiveIconDrawable(background, foreground)
        val result = mTransform.transformDrawable(adaptive)
        assertThat(result).isNull()
    }
}
