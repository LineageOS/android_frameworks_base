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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.ui.theme.AppDimensions
import com.android.hardware.input.test.app.ui.theme.AppStyles
import com.android.hardware.input.test.app.ui.theme.AppStyles.inputField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionScreen(
    supportedActions: List<ActionOption>,
    onSave: (ActionOption, String) -> Unit,
    onBack: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedAction by remember { mutableStateOf<ActionOption?>(null) }
    var packageName by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(AppStyles.BackgroundColor())) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(AppStyles.SurfaceColor())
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
                text = stringResource(R.string.select_action),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = AppDimensions.AppNameFont(),
            )
        }

        Column(modifier = Modifier.padding(AppDimensions.RowPadding())) {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                TextField(
                    value =
                        selectedAction?.label ?: stringResource(R.string.choose_action_placeholder),
                    onValueChange = {},
                    readOnly = true,
                    modifier =
                        Modifier.fillMaxWidth()
                            .menuAnchor(
                                type = ExposedDropdownMenuAnchorType.PrimaryEditable,
                                enabled = true,
                            )
                            .inputField(),
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    colors =
                        TextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.background(colorResource(R.color.card_border)),
                ) {
                    supportedActions.forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            onClick = {
                                selectedAction = action
                                expanded = false
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(AppDimensions.FullWeight))

            Button(
                onClick = { selectedAction?.let { onSave(it, packageName) } },
                modifier =
                    Modifier.fillMaxWidth()
                        .height(AppDimensions.ButtonHeight())
                        .padding(bottom = AppDimensions.RowPadding()),
                enabled = selectedAction != null,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = AppStyles.PrimaryBlue(),
                        disabledContainerColor =
                            AppStyles.PrimaryBlue().copy(alpha = AppStyles.DisabledAlpha),
                    ),
            ) {
                Text(
                    text = stringResource(R.string.save_customization_button),
                    color = colorResource(R.color.text_on_accent),
                    fontWeight = FontWeight.Bold,
                    fontSize = AppDimensions.TextFont(),
                )
            }
        }
    }
}
