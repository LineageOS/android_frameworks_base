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

package com.android.systemui.blur.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.android.app.tracing.coroutines.TrackTracer
import com.android.systemui.blur.RenderEffect
import com.google.errorprone.annotations.CompileTimeConstant

/**
 * A blur modifier that takes a lambda for the radius in pixels instead of a value. This prevents
 * unnecessary recompositions when the blur radius changes during animations.
 *
 * @param trackName used to log the changes to the blur radius on perfetto traces.
 */
@Composable
fun Modifier.blur(@CompileTimeConstant trackName: String, radiusProvider: () -> Float): Modifier {
    return this then
        remember(trackName, radiusProvider) {
            Modifier.graphicsLayer {
                val radius = radiusProvider()
                TrackTracer.instantForGroup(
                    RenderEffect.RenderEffectTrackPrefix,
                    trackName,
                    radius.toInt(),
                )
                this.renderEffect =
                    // Only non-zero blur radii are valid BlurEffect parameters
                    if (radius > 0f) {
                        BlurEffect(radius, radius)
                    } else {
                        null
                    }
            }
        }
}
