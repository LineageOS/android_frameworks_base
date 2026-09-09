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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.ui.R
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.statusbar.ui.common.composable.StatusBarDimensions
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

class AgentIconImpl
@Inject
constructor(
    private val imageLoader: ImageLoader? = null,
    @UiBackground private val uiBackgroundCoroutineContext: CoroutineContext,
) : AgentIcon {
    @Composable
    override fun Content(
        viewModel: AgentIconViewModel,
        location: AgentIconLocation,
        iconColor: Color,
        insetStart: Dp,
        onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
        onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
        modifier: Modifier,
    ) {
        RegisterSurfaceWithLifecycle(
            key = viewModel,
            location = location,
            registerSurface = viewModel::registerSurface,
            unregisterSurface = viewModel::unregisterSurface,
        )
        AgentUi(
            viewModel = viewModel,
            location = location,
            iconColor = iconColor,
            insetStart = insetStart,
            onAgentIconWidthChangedForStatusBar = onAgentIconWidthChangedForStatusBar,
            onAgentIconBoundsChangedForExternalApp = onAgentIconBoundsChangedForExternalApp,
            modifier = modifier,
            imageLoader = imageLoader,
            imageLoaderCoroutineContext = uiBackgroundCoroutineContext,
        )
    }

    @Composable
    override fun StateIconOnlyContent(
        viewModel: IconSceneViewModel,
        location: AgentIconLocation,
        iconColor: Color,
        modifier: Modifier,
    ) {
        RegisterSurfaceWithLifecycle(
            key = viewModel,
            location = location,
            registerSurface = viewModel::registerSurface,
            unregisterSurface = viewModel::unregisterSurface,
        )
        AgentIconContent(
            viewModel = viewModel,
            location = location,
            iconColor = iconColor,
            insetStart = 0.dp,
            onAgentIconBoundsChangedForExternalApp = {},
            modifier = modifier,
            imageLoader = imageLoader,
            imageLoaderCoroutineContext = uiBackgroundCoroutineContext,
        )
    }
}

@Composable
private fun RegisterSurfaceWithLifecycle(
    key: Any,
    location: AgentIconLocation,
    registerSurface: (AgentIconLocation) -> Unit,
    unregisterSurface: (AgentIconLocation) -> Unit,
) {
    DisposableEffectWithLifecycle(key, location) {
        registerSurface(location)
        onDispose { unregisterSurface(location) }
    }
}

/** Renders the agent UI based on the given view model state. */
@Composable
private fun AgentUi(
    viewModel: AgentIconViewModel,
    location: AgentIconLocation,
    iconColor: Color,
    insetStart: Dp,
    onAgentIconWidthChangedForStatusBar: (Dp) -> Unit,
    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    imageLoaderCoroutineContext: CoroutineContext,
) {

    val density = LocalDensity.current
    val view = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val transitions = remember(isRtl) { agentIconTransitions(isRtl) }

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
        transitions = transitions,
        modifier = modifier.fillMaxHeight(),
        debugName = "AgentIcon",
        implicitTestTags = true,
    ) {
        scene(AgentIconStl.Scenes.Gone) {
            // The Gone scene needs to have the same height as the other scenes otherwise the STL
            // size itself is animating which interferes with the defined scene transitions
            Spacer(modifier = Modifier.fillMaxHeight())
        }

        scene(AgentIconStl.Scenes.Icon) {
            IconScene(
                viewModel = viewModel.iconSceneViewModel,
                location = location,
                iconColor = iconColor,
                insetStart = insetStart,
                onAgentIconBoundsChangedForExternalApp = onAgentIconBoundsChangedForExternalApp,
                modifier =
                    Modifier.onGloballyPositioned { coordinates ->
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
                imageLoader = imageLoader,
                imageLoaderCoroutineContext = imageLoaderCoroutineContext,
            )
        }

        scene(
            key = AgentIconStl.Scenes.ShortWhisper,
            userActions =
                mapOf(
                    Swipe.Start to
                        UserActionResult(
                            viewModel.restingScene(),
                            transitionKey = SwipeStartDismissKey,
                        ),
                    Swipe.End to
                        UserActionResult(
                            viewModel.restingScene(),
                            transitionKey = SwipeEndDismissKey,
                        ),
                ),
        ) {
            val iconStartPadding = dimensionResource(R.dimen.agent_icon_start_padding)
            val whisperStartPadding =
                (insetStart + iconStartPadding - AgentIconDimensions.WhisperStartOffset)
                    .coerceAtLeast(0.dp)
            ShortWhisperScene(
                agentIconViewModel = viewModel,
                modifier = Modifier.padding(start = whisperStartPadding),
            )
        }
    }
}

object AgentIconDimensions {
    // All icon-only status bar content uses `sp` as the size so that the status bar icons continue
    // to be readable for users that increase their font size (but not display size).
    val IconSize = 20.sp
    val WhisperHeight = StatusBarDimensions.ChipHeight
    val IconInWhisperSize = 20.dp

    /** Offset of the Agent Icon from the Small Whisper inset. */
    val WhisperStartOffset = 16.dp

    /** The spacing between trailing icons. */
    val IconSpacing = 2.dp

    /** The spacing between leading icons, text, and trailing icons. */
    val WhisperSectionSpacing = 8.dp
}
