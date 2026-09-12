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
import android.graphics.drawable.DrawableWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.jank.Cuj
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.model.LoadedWhisperIcon
import com.android.systemui.agenticon.ui.model.WhisperBackground
import com.android.systemui.agenticon.ui.viewmodel.ShortWhisperSceneViewModel
import com.android.systemui.util.jank.launchWithJankTrace
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation

@Composable
internal fun WhisperIcons(
    iconList: List<UntrustedIconModel>?,
    viewModel: ShortWhisperSceneViewModel,
    monochromeIconColor: Color,
    modifier: Modifier = Modifier,
) {
    if (iconList?.isNotEmpty() == true) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AgentIconDimensions.IconSpacing),
        ) {
            iconList.forEach {
                key(it) {
                    val iconPainter = rememberWhisperIconPainter(viewModel = viewModel, icon = it)
                    val colorFilter =
                        if (iconPainter.isTintable) {
                            ColorFilter.tint(monochromeIconColor)
                        } else {
                            null
                        }
                    Image(
                        painter = iconPainter.painter,
                        colorFilter = colorFilter,
                        contentDescription = null,
                        modifier = Modifier.size(AgentIconDimensions.IconInWhisperSize),
                    )
                }
            }
        }
    }
}

/** Represents the background painter and text color for the whisper. */
internal data class WhisperBackgroundPainter(
    val painter: Painter,
    val textColor: Color,
    val backgroundProtectionColor: Color,
    val border: BorderStroke? = null,
)

/** Remembers a painter and text color for the whisper background. */
@Composable
internal fun rememberWhisperBackground(
    viewModel: ShortWhisperSceneViewModel
): WhisperBackgroundPainter {
    val context = LocalContext.current
    val heightPx = (AgentIconDimensions.WhisperHeight.value * LocalDensity.current.density).toInt()
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val background by
        produceState<WhisperBackground>(
            initialValue = WhisperBackground.Default,
            viewModel.background,
            context,
            heightPx,
        ) {
            // Since whisper width in pixels is not specified, we do not pass in a custom value for
            // the dimensions.
            value = viewModel.loadBackground(context, ImageLoaderDimensions(heightPx = heightPx))
        }

    return when (background) {
        is WhisperBackground.Default -> {
            WhisperBackgroundPainter(
                painter = ColorPainter(color = MaterialTheme.colorScheme.surfaceContainerLowest),
                textColor = MaterialTheme.colorScheme.onSurface,
                backgroundProtectionColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            )
        }

        is WhisperBackground.Custom -> {
            val customBackground = background as WhisperBackground.Custom
            val loadedDrawable =
                if (UntrustedIconModel.canAnimate) {
                    customBackground.backgroundDrawable
                } else {
                    StaticDrawableWrapper(customBackground.backgroundDrawable)
                }
            val painter = rememberDrawablePainter(loadedDrawable)
            DisposableEffect(painter) {
                var job: Job? = null
                if (loadedDrawable is Animatable) {
                    job =
                        scope.launchWithJankTrace(
                            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_BG_ANIMATION,
                            view = view,
                            timeoutMs = viewModel.currentTimeout.inWholeMilliseconds,
                            endOnCancellation = true,
                        ) {
                            try {
                                if (loadedDrawable is AnimatedVectorDrawable) {
                                    loadedDrawable.forceAnimationOnUI()
                                } else {
                                    loadedDrawable.start()
                                }
                                // Suspend until cancelled by onDispose
                                awaitCancellation()
                            } finally {
                                loadedDrawable.stop()
                            }
                        }
                }
                onDispose { job?.cancel() }
            }
            WhisperBackgroundPainter(
                painter = painter,
                textColor = customBackground.textColor,
                backgroundProtectionColor = customBackground.primaryWallpaperColor,
            )
        }
    }
}

private data class WhisperIconPainter(val painter: Painter, val isTintable: Boolean)

/** Remembers a painter for a whisper icon. */
@Composable
private fun rememberWhisperIconPainter(
    viewModel: ShortWhisperSceneViewModel,
    icon: UntrustedIconModel,
): WhisperIconPainter {
    val context = LocalContext.current
    val sizePx =
        (AgentIconDimensions.IconInWhisperSize.value * LocalDensity.current.density).toInt()

    val loadedIcon by
        produceState<LoadedWhisperIcon?>(initialValue = null, icon, context) {
            value =
                viewModel.loadIconDrawable(
                    context,
                    icon,
                    ImageLoaderDimensions.createSquareDimensions(sizePx),
                )
        }

    val staticDrawable = loadedIcon?.drawable?.let { StaticDrawableWrapper(it) }
    return WhisperIconPainter(
        rememberDrawablePainter(staticDrawable),
        isTintable = loadedIcon?.isTintable ?: false,
    )
}

/**
 * Wraps a [Drawable] to hide its [Animatable] interface if it has one, preventing auto-animation in
 * [rememberDrawablePainter].
 */
private class StaticDrawableWrapper(delegate: Drawable) : DrawableWrapper(delegate)
