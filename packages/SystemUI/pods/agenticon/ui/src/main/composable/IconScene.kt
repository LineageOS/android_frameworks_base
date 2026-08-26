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
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.ui.R
import com.android.systemui.agenticon.ui.model.AgentIconLocation
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.util.jank.traceJank
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LOOPING_ICON_ANIMATION_DURATION = 60.seconds
private const val TAG_LOOPING = "LOOPING"
private const val TAG_ONE_SHOT = "ONE_SHOT"

/**
 * Renders the agent's current state icon as part of a scene.
 *
 * @param insetStart the amount of inset spacing to apply to the start of the icon to ensure the
 *   icon aligns with the typical status bar bounds. This is passed to the composable instead of
 *   being applied elsewhere so that the start inset area can be clickable.
 */
@Composable
fun ContentScope.IconScene(
    viewModel: IconSceneViewModel,
    location: AgentIconLocation,
    iconColor: Color,
    insetStart: Dp,
    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    imageLoaderCoroutineContext: CoroutineContext,
) {
    AgentIconContent(
        viewModel = viewModel,
        location = location,
        iconColor = iconColor,
        insetStart = insetStart,
        onAgentIconBoundsChangedForExternalApp = onAgentIconBoundsChangedForExternalApp,
        modifier = modifier.element(AgentIconStl.Elements.Icon),
        imageLoader = imageLoader,
        imageLoaderCoroutineContext = imageLoaderCoroutineContext,
    )
}

/**
 * Renders the agent's current state icon.
 *
 * @param insetStart the amount of inset spacing to apply to the start of the icon to ensure the
 *   icon aligns with the typical status bar bounds. This is passed to the composable instead of
 *   being applied elsewhere so that the start inset area can be clickable.
 */
@Composable
fun AgentIconContent(
    viewModel: IconSceneViewModel,
    location: AgentIconLocation,
    iconColor: Color,
    insetStart: Dp,
    onAgentIconBoundsChangedForExternalApp: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    imageLoaderCoroutineContext: CoroutineContext,
) {
    val icon = viewModel.icon
    // TODO(b/514310130): Don't transition to scene when icon is null?
    if (icon != null) {
        var modifiableBounds by remember { mutableStateOf<Rect?>(null) }
        val bounds by rememberUpdatedState(modifiableBounds)

        val interactionSource = remember { MutableInteractionSource() }
        val iconStartPadding = dimensionResource(R.dimen.agent_icon_start_padding)
        val iconEndPadding = dimensionResource(R.dimen.agent_icon_end_padding)

        Box(
            modifier =
                modifier
                    .thenIf(viewModel.hasClickAction) {
                        // Maximize clickability by applying the `clickable` modifier on the large
                        // bounding box, but apply the ripple indication to just the actual icon so
                        // that the indication is centered on the icon.
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) {
                            viewModel.launchAgentClickAction(bounds)
                        }
                    }
                    .fillMaxHeight()
                    .padding(start = insetStart + iconStartPadding, end = iconEndPadding)
        ) {
            val sizeDp = with(LocalDensity.current) { AgentIconDimensions.IconSize.toDp() }
            val touchRippleRadiusDp = (sizeDp / 2) * 1.5f

            Image(
                painter =
                    rememberIconDrawablePainter(
                        viewModel = viewModel,
                        imageLoader = imageLoader,
                        imageLoaderCoroutineContext = imageLoaderCoroutineContext,
                        location = location,
                    ),
                contentDescription = icon.contentDescription,
                colorFilter = ColorFilter.tint(iconColor),
                modifier =
                    Modifier.size(sizeDp)
                        .align(Alignment.Center)
                        .thenIf(viewModel.hasClickAction) {
                            Modifier.indication(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = false, radius = touchRippleRadiusDp),
                            )
                        }
                        // Invoke `onAgentIconBoundsChangedForExternalApp` on just the image so that
                        // it's the correct size. (`IconScene` is made much larger for clickability,
                        // so it can't be invoked there.)
                        .onLayoutRectChanged { bounds ->
                            val androidRectBounds = bounds.boundsInScreen.toAndroidRect()
                            modifiableBounds = androidRectBounds
                            onAgentIconBoundsChangedForExternalApp(androidRectBounds)
                        },
            )

            if (viewModel.isEgressShowing) {
                Spacer(
                    modifier =
                        Modifier.align(Alignment.TopEnd)
                            .size(8.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                            )
                )
            }
        }
    }
}

/** Remembers a painter for a specific [IconSceneViewModel]. */
@Composable
private fun rememberIconDrawablePainter(
    viewModel: IconSceneViewModel,
    location: AgentIconLocation,
    imageLoader: ImageLoader? = null,
    imageLoaderCoroutineContext: CoroutineContext,
): Painter {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Icons are square-shaped and have the same height and width, as used in ImageLoaderDimensions
    // below.
    val sizePx = with(LocalDensity.current) { AgentIconDimensions.IconSize.roundToPx() }

    val drawable by
        produceState<Drawable?>(initialValue = null, viewModel.icon, context) {
            val iconModel = viewModel.icon
            if (iconModel == null) {
                value = null
                return@produceState
            }
            val loaded = imageLoader?.let { loader ->
                iconModel.loadDrawable(
                    context = context,
                    imageLoader = loader,
                    coroutineContext = imageLoaderCoroutineContext,
                    dimensions = ImageLoaderDimensions.createSquareDimensions(sizePx),
                    preferMonochromeIfAdaptive = true,
                )
            }
            value = loaded
            if (viewModel.shouldPlayAnimation && (loaded == null || loaded !is Animatable)) {
                viewModel.onIconAnimated(iconModel, location = location)
            }
        }
    val painter = rememberDrawablePainter(drawable)
    if (viewModel.shouldPlayAnimation) {
        val shouldLoopAnimation = viewModel.shouldLoopAnimation
        DisposableEffect(drawable, painter, shouldLoopAnimation) {
            val loadedDrawable = drawable
            var animatedIconJob: Job? = null
            if (loadedDrawable is Animatable && !viewModel.iconAnimatedAtLeastOnce) {
                val animationDuration =
                    if (shouldLoopAnimation) LOOPING_ICON_ANIMATION_DURATION
                    else AgentIconConfig.Icon.maxSingleLoopAnimationDuration
                val tag = if (shouldLoopAnimation) TAG_LOOPING else TAG_ONE_SHOT

                animatedIconJob =
                    startAnimatedIconJob(
                        scope = scope,
                        loadedDrawable = loadedDrawable,
                        animationDuration = animationDuration,
                        tag = tag,
                        view = view,
                        viewModel = viewModel,
                        location = location,
                    )
            } else if (loadedDrawable is Animatable && viewModel.iconAnimatedAtLeastOnce) {
                loadedDrawable.jumpToLastFrame()
            }
            onDispose { animatedIconJob?.cancel() }
        }
    } else {
        // This is called for icons that should not play an animation, which is when the default is
        // set
        LaunchedEffect(viewModel.icon) {
            val currentIcon = viewModel.icon
            viewModel.onIconAnimated(currentIcon, location)
        }
    }
    return painter
}

private fun startAnimatedIconJob(
    scope: CoroutineScope,
    loadedDrawable: Animatable,
    animationDuration: kotlin.time.Duration,
    tag: String,
    view: View,
    viewModel: IconSceneViewModel,
    location: AgentIconLocation,
): Job {
    // TODO: b/532500533 - If the icon is a finite animation but `shouldLoopAnimation`
    // is true, we should re-play the finite animation until 60 seconds is reached.
    val targetIcon = viewModel.icon
    return scope.launch {
        try {
            if (loadedDrawable is AnimatedVectorDrawable) {
                loadedDrawable.forceAnimationOnUI()
            } else {
                loadedDrawable.start()
            }

            InteractionJankMonitor.getInstance().traceJank(
                cuj = Cuj.CUJ_AGENT_ICON_ANIMATION,
                view = view,
                timeoutMs =
                    (AgentIconConfig.Icon.maxSingleLoopAnimationDuration * 2).inWholeMilliseconds,
                tag = tag,
            ) {
                // Only trace the first loop of the animation for the CUJ, even if the
                // animation will end up repeating numerous times.
                delay(AgentIconConfig.Icon.maxSingleLoopAnimationDuration)
            }

            val remainingDuration =
                animationDuration - AgentIconConfig.Icon.maxSingleLoopAnimationDuration
            if (remainingDuration > 0.seconds) {
                delay(remainingDuration)
            }
        } finally {
            viewModel.onIconAnimated(targetIcon, location)
            loadedDrawable.stop()
        }
    }
}

/** Advances an [Animatable] drawable to its last frame. */
private fun Animatable.jumpToLastFrame() {
    when (this) {
        is AnimationDrawable -> {
            stop()
            // Select the last frame directly (calling start() would reset to frame 0 and start the
            // animation loop).
            if (numberOfFrames > 0) {
                selectDrawable(numberOfFrames - 1)
            }
        }
        is AnimatedVectorDrawable -> {
            forceAnimationOnUI()
            // start() initializes the animator so stop() can end it at the final frame.
            start()
            stop()
        }
        else -> {
            start()
            stop()
        }
    }
}
