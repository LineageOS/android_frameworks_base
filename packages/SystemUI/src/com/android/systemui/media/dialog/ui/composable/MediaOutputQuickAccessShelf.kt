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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
import com.android.systemui.media.dialog.ui.model.QuickAccessShelfButton
import com.android.systemui.res.R

/**
 * Renders the quick access shelf containing buttons for quick actions like Audio Sharing or
 * connecting a new device.
 *
 * @param buttons The list of buttons to be displayed in the shelf.
 * @param modifier The modifier to be applied to the shelf layout.
 */
@Composable
fun MediaOutputQuickAccessShelf(
    buttons: List<QuickAccessShelfButton>,
    onButtonClick: (QuickAccessAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (buttons.isEmpty()) return

    Row(
        modifier =
            modifier
                .horizontalScroll(rememberScrollState())
                .padding(
                    horizontal =
                        dimensionResource(id = R.dimen.media_output_dialog_margin_horizontal)
                ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        buttons.forEach { button ->
            QuickAccessButton(button = button, onClick = { onButtonClick(button.action) })
        }
    }
}

/**
 * Renders an individual button within the quick access shelf.
 *
 * @param button The data defining the button's appearance and behavior.
 * @param modifier The modifier to be applied to the button.
 */
@Composable
private fun QuickAccessButton(
    button: QuickAccessShelfButton,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MediaOutputTheme.colorScheme
    val isActivated = button.isActivated

    val containerColor = if (isActivated) colorScheme.primary else Color.Transparent
    val textColor = if (isActivated) colorScheme.onPrimary else colorScheme.onSurfaceVariant
    val iconColor = if (isActivated) colorScheme.onPrimary else colorScheme.primary
    val strokeColor = if (isActivated) Color.Transparent else colorScheme.outlineVariant

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize().height(32.dp),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = containerColor,
                contentColor = textColor,
            ),
        border = if (isActivated) null else BorderStroke(1.dp, strokeColor),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
    ) {
        Icon(
            painter = painterResource(button.iconRes),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = iconColor,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(button.titleRes), style = MaterialTheme.typography.labelLarge)
    }
}
