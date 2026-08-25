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

package com.android.systemui.util.ui.compose

import android.content.Context
import android.graphics.ColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieDynamicProperties
import com.airbnb.lottie.compose.LottieDynamicProperty
import com.airbnb.lottie.model.KeyPath
import com.android.settingslib.widget.LottieColorUtils as SettingsLibLottieColorUtils

/**
 * Kotlin util class which dynamically changes the color of tags in a Lottie JSON file between Dark
 * Theme (DT) and Light Theme (LT). This class assumes the JSON file is for Dark Theme.
 */
object LottieColorUtils {
    /**
     * Returns [LottieDynamicProperties] object for composables to apply dynamic colors based on DT
     * vs. LT, and optionally material colors based on the value of includeMaterialColorProperties.
     *
     * @param includeMaterialColorProperties whether to include material color properties
     */
    @Composable
    fun getDynamicProperties(includeMaterialColorProperties: Boolean): LottieDynamicProperties {
        val context = LocalContext.current
        val isDarkTheme = isSystemInDarkTheme()
        val colorScheme = MaterialTheme.colorScheme

        return remember(context, isDarkTheme, colorScheme, includeMaterialColorProperties) {
            LottieDynamicProperties(
                getDynamicPropertiesList(
                    context = context,
                    isDarkTheme = isDarkTheme,
                    colorScheme = colorScheme,
                    includeMaterialColorProperties = includeMaterialColorProperties,
                )
            )
        }
    }

    internal fun getDynamicPropertiesList(
        context: Context,
        isDarkTheme: Boolean,
        colorScheme: ColorScheme,
        includeMaterialColorProperties: Boolean,
    ): List<LottieDynamicProperty<ColorFilter>> {
        return mutableListOf<LottieDynamicProperty<ColorFilter>>().apply {
            if (!isDarkTheme) {
                for ((key, colorResId) in
                    SettingsLibLottieColorUtils.DARK_TO_LIGHT_THEME_COLOR_MAP) {
                    add(createColorFilter(key, context.getColor(colorResId)))
                }
            }

            if (includeMaterialColorProperties) {
                for ((key, color) in getMaterialColorMap(colorScheme)) {
                    add(createColorFilter(key, color.toArgb()))
                }
            }
        }
    }

    private fun createColorFilter(key: String, color: Int): LottieDynamicProperty<ColorFilter> =
        LottieDynamicProperty(
            property = LottieProperty.COLOR_FILTER,
            value = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP),
            keyPath = KeyPath("**", key, "**"),
        )

    internal fun getMaterialColorMap(colorScheme: ColorScheme): Map<String, Color> =
        with(colorScheme) {
            mapOf(
                ".primary" to primary,
                ".onPrimary" to onPrimary,
                ".primaryContainer" to primaryContainer,
                ".onPrimaryContainer" to onPrimaryContainer,
                ".primaryInverse" to inversePrimary,
                ".primaryFixed" to primaryFixed,
                ".primaryFixedDim" to primaryFixedDim,
                ".onPrimaryFixed" to onPrimaryFixed,
                ".onPrimaryFixedVariant" to onPrimaryFixedVariant,
                ".secondary" to secondary,
                ".onSecondary" to onSecondary,
                ".secondaryContainer" to secondaryContainer,
                ".onSecondaryContainer" to onSecondaryContainer,
                ".secondaryFixed" to secondaryFixed,
                ".secondaryFixedDim" to secondaryFixedDim,
                ".onSecondaryFixed" to onSecondaryFixed,
                ".onSecondaryFixedVariant" to onSecondaryFixedVariant,
                ".tertiary" to tertiary,
                ".onTertiary" to onTertiary,
                ".tertiaryContainer" to tertiaryContainer,
                ".onTertiaryContainer" to onTertiaryContainer,
                ".tertiaryFixed" to tertiaryFixed,
                ".tertiaryFixedDim" to tertiaryFixedDim,
                ".onTertiaryFixed" to onTertiaryFixed,
                ".onTertiaryFixedVariant" to onTertiaryFixedVariant,
                ".error" to error,
                ".onError" to onError,
                ".errorContainer" to errorContainer,
                ".onErrorContainer" to onErrorContainer,
                ".outline" to outline,
                ".outlineVariant" to outlineVariant,
                ".scrim" to scrim,
                ".background" to background,
                ".onBackground" to onBackground,
                ".surface" to surface,
                ".onSurface" to onSurface,
                ".surfaceVariant" to surfaceVariant,
                ".onSurfaceVariant" to onSurfaceVariant,
                ".surfaceTint" to surfaceTint,
                ".surfaceInverse" to inverseSurface,
                ".onSurfaceInverse" to inverseOnSurface,
                ".surfaceBright" to surfaceBright,
                ".surfaceDim" to surfaceDim,
                ".surfaceContainer" to surfaceContainer,
                ".surfaceContainerLow" to surfaceContainerLow,
                ".surfaceContainerLowest" to surfaceContainerLowest,
                ".surfaceContainerHigh" to surfaceContainerHigh,
                ".surfaceContainerHighest" to surfaceContainerHighest,
            )
        }
}
