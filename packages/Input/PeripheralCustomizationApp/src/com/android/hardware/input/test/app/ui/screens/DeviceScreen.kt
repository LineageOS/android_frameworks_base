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

package com.android.hardware.input.test.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.InputDeviceInfo
import com.android.hardware.input.test.app.ui.theme.AppDimensions
import com.android.hardware.input.test.app.ui.theme.AppStyles
import com.android.hardware.input.test.app.ui.theme.AppStyles.appAvatar
import com.android.hardware.input.test.app.ui.theme.AppStyles.appCard

@Composable
fun DeviceScreen(deviceList: List<InputDeviceInfo>, onDeviceClick: (InputDeviceInfo) -> Unit) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(colorResource(R.color.app_background))
                .padding(AppDimensions.RowPadding())
    ) {
        Text(
            text = stringResource(R.string.peripheral_customization_title),
            color = colorResource(R.color.text_primary),
            fontSize = AppDimensions.AppNameFont(),
            fontWeight = FontWeight.Bold,
        )

        Text(
            text = stringResource(R.string.select_device_subtitle),
            color = colorResource(R.color.text_muted),
            fontSize = AppDimensions.TextFont(),
            modifier =
                Modifier.padding(
                    top =
                        dimensionResource(R.dimen.spacing_small)
                            .div(AppDimensions.SubtitleTopDivisor),
                    bottom =
                        dimensionResource(R.dimen.spacing_normal)
                            .times(AppDimensions.HeaderSpacingMultiplier),
                ),
        )

        if (deviceList.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.no_input_devices),
                    color = colorResource(R.color.text_muted),
                    fontSize = AppDimensions.TextFont(),
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.spacing_small))
            ) {
                items(deviceList) { device -> DeviceItem(device) { onDeviceClick(device) } }
            }
        }
    }
}

@Composable
fun DeviceItem(device: InputDeviceInfo, onClick: () -> Unit) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(AppDimensions.RowHeight())
                .appCard()
                .clickable { onClick() }
                .padding(horizontal = AppDimensions.RowPadding()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.appAvatar().size(AppDimensions.AvatarSize()),
            contentAlignment = Alignment.Center,
        ) {
            val icon = stringResource(R.string.device_icon_keyboard)
            Text(text = icon, fontSize = dimensionResource(R.dimen.text_size_header).value.sp)
        }

        Column(
            modifier =
                Modifier.weight(AppDimensions.FullWeight)
                    .padding(start = AppDimensions.RowPadding())
        ) {
            Text(
                text = device.name,
                color = Color.White,
                fontSize = AppDimensions.TitleFontSize(),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = device.type.toString(),
                color = Color.Gray,
                fontSize = AppDimensions.TextFont(),
            )
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = colorResource(R.color.text_muted).copy(alpha = AppStyles.IconMutedAlpha),
            modifier =
                Modifier.size(
                    dimensionResource(R.dimen.spacing_normal).times(AppDimensions.IconMultiplier)
                ),
        )
    }
}
