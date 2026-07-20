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
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.jank.Cuj
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.ui.R
import com.android.systemui.agenticon.ui.model.WhisperBackground
import com.android.systemui.agenticon.ui.viewmodel.WhisperSceneViewModel
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.util.jank.launchWithJankTrace
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation

/** Renders the agent's whisper UI, with text and optional background. */
// TODO: b/514310130 - Limit number of trailing icons shown if they don't fit.
@Composable
fun ContentScope.WhisperScene(viewModel: WhisperSceneViewModel, modifier: Modifier = Modifier) {
    val defaultContentDescription = stringResource(R.string.whisper_default_content_description)
    val text = viewModel.text
    val isEmptyText = TextUtils.isEmpty(text)
    Box(
        modifier =
            modifier
                .element(AgentIconStl.Elements.Whisper)
                .limitWidthToCutout(LocalDisplayCutout.current)
                // TODO: b/514310130: Use `alignWithCutout` modifier so the whisper is
                // center-aligned with the cutout.
                .clickable(role = Role.Button) { viewModel.launchAgentIntent() }
                .semantics {
                    if (!TextUtils.isEmpty(viewModel.contentDescription)) {
                        contentDescription = viewModel.contentDescription?.toString() ?: ""
                    } else if (isEmptyText) {
                        contentDescription = defaultContentDescription
                    }
                }
    ) {
        Box(modifier = Modifier.height(AgentIconDimensions.WhisperHeight)) {
            val (backgroundPainter, textColor) = rememberWhisperBackground(viewModel = viewModel)
            Image(
                painter = backgroundPainter,
                contentDescription = null,
                modifier = Modifier.matchParentSize().clip(shape = MaterialTheme.shapes.extraLarge),
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterStart,
            )

            val whisperHasContent =
                !isEmptyText ||
                    (viewModel.leadingIcons?.isNotEmpty() == true) ||
                    (viewModel.trailingIcons?.isNotEmpty() == true)
            // TODO(b/514310130): Don't transition to scene when whisper doesn't have content
            if (whisperHasContent) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp).align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WhisperIcons(viewModel.leadingIcons, viewModel)

                    if (text != null && !isEmptyText) {
                        Text(
                            text = text,
                            color = textColor,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }

                    WhisperIcons(viewModel.trailingIcons, viewModel)
                }
            }
        }
    }
}

@Composable
private fun WhisperIcons(
    iconList: List<UntrustedIconModel>?,
    viewModel: WhisperSceneViewModel,
    modifier: Modifier = Modifier,
) {
    if (iconList?.isNotEmpty() == true) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            iconList.forEach {
                key(it) {
                    Image(
                        painter = rememberWhisperIconPainter(viewModel = viewModel, icon = it),
                        contentDescription = null,
                        modifier = Modifier.size(AgentIconDimensions.IconInWhisperSize),
                    )
                }
            }
        }
    }
}

/** Represents the background painter and text color for the whisper. */
private data class WhisperBackgroundPainter(val painter: Painter, val textColor: Color)

/** Remembers a painter and text color for the whisper background. */
@Composable
private fun rememberWhisperBackground(viewModel: WhisperSceneViewModel): WhisperBackgroundPainter {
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
                painter = ColorPainter(color = Color.Black),
                textColor = Color.White,
            )
        }

        is WhisperBackground.Custom -> {
            val customBackground = background as WhisperBackground.Custom
            val loadedDrawable = customBackground.backgroundDrawable
            val painter = rememberDrawablePainter(loadedDrawable)
            DisposableEffect(painter) {
                var job: Job? = null
                if (loadedDrawable is Animatable) {
                    job =
                        scope.launchWithJankTrace(
                            cuj = Cuj.CUJ_AGENT_ICON_WHISPER_BG_ANIMATION,
                            view = view,
                            timeoutMs =
                                (AgentIconInteractor.WHISPER_DURATION * 2).inWholeMilliseconds,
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
            WhisperBackgroundPainter(painter, customBackground.textColor)
        }
    }
}

/** Remembers a painter for a whisper icon. */
@Composable
private fun rememberWhisperIconPainter(
    viewModel: WhisperSceneViewModel,
    icon: UntrustedIconModel,
): Painter {
    val context = LocalContext.current
    val sizePx =
        (AgentIconDimensions.IconInWhisperSize.value * LocalDensity.current.density).toInt()

    val drawable by
        produceState<Drawable?>(initialValue = null, icon, context) {
            value =
                viewModel.loadIconDrawable(
                    context,
                    icon,
                    ImageLoaderDimensions.createSquareDimensions(sizePx),
                )
        }
    return rememberDrawablePainter(drawable)
}
