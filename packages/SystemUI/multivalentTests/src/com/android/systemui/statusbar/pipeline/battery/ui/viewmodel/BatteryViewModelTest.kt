/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.battery.ui.viewmodel

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class) // Required for bodyMediumEmphasized style
class BatteryViewModelTest : SysuiTestCase() {

    @get:Rule val rule = createComposeRule()

    @Test
    fun getStatusBarBatteryHeight_returnsDefaultHeight() {
        val density = context.resources.displayMetrics.density
        val fontScale = 1f

        // 13sp = 13 * density * fontScale (in pixels)
        overrideResource(R.dimen.status_bar_composable_icon_height_sp, 13f * density * fontScale)
        overrideResource(R.dimen.status_bar_icon_scale_factor, 1.0f)

        var height: Dp? = null
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalDensity provides Density(density = density, fontScale = fontScale),
            ) {
                height = BatteryViewModel.getStatusBarBatteryHeight()
            }
        }

        assertThat(height!!.value).isEqualTo(13f)
    }

    @Test
    fun getStatusBarBatteryTextStyle_scaleIsOne_returnsDefaultFontSize() {
        overrideResource(R.dimen.status_bar_icon_scale_factor, 1.0f)

        var actualTextStyle: TextStyle? = null
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalDensity provides Density(density = 1f, fontScale = 1f),
            ) {
                MaterialTheme(
                    typography =
                        Typography().copy(bodyMediumEmphasized = TextStyle(fontSize = 14.sp))
                ) {
                    actualTextStyle = BatteryViewModel.getStatusBarBatteryTextStyle()
                }
            }
        }
        assertThat(actualTextStyle!!.fontSize.value).isEqualTo(14f)
    }

    @Test
    fun getStatusBarBatteryTextStyle_scaleIsTwo_returnsScaledFontSize() {
        overrideResource(R.dimen.status_bar_icon_scale_factor, 2.0f)

        var actualTextStyle: TextStyle? = null
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalDensity provides Density(density = 1f, fontScale = 1f),
            ) {
                MaterialTheme(
                    typography =
                        Typography().copy(bodyMediumEmphasized = TextStyle(fontSize = 14.sp))
                ) {
                    actualTextStyle = BatteryViewModel.getStatusBarBatteryTextStyle()
                }
            }
        }
        assertThat(actualTextStyle!!.fontSize.value).isEqualTo(28f)
    }
}
