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

import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.android.compose.animation.scene.ContentScope
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.ui.viewmodel.IconSceneViewModel
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ContentScope.IconScene(
    viewModel: IconSceneViewModel,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    AgentIconContent(
        viewModel = viewModel,
        iconColor = iconColor,
        modifier =
            modifier.element(AgentIconStl.Elements.Icon).clickable { viewModel.launchAgentIntent() },
    )
}

@Composable
fun AgentIconContent(
    viewModel: IconSceneViewModel,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    val icon = viewModel.icon
    // TODO(b/514310130): Don't transition to scene when icon is null?
    if (icon != null) {
        Box(modifier = modifier) {
            Image(
                painter = rememberIconDrawablePainter(viewModel = viewModel),
                contentDescription = icon.contentDescription,
                colorFilter = ColorFilter.tint(iconColor),
                modifier = Modifier.size(AgentIconDimensions.IconSize),
            )
        }
    }
}

/** Remembers a painter for a specific [IconSceneViewModel]. */
@Composable
private fun rememberIconDrawablePainter(viewModel: IconSceneViewModel): Painter {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Icons are square-shaped and have the same height and width, as used in ImageLoaderDimensions
    // below.
    val sizePx = (AgentIconDimensions.IconSize.value * LocalDensity.current.density).toInt()

    val drawable by
        produceState<Drawable?>(initialValue = null, viewModel.icon, context) {
            value = viewModel.loadIconDrawable(context,
                ImageLoaderDimensions.createSquareDimensions(sizePx))
        }
    val painter = rememberDrawablePainter(drawable)
    val shouldLoopAnimation = viewModel.shouldLoopAnimation
    DisposableEffect(painter, shouldLoopAnimation) {
        val loadedDrawable = drawable
        if (loadedDrawable is Animatable) {
            scope.launch {
                val maxDuration = if (shouldLoopAnimation) 60.seconds else 3.seconds
                // TODO: b/532500533 - If the icon is a finite animation but `shouldLoopAnimation`
                // is true, we should re-play the finite animation until 60 seconds is reached.
                if (loadedDrawable is AnimatedVectorDrawable) {
                    loadedDrawable.forceAnimationOnUI()
                } else {
                    loadedDrawable.start()
                }
                delay(maxDuration)
                loadedDrawable.stop()
            }
        }
        onDispose {
            if (loadedDrawable is Animatable) {
                loadedDrawable.stop()
            }
        }
    }
    return painter
}
