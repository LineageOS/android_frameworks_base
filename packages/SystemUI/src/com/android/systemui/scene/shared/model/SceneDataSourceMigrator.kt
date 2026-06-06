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

package com.android.systemui.scene.shared.model

import android.util.Log
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey

/** Responsible for migrating state between [SceneDataSource] instances. */
object SceneDataSourceMigrator {

    fun migrate(
        from: SceneDataSource,
        to: SceneDataSource,
        supportedScenes: Set<SceneKey>,
        supportedOverlays: Set<OverlayKey>,
    ) {
        val currentScene = from.currentScene.value
        val currentOverlays = from.currentOverlays.value

        // Only transition to the new scene/overlay if the incoming data source supports it
        val sceneToTransition = currentScene.takeIf { it in supportedScenes }
        val overlaysToTransition =
            currentOverlays.intersect(supportedOverlays).takeIf { it.isNotEmpty() }

        if (sceneToTransition != currentScene || overlaysToTransition != currentOverlays) {
            Log.w(
                TAG,
                "Incoming delegate does not support scene $currentScene or overlays " +
                    "$currentOverlays. Falling back to scene: $sceneToTransition, " +
                    "overlays: $overlaysToTransition",
            )
        }

        to.instantlyTransitionTo(scene = sceneToTransition, overlays = overlaysToTransition)
    }

    private const val TAG = "SceneDataSourceMigrator"
}
