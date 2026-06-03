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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.transitions
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import javax.inject.Inject

class AgentIconImpl @Inject constructor() : AgentIcon {
    @Composable
    override fun Content(
        viewModel: AgentIconViewModel,
        iconColor: Color,
        onAgentIconWidthChanged: (Dp) -> Unit,
        modifier: Modifier,
    ) {
        AgentUi(viewModel, iconColor, onAgentIconWidthChanged, modifier)
    }
}

/** Renders the agent UI based on the given view model state. */
@Composable
private fun AgentUi(
    viewModel: AgentIconViewModel,
    iconColor: Color,
    onAgentIconWidthChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = viewModel.agentIconState
    val density = LocalDensity.current

    LaunchedEffect(model) {
        val targetScene =
            when (model) {
                is AgentIconModel.IconOnly -> AgentIconStl.Scenes.Icon
                is AgentIconModel.WhisperText -> AgentIconStl.Scenes.Text
                is AgentIconModel.Gone -> AgentIconStl.Scenes.Gone
            }
        viewModel.stlState.uiBoundState?.setTargetScene(targetScene)
            ?: viewModel.stlState.snapTo(targetScene)
    }

    SceneTransitionLayout(
        state = viewModel.stlState,
        transitions = transitions {},
        modifier = modifier,
        debugName = "AgentIcon",
    ) {
        scene(AgentIconStl.Scenes.Gone) { onAgentIconWidthChanged(0.dp) }

        scene(AgentIconStl.Scenes.Icon) {
            val iconOnlyModel = model as? AgentIconModel.IconOnly
            if (iconOnlyModel != null) {
                IconScene(
                    viewModel,
                    iconOnlyModel,
                    iconColor,
                    modifier.onGloballyPositioned { coordinates ->
                        val agentIconWidthPx = coordinates.size.width
                        with(density) { onAgentIconWidthChanged(agentIconWidthPx.toDp()) }
                    },
                )
            }
        }

        scene(AgentIconStl.Scenes.Text) {
            val whisperModel = model as? AgentIconModel.WhisperText
            if (whisperModel != null) {
                TextScene(viewModel, whisperModel)
            }
        }
    }
}
