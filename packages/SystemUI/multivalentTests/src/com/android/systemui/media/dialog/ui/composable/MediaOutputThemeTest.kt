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

package com.android.systemui.media.dialog.ui.composable

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.media.dialog.MediaOutputColorScheme as LegacyMediaOutputColorScheme
import com.android.systemui.monet.ColorScheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputThemeTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun mediaOutputTheme_providesColorSchemeFromSeed() {
        val seedColor = 0xFF00FF00.toInt()
        val seedColors = listOf(seedColor)
        var isDarkTheme: Boolean? = null
        var capturedColorScheme: MediaOutputColorScheme? = null

        composeTestRule.setContent {
            isDarkTheme = isSystemInDarkTheme()
            MediaOutputTheme(seedColors = seedColors) {
                capturedColorScheme = LocalMediaOutputColorScheme.current
            }
        }

        assertThat(capturedColorScheme).isNotNull()
        val expectedLegacyScheme =
            LegacyMediaOutputColorScheme.fromDynamicColors(ColorScheme(seedColor, isDarkTheme!!))
        assertThat(capturedColorScheme?.primary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getPrimary())
        assertThat(capturedColorScheme?.secondary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getSecondary())
    }

    @Test
    fun mediaOutputTheme_emptySeedColors_fallsBackToSystem() {
        val expectedLegacyScheme = LegacyMediaOutputColorScheme.fromSystemColors(context)
        var capturedColorScheme: MediaOutputColorScheme? = null

        composeTestRule.setContent {
            MediaOutputTheme(seedColors = emptyList()) {
                capturedColorScheme = LocalMediaOutputColorScheme.current
            }
        }

        assertThat(capturedColorScheme).isNotNull()
        assertThat(capturedColorScheme?.primary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getPrimary())
        assertThat(capturedColorScheme?.secondary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getSecondary())
    }

    @Test
    fun mediaOutputTheme_darkModeEnabled_providesColorSchemeWithDarkMode() {
        val seedColor = 0xFF00FF00.toInt()
        val seedColors = listOf(seedColor)
        val expectedLegacyScheme =
            LegacyMediaOutputColorScheme.fromDynamicColors(
                ColorScheme(seedColor, /* darkTheme= */ true)
            )
        var capturedColorScheme: MediaOutputColorScheme? = null

        composeTestRule.setContent {
            val configuration =
                Configuration(context.resources.configuration).apply {
                    uiMode =
                        (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            Configuration.UI_MODE_NIGHT_YES
                }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MediaOutputTheme(seedColors = seedColors) {
                    capturedColorScheme = LocalMediaOutputColorScheme.current
                }
            }
        }

        assertThat(capturedColorScheme).isNotNull()
        assertThat(capturedColorScheme?.primary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getPrimary())
        assertThat(capturedColorScheme?.secondary?.toArgb())
            .isEqualTo(expectedLegacyScheme.getSecondary())
    }
}
