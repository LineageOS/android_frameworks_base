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

package com.android.systemui.statusbar.notification.stack.domain.interactor

import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.compose.animation.scene.ObservableTransitionState.Transition
import com.android.compose.animation.scene.ObservableTransitionState.Transition.ChangeScene
import com.android.compose.animation.scene.ObservableTransitionState.Transition.OverlayTransition
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.domain.interactor.SceneBackInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.ToAlwaysOnDisplay
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationTransitionThresholds.EXPANSION_FOR_DELAYED_STACK_FADE_IN
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationTransitionThresholds.EXPANSION_FOR_MAX_SCRIM_ALPHA
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** An interactor which controls the visibility and expansion of the NSSL. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class NotificationStackVisibilityInteractor
@Inject
constructor(
    private val sceneInteractor: LegacySceneInteractor,
    private val sceneBackInteractor: SceneBackInteractor,
    private val shadeInteractor: ShadeInteractor,
) {
    private fun expandFractionWhileIdle(
        currentScene: SceneKey,
        backScene: SceneKey?,
        currentOverlays: Set<OverlayKey>,
    ): Float =
        if (
            !shouldSuppressNotifications(currentScene, backScene) &&
                (currentScene.showsNotifications() ||
                    Overlays.NotificationsShade in currentOverlays)
        ) {
            1f
        } else {
            0f
        }

    // This mapping translates scene transitions into stack expansion fractions.
    // It mimics the legacy (pre-Flexiglass) behavior for the NotificationStackScrollLayout
    // to preserve expected expansion and scroll inputs.
    private fun expandFractionDuringSceneChange(sceneChange: ChangeScene): Flow<Float> =
        with(sceneChange) {
            when {
                // Remain fully expanded when transitioning to AOD, to enable fading out in place
                // (i.e. no collapse animation).
                (key == ToAlwaysOnDisplay) && fromScene.showsNotifications() -> flowOf(1f)

                // Transitions following variable Shade expansion
                isTransitioningBetween(Scenes.Gone, Scenes.Shade) ||
                    isTransitioningBetween(Scenes.Occluded, Scenes.Shade) ||
                    isTransitioningBetween(Scenes.Communal, Scenes.Shade) ||
                    isTransitioningBetween(Scenes.Dream, Scenes.Shade) ||
                    isTransitioning(from = Scenes.Shade, to = Scenes.Lockscreen) ->
                    shadeInteractor.shadeExpansionFlow

                // Transitions following delayed variable QS expansion
                isTransitioningBetween(Scenes.Gone, Scenes.QuickSettings) ->
                    shadeInteractor.qsExpansionFlow
                        .map { qsExpansion ->
                            // During QS expansion, increase fraction at same rate as scrim alpha,
                            // but start when scrim alpha is at EXPANSION_FOR_DELAYED_STACK_FADE_IN.
                            (qsExpansion / EXPANSION_FOR_MAX_SCRIM_ALPHA -
                                    EXPANSION_FOR_DELAYED_STACK_FADE_IN)
                                .coerceIn(0f, 1f)
                        }
                        .distinctUntilChanged()

                // Special case: Keep collapsed when entering Lockscreen from Gone to avoid showing
                // the stack early.
                isTransitioning(from = Scenes.Gone, to = Scenes.Lockscreen) -> flowOf(0f)

                // Special case: keep collapsed when transitioning between Lockscreen and Occluded
                // to avoid showing the stack when pressing the power button twice in quick
                // succession when already occluded (which goes from Occluded to Lockscreen and
                // back).
                isTransitioningBetween(Scenes.Lockscreen, Scenes.Occluded) -> flowOf(0f)

                // Stay fully expanded if Lockscreen is involved or both scenes show notifications
                // (Covers: Lockscreen <-> Communal|Dream, Shade <-> QuickSettings, etc.)
                isTransitioningFromOrTo(Scenes.Lockscreen) ||
                    (fromScene.showsNotifications() && toScene.showsNotifications()) -> flowOf(1f)

                // Default to collapsed
                else -> flowOf(0f)
            }
        }

    private fun expandFractionDuringOverlayTransition(
        transitionState: Transition,
        currentScene: SceneKey,
        currentOverlays: Set<OverlayKey>,
    ): Flow<Float> =
        when {
            currentScene.showsNotifications() -> flowOf(1f)
            transitionState.isTransitioningFromOrTo(Overlays.NotificationsShade) ->
                shadeInteractor.shadeExpansionFlow
            Overlays.NotificationsShade in currentOverlays -> flowOf(1f)
            else -> flowOf(0f)
        }

    private fun shouldSuppressNotifications(currentScene: SceneKey, backScene: SceneKey?): Boolean {
        return currentScene == Scenes.QuickSettings &&
            (backScene == Scenes.Communal || backScene == Scenes.Dream)
    }

    private fun SceneKey.showsNotifications(): Boolean {
        return this == Scenes.Lockscreen || this == Scenes.Shade || this == Scenes.QuickSettings
    }

    val expandFraction: Flow<Float> =
        combine(
                sceneInteractor.transitionStateFlow,
                sceneBackInteractor.backScene,
                sceneInteractor.currentOverlays,
            ) { transitionState, backScene, currentOverlays ->
                Triple(transitionState, backScene, currentOverlays)
            }
            .flatMapLatestConflated { (transitionState, backScene, currentOverlays) ->
                when (transitionState) {
                    is Idle -> {
                        flowOf(
                            expandFractionWhileIdle(
                                currentScene = transitionState.currentScene,
                                backScene = backScene,
                                currentOverlays = currentOverlays,
                            )
                        )
                    }

                    is ChangeScene -> expandFractionDuringSceneChange(transitionState)

                    is OverlayTransition ->
                        expandFractionDuringOverlayTransition(
                            transitionState = transitionState,
                            currentScene = transitionState.currentScene,
                            currentOverlays = currentOverlays,
                        )
                }
            }
            .distinctUntilChanged()

    val isStackAtAllVisible: Flow<Boolean> = expandFraction.map { it > 0f }.distinctUntilChanged()
}
