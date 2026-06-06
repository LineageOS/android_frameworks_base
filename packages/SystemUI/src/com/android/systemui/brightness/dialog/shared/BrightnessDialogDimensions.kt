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

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions
import com.android.systemui.res.R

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

/** Shared paddings for the brightness dialog visual layout wrapper */
data class BrightnessDialogPaddings(
    val outerVerticalPadding: Dp,
    val innerVerticalPadding: Dp,
    val innerHorizontalPadding: Dp,
)

@Composable
fun brightnessDialogPaddings(isExpanded: Boolean): BrightnessDialogPaddings {
    return if (isExpanded) {
        BrightnessDialogPaddings(
            outerVerticalPadding =
                dimensionResource(R.dimen.brightness_dialog_expanded_outer_vertical_padding),
            innerVerticalPadding =
                dimensionResource(R.dimen.brightness_dialog_expanded_inner_vertical_padding),
            innerHorizontalPadding =
                dimensionResource(R.dimen.brightness_dialog_expanded_inner_horizontal_padding),
        )
    } else {
        BrightnessDialogPaddings(
            outerVerticalPadding =
                dimensionResource(R.dimen.brightness_dialog_outer_vertical_padding),
            innerVerticalPadding =
                dimensionResource(R.dimen.brightness_dialog_inner_vertical_padding),
            innerHorizontalPadding =
                dimensionResource(R.dimen.brightness_dialog_inner_horizontal_padding),
        )
    }
}
