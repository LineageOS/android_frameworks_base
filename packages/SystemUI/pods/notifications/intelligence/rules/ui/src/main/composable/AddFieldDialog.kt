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

package com.android.systemui.notifications.intelligence.rules.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowColumn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RulesScreenViewState
import com.android.systemui.res.R

/** Renders an inline menu to choose a new field to add to the rule. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddFieldDialog(
    options: List<RulesScreenViewState.EditField>,
    onDismissRequest: () -> Unit,
    onOptionSelected: (RulesScreenViewState.EditField) -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = 20.dp
    val verticalHalfPadding = 6.dp

    FlowColumn(
        maxItemsInEachColumn = Int.MAX_VALUE,
        modifier =
            modifier
                .background(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                )
                .padding(vertical = verticalHalfPadding),
    ) {
        AddHeader(
            modifier =
                Modifier.padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = verticalHalfPadding,
                )
        )

        options.fastForEach { option ->
            AddFieldOption(
                option = option,
                modifier =
                    Modifier.fillMaxColumnWidth()
                        // Include the clickable before the padding so the entire row, including the
                        // padding, is clickable
                        .clickable(
                            onClickLabel = option.toText(),
                            onClick = {
                                onDismissRequest.invoke()
                                onOptionSelected.invoke(option)
                            },
                        )
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = horizontalPadding, vertical = verticalHalfPadding),
            )
        }
    }
}

@Composable
private fun AddHeader(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.notification_rules_add_ellipsis),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        style = MaterialTheme.typography.titleSmallEmphasized,
        modifier = modifier,
    )
}

@Composable
private fun AddFieldOption(option: RulesScreenViewState.EditField, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(
            painter = option.toIconPainter(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = option.toText(),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun RulesScreenViewState.EditField.toText(): String {
    val resourceId =
        when (this) {
            is RulesScreenViewState.EditField.People -> R.string.notification_rules_field_people
            is RulesScreenViewState.EditField.Apps -> R.string.notification_rules_field_app
            is RulesScreenViewState.EditField.Keywords -> R.string.notification_rules_field_keyword
            is RulesScreenViewState.EditField.Time -> R.string.notification_rules_field_time
            is RulesScreenViewState.EditField.Action ->
                throw IllegalStateException(
                    "Actions should always be edited inline, not via the `Add` button"
                )
        }
    return stringResource(resourceId)
}

@Composable
private fun RulesScreenViewState.EditField.toIconPainter(): Painter {
    val resourceId =
        when (this) {
            is RulesScreenViewState.EditField.People -> R.drawable.ic_person
            is RulesScreenViewState.EditField.Apps -> R.drawable.ic_apps_expressive
            is RulesScreenViewState.EditField.Keywords -> R.drawable.ic_key
            is RulesScreenViewState.EditField.Time -> R.drawable.ic_access_time
            is RulesScreenViewState.EditField.Action ->
                throw IllegalStateException(
                    "Actions should always be edited inline, not via the `Add` button"
                )
        }
    return painterResource(resourceId)
}
