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

import android.annotation.ColorInt
import android.app.ActivityManager.RunningTaskInfo
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import com.android.window.flags.Flags
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.common.OPACITY_100
import com.android.wm.shell.windowdecor.common.OPACITY_55
import com.android.wm.shell.windowdecor.common.OPACITY_65
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.extension.isFullscreen
import com.android.wm.shell.windowdecor.extension.isLightCaptionBarAppearance
import com.android.wm.shell.windowdecor.extension.isTransparentCaptionBarAppearance

/**
 * Resolves the theme and style for a window decoration header based on the current task and window
 * state.
 */
object HeaderThemeResolver {

    /** Helper to determine if the current task dictates a customizable header. */
    @VisibleForTesting
    fun isCustomHeader(taskInfo: RunningTaskInfo): Boolean {
        if (taskInfo.isFullscreen && !Flags.enableCustomHeaderInFullscreen()) {
            return false
        }
        return taskInfo.isTransparentCaptionBarAppearance
    }

    /** Computes the [HeaderState] based on the current task, focus state, and theme. */
    fun getHeaderState(
        taskInfo: RunningTaskInfo,
        hasGlobalFocus: Boolean,
        appTheme: Theme,
    ): HeaderState {
        return HeaderState(
            type = if (isCustomHeader(taskInfo)) HeaderType.CUSTOM else HeaderType.DEFAULT,
            appTheme = appTheme,
            isFocused = hasGlobalFocus,
            isAppearanceCaptionLight = taskInfo.isLightCaptionBarAppearance,
            isCoveredByTransparentActivity = taskInfo.isTopActivityTransparent,
        )
    }

    /**
     * Resolves the [HeaderStyle] (colors and background opacity) given the current [HeaderState].
     */
    fun getHeaderStyle(
        headerState: HeaderState,
        lightColors: ColorScheme,
        darkColors: ColorScheme,
    ): HeaderStyle {
        return HeaderStyle(
            background = getHeaderBackground(headerState, lightColors, darkColors),
            foreground = getHeaderForeground(headerState, lightColors, darkColors),
        )
    }

    /** Determines whether the application name should be displayed in the header. */
    fun shouldShowAppName(headerType: HeaderType): Boolean {
        return headerType == HeaderType.DEFAULT
    }

    /** Calculates the occluding elements based on the customizable margins. */
    fun getCustomOccludingElements(marginStart: Int, marginEnd: Int): List<OccludingElement> {
        return listOf(
            OccludingElement(width = marginStart, alignment = OccludingElement.Alignment.START),
            OccludingElement(width = marginEnd, alignment = OccludingElement.Alignment.END),
        )
    }

    private fun getHeaderBackground(
        headerState: HeaderState,
        lightColors: ColorScheme,
        darkColors: ColorScheme,
    ): HeaderStyle.Background {
        return when (headerState.type) {
            HeaderType.DEFAULT -> {
                when (headerState.appTheme) {
                    Theme.LIGHT -> {
                        if (headerState.isFocused) {
                            HeaderStyle.Background.Opaque(lightColors.secondaryContainer.toArgb())
                        } else {
                            HeaderStyle.Background.Opaque(lightColors.surfaceContainerLow.toArgb())
                        }
                    }
                    Theme.DARK -> {
                        if (headerState.isFocused) {
                            HeaderStyle.Background.Opaque(darkColors.surfaceContainerHigh.toArgb())
                        } else {
                            HeaderStyle.Background.Opaque(darkColors.surfaceDim.toArgb())
                        }
                    }
                }
            }
            HeaderType.CUSTOM -> HeaderStyle.Background.Transparent
        }
    }

    private fun getHeaderForeground(
        headerState: HeaderState,
        lightColors: ColorScheme,
        darkColors: ColorScheme,
    ): HeaderStyle.Foreground {
        return when (headerState.type) {
            HeaderType.DEFAULT -> {
                when (headerState.appTheme) {
                    Theme.LIGHT -> {
                        if (headerState.isFocused) {
                            HeaderStyle.Foreground(
                                color = lightColors.onSecondaryContainer.toArgb(),
                                opacity = OPACITY_100,
                            )
                        } else {
                            HeaderStyle.Foreground(
                                color = lightColors.onSecondaryContainer.toArgb(),
                                opacity = OPACITY_65,
                            )
                        }
                    }
                    Theme.DARK -> {
                        if (headerState.isFocused) {
                            HeaderStyle.Foreground(
                                color = darkColors.onSurface.toArgb(),
                                opacity = OPACITY_100,
                            )
                        } else {
                            HeaderStyle.Foreground(
                                color = darkColors.onSurface.toArgb(),
                                opacity = OPACITY_55,
                            )
                        }
                    }
                }
            }
            HeaderType.CUSTOM -> {
                when {
                    headerState.isCoveredByTransparentActivity && headerState.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    headerState.isCoveredByTransparentActivity &&
                        headerState.isAppearanceCaptionLight -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_65,
                        )
                    }
                    headerState.isCoveredByTransparentActivity &&
                        !headerState.isAppearanceCaptionLight -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_55,
                        )
                    }
                    headerState.isAppearanceCaptionLight && headerState.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.onSecondaryContainer.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    headerState.isAppearanceCaptionLight && !headerState.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.onSecondaryContainer.toArgb(),
                            opacity = OPACITY_65,
                        )
                    }
                    !headerState.isAppearanceCaptionLight && headerState.isFocused -> {
                        HeaderStyle.Foreground(
                            color = darkColors.onSurface.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    !headerState.isAppearanceCaptionLight && !headerState.isFocused -> {
                        HeaderStyle.Foreground(
                            color = darkColors.onSurface.toArgb(),
                            opacity = OPACITY_55,
                        )
                    }
                    else -> error("No other combination expected header=\$headerState")
                }
            }
        }
    }
}

/** Represents the type of header to be displayed. */
enum class HeaderType {
    DEFAULT,
    CUSTOM,
}

/**
 * Represents the resolved state of the header, which is used to determine its styling.
 *
 * @param type The type of the header (e.g., default or custom).
 * @param appTheme The theme of the application (light or dark).
 * @param isFocused Whether the window is currently focused.
 * @param isAppearanceCaptionLight Whether the caption bar appearance is light.
 */
data class HeaderState(
    val type: HeaderType,
    val appTheme: Theme,
    val isFocused: Boolean,
    val isAppearanceCaptionLight: Boolean,
    val isCoveredByTransparentActivity: Boolean,
)

/**
 * Represents the visual style of the header, including its background and foreground.
 *
 * @param background The background style of the header.
 * @param foreground The foreground style of the header (e.g., text and icons).
 */
data class HeaderStyle(val background: Background, val foreground: Foreground) {
    /**
     * Represents the foreground style of the header.
     *
     * @param color The color of the foreground elements.
     * @param opacity The opacity of the foreground elements (0-255).
     */
    data class Foreground(@ColorInt val color: Int, val opacity: Int)

    /** Represents the background style of the header. */
    sealed class Background {
        /** A transparent background. */
        data object Transparent : Background()

        /**
         * An opaque background with a specific color.
         *
         * @param color The color of the background.
         */
        data class Opaque(@ColorInt val color: Int) : Background()
    }
}
