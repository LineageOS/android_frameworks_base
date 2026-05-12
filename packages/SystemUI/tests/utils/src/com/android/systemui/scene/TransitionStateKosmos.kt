/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.scene

import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.testing.VisibleForTestingStlApi
import com.android.compose.animation.scene.testing.setCurrentOverlaysWhenTransitionStarted
import com.android.compose.animation.scene.testing.setCurrentSceneWhenTransitionStarted
import com.android.systemui.scene.shared.model.Scenes

@OptIn(VisibleForTestingStlApi::class)
fun changeSceneTransition(
    fromScene: SceneKey = Scenes.Lockscreen,
    toScene: SceneKey = Scenes.Shade,
    alreadyOpenOverlays: Set<OverlayKey> = emptySet(),
    progressValue: Float = 1f,
): TransitionState.Transition.ChangeScene {
    return object :
            TransitionState.Transition.ChangeScene(fromScene = fromScene, toScene = toScene) {
            override val progress: Float = progressValue
            override val progressVelocity: Float = 0f
            override val isInitiatedByUserInput: Boolean = false
            override val isUserInputOngoing: Boolean = false

            override fun freezeAndAnimateToCurrentState() {}

            override val currentScene: SceneKey
                get() = fromScene

            override suspend fun run() {}
        }
        .apply {
            setCurrentSceneWhenTransitionStarted(fromScene)
            setCurrentOverlaysWhenTransitionStarted(alreadyOpenOverlays)
        }
}

@OptIn(VisibleForTestingStlApi::class)
fun sceneToOverlayTransition(
    fromScene: SceneKey,
    overlay: OverlayKey,
    progress: Float,
    alreadyOpenOverlays: Set<OverlayKey> = emptySet(),
): TransitionState.Transition.ShowOrHideOverlay {
    return object :
            TransitionState.Transition.ShowOrHideOverlay(
                overlay = overlay,
                fromOrToScene = fromScene,
                fromContent = fromScene,
                toContent = overlay,
            ) {
            override val isEffectivelyShown: Boolean
                get() = progress == 1f

            override val progress: Float
                get() = progress

            override val progressVelocity: Float
                get() = 1f

            override val isInitiatedByUserInput: Boolean
                get() = false

            override val isUserInputOngoing: Boolean
                get() = false

            override suspend fun run() {}

            override fun freezeAndAnimateToCurrentState() {}
        }
        .apply {
            setCurrentSceneWhenTransitionStarted(fromScene)
            setCurrentOverlaysWhenTransitionStarted(alreadyOpenOverlays)
        }
}

@OptIn(VisibleForTestingStlApi::class)
fun overlayToSceneTransition(
    toScene: SceneKey,
    overlay: OverlayKey,
    progress: Float,
    alreadyOpenOverlays: Set<OverlayKey> = emptySet(),
): TransitionState.Transition.ShowOrHideOverlay {
    return object :
            TransitionState.Transition.ShowOrHideOverlay(
                overlay = overlay,
                fromOrToScene = toScene,
                fromContent = overlay,
                toContent = toScene,
            ) {
            override val isEffectivelyShown: Boolean
                get() = progress == 0f

            override val progress: Float
                get() = progress

            override val progressVelocity: Float
                get() = 1f

            override val isInitiatedByUserInput: Boolean
                get() = false

            override val isUserInputOngoing: Boolean
                get() = false

            override suspend fun run() {}

            override fun freezeAndAnimateToCurrentState() {}
        }
        .apply {
            setCurrentSceneWhenTransitionStarted(toScene)
            setCurrentOverlaysWhenTransitionStarted(setOf(overlay) + alreadyOpenOverlays)
        }
}

@OptIn(VisibleForTestingStlApi::class)
fun overlayToOverlayTransition(
    currentScene: SceneKey,
    fromOverlay: OverlayKey,
    toOverlay: OverlayKey,
    progress: Float,
    alreadyOpenOverlays: Set<OverlayKey> = emptySet(),
): TransitionState.Transition.ReplaceOverlay {
    return object :
            TransitionState.Transition.ReplaceOverlay(
                fromOverlay = fromOverlay,
                toOverlay = toOverlay,
            ) {
            override val effectivelyShownOverlay: OverlayKey
                get() = if (progress == 1f) toOverlay else fromOverlay

            override val progress: Float
                get() = progress

            override val progressVelocity: Float
                get() = 1f

            override val isInitiatedByUserInput: Boolean
                get() = false

            override val isUserInputOngoing: Boolean
                get() = false

            override suspend fun run() {}

            override fun freezeAndAnimateToCurrentState() {}
        }
        .apply {
            setCurrentSceneWhenTransitionStarted(currentScene)
            setCurrentOverlaysWhenTransitionStarted(setOf(fromOverlay) + alreadyOpenOverlays)
        }
}
