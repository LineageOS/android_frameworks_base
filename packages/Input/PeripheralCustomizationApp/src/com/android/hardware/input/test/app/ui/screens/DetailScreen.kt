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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.InputDeviceInfo
import com.android.hardware.input.test.app.model.Mapping
import com.android.hardware.input.test.app.ui.theme.AppDimensions
import com.android.hardware.input.test.app.ui.theme.AppStyles
import com.android.hardware.input.test.app.ui.theme.AppStyles.appAvatar
import com.android.hardware.input.test.app.ui.theme.AppStyles.appCard

@Composable
fun DetailScreen(
    device: InputDeviceInfo?,
    mappings: List<Mapping>,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    onDelete: (Mapping) -> Unit,
    onDeleteAll: () -> Unit,
) {
    if (device == null) return

    Column(modifier = Modifier.fillMaxSize().background(colorResource(R.color.app_background))) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(AppDimensions.RowHeight())
                    .background(colorResource(R.color.surface_header))
                    .padding(AppDimensions.Spacing()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                )
            }
            Text(
                text = stringResource(R.string.peripheral_customization_title),
                color = Color.White,
                fontSize = AppDimensions.AppNameFont(),
                modifier = Modifier.padding(start = AppDimensions.Spacing()),
            )
        }

        Column(modifier = Modifier.padding(AppDimensions.RowPadding()).fillMaxSize()) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier =
                        Modifier.fillMaxWidth().appCard().padding(AppDimensions.RowPadding()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.appAvatar().size(AppDimensions.AvatarSize()),
                        contentAlignment = Alignment.Center,
                    ) {
                        val icon = stringResource(R.string.device_icon_keyboard)
                        Text(text = icon, fontSize = AppDimensions.IconLabelFontSize())
                    }
                    Column(modifier = Modifier.padding(start = AppDimensions.RowPadding())) {
                        Text(
                            text = device.name,
                            color = Color.White,
                            fontSize = AppDimensions.TextFont(),
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = device.type.toString(),
                            color = Color.Gray,
                            fontSize = AppDimensions.SmallFont(),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(dimensionResource(R.dimen.spacing_normal)))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.existing_customizations),
                        color = Color.White,
                        fontSize = AppDimensions.TitleFontSize(),
                        fontWeight = FontWeight.Bold,
                    )
                    if (mappings.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.remove_all_button),
                            color = colorResource(R.color.remove_red),
                            fontSize = AppDimensions.SmallFont(),
                            fontWeight = FontWeight.Bold,
                            modifier =
                                Modifier.clickable { onDeleteAll() }
                                    .padding(AppDimensions.Spacing()),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(AppDimensions.Spacing()))
                if (mappings.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_customizations),
                        color = Color.Gray,
                        fontSize = AppDimensions.TextFont(),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(mappings) { mapping ->
                            androidx.compose.material3.Surface(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(
                                            vertical =
                                                dimensionResource(R.dimen.spacing_small).div(2f)
                                        ),
                                shape =
                                    androidx.compose.foundation.shape.RoundedCornerShape(
                                        AppDimensions.CardCorner()
                                    ),
                                color = colorResource(R.color.card_border),
                                border =
                                    androidx.compose.foundation.BorderStroke(
                                        dimensionResource(R.dimen.spacing_small).div(8f),
                                        colorResource(R.color.card_border),
                                    ),
                            ) {
                                Row(
                                    modifier =
                                        Modifier.fillMaxWidth().padding(AppDimensions.RowPadding()),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = mapping.triggerLabel,
                                            color = colorResource(R.color.button_accent),
                                            fontSize = AppDimensions.MappingFont(),
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = stringResource(R.string.mapping_separator),
                                            color = Color.Gray,
                                            modifier =
                                                Modifier.padding(
                                                    horizontal = AppDimensions.Spacing()
                                                ),
                                        )
                                        Text(
                                            text = mapping.actionLabel,
                                            color = Color.White,
                                            fontSize = AppDimensions.MappingFont(),
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.remove_button),
                                        color = colorResource(R.color.remove_red),
                                        fontSize = AppDimensions.TextFont(),
                                        fontWeight = FontWeight.Bold,
                                        modifier =
                                            Modifier.padding(start = AppDimensions.Spacing())
                                                .clickable { onDelete(mapping) }
                                                .padding(
                                                    vertical =
                                                        dimensionResource(R.dimen.spacing_small)
                                                            .div(AppDimensions.PaddingDivisor)
                                                ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onAdd,
                modifier =
                    Modifier.fillMaxWidth()
                        .height(AppDimensions.ButtonHeight())
                        .padding(bottom = dimensionResource(R.dimen.spacing_normal)),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.button_accent),
                        disabledContainerColor =
                            colorResource(R.color.button_accent)
                                .copy(alpha = AppStyles.DisabledAlpha),
                    ),
            ) {
                Text(
                    text = stringResource(R.string.add_new_customization),
                    color = colorResource(R.color.text_on_accent),
                    fontWeight = FontWeight.Bold,
                    fontSize = AppDimensions.ButtonFontSize(),
                )
            }
        }
    }
}
