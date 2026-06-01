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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import javax.inject.Inject

class AgentIconImpl @Inject constructor() : AgentIcon {
    @Composable
    override fun Content(viewModel: AgentIconViewModel, iconColor: Color, modifier: Modifier) {
        AgentUi(viewModel, iconColor, modifier)
    }
}

/** Renders the agent UI based on the given view model state. */
@Composable
private fun AgentUi(
    viewModel: AgentIconViewModel,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    when (val model = viewModel.agentIconState) {
        is AgentIconModel.IconOnly -> IconOnly(viewModel, model, iconColor, modifier)
        is AgentIconModel.WhisperText -> Whisper(viewModel, model, modifier)
        is AgentIconModel.Gone -> {}
    }
}

/** Renders the agent's icon-only UI. */
@Composable
private fun IconOnly(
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

/** Renders the agent's whisper UI, with text and optional background. */
// TODO: b/514310130 - Limit size to camera cutout.
// TODO: b/514310130 - Add fade gradient at the end if text is too large.
@Composable
private fun Whisper(
    viewModel: AgentIconViewModel,
    model: AgentIconModel.WhisperText,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.clickable { viewModel.launchAgentIntent(model.clickAction) }) {
        Box(modifier = Modifier.height(AgentIconDimensions.Height)) {
            val customBackground = model.background
            val (painter, textColor) =
                if (customBackground != null) {
                    Pair(
                        rememberIconDrawablePainter(icon = customBackground, viewModel = viewModel),
                        // TODO: b/514310130 - Determine text color based on best contrast with
                        // background.
                        Color.Black,
                    )
                } else {
                    Pair(remember { ColorPainter(Color.Black) }, Color.White)
                }
            Image(
                painter = painter,
                contentDescription = null,
                modifier = Modifier.matchParentSize().clip(shape = MaterialTheme.shapes.medium),
                contentScale = ContentScale.FillBounds,
            )

            Text(
                text = model.text,
                color = textColor,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp).align(Alignment.Center),
            )
        }
    }
}

/** Remembers a painter for a specific [android.graphics.drawable.Icon]. */
@Composable
private fun rememberIconDrawablePainter(
    icon: UntrustedIconModel,
    viewModel: AgentIconViewModel,
): Painter {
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
