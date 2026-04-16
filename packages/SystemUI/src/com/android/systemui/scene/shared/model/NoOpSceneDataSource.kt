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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NoOpSceneDataSource(initialSceneKey: SceneKey) : SceneDataSource {
    private val _currentScene = MutableStateFlow(initialSceneKey)
    override val currentScene: StateFlow<SceneKey> = _currentScene.asStateFlow()

    private val _currentOverlays = MutableStateFlow(emptySet<OverlayKey>())
    override val currentOverlays: StateFlow<Set<OverlayKey>> = _currentOverlays.asStateFlow()

    override var transitionState by
        mutableStateOf<TransitionState>(
            TransitionState.Idle(_currentScene.value, _currentOverlays.value)
        )
        private set

    override fun changeScene(toScene: SceneKey, transitionKey: TransitionKey?) {
        instantlyTransitionTo(scene = toScene)
    }

    override fun showOverlay(overlay: OverlayKey, transitionKey: TransitionKey?) {
        instantlyTransitionTo(overlays = _currentOverlays.value + overlay)
    }

    override fun hideOverlay(overlay: OverlayKey, transitionKey: TransitionKey?) {
        instantlyTransitionTo(overlays = _currentOverlays.value - overlay)
    }

    override fun replaceOverlay(from: OverlayKey, to: OverlayKey, transitionKey: TransitionKey?) {
        val current = _currentOverlays.value
        if (from !in current) {
            throw IllegalStateException("Cannot replace overlay $from because it is not shown")
        }
        if (to in current) {
            throw IllegalStateException(
                "Cannot replace overlay with $to because it is already shown"
            )
        }
        instantlyTransitionTo(overlays = current - from + to)
    }

    override fun freezeAndAnimateToCurrentState() = Unit

    override fun instantlyTransitionTo(scene: SceneKey?, overlays: Set<OverlayKey>?) {
        if (scene != null) {
            _currentScene.value = scene
        }
        if (overlays != null) {
            _currentOverlays.value = overlays
        }

        transitionState = TransitionState.Idle(_currentScene.value, _currentOverlays.value)
    }

    override fun startTransitionImmediately(transition: TransitionState.Transition) = Unit
}
