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
package com.android.systemui.scene.domain.interactor

import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.log.table.TableLogBuffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@Deprecated("Use SceneInteractor for non-flow operations")
interface LegacySceneInteractor : SceneInteractor {

    /**
     * The current scene.
     *
     * Note that during a transition between scenes, more than one scene might be rendered but only
     * one is considered the committed/current scene.
     */
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("currentSceneAsState"))
    val currentScene: StateFlow<SceneKey>

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("currentOverlaysAsState"),
    )
    val currentOverlays: StateFlow<Set<OverlayKey>>

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("transitionState"))
    val transitionStateFlow: StateFlow<ObservableTransitionState>

    /**
     * The key of the content that the UI is currently transitioning to or `null` if there is no
     * active transition at the moment.
     *
     * This is a convenience wrapper around [transitionStateFlow], meant for flow-challenged
     * consumers like Java code.
     */
    val transitioningTo: StateFlow<ContentKey?>

    /**
     * Whether user input is ongoing for the current transition. For example, if the user is swiping
     * their finger to transition between scenes, this value will be true while their finger is on
     * the screen, then false for the rest of the transition.
     */
    val isTransitionUserInputOngoing: StateFlow<Boolean>

    @Deprecated("Prefer the more performant, non-Flow version.", ReplaceWith("isVisible"))
    val isVisibleFlow: StateFlow<Boolean>

    /** Whether there's an ongoing remotely-initiated user interaction. */
    val isRemoteUserInteractionOngoing: StateFlow<Boolean>

    /**
     * Whether there's an ongoing user interaction started in the scene container Compose hierarchy.
     */
    val isSceneContainerUserInputOngoing: StateFlow<Boolean>

    /**
     * The current content that has the highest z-order out of all currently shown scenes and
     * overlays.
     *
     * Note that during a transition between content, a different content may have the highest z-
     * order. Only the one provided by this flow is considered the current logical topmost content.
     */
    @Deprecated("Only to be used for compatibility with KeyguardTransitionFramework")
    val topmostContent: StateFlow<ContentKey>

    /**
     * The amount of transition into or out of the given [content].
     *
     * The value will be `0` if not in this scene or `1` when fully in the given scene.
     */
    fun transitionProgress(content: ContentKey): Flow<Float>

    /**
     * Returns a filtered version of [unfiltered], without action-result entries that would navigate
     * to disabled scenes.
     */
    fun filteredUserActions(
        unfiltered: Flow<Map<UserAction, UserActionResult>>
    ): Flow<Map<UserAction, UserActionResult>>

    suspend fun hydrateTableLogBuffer(tableLogBuffer: TableLogBuffer)

    /**
     * Binds the given flow so the system remembers it.
     *
     * Note that you must call is with `null` when the UI is done or risk a memory leak.
     */
    fun setTransitionState(
        transitionState: Flow<com.android.compose.animation.scene.ObservableTransitionState>?
    )

    /**
     * Returns the [concrete scene][Scenes] for [sceneKey] if it is a [scene family][SceneFamilies],
     * otherwise returns a singleton [Flow] containing [sceneKey].
     */
    fun resolveSceneFamily(sceneKey: SceneKey): Flow<SceneKey>

    /**
     * Returns the [concrete scene][Scenes] for [sceneKey] if it is a [scene family][SceneFamilies],
     * otherwise returns `null`.
     */
    fun resolveSceneFamilyOrNull(sceneKey: SceneKey): StateFlow<SceneKey>?
}
