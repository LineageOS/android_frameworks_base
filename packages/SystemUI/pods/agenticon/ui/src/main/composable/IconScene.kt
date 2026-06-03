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

package com.android.systemui.agenticon.ui.composable

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel

@Composable
fun IconScene(
    viewModel: AgentIconViewModel,
    model: AgentIconModel.IconOnly,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.clickable { viewModel.launchAgentIntent(model.clickAction) }) {
        // TODO: b/514310130 - Support all forms of icons, including animations.
        Image(
            painter = rememberIconDrawablePainter(icon = model.icon, viewModel = viewModel),
            contentDescription = model.icon.contentDescription,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(AgentIconDimensions.Height),
        )
    }
}

/** Remembers a painter for a specific [android.graphics.drawable.Icon]. */
@Composable
fun rememberIconDrawablePainter(icon: UntrustedIconModel, viewModel: AgentIconViewModel): Painter {
    val context = LocalContext.current
    val drawable by
        produceState<Drawable?>(initialValue = null, icon, viewModel, context) {
            value = viewModel.loadDrawable(icon, context)
        }
    return rememberDrawablePainter(drawable)
}

// TODO: b/514310130 - Consider aligning agent icon dimensions with halo dimensions.
object AgentIconDimensions {
    val Height = 24.dp
}
