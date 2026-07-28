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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.FixedDistance
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.transitions
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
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
        insetStart: Dp,
        onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
        onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
        modifier: Modifier,
    ) {
        AgentUi(
            viewModel = viewModel,
            iconColor = iconColor,
            insetStart = insetStart,
            onAgentIconWidthChangedForStatusBar = onAgentIconWidthChangedForStatusBar,
            onAgentIconBoundsChangedForExternalApp = onAgentIconBoundsChangedForExternalApp,
            modifier = modifier,
        )
    }

    @Composable
    override fun StateIconOnlyContent(
        viewModel: IconSceneViewModel,
        iconColor: Color,
        modifier: Modifier,
    ) {
        AgentIconContent(
            viewModel = viewModel,
            iconColor = iconColor,
            insetStart = 0.dp,
            onAgentIconBoundsChangedForExternalApp = {},
            modifier = modifier,
        )
    }
}

private fun TransitionBuilder.shortWhisperWiggleTransition() {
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
            AgentIconStl.Elements.ShortWhisper,
            scaleX = 0f,
            scaleY = 0f,
            pivot = Offset(0f, 0.5f),
        )
        fade(AgentIconStl.Elements.ShortWhisper)
    }

    fractionRange(start = turningPoint + 0.1f, end = max(1f, turningPoint + 0.5f)) {
        fade(AgentIconStl.Elements.Icon)
    }
}

private val agentIconTransitions = transitions {
    from(
        AgentIconStl.Scenes.Icon,
        to = AgentIconStl.Scenes.ShortWhisper,
        cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
        cujTag = AgentIconStl.CujTags.FROM_ICON,
    ) {
        shortWhisperWiggleTransition()
    }

    from(
        AgentIconStl.Scenes.ShortWhisper,
        to = AgentIconStl.Scenes.Icon,
        cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_EXIT,
        cujTag = AgentIconStl.CujTags.TO_ICON,
    ) {
        distance = FixedDistance(100.dp)
        spec = tween(durationMillis = 500)

        scaleDraw(
            matcher = AgentIconStl.Elements.ShortWhisper,
            scaleX = 0f,
            scaleY = 0f,
            pivot = Offset(0f, 0.5f),
        )
        fade(AgentIconStl.Elements.ShortWhisper)
        fade(AgentIconStl.Elements.Icon)
    }

    from(
        AgentIconStl.Scenes.Gone,
        to = AgentIconStl.Scenes.ShortWhisper,
        cuj = Cuj.CUJ_AGENT_ICON_WHISPER_SHORT_ENTER,
        cujTag = AgentIconStl.CujTags.FROM_GONE,
    ) {
        spec = tween(durationMillis = 500)

        scaleDraw(
            AgentIconStl.Elements.ShortWhisper,
            scaleX = 0f,
            scaleY = 0f,
            pivot = Offset(0f, 0.5f),
        )
        fade(AgentIconStl.Elements.ShortWhisper)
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
    insetStart: Dp,
    onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val view = LocalView.current

    // TODO(b/514310130): Move this logic into interactor instead of using callback lambda
    val isIdleOnGone = viewModel.stlState.isIdle(AgentIconStl.Scenes.Gone)
    LaunchedEffect(
        isIdleOnGone,
        onAgentIconWidthChangedForStatusBar,
        onAgentIconBoundsChangedForExternalApp,
    ) {
        if (isIdleOnGone) {
            onAgentIconWidthChangedForStatusBar(0.dp)
            onAgentIconBoundsChangedForExternalApp(null)
        }
    }

    LaunchedEffect(viewModel.stlState, view) {
        val jankMonitor = InteractionJankMonitor.getInstance()
        var activeTransition: TransitionState.Transition? = null
        try {
            snapshotFlow { viewModel.stlState.transitionState }
                .collect { state ->
                    when (state) {
                        is TransitionState.Transition -> {
                            activeTransition?.cuj?.let { jankMonitor.cancel(it) }
                            state.cuj?.let { cuj -> jankMonitor.begin(view, cuj, state.cujTag) }
                            activeTransition = state
                        }
                        is TransitionState.Idle -> {
                            activeTransition?.cuj?.let { jankMonitor.end(it) }
                            activeTransition = null
                        }
                    }
                }
        } finally {
            activeTransition?.cuj?.let { cuj -> jankMonitor.cancel(cuj) }
        }
    }

    SceneTransitionLayout(
        state = viewModel.stlState,
        transitions = agentIconTransitions,
        modifier = modifier,
        debugName = "AgentIcon",
        implicitTestTags = true,
    ) {
        scene(AgentIconStl.Scenes.Gone) {
            // The gone scene needs to have the same height as the other scenes otherwise the STL
            // size itself is animating which interferes with the defined scene transitions
            Spacer(modifier = Modifier.fillMaxHeight())
        }

        scene(AgentIconStl.Scenes.Icon) {
            IconScene(
                viewModel = viewModel.iconSceneViewModel,
                iconColor = iconColor,
                insetStart = insetStart,
                onAgentIconBoundsChangedForExternalApp = onAgentIconBoundsChangedForExternalApp,
                modifier =
                    modifier.onGloballyPositioned { coordinates ->
                        val agentIconWidthPx = coordinates.size.width
                        // Note: `onAgentIconWidthChangedForStatusBar` will set a value on a view
                        // model, which  means there could be a 1-frame delay between the agent icon
                        // width changing and the rest of the status bar updating appropriately.
                        // We've accepted this delay because `StatusBarRoot` is at a very different
                        // level of hierarchy from `AgentIcon`, and it's infeasible to write a
                        // custom `layout` that includes both at the moment.
                        with(density) {
                            onAgentIconWidthChangedForStatusBar(
                                agentIconWidthPx.toDp() - insetStart
                            )
                        }
                    },
            )
        }

        scene(
            key = AgentIconStl.Scenes.ShortWhisper,
            userActions = mapOf(Swipe.Start to UserActionResult(AgentIconStl.Scenes.Icon)),
        ) {
            ShortWhisperScene(
                viewModel.shortWhisperSceneViewModel,
                modifier = Modifier.padding(start = insetStart),
            )
        }
    }
}

object AgentIconDimensions {
    val IconSize = 24.dp
    val WhisperHeight = 36.dp
    val IconInWhisperSize = 20.dp
}
