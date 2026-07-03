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

package com.android.systemui.notifications.stack.emptyshade.ui.composable

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Expandable as ExpandableContent
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.Text.Companion.loadText
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.notifications.stack.emptyshade.ui.viewmodel.EmptyShadeViewModel
import javax.inject.Inject

class EmptyShadeContentImpl @Inject constructor() : EmptyShadeContent {
    @Composable
    override fun Content(viewModelFactory: EmptyShadeViewModel.Factory, modifier: Modifier) {
        val viewModel = rememberViewModel("EmptyShade-viewModel") { viewModelFactory.create() }
        val context = LocalContext.current
        val locales = LocalConfiguration.current.locales
        val uiState = viewModel.uiState

        EmptyShadeContent(
            text =
                remember(uiState.message, context, locales) {
                    uiState.message.loadText(context) ?: ""
                },
            icon = uiState.icon,
            onClick = { target -> viewModel.onEmptyShadeClicked(target) },
            modifier = modifier,
        )
    }
}

/** A version of EmptyShadeContent that takes raw data, making it easier to build previews. */
@Composable
fun EmptyShadeContent(
    text: String,
    icon: IconModel,
    onClick: (Expandable) -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = MaterialTheme.colorScheme.onSurface

    ExpandableContent(
        color = Color.Transparent,
        shape = RoundedCornerShape(corner = CornerSize(16.dp)),
        modifier = modifier,
        onClick = onClick,
        // Passing in an interaction source means that the  caller is responsible for drawing the
        // click indication. This removes the ripple/hover effect.
        interactionSource = remember { MutableInteractionSource() },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 32.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                icon = icon,
                modifier = Modifier.padding(bottom = 16.dp).size(32.dp),
                tint = contentColor,
            )

            Text(
                text = text,
                color = contentColor,
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
            )
        }
    }
}
