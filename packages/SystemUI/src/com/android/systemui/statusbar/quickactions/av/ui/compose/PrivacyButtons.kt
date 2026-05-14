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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.PrivacyButtonState
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.PrivacyButtonsViewModel

@Composable
fun PrivacyButtons(viewModel: PrivacyButtonsViewModel, modifier: Modifier = Modifier) {
    val buttons = viewModel.buttons
    if (buttons.isEmpty()) return

    Box(modifier = modifier) {
        // We currently only support up to 1 button (stop screen share).
        // The layout can be extended when more buttons (e.g. camera, mic) are added.
        PrivacyButton(
            state = buttons[0],
            modifier =
                Modifier.fillMaxHeight().aspectRatio(3f / 4f, matchHeightConstraintsFirst = true),
        )
    }
}

@Composable
private fun PrivacyButton(state: PrivacyButtonState, modifier: Modifier = Modifier) {
    Button(
        onClick = state.onClick,
        shape = CircleShape,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
    ) {
        Icon(
            painter = painterResource(id = state.icon),
            contentDescription = stringResource(state.contentDescription),
            modifier = Modifier.size(32.dp),
        )
    }
}
