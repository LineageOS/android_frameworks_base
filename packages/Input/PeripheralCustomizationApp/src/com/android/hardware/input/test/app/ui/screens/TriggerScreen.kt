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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.TriggerOption
import com.android.hardware.input.test.app.ui.theme.AppDimensions
import com.android.hardware.input.test.app.ui.theme.AppStyles
import com.android.hardware.input.test.app.ui.theme.AppStyles.appCard
import com.android.hardware.input.test.app.ui.theme.AppStyles.inputField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TriggerScreen(
    availableTriggers: List<TriggerOption>,
    selectedTrigger: TriggerOption?,
    onTriggerSelected: (TriggerOption) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val showMenu = expanded && availableTriggers.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize().background(colorResource(R.color.app_background))) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(colorResource(R.color.surface_header))
                    .padding(AppDimensions.Spacing()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = colorResource(R.color.text_primary),
                )
            }
            Column(modifier = Modifier.padding(start = AppDimensions.Spacing())) {
                Text(
                    text = stringResource(R.string.new_customization_title),
                    color = Color.White,
                    fontSize = AppDimensions.AppNameFont(),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.step_choose_trigger),
                    color = Color.Gray,
                    fontSize = AppDimensions.TextFont(),
                )
            }
        }
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(dimensionResource(R.dimen.progress_bar_height))
                    .background(colorResource(R.color.card_border))
        ) {
            Box(
                modifier =
                    Modifier.fillMaxWidth(AppDimensions.ProgressHalf)
                        .fillMaxHeight()
                        .background(colorResource(R.color.button_accent))
            )
        }
        Column(modifier = Modifier.padding(AppDimensions.RowPadding()).fillMaxHeight()) {
            Column(
                modifier = Modifier.fillMaxWidth().appCard().padding(AppDimensions.RowPadding())
            ) {
                Text(
                    text = stringResource(R.string.available_triggers),
                    color = colorResource(R.color.text_muted),
                    fontSize = AppDimensions.SmallFont(),
                    modifier = Modifier.padding(bottom = AppDimensions.Spacing()),
                )

                ExposedDropdownMenuBox(
                    expanded = showMenu,
                    onExpandedChange = { expanded = it && availableTriggers.isNotEmpty() },
                ) {
                    TextField(
                        value = selectedTrigger?.label ?: stringResource(R.string.placeholder),
                        onValueChange = {},
                        readOnly = true,
                        modifier =
                            Modifier.fillMaxWidth()
                                .menuAnchor(
                                    type = ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                                    enabled = availableTriggers.isNotEmpty(),
                                )
                                .inputField(),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = showMenu)
                        },
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = colorResource(R.color.text_primary),
                                unfocusedTextColor = colorResource(R.color.text_primary),
                            ),
                    )

                    ExposedDropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { expanded = false },
                        modifier =
                            Modifier.heightIn(max = dimensionResource(R.dimen.dropdown_max_height))
                                .background(colorResource(R.color.card_border)),
                    ) {
                        availableTriggers.forEach { triggerOption ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = triggerOption.label,
                                        color = colorResource(R.color.text_primary),
                                    )
                                },
                                onClick = {
                                    onTriggerSelected(triggerOption)
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = onNext,
                modifier =
                    Modifier.fillMaxWidth()
                        .height(AppDimensions.ButtonHeight())
                        .padding(bottom = dimensionResource(R.dimen.spacing_normal)),
                enabled = selectedTrigger != null,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.button_accent),
                        disabledContainerColor =
                            colorResource(R.color.button_accent)
                                .copy(alpha = AppStyles.DisabledAlpha),
                    ),
            ) {
                Text(
                    text = stringResource(R.string.next),
                    color = colorResource(R.color.text_on_accent),
                    fontWeight = FontWeight.Bold,
                    fontSize = AppDimensions.ButtonFontSize(),
                )
            }
        }
    }
}
