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
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.agenticon.ui.viewmodel.WhisperSceneViewModel

/** Renders the agent's whisper UI, with text and optional background. */
// TODO: b/514310130 - Limit size to camera cutout.
// TODO: b/514310130 - Add fade gradient at the end if text is too large.
@Composable
fun WhisperScene(viewModel: WhisperSceneViewModel, modifier: Modifier = Modifier) {
    Box(modifier = modifier.clickable { viewModel.onClick() }) {
        Box(modifier = Modifier.height(AgentIconDimensions.Height)) {
            val customBackground = viewModel.background
            val (painter, textColor) =
                if (customBackground != null) {
                    Pair(
                        rememberWhisperBackgroundPainter(viewModel = viewModel),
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
                text = viewModel.text ?: "",
                color = textColor,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp).align(Alignment.Center),
            )
        }
    }
}

/** Remembers a painter for the whisper background. */
@Composable
private fun rememberWhisperBackgroundPainter(viewModel: WhisperSceneViewModel): Painter {
    val context = LocalContext.current
    val drawable by
        produceState<Drawable?>(initialValue = null, viewModel, context) {
            value = viewModel.loadBackground(context)
        }
    return rememberDrawablePainter(drawable)
}
