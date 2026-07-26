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

package com.android.systemui

import android.animation.ArgbEvaluator
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DualToneHandlerTest : SysuiTestCase() {

    private lateinit var dualToneHandler: DualToneHandler

    @Before
    fun setUp() {
        dualToneHandler = DualToneHandler(context)
    }

    @Test
    fun getSingleColor_interpolatesLightAndDark() {
        val lightColor = dualToneHandler.getSingleColor(0f)
        val darkColor = dualToneHandler.getSingleColor(1f)
        val middleColor = dualToneHandler.getSingleColor(0.5f)

        assertThat(middleColor)
            .isEqualTo(ArgbEvaluator.getInstance().evaluate(0.5f, lightColor, darkColor) as Int)
    }

    @Test
    fun getBackgroundColor_interpolatesLightAndDark() {
        val lightBg = dualToneHandler.getBackgroundColor(0f)
        val darkBg = dualToneHandler.getBackgroundColor(1f)
        val middleBg = dualToneHandler.getBackgroundColor(0.5f)

        assertThat(middleBg)
            .isEqualTo(ArgbEvaluator.getInstance().evaluate(0.5f, lightBg, darkBg) as Int)
    }

    @Test
    fun getFillColor_interpolatesLightAndDark() {
        val lightFill = dualToneHandler.getFillColor(0f)
        val darkFill = dualToneHandler.getFillColor(1f)
        val middleFill = dualToneHandler.getFillColor(0.5f)

        assertThat(middleFill)
            .isEqualTo(ArgbEvaluator.getInstance().evaluate(0.5f, lightFill, darkFill) as Int)
    }
}
