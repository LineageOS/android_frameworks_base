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

import android.graphics.Rect
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.transitions
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import javax.inject.Inject
import kotlin.math.max

class AgentIconImpl @Inject constructor() : AgentIcon {
    @Composable
    override fun Content(
        viewModel: AgentIconViewModel,
        iconColor: Color,
        onAgentIconWidthChanged: (Dp) -> Unit,
        onAgentIconBoundsChanged: (Rect?) -> Unit,
        modifier: Modifier,
    ) {
        AgentUi(viewModel, iconColor, onAgentIconWidthChanged, onAgentIconBoundsChanged, modifier)
    }

    @Composable
    override fun StateIconOnlyContent(
        viewModel: IconSceneViewModel,
        iconColor: Color,
        modifier: Modifier,
    ) {
        AgentIconContent(viewModel = viewModel, iconColor = iconColor, modifier = modifier)
    }
}

private val agentIconTransitions = transitions {
    from(AgentIconStl.Scenes.Icon, to = AgentIconStl.Scenes.Whisper) {
        spec = tween(durationMillis = 500)

        val turningPoint = 0.2f
        val wiggleEasing = Easing { fraction ->
            if (fraction <= turningPoint) {
                val progressInSegment = fraction / turningPoint
                -0.25f * progressInSegment
            } else {
                val progressInSegment = (fraction - turningPoint) / (1f - turningPoint)
                -0.25f + 1.25f * progressInSegment
            }
        }
        fractionRange(easing = wiggleEasing) { translate(AgentIconStl.Elements.Icon, x = 60.dp) }

        fractionRange(start = turningPoint) {
            scaleDraw(
                AgentIconStl.Elements.Whisper,
                scaleX = 0f,
                scaleY = 0f,
                pivot = Offset(0f, 0.5f),
            )
            fade(AgentIconStl.Elements.Whisper)
        }

        fractionRange(start = turningPoint + 0.1f, end = max(1f, turningPoint + 0.5f)) {
            fade(AgentIconStl.Elements.Icon)
        }
    }

    from(AgentIconStl.Scenes.Gone, to = AgentIconStl.Scenes.Whisper) {
        spec = tween(durationMillis = 500)

        scaleDraw(AgentIconStl.Elements.Whisper, scaleX = 0f, scaleY = 0f, pivot = Offset(0f, 0.5f))
        fade(AgentIconStl.Elements.Whisper)
    }

    from(AgentIconStl.Scenes.Gone, to = AgentIconStl.Scenes.Icon) {
        spec = tween(durationMillis = 500)

        fade(AgentIconStl.Elements.Icon)
    }
}

/** Renders the agent UI based on the given view model state. */
@Composable
private fun AgentUi(
    viewModel: AgentIconViewModel,
    iconColor: Color,
    onAgentIconWidthChanged: (Dp) -> Unit,
    onAgentIconBoundsChanged: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    // TODO(b/514310130): Move this logic into interactor instead of using callback lambda
    val isIdleOnGone = viewModel.stlState.isIdle(AgentIconStl.Scenes.Gone)
    LaunchedEffect(isIdleOnGone, onAgentIconWidthChanged, onAgentIconBoundsChanged) {
        if (isIdleOnGone) {
            onAgentIconWidthChanged(0.dp)
            onAgentIconBoundsChanged(null)
        }
    }

    SceneTransitionLayout(
        state = viewModel.stlState,
        transitions = agentIconTransitions,
        modifier = modifier,
        debugName = "AgentIcon",
    ) {
        scene(AgentIconStl.Scenes.Gone) {
            // The gone scene needs to have the same height as the other scenes otherwise the STL
            // size itself is animating which interferes with the defined scene transitions
            Spacer(modifier = Modifier.height(AgentIconDimensions.IconHeight))
        }

        scene(AgentIconStl.Scenes.Icon) {
            IconScene(
                viewModel = viewModel.iconSceneViewModel,
                iconColor = iconColor,
                modifier =
                    modifier
                        .onGloballyPositioned { coordinates ->
                            val agentIconWidthPx = coordinates.size.width
                            // Note: `onAgentIconWidthChanged` will set a value on a view model,
                            // which
                            // means there could be a 1-frame delay between the agent icon width
                            // changing and the rest of the status bar updating appropriately. We've
                            // accepted this delay because `StatusBarRoot` is at a very different
                            // level
                            // of hierarchy from `AgentIcon`, and it's infeasible to write a custom
                            // `layout` that includes both at the moment.
                            with(density) { onAgentIconWidthChanged(agentIconWidthPx.toDp()) }
                        }
                        .onLayoutRectChanged { bounds ->
                            onAgentIconBoundsChanged(bounds.boundsInScreen.toAndroidRect())
                        },
            )
        }

        scene(AgentIconStl.Scenes.Whisper) { WhisperScene(viewModel.whisperSceneViewModel) }
    }
}

object AgentIconDimensions {
    val IconHeight = 24.dp
    val WhisperHeight = 36.dp
    val IconInWhisperHeight = 20.dp
}
