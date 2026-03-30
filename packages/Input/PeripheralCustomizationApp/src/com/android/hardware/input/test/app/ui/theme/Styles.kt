/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.hardware.input.test.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.hardware.input.test.app.R

object AppDimensions {
    @Composable fun RowHeight() = dimensionResource(R.dimen.row_height)

    @Composable fun Spacing() = dimensionResource(R.dimen.spacing_small)

    @Composable fun RowPadding() = dimensionResource(R.dimen.spacing_normal)

    @Composable fun AvatarSize() = dimensionResource(R.dimen.avatar_size)

    @Composable fun ButtonHeight() = dimensionResource(R.dimen.button_height)

    @Composable fun CardCorner() = dimensionResource(R.dimen.card_corner)

    @Composable fun TextFont() = dimensionResource(R.dimen.text_size_main).value.sp

    @Composable fun AppNameFont() = dimensionResource(R.dimen.text_size_header).value.sp

    @Composable fun ButtonFontSize() = dimensionResource(R.dimen.font_size_button).value.sp

    @Composable fun TitleFontSize() = dimensionResource(R.dimen.font_size_title).value.sp

    @Composable fun IconLabelFontSize() = dimensionResource(R.dimen.font_size_icon_label).value.sp

    @Composable fun MappingFont() = dimensionResource(R.dimen.font_size_mapping).value.sp

    @Composable fun SmallFont() = dimensionResource(R.dimen.font_size_small).value.sp

    val FieldInternalPadding = 12.dp
    const val PaddingDivisor = 2f
    const val BorderDivisor = 8f
    const val SubtitleTopDivisor = 2f
    const val HeaderSpacingMultiplier = 1.5f
    const val IconMultiplier = 1.5f
    const val FullWeight = 1f
    const val ProgressHalf = 0.5f
}

object AppStyles {
    const val IconMutedAlpha = 0.4f
    const val DisabledAlpha = 0.3f

    @Composable fun BackgroundColor() = colorResource(R.color.app_background)

    @Composable fun SurfaceColor() = colorResource(R.color.surface_header)

    @Composable fun CardColor() = colorResource(R.color.card_background)

    @Composable fun PrimaryBlue() = colorResource(R.color.button_accent)

    @Composable
    fun Modifier.appCard() =
        this.background(
                color = colorResource(R.color.card_background),
                shape = RoundedCornerShape(dimensionResource(R.dimen.card_corner)),
            )
            .border(
                width = 1.dp,
                color = colorResource(R.color.card_border),
                shape = RoundedCornerShape(dimensionResource(R.dimen.card_corner)),
            )

    @Composable
    fun Modifier.appAvatar() =
        this.background(
                brush =
                    Brush.linearGradient(
                        listOf(
                            colorResource(R.color.avatar_gradient_start),
                            colorResource(R.color.avatar_gradient_end),
                        )
                    ),
                shape = RoundedCornerShape(dimensionResource(R.dimen.card_corner)),
            )
            .border(
                width = 1.dp,
                color = colorResource(R.color.card_border),
                shape = RoundedCornerShape(dimensionResource(R.dimen.card_corner)),
            )

    @Composable
    fun Modifier.inputField() =
        this.background(colorResource(R.color.input_background), RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = colorResource(R.color.input_border),
                shape = RoundedCornerShape(8.dp),
            )
            .padding(horizontal = AppDimensions.FieldInternalPadding)
}
