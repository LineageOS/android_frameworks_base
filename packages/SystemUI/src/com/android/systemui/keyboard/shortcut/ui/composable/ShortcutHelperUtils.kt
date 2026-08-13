/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyboard.shortcut.ui.composable

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.android.compose.windowsizeclass.LocalWindowSizeClass

/**
 * returns true if either size of the window is compact. This represents majority of phone windows
 * portrait
 */
@Composable
@ReadOnlyComposable
fun hasCompactWindowSize() =
    !LocalWindowSizeClass.current.isAtLeastBreakpoint(
        WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
        WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND,
    )

@Composable
@ReadOnlyComposable
fun getWidth(): Dp {
    return if (hasCompactWindowSize()) {
        ShortcutHelperBottomSheet.DefaultWidth
    } else
        when (LocalConfiguration.current.orientation) {
            Configuration.ORIENTATION_LANDSCAPE ->
                ShortcutHelperBottomSheet.LargeScreenWidthLandscape
            else -> ShortcutHelperBottomSheet.LargeScreenWidthPortrait
        }
}

@Composable
@ReadOnlyComposable
fun hasExpandedWindowHeight() =
    LocalConfiguration.current.screenHeightDp >=
        ShortcutHelperBottomSheet.LargeScreenHeightThresholdDp.value.toInt()

object ShortcutHelperBottomSheet {
    val DefaultWidth = 412.dp
    val LargeScreenWidthPortrait = 704.dp
    val LargeScreenWidthLandscape = 960.dp
    val LargeScreenHeightThresholdDp = 960.dp
}
