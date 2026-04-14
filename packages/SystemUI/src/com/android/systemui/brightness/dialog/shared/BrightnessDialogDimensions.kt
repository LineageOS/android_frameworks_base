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

package com.android.systemui.brightness.dialog.shared

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions

/** Shared dimensions for the brightness dialog slider */
object BrightnessDialogDimensions {
    val expandedAudioDialogDimensions =
        BrightnessSliderDimensions(
            iconSize = DpSize(24.dp, 24.dp),
            thumbHeight = 40.dp,
            thumbWidth = 3.dp,
            trackHeight = 32.dp,
            verticalPadding = (-4).dp,
            backgroundRoundedCorner = 28.dp,
            backgroundFrameWidth = 12.dp,
            backgroundFrameHeight = 4.dp,
        )
}
