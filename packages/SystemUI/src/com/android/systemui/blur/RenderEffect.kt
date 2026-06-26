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

package com.android.systemui.blur

import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.Shader
import com.android.app.tracing.coroutines.TrackTracer

/** A wrapper around [android.graphics.RenderEffect] that adds Perfetto tracing for blur effects. */
object RenderEffect {

    /** @param trackName Name to trace the max(radiusX, radiusY) on perfetto traces. */
    @JvmStatic
    fun createBlurEffect(
        trackName: String,
        radiusX: Float,
        radiusY: Float,
        edgeTreatment: Shader.TileMode,
    ): PlatformRenderEffect {
        TrackTracer.legacyInstantForGroup(
            RenderEffectTrackPrefix,
            trackName,
            maxOf(radiusX, radiusY).toInt(),
        )
        return PlatformRenderEffect.createBlurEffect(radiusX, radiusY, edgeTreatment)
    }

    /** @param trackName Name to trace the max(radiusX, radiusY) on perfetto traces. */
    @JvmStatic
    fun createBlurEffect(
        trackName: String,
        radiusX: Float,
        radiusY: Float,
        inputEffect: PlatformRenderEffect,
        edgeTreatment: Shader.TileMode,
    ): PlatformRenderEffect {
        TrackTracer.legacyInstantForGroup(
            RenderEffectTrackPrefix,
            trackName,
            maxOf(radiusX, radiusY).toInt(),
        )
        return PlatformRenderEffect.createBlurEffect(radiusX, radiusY, inputEffect, edgeTreatment)
    }

    /** Resets the traced blur radius value for [trackName] to 0 */
    @JvmStatic
    fun endTracing(trackName: String) {
        TrackTracer.legacyInstantForGroup(RenderEffectTrackPrefix, trackName, 0)
    }

    const val RenderEffectTrackPrefix = "blur-RenderEffect"
}
