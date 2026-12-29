/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.brightness.ui.compose

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.systemui.brightness.ui.compose.InternalDimensions.IconPadding
import com.android.systemui.brightness.ui.compose.InternalDimensions.SliderTrackRoundedCorner
import com.android.systemui.brightness.ui.compose.InternalDimensions.ThumbTrackGapSize
import com.android.systemui.brightness.ui.viewmodel.AmberBacklightSliderViewModel
import com.android.systemui.common.shared.colors.SystemUISliderColors
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.haptics.slider.SeekableSliderTrackerConfig
import com.android.systemui.haptics.slider.SliderHapticFeedbackConfig
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R

@Composable
fun AmberBacklightSlider(
    viewModel: AmberBacklightSliderViewModel,
    enabled: Boolean,
    dimensions: BrightnessSliderDimensions,
    modifier: Modifier = Modifier,
) {
    val storedValue = viewModel.amberRate.toFloat()
    var isDragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(storedValue) }
    LaunchedEffect(storedValue) {
        if (!isDragging) {
            value = storedValue
        }
    }

    val valueRange = viewModel.valueRange.first.toFloat()..viewModel.valueRange.last.toFloat()
    val interactionSource = remember { MutableInteractionSource() }
    val hapticsViewModel =
        rememberViewModel(traceName = "AmberBacklightSlider.haptics") {
            viewModel.hapticsViewModelFactory.create(
                interactionSource,
                valueRange,
                Orientation.Horizontal,
                SliderHapticFeedbackConfig(maxVelocityToScale = 1f),
                SeekableSliderTrackerConfig(),
            )
        }
    val onValueChange: (Float) -> Unit = {
        isDragging = true
        value = it
        hapticsViewModel.onValueChange(it)
        viewModel.onAmberRateChange(it.toInt())
    }
    val onValueChangeFinished: () -> Unit = {
        isDragging = false
        hapticsViewModel.onValueChangeEnded()
    }
    val description = stringResource(R.string.accessibility_amber_backlight)

    val colors = SystemUISliderColors.Defaults
    val icon = painterResource(R.drawable.ic_amber_backlight)
    Slider(
        value = value,
        valueRange = valueRange,
        enabled = enabled,
        colors = colors,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        modifier =
            modifier.fillMaxWidth().sysuiResTag("amber_backlight_slider").semantics {
                contentDescription = description
            },
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interactionSource,
                enabled = enabled,
                thumbSize = DpSize(dimensions.thumbWidth, dimensions.thumbHeight),
                colors = colors,
            )
        },
        track = { sliderState ->
            val fraction = sliderState.coercedValueAsFraction
            SliderDefaults.Track(
                sliderState = sliderState,
                modifier =
                    Modifier.height(dimensions.trackHeight).drawWithContent {
                        drawContent()
                        drawTrackIcon(
                            icon = icon,
                            iconSize = dimensions.iconSize.toSize(),
                            fraction = fraction,
                            activeColor = colors.activeTickColor,
                            inactiveColor = colors.inactiveTickColor,
                        )
                    },
                trackCornerSize = SliderTrackRoundedCorner,
                trackInsideCornerSize = 2.dp,
                drawStopIndicator = null,
                thumbTrackGapSize = ThumbTrackGapSize,
                colors = colors,
            )
        },
    )
}

private fun DrawScope.drawTrackIcon(
    icon: Painter,
    iconSize: Size,
    fraction: Float,
    activeColor: Color,
    inactiveColor: Color,
) {
    val padding = IconPadding.toPx()
    val requiredWidth = iconSize.width + padding * 2
    val activeEnd = size.width * fraction - ThumbTrackGapSize.toPx()
    val inactiveWidth = size.width * (1 - fraction) - ThumbTrackGapSize.toPx()
    val (trackEnd, color) =
        when {
            inactiveWidth > requiredWidth -> size.width to inactiveColor
            activeEnd > requiredWidth -> activeEnd to activeColor
            else -> return
        }
    val iconStart = trackEnd - padding - iconSize.width
    val left =
        if (layoutDirection == LayoutDirection.Rtl) size.width - iconStart - iconSize.width
        else iconStart
    translate(left, (size.height - iconSize.height) / 2) {
        with(icon) { draw(iconSize, colorFilter = ColorFilter.tint(color)) }
    }
}
