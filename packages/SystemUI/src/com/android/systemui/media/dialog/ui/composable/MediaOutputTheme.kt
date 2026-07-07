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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.media.dialog.MediaOutputColorScheme as LegacyMediaOutputColorScheme
import com.android.systemui.monet.ColorScheme

/**
 * A theme wrapper for the Media Output Switcher that generates a dynamic color scheme based on the
 * provided wallpaper colors and the system's dark mode configuration.
 */
@Composable
fun MediaOutputTheme(seedColors: List<Int>, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isDarkTheme = isSystemInDarkTheme()

    val colorScheme =
        remember(seedColors, isDarkTheme) {
            val legacyScheme =
                if (seedColors.isNotEmpty()) {
                    val monetScheme = ColorScheme(seedColors.first(), isDarkTheme)
                    LegacyMediaOutputColorScheme.fromDynamicColors(monetScheme)
                } else {
                    LegacyMediaOutputColorScheme.fromSystemColors(context)
                }

            MediaOutputColorScheme(
                primary = Color(legacyScheme.getPrimary()),
                onPrimary = Color(legacyScheme.getOnPrimary()),
                secondary = Color(legacyScheme.getSecondary()),
                secondaryContainer = Color(legacyScheme.getSecondaryContainer()),
                surfaceContainer = Color(legacyScheme.getSurfaceContainer()),
                surfaceContainerHigh = Color(legacyScheme.getSurfaceContainerHigh()),
                onSurface = Color(legacyScheme.getOnSurface()),
                onSurfaceVariant = Color(legacyScheme.getOnSurfaceVariant()),
                outline = Color(legacyScheme.getOutline()),
                outlineVariant = Color(legacyScheme.getOutlineVariant()),
            )
        }

    CompositionLocalProvider(LocalMediaOutputColorScheme provides colorScheme, content = content)
}

/**
 * A custom color scheme for the Media Output Switcher, derived from wallpaper colors.
 *
 * @property primary The primary color.
 * @property onPrimary Color used for text and icons on the primary color.
 * @property secondary The secondary color.
 * @property secondaryContainer A color used for elements like containers.
 * @property surfaceContainer A container color for surfaces.
 * @property surfaceContainerHigh A higher contrast container color for surfaces.
 * @property onSurface Color used for text and icons on surfaces.
 * @property onSurfaceVariant A variant color for text and icons on surfaces.
 * @property outline A color for outlines.
 * @property outlineVariant A variant color for outlines.
 */
@Immutable
data class MediaOutputColorScheme(
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
)

/**
 * The CompositionLocal for accessing the [MediaOutputColorScheme].
 *
 * To access the colors, use `LocalMediaOutputColorScheme.current`.
 */
val LocalMediaOutputColorScheme =
    staticCompositionLocalOf<MediaOutputColorScheme> { error("No MediaOutputColorScheme provided") }

/** Helper object to access the current [MediaOutputColorScheme]. */
object MediaOutputTheme {
    val colorScheme: MediaOutputColorScheme
        @Composable @ReadOnlyComposable get() = LocalMediaOutputColorScheme.current
}
