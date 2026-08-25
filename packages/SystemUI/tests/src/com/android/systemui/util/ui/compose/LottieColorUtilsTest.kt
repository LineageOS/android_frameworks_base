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

package com.android.systemui.util.ui.compose

import android.graphics.ColorFilter
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.airbnb.lottie.compose.LottieDynamicProperty
import com.android.settingslib.widget.LottieColorUtils.DARK_TO_LIGHT_THEME_COLOR_MAP as SettingsLibLottieColorMap
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import kotlin.reflect.full.memberProperties
import kotlin.reflect.typeOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LottieColorUtilsTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun getDynamicPropertiesList_darkTheme_excludeMaterial_returnsEmptyList() {
        lateinit var dynamicPropertiesList: List<LottieDynamicProperty<ColorFilter>>

        composeTestRule.setContent {
            MaterialTheme {
                dynamicPropertiesList =
                    LottieColorUtils.getDynamicPropertiesList(
                        context = LocalContext.current,
                        colorScheme = MaterialTheme.colorScheme,
                        isDarkTheme = true,
                        includeMaterialColorProperties = false,
                    )
            }
        }

        assertThat(dynamicPropertiesList).isEmpty()
    }

    @Test
    fun getDynamicPropertiesList_lightTheme_excludeMaterial_returnsDarkToLightColorMapProperties() {
        lateinit var dynamicPropertiesList: List<LottieDynamicProperty<ColorFilter>>
        val darkToLightColorCount = SettingsLibLottieColorMap.size

        composeTestRule.setContent {
            MaterialTheme {
                dynamicPropertiesList =
                    LottieColorUtils.getDynamicPropertiesList(
                        context = LocalContext.current,
                        colorScheme = MaterialTheme.colorScheme,
                        isDarkTheme = false,
                        includeMaterialColorProperties = false,
                    )
            }
        }

        assertThat(dynamicPropertiesList).hasSize(darkToLightColorCount)
    }

    @Test
    fun getDynamicPropertiesList_darkTheme_includeMaterial_returnsOnlyMaterialColorProperties() {
        lateinit var dynamicPropertiesList: List<LottieDynamicProperty<ColorFilter>>
        lateinit var materialColorMap: Map<String, Color>
        var materialColorCount = 0

        composeTestRule.setContent {
            MaterialTheme {
                materialColorMap = LottieColorUtils.getMaterialColorMap(MaterialTheme.colorScheme)
                materialColorCount =
                    MaterialTheme.colorScheme::class.memberProperties.count { property ->
                        property.returnType == typeOf<Color>()
                    }
                dynamicPropertiesList =
                    LottieColorUtils.getDynamicPropertiesList(
                        context = LocalContext.current,
                        colorScheme = MaterialTheme.colorScheme,
                        isDarkTheme = true,
                        includeMaterialColorProperties = true,
                    )
            }
        }

        assertThat(materialColorCount).isGreaterThan(0)
        assertThat(materialColorMap).hasSize(materialColorCount)
        assertThat(dynamicPropertiesList).hasSize(materialColorCount)
    }

    @Test
    fun getDynamicPropertiesList_lightTheme_includeMaterial_returnsDarkToLightAndMaterialProperties() {
        lateinit var dynamicPropertiesList: List<LottieDynamicProperty<ColorFilter>>
        lateinit var materialColorMap: Map<String, Color>
        val darkToLightColorCount = SettingsLibLottieColorMap.size
        var materialColorCount = 0

        composeTestRule.setContent {
            MaterialTheme {
                materialColorMap = LottieColorUtils.getMaterialColorMap(MaterialTheme.colorScheme)
                materialColorCount =
                    MaterialTheme.colorScheme::class.memberProperties.count { property ->
                        property.returnType == typeOf<Color>()
                    }
                dynamicPropertiesList =
                    LottieColorUtils.getDynamicPropertiesList(
                        context = LocalContext.current,
                        colorScheme = MaterialTheme.colorScheme,
                        isDarkTheme = false,
                        includeMaterialColorProperties = true,
                    )
            }
        }

        assertThat(materialColorCount).isGreaterThan(0)
        assertThat(materialColorMap).hasSize(materialColorCount)
        assertThat(dynamicPropertiesList).hasSize(darkToLightColorCount + materialColorCount)
    }
}
