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

package com.android.wm.shell.windowdecor.caption.customizable

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityManager.TaskDescription
import android.graphics.Color
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
import android.view.WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.common.OPACITY_100
import com.android.wm.shell.windowdecor.common.OPACITY_55
import com.android.wm.shell.windowdecor.common.OPACITY_65
import com.android.wm.shell.windowdecor.common.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@SmallTest
@RunWith(AndroidJUnit4::class)
class HeaderThemeResolverTest : ShellTestCase() {

    @Test
    fun testGetCustomOccludingElements() {
        val elements = HeaderThemeResolver.getCustomOccludingElements(100, 150)
        assertEquals(2, elements.size)
        assertEquals(100, elements[0].width)
        assertEquals(OccludingElement.Alignment.START, elements[0].alignment)
        assertEquals(150, elements[1].width)
        assertEquals(OccludingElement.Alignment.END, elements[1].alignment)
    }

    @Test
    fun testShouldShowAppName() {
        assertEquals(true, HeaderThemeResolver.shouldShowAppName(HeaderType.DEFAULT))
        assertEquals(false, HeaderThemeResolver.shouldShowAppName(HeaderType.CUSTOM))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun testIsCustomizableHeader() {
        val taskInfo = RunningTaskInfo()
        val taskDescription = TaskDescription.Builder().build()
        taskDescription.topOpaqueSystemBarsAppearance =
            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
        taskInfo.taskDescription = taskDescription
        assertTrue(HeaderThemeResolver.isCustomHeader(taskInfo))

        val taskDescription2 = TaskDescription.Builder().build()
        taskDescription2.topOpaqueSystemBarsAppearance = 0
        taskInfo.taskDescription = taskDescription2
        assertFalse(HeaderThemeResolver.isCustomHeader(taskInfo))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun testIsCustomizableHeader_fullscreen_flagEnabled() {
        val taskInfo = RunningTaskInfo()
        taskInfo.configuration.windowConfiguration.windowingMode =
            android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
        val taskDescription = TaskDescription.Builder().build()
        taskDescription.topOpaqueSystemBarsAppearance =
            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
        taskInfo.taskDescription = taskDescription
        assertTrue(HeaderThemeResolver.isCustomHeader(taskInfo))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CUSTOM_HEADER_IN_FULLSCREEN)
    fun testIsCustomizableHeader_fullscreen_flagDisabled() {
        val taskInfo = RunningTaskInfo()
        taskInfo.configuration.windowConfiguration.windowingMode =
            android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
        val taskDescription = TaskDescription.Builder().build()
        taskDescription.topOpaqueSystemBarsAppearance =
            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
        taskInfo.taskDescription = taskDescription
        assertFalse(HeaderThemeResolver.isCustomHeader(taskInfo))
    }

    @Test
    fun testGetHeaderState() {
        val taskInfo = RunningTaskInfo()
        val taskDescription = TaskDescription.Builder().build()
        taskDescription.topOpaqueSystemBarsAppearance =
            APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or APPEARANCE_LIGHT_CAPTION_BARS
        taskInfo.taskDescription = taskDescription

        val headerStateCustom = HeaderThemeResolver.getHeaderState(taskInfo, true, Theme.DARK)
        assertEquals(HeaderType.CUSTOM, headerStateCustom.type)
        assertEquals(Theme.DARK, headerStateCustom.appTheme)
        assertEquals(true, headerStateCustom.isFocused)
        assertEquals(true, headerStateCustom.isAppearanceCaptionLight)

        val taskDescription2 = TaskDescription.Builder().build()
        taskDescription2.topOpaqueSystemBarsAppearance = 0
        taskInfo.taskDescription = taskDescription2

        val headerStateDefault = HeaderThemeResolver.getHeaderState(taskInfo, false, Theme.LIGHT)
        assertEquals(HeaderType.DEFAULT, headerStateDefault.type)
        assertEquals(Theme.LIGHT, headerStateDefault.appTheme)
        assertEquals(false, headerStateDefault.isFocused)
        assertEquals(false, headerStateDefault.isAppearanceCaptionLight)
    }

    @Test
    fun testGetHeaderStyle_customType_focused() {
        val lightColors = mock(ColorScheme::class.java)
        val darkColors = mock(ColorScheme::class.java)

        `when`(lightColors.onSecondaryContainer).thenReturn(ComposeColor(Color.BLACK))

        // When CUSTOM and focused, uses lightColors.onSecondaryContainer if
        // isAppearanceCaptionLight
        val headerStateLight =
            HeaderState(
                type = HeaderType.CUSTOM,
                appTheme = Theme.LIGHT,
                isFocused = true,
                isAppearanceCaptionLight = true,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleLight =
            HeaderThemeResolver.getHeaderStyle(headerStateLight, lightColors, darkColors)
        assertEquals(HeaderStyle.Background.Transparent, headerStyleLight.background)
        assertEquals(Color.BLACK, headerStyleLight.foreground.color)
        assertEquals(OPACITY_100, headerStyleLight.foreground.opacity)

        `when`(darkColors.onSurface).thenReturn(ComposeColor(Color.WHITE))

        val headerStateDark =
            HeaderState(
                type = HeaderType.CUSTOM,
                appTheme = Theme.DARK,
                isFocused = true,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleDark =
            HeaderThemeResolver.getHeaderStyle(headerStateDark, lightColors, darkColors)
        assertEquals(HeaderStyle.Background.Transparent, headerStyleDark.background)
        assertEquals(Color.WHITE, headerStyleDark.foreground.color)
        assertEquals(OPACITY_100, headerStyleDark.foreground.opacity)
    }

    @Test
    fun testGetHeaderStyle_customType_unfocused() {
        val lightColors = mock(ColorScheme::class.java)
        val darkColors = mock(ColorScheme::class.java)

        `when`(lightColors.onSecondaryContainer).thenReturn(ComposeColor(Color.BLACK))

        val headerStateLight =
            HeaderState(
                type = HeaderType.CUSTOM,
                appTheme = Theme.LIGHT,
                isFocused = false,
                isAppearanceCaptionLight = true,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleLight =
            HeaderThemeResolver.getHeaderStyle(headerStateLight, lightColors, darkColors)
        assertEquals(HeaderStyle.Background.Transparent, headerStyleLight.background)
        assertEquals(Color.BLACK, headerStyleLight.foreground.color)
        assertEquals(OPACITY_65, headerStyleLight.foreground.opacity)

        `when`(darkColors.onSurface).thenReturn(ComposeColor(Color.WHITE))

        val headerStateDark =
            HeaderState(
                type = HeaderType.CUSTOM,
                appTheme = Theme.DARK,
                isFocused = false,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleDark =
            HeaderThemeResolver.getHeaderStyle(headerStateDark, lightColors, darkColors)
        assertEquals(HeaderStyle.Background.Transparent, headerStyleDark.background)
        assertEquals(Color.WHITE, headerStyleDark.foreground.color)
        assertEquals(OPACITY_55, headerStyleDark.foreground.opacity)
    }

    @Test
    fun testGetHeaderStyle_defaultType_focused() {
        val lightColors = mock(ColorScheme::class.java)
        val darkColors = mock(ColorScheme::class.java)

        `when`(lightColors.secondaryContainer).thenReturn(ComposeColor(Color.LTGRAY))
        `when`(lightColors.onSecondaryContainer).thenReturn(ComposeColor(Color.BLACK))

        val headerStateLight =
            HeaderState(
                type = HeaderType.DEFAULT,
                appTheme = Theme.LIGHT,
                isFocused = true,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleLight =
            HeaderThemeResolver.getHeaderStyle(headerStateLight, lightColors, darkColors)
        assertEquals(
            Color.LTGRAY,
            (headerStyleLight.background as HeaderStyle.Background.Opaque).color,
        )
        assertEquals(Color.BLACK, headerStyleLight.foreground.color)
        assertEquals(OPACITY_100, headerStyleLight.foreground.opacity)

        `when`(darkColors.surfaceContainerHigh).thenReturn(ComposeColor(Color.DKGRAY))
        `when`(darkColors.onSurface).thenReturn(ComposeColor(Color.WHITE))

        val headerStateDark =
            HeaderState(
                type = HeaderType.DEFAULT,
                appTheme = Theme.DARK,
                isFocused = true,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleDark =
            HeaderThemeResolver.getHeaderStyle(headerStateDark, lightColors, darkColors)
        assertEquals(
            Color.DKGRAY,
            (headerStyleDark.background as HeaderStyle.Background.Opaque).color,
        )
        assertEquals(Color.WHITE, headerStyleDark.foreground.color)
        assertEquals(OPACITY_100, headerStyleDark.foreground.opacity)
    }

    @Test
    fun testGetHeaderStyle_defaultType_unfocused() {
        val lightColors = mock(ColorScheme::class.java)
        val darkColors = mock(ColorScheme::class.java)

        `when`(lightColors.surfaceContainerLow).thenReturn(ComposeColor(Color.LTGRAY))
        `when`(lightColors.onSecondaryContainer).thenReturn(ComposeColor(Color.BLACK))

        val headerStateLight =
            HeaderState(
                type = HeaderType.DEFAULT,
                appTheme = Theme.LIGHT,
                isFocused = false,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleLight =
            HeaderThemeResolver.getHeaderStyle(headerStateLight, lightColors, darkColors)
        assertEquals(
            Color.LTGRAY,
            (headerStyleLight.background as HeaderStyle.Background.Opaque).color,
        )
        assertEquals(Color.BLACK, headerStyleLight.foreground.color)
        assertEquals(OPACITY_65, headerStyleLight.foreground.opacity)

        `when`(darkColors.surfaceDim).thenReturn(ComposeColor(Color.DKGRAY))
        `when`(darkColors.onSurface).thenReturn(ComposeColor(Color.WHITE))

        val headerStateDark =
            HeaderState(
                type = HeaderType.DEFAULT,
                appTheme = Theme.DARK,
                isFocused = false,
                isAppearanceCaptionLight = false,
                isCoveredByTransparentActivity = false,
            )
        val headerStyleDark =
            HeaderThemeResolver.getHeaderStyle(headerStateDark, lightColors, darkColors)
        assertEquals(
            Color.DKGRAY,
            (headerStyleDark.background as HeaderStyle.Background.Opaque).color,
        )
        assertEquals(Color.WHITE, headerStyleDark.foreground.color)
        assertEquals(OPACITY_55, headerStyleDark.foreground.opacity)
    }
}
