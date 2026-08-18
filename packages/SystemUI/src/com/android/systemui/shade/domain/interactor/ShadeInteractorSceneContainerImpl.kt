/*
 * Copyright (C) 2023 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.shade.domain.interactor

import android.graphics.Rect
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.shared.model.KeyguardTransitionKeys.WithAnimationOverLockscreen
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor.HideOverlayCommand
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.logger.SceneLogger
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.SceneFamilies
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.Instant
import com.android.systemui.scene.shared.model.TransitionKeys.ToAlwaysOnDisplay
import com.android.systemui.scene.shared.model.TransitionKeys.ToSplitShade
import com.android.systemui.shade.ShadeOverlayBoundsListener
import com.android.systemui.shade.data.repository.ShadeRepository
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.quickactions.StatusBarQuickActionChips
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** ShadeInteractor implementation for Scene Container. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class ShadeInteractorSceneContainerImpl
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    private val shadeRepository: ShadeRepository,
    private val sceneInteractor: LegacySceneInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val sceneLogger: SceneLogger,
) : BaseShadeInteractor {
    init {
        SceneContainerFlag.unsafeAssertInNewMode()
    }

    override val shadeExpansionFlow: StateFlow<Float> =
        shadeModeInteractor.shadeModeFlow
            .flatMapLatest { shadeMode ->
                transitionProgressExpansionFlow(shadeMode.notificationsContentKey)
            }
            .stateIn(scope, SharingStarted.Eagerly, 0f)

    override val shadeExpansion: Float
        get() = transitionProgressExpansion(shadeModeInteractor.shadeMode.notificationsContentKey)

    override val isNotificationsExpanded: StateFlow<Boolean> =
        shadeExpansionFlow.map { it > 0 }.stateIn(scope, SharingStarted.Eagerly, false)

    override val qsExpansionFlow: StateFlow<Float> =
        shadeModeInteractor.shadeModeFlow
            .flatMapLatest { shadeMode -> transitionProgressExpansionFlow(shadeMode.qsContentKey) }
            .stateIn(scope, SharingStarted.Eagerly, 0f)

    override val qsExpansion: Float
        get() = transitionProgressExpansion(shadeModeInteractor.shadeMode.qsContentKey)

    override val isQsExpanded: StateFlow<Boolean> =
        qsExpansionFlow.map { it > 0 }.stateIn(scope, SharingStarted.Eagerly, false)

    override val isQsBypassingShade: Flow<Boolean> =
        shadeModeInteractor.shadeModeFlow
            .flatMapLatestConflated { shadeMode ->
                sceneInteractor.transitionStateFlow
                    .map { state ->
                        when (state) {
                            is ObservableTransitionState.Idle -> false
                            is ObservableTransitionState.Transition ->
                                state.toContent == shadeMode.qsContentKey &&
                                    state.fromContent != shadeMode.notificationsContentKey
                        }
                    }
                    .distinctUntilChanged()
            }
            .distinctUntilChanged()

    override val isQsFullscreen: Flow<Boolean> =
        shadeModeInteractor.shadeModeFlow
            .flatMapLatest { shadeMode ->
                when (shadeMode) {
                    ShadeMode.Single -> Scenes.QuickSettings.isShownAndIdle
                    ShadeMode.Split -> flowOf(false)
                    ShadeMode.Dual -> Overlays.QuickSettingsShade.isShownAndIdle
                }
            }
            .distinctUntilChanged()

    override val anyExpansion: StateFlow<Float> =
        createAnyExpansionFlow(scope, shadeExpansionFlow, qsExpansionFlow)

    override val isAnyExpanded =
        anyExpansion.map { it > 0f }.stateIn(scope, SharingStarted.Eagerly, false)

    @Deprecated("consider using isAnyExpanded instead")
    override val isAnyExpansionGreaterThanZero: StateFlow<Boolean> = isAnyExpanded

    override val isUserInteractingWithShade: Flow<Boolean> =
        shadeModeInteractor.shadeModeFlow.flatMapLatest { shadeMode ->
            when (shadeMode) {
                ShadeMode.Single,
                ShadeMode.Split -> sceneBasedInteracting(sceneInteractor, Scenes.Shade)
                ShadeMode.Dual ->
                    overlayBasedInteracting(sceneInteractor, Overlays.NotificationsShade)
            }
        }

    override val isUserInteractingWithQs: Flow<Boolean> =
        shadeModeInteractor.shadeModeFlow.flatMapLatest { shadeMode ->
            when (shadeMode) {
                ShadeMode.Single -> sceneBasedInteracting(sceneInteractor, Scenes.QuickSettings)
                ShadeMode.Split -> sceneBasedInteracting(sceneInteractor, Scenes.Shade)
                ShadeMode.Dual ->
                    overlayBasedInteracting(sceneInteractor, Overlays.QuickSettingsShade)
            }
        }

    private fun isBouncerActive(): Boolean {
        return Overlays.Bouncer in sceneInteractor.currentOverlaysAsState
    }

    override fun expandNotificationsShade(loggingReason: String, transitionKey: TransitionKey?) {
        if (shadeModeInteractor.isDualShade) {
            if (isBouncerActive()) {
                sceneLogger.logContentChangeRejection(
                    from = null,
                    to = Overlays.NotificationsShade,
                    originalChangeReason = loggingReason,
                    rejectionReason = "Bouncer is active",
                )
                return
            }
            // Hide all overlays that can not be displayed with the notifications overlay.
            notificationsMutuallyExclusiveOverlays.forEach {
                sceneInteractor.hideOverlay(
                    overlay = it,
                    loggingReason = loggingReason,
                    transitionKey = transitionKey,
                )
            }
            // Expand the notifications shade.
            sceneInteractor.showOverlay(
                overlay = Overlays.NotificationsShade,
                loggingReason = loggingReason,
                transitionKey = transitionKey,
            )
        } else {
            changeSingleShadeScene(Scenes.Shade, transitionKey, loggingReason)
        }
    }

    private fun changeSingleShadeScene(
        sceneKey: SceneKey,
        transitionKey: TransitionKey?,
        loggingReason: String,
    ) {
        if (transitionKey == Instant) {
            sceneInteractor.snapToScene(sceneKey, loggingReason)
        } else {
            sceneInteractor.changeScene(
                toScene = sceneKey,
                loggingReason = loggingReason,
                transitionKey =
                    transitionKey ?: ToSplitShade.takeIf { shadeModeInteractor.isSplitShade },
            )
        }
    }

    override fun expandQuickSettingsShade(loggingReason: String, transitionKey: TransitionKey?) {
        if (shadeModeInteractor.isDualShade) {
            if (isBouncerActive()) {
                // TODO(b/540853921): Clicking the settings button on the volume dialog while on
                //  bouncer won't have effect.
                sceneLogger.logContentChangeRejection(
                    from = null,
                    to = Overlays.QuickSettingsShade,
                    originalChangeReason = loggingReason,
                    rejectionReason = "Bouncer is active",
                )
                return
            }
            // Hide all overlays that cannot be displayed with the quick settings overlays.
            qsMutuallyExclusiveOverlays.forEach {
                sceneInteractor.hideOverlay(
                    overlay = it,
                    loggingReason = loggingReason,
                    transitionKey = transitionKey,
                )
            }
            // Expand the quick settings shade.
            sceneInteractor.showOverlay(
                overlay = Overlays.QuickSettingsShade,
                loggingReason = loggingReason,
                transitionKey = transitionKey,
            )
        } else {
            val toScene =
                if (shadeModeInteractor.isSplitShade) Scenes.Shade else Scenes.QuickSettings
            changeSingleShadeScene(toScene, transitionKey, loggingReason)
        }
    }

    override fun collapseNotificationsShade(loggingReason: String, transitionKey: TransitionKey?) {
        if (shadeModeInteractor.isDualShade) {
            if (isBouncerActive()) {
                sceneLogger.logContentChangeRejection(
                    from = Overlays.NotificationsShade,
                    to = null,
                    originalChangeReason = loggingReason,
                    rejectionReason = "Bouncer is active",
                )
                return
            }
            if (transitionKey == Instant) {
                sceneInteractor.instantlyHideOverlay(
                    overlay = Overlays.NotificationsShade,
                    loggingReason = loggingReason,
                )
            } else {
                sceneInteractor.hideOverlay(
                    overlay = Overlays.NotificationsShade,
                    loggingReason = loggingReason,
                    transitionKey = transitionKey,
                )
            }
            return
        }

        // Do nothing if the shade is not open
        if (sceneInteractor.currentScene.value != Scenes.Shade) {
            return
        }

        if (transitionKey == Instant) {
            // TODO(b/356596436): Define instant transition instead of snapToScene().
            sceneInteractor.snapToScene(
                toScene = SceneFamilies.Home,
                loggingReason = "$loggingReason (collapseNotificationsShade)",
                hideOverlays = sceneInteractor.hideAllOverlaysExceptBouncer,
            )
        } else {
            sceneInteractor.changeScene(
                toScene = SceneFamilies.Home,
                loggingReason = "$loggingReason (collapseNotificationsShade)",
                transitionKey =
                    transitionKey ?: ToSplitShade.takeIf { shadeModeInteractor.isSplitShade },
                hideOverlays = sceneInteractor.hideAllOverlaysExceptBouncer,
            )
        }
    }

    override fun collapseQuickSettingsShade(
        loggingReason: String,
        transitionKey: TransitionKey?,
        bypassNotificationsShade: Boolean,
    ) {
        if (shadeModeInteractor.isDualShade) {
            if (isBouncerActive()) {
                sceneLogger.logContentChangeRejection(
                    from = Overlays.QuickSettingsShade,
                    to = null,
                    originalChangeReason = loggingReason,
                    rejectionReason = "Bouncer is active",
                )
                return
            }
            if (transitionKey == Instant) {
                sceneInteractor.instantlyHideOverlay(
                    overlay = Overlays.QuickSettingsShade,
                    loggingReason = loggingReason,
                )
            } else {
                sceneInteractor.hideOverlay(
                    overlay = Overlays.QuickSettingsShade,
                    loggingReason = loggingReason,
                    transitionKey = transitionKey,
                )
            }
            return
        }

        // Do nothing if the quick settings is not open
        val currentScene = sceneInteractor.currentScene.value
        if (currentScene != Scenes.QuickSettings && currentScene != Scenes.Shade) {
            return
        }
        val isSplitShade = shadeModeInteractor.isSplitShade
        val targetScene =
            if (bypassNotificationsShade || isSplitShade) SceneFamilies.Home else Scenes.Shade

        if (transitionKey == Instant) {
            // TODO(b/356596436): Define instant transition instead of snapToScene().
            sceneInteractor.snapToScene(
                toScene = targetScene,
                loggingReason = "$loggingReason (collapseQuickSettingsShade)",
                hideOverlays = sceneInteractor.hideAllOverlaysExceptBouncer,
            )
        } else {
            sceneInteractor.changeScene(
                toScene = targetScene,
                loggingReason = "$loggingReason (collapseQuickSettingsShade)",
                transitionKey = transitionKey ?: ToSplitShade.takeIf { isSplitShade },
                hideOverlays = sceneInteractor.hideAllOverlaysExceptBouncer,
            )
        }
    }

    override fun toggleNotificationsShade(loggingReason: String, transitionKey: TransitionKey?) {
        check(shadeModeInteractor.isDualShade) {
            "toggleNotificationsShade should only be called when dualShade is enabled."
        }
        if (isNotificationsExpanded.value) {
            collapseNotificationsShade(loggingReason, transitionKey)
        } else {
            expandNotificationsShade(loggingReason, transitionKey)
        }
    }

    override fun toggleQuickSettingsShade(loggingReason: String, transitionKey: TransitionKey?) {
        check(shadeModeInteractor.isDualShade) {
            "toggleQuickSettingsShade should only be called when dualShade is enabled."
        }
        if (isQsExpanded.value) {
            collapseQuickSettingsShade(
                loggingReason = loggingReason,
                transitionKey = transitionKey,
                bypassNotificationsShade = true,
            )
        } else {
            expandQuickSettingsShade(loggingReason, transitionKey)
        }
    }

    override fun collapseEitherShade(loggingReason: String, transitionKey: TransitionKey?) {
        // Note: The notifications shade and QS shade may be both partially expanded simultaneously,
        // so we don't use an 'else' clause here.
        if (shadeExpansionFlow.value > 0) {
            collapseNotificationsShade(loggingReason = loggingReason, transitionKey = transitionKey)
        }
        if (isQsExpanded.value) {
            collapseQuickSettingsShade(
                loggingReason = loggingReason,
                transitionKey = transitionKey,
                bypassNotificationsShade = true,
            )
        }
    }

    override fun setShadeOverlayBounds(bounds: Rect?) {
        shadeRepository.setShadeOverlayBounds(bounds)
    }

    override fun addShadeOverlayBoundsListener(listener: ShadeOverlayBoundsListener) {
        shadeRepository.addShadeBoundsListener(listener)
    }

    override fun removeShadeOverlayBoundsListener(listener: ShadeOverlayBoundsListener) {
        shadeRepository.removeShadeBoundsListener(listener)
    }

    /**
     * Returns a flow that uses scene transition progress to and from a content to a 0-1 expansion
     * amount float.
     */
    private fun transitionProgressExpansionFlow(contentKey: ContentKey): Flow<Float> {
        return when (contentKey) {
            is SceneKey -> sceneBasedExpansion(sceneInteractor, contentKey)
            is OverlayKey -> overlayBasedExpansionFlow(sceneInteractor, contentKey)
        }
    }

    /**
     * Synchronously evaluates the scene transition progress to and from a content key to a 0-1
     * expansion amount float based on Snapshot state.
     */
    private fun transitionProgressExpansion(contentKey: ContentKey): Float {
        val transitionState = sceneInteractor.transitionState
        return when (contentKey) {
            is SceneKey -> transitionState.sceneExpansionAmount(contentKey)
            is OverlayKey -> transitionState.expansionAmount(contentKey)
        }
    }

    /**
     * Returns a flow that uses scene transition progress to and from a scene that is pulled down
     * from the top of the screen to a 0-1 expansion amount float.
     */
    fun sceneBasedExpansion(sceneInteractor: LegacySceneInteractor, sceneKey: SceneKey) =
        sceneInteractor
            .resolveSceneFamily(sceneKey)
            .flatMapLatestConflated { resolvedSceneKey ->
                sceneInteractor.transitionStateFlow
                    .flatMapLatestConflated { state ->
                        when (state) {
                            is ObservableTransitionState.Idle ->
                                flowOf(if (state.currentScene == resolvedSceneKey) 1f else 0f)
                            is ObservableTransitionState.Transition.OverlayTransition ->
                                flowOf(if (state.currentScene == resolvedSceneKey) 1f else 0f)
                            is ObservableTransitionState.Transition.ChangeScene ->
                                when (resolvedSceneKey) {
                                    state.toContent -> state.progress
                                    state.fromContent ->
                                        if (
                                            state.key == ToAlwaysOnDisplay ||
                                                state.key == WithAnimationOverLockscreen
                                        ) {
                                            // Keep the scene expanded during a transition to AOD to
                                            // fake out in place, or while running a notification
                                            // animation to unlock
                                            flowOf(1f)
                                        } else {
                                            state.progress.map { progress -> 1 - progress }
                                        }
                                    else -> flowOf(0f)
                                }
                        }
                    }
                    .distinctUntilChanged()
            }
            .distinctUntilChanged()

    /**
     * Returns a flow that uses scene transition data to determine whether the user is interacting
     * with a scene that is pulled down from the top of the screen.
     */
    fun sceneBasedInteracting(sceneInteractor: LegacySceneInteractor, sceneKey: SceneKey) =
        sceneInteractor.transitionStateFlow
            .flatMapLatestConflated { state ->
                when (state) {
                    is ObservableTransitionState.Idle -> flowOf(false)
                    is ObservableTransitionState.Transition ->
                        sceneInteractor.resolveSceneFamily(sceneKey).map { resolvedSceneKey ->
                            state.isInitiatedByUserInput &&
                                (state.toContent == resolvedSceneKey ||
                                    state.fromContent == resolvedSceneKey)
                        }
                }
            }
            .distinctUntilChanged()

    /**
     * Returns a flow that uses scene transition progress to and from [overlay] to a 0-1 expansion
     * amount float.
     */
    private fun overlayBasedExpansionFlow(
        sceneInteractor: LegacySceneInteractor,
        overlay: OverlayKey,
    ) =
        sceneInteractor.transitionStateFlow
            .flatMapLatestConflated { state ->
                when (state) {
                    is ObservableTransitionState.Idle ->
                        flowOf(if (overlay in state.currentOverlays) 1f else 0f)
                    is ObservableTransitionState.Transition ->
                        if (state.toContent == overlay) {
                            state.progress
                        } else if (state.fromContent == overlay) {
                            if (
                                state.key == ToAlwaysOnDisplay ||
                                    state.key == WithAnimationOverLockscreen
                            ) {
                                // Keep the scene expanded during a transition to AOD to
                                // fake out in place, or while running a notification
                                // animation to unlock
                                flowOf(1f)
                            } else {
                                state.progress.map { progress -> 1 - progress }
                            }
                        } else {
                            state.currentOverlays().map { if (overlay in it) 1f else 0f }
                        }
                }
            }
            .distinctUntilChanged()

    private fun TransitionState.expansionAmount(overlay: OverlayKey): Float =
        when (this) {
            is TransitionState.Idle -> if (overlay in currentOverlays) 1f else 0f

            is TransitionState.Transition -> {
                if (toContent == overlay) {
                    progress
                } else if (fromContent == overlay) {
                    if (key == ToAlwaysOnDisplay || key == WithAnimationOverLockscreen) {
                        1f
                    } else {
                        1f - progress
                    }
                } else {
                    if (overlay in currentOverlays) 1f else 0f
                }
            }
        }

    /**
     * Synchronously evaluates the scene transition progress to and from a scene to a 0-1 expansion
     * amount float.
     */
    private fun TransitionState.sceneExpansionAmount(sceneKey: SceneKey): Float {
        return when (this) {
            is TransitionState.Idle -> if (currentScene == sceneKey) 1f else 0f

            is TransitionState.Transition -> {
                if (toContent == sceneKey) {
                    progress
                } else if (fromContent == sceneKey) {
                    if (key == ToAlwaysOnDisplay || key == WithAnimationOverLockscreen) {
                        1f
                    } else {
                        1f - progress
                    }
                } else {
                    0f
                }
            }
        }
    }

    /**
     * Returns a flow that uses scene transition data to determine whether the user is interacting
     * with [overlay].
     */
    private fun overlayBasedInteracting(
        sceneInteractor: LegacySceneInteractor,
        overlay: OverlayKey,
    ) =
        sceneInteractor.transitionStateFlow
            .map { state ->
                when (state) {
                    is ObservableTransitionState.Idle -> false
                    is ObservableTransitionState.Transition ->
                        state.isInitiatedByUserInput &&
                            (state.toContent == overlay || state.fromContent == overlay)
                }
            }
            .distinctUntilChanged()

    /** Whether this content key is currently shown and in idle transition state. */
    private val ContentKey.isShownAndIdle: Flow<Boolean>
        get() {
            return sceneInteractor.transitionStateFlow
                .map { state ->
                    when (state) {
                        is ObservableTransitionState.Idle ->
                            when (this) {
                                is SceneKey -> this == state.currentScene
                                is OverlayKey -> this in state.currentOverlays
                            }
                        is ObservableTransitionState.Transition -> false
                    }
                }
                .distinctUntilChanged()
        }

    private val ShadeMode.notificationsContentKey: ContentKey
        get() {
            return when (this) {
                ShadeMode.Single,
                ShadeMode.Split -> Scenes.Shade
                ShadeMode.Dual -> Overlays.NotificationsShade
            }
        }

    private val ShadeMode.qsContentKey: ContentKey
        get() {
            return when (this) {
                ShadeMode.Single -> Scenes.QuickSettings
                ShadeMode.Split -> Scenes.Shade
                ShadeMode.Dual -> Overlays.QuickSettingsShade
            }
        }

    private val notificationsMutuallyExclusiveOverlays =
        setOfNotNull(
            Overlays.QuickSettingsShade,
            Overlays.QuickAction.takeIf { StatusBarQuickActionChips.isEnabled },
        )

    private val qsMutuallyExclusiveOverlays =
        setOfNotNull(
            Overlays.NotificationsShade,
            Overlays.QuickAction.takeIf { StatusBarQuickActionChips.isEnabled },
        )

    private val SceneInteractor.hideAllOverlaysExceptBouncer: HideOverlayCommand
        get() =
            HideOverlayCommand.HideSome(currentOverlaysAsState.filter { it != Overlays.Bouncer })
}
