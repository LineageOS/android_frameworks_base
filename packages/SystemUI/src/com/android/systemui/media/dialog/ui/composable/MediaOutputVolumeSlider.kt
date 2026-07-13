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

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.R as InternalR
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.sliders.ui.compose.SliderTrack
import com.android.systemui.volume.ui.compose.slider.AccessibilityParams
import com.android.systemui.volume.ui.compose.slider.Slider as SystemUISlider
import com.android.systemui.volume.ui.compose.slider.SliderIcon
import kotlin.math.roundToInt

/**
 * A custom volume slider for the Media Output Switcher Dialog. Reuses SystemUI Volume Panel slider
 * components to provide a thick track with an inline icon.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaOutputVolumeSlider(
    volume: Int,
    maxVolume: Int,
    onVolumeChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    deviceIcon: Drawable? = null,
    isInputDevice: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isDragging by interactionSource.collectIsDraggedAsState()
    var sliderVolume by remember { mutableStateOf(volume.toFloat()) }

    LaunchedEffect(volume, isDragging) {
        if (!isDragging) {
            sliderVolume = volume.toFloat()
        }
    }

    val sliderColors =
        SliderDefaults.colors(
            thumbColor = MediaOutputTheme.colorScheme.primary,
            activeTrackColor = MediaOutputTheme.colorScheme.primary,
            inactiveTrackColor = MediaOutputTheme.colorScheme.secondaryContainer,
        )

    val iconContent: @Composable (tint: Color) -> Unit = { tint ->
        val isMuted = sliderVolume.roundToInt() == 0
        val iconModifier = Modifier.size(20.dp)

        if (isMuted) {
            val iconRes =
                if (isInputDevice) {
                    R.drawable.ic_mic_off
                } else {
                    R.drawable.media_output_icon_volume_off
                }
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = tint,
                modifier = iconModifier,
            )
        } else if (deviceIcon != null) {
            Image(
                painter = rememberDrawablePainter(drawable = deviceIcon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(tint),
                modifier = iconModifier,
            )
        } else {
            Icon(
                painter = painterResource(id = InternalR.drawable.ic_bt_headphones_a2dp),
                contentDescription = null,
                tint = tint,
                modifier = iconModifier,
            )
        }
    }

    SystemUISlider(
        value = sliderVolume,
        valueRange = 0f..maxVolume.toFloat().coerceAtLeast(1f),
        onValueChanged = {
            sliderVolume = it
            onVolumeChange(it.roundToInt())
        },
        onValueChangeFinished = null,
        isEnabled = enabled,
        accessibilityParams =
            AccessibilityParams(
                contentDescription =
                    stringResource(R.string.media_output_dialog_accessibility_seekbar)
            ),
        colors = sliderColors,
        modifier = modifier.fillMaxWidth().height(44.dp),
        interactionSource = interactionSource,
        track = { sliderState ->
            SliderTrack(
                sliderState = sliderState,
                colors = sliderColors,
                isEnabled = enabled,
                trackSize = 32.dp,
                trackCornerSize = 12.dp,
                activeTrackEndIcon = { iconsState ->
                    SliderIcon(
                        icon = { iconContent(MediaOutputTheme.colorScheme.onPrimary) },
                        isVisible = !iconsState.isInactiveTrackEndIconVisible,
                    )
                },
                inactiveTrackEndIcon = { iconsState ->
                    SliderIcon(
                        icon = { iconContent(MediaOutputTheme.colorScheme.onSurface) },
                        isVisible = iconsState.isInactiveTrackEndIconVisible,
                    )
                },
            )
        },
        thumb = { _, interactionSource ->
            SliderDefaults.Thumb(
                interactionSource = interactionSource,
                enabled = enabled,
                colors = sliderColors,
                thumbSize = DpSize(width = 4.dp, height = 44.dp),
                isVertical = false,
            )
        },
    )
}
