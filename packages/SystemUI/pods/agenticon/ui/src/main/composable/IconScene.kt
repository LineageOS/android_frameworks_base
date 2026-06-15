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
import com.android.compose.animation.scene.ContentScope
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel

@Composable
fun ContentScope.IconScene(
    viewModel: IconSceneViewModel,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier.element(AgentIconStl.Elements.Icon).clickable { viewModel.launchAgentIntent() }
    ) {
        // TODO: b/514310130 - Support all forms of icons, including animations.
        val icon = viewModel.icon
        // TODO(b/514310130): Don't transition to scene when icon is null?
        if (icon != null) {
            Image(
                painter = rememberIconDrawablePainter(viewModel = viewModel),
                contentDescription = icon.contentDescription,
                colorFilter = ColorFilter.tint(iconColor),
                modifier = Modifier.size(AgentIconDimensions.Height),
            )
        }
    }
}

/** Remembers a painter for a specific [IconSceneViewModel]. */
@Composable
fun rememberIconDrawablePainter(viewModel: IconSceneViewModel): Painter {
    val context = LocalContext.current
    val drawable by
        produceState<Drawable?>(initialValue = null, viewModel.icon, context) {
            value = viewModel.loadIconDrawable(context)
        }
    return rememberDrawablePainter(drawable)
}
