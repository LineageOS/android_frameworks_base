/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.notifications.ui.viewmodel

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.clock.domain.interactor.ClockInteractor
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.keyguard.ui.transitions.BlurConfig
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCarouselVisibility
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor.HideOverlayCommand.HideSome
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.SlightlyFasterShadeTransition
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.domain.interactor.ShadeStatusBarComponentsInteractor
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import com.android.systemui.shared.Flags.enableSurfaceShadow
import com.android.systemui.statusbar.core.StatusBarForDesktop
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationsPlaceholderViewModel
import com.android.systemui.statusbar.ui.SystemBarUtilsState
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Models UI state used to render the content of the notifications shade overlay.
 *
 * Different from [NotificationsShadeOverlayActionsViewModel], which only models user actions that
 * can be performed to navigate to other scenes.
 */
class NotificationsShadeOverlayContentViewModel
@AssistedInject
constructor(
    @param:Main private val mainDispatcher: CoroutineDispatcher,
    val shadeHeaderViewModelFactory: ShadeHeaderViewModel.Factory,
    val notificationsPlaceholderViewModelFactory: NotificationsPlaceholderViewModel.Factory,
    @param:ShadeDisplayAware private val resources: Resources,
    @param:ShadeDisplayAware private val systemBarUtilsState: SystemBarUtilsState,
    desktopInteractor: DesktopInteractor,
    val sceneInteractor: SceneInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val mediaCarouselInteractor: MediaCarouselInteractor,
    private val clockInteractor: ClockInteractor,
    val mediaViewModelFactory: MediaViewModel.Factory,
    private val blurConfig: BlurConfig,
    private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
    shadeStatusBarComponentsInteractor: ShadeStatusBarComponentsInteractor,
    selectedUserInteractor: SelectedUserInteractor,
) : HydratedActivatable() {

    /**
     * The Shade header can only be shown if usingDesktopStatusBar is disabled. This is because the
     * desktop status bar is always visible when usingDesktopStatusBar is enabled.
     */
    val showHeader: Boolean by
        if (StatusBarForDesktop.isEnabled) {
            desktopInteractor.useDesktopStatusBar
                .map { !it }
                .hydratedStateOf(
                    traceName = "showHeader",
                    initialValue = !desktopInteractor.useDesktopStatusBar.value,
                )
        } else {
            mutableStateOf(true)
        }

    val showMedia: Boolean by
        shadeStatusBarComponentsInteractor.disableFlags
            .flatMapLatestConflated {
                if (it.isQuickSettingsEnabled()) {
                    mediaCarouselInteractor.hasActiveMedia
                } else {
                    flowOf(false)
                }
            }
            .hydratedStateOf(
                initialValue =
                    shadeStatusBarComponentsInteractor.disableFlags.value
                        .isQuickSettingsEnabled() && mediaCarouselInteractor.hasActiveMedia.value
            )

    /**
     * Whether the shade container transparency effect should be enabled (`true`), or whether to
     * render a fully-opaque shade container (`false`).
     */
    val isTransparencyEnabled: Boolean by
        windowRootViewBlurInteractor.isBlurCurrentlySupported
            .map { it && windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported }
            .hydratedStateOf(
                initialValue =
                    windowRootViewBlurInteractor.isBlurCurrentlySupported.value &&
                        windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported
            )

    /** Whether to add a shadow to the notifications shade overlay. */
    private val addShadowInternal by
        combine(
                selectedUserInteractor.isCurrentUserHeadlessSystemUser,
                windowRootViewBlurInteractor.isBlurCurrentlySupported,
            ) { isHsu, isBlurSupported ->
                isHsu && !isBlurSupported
            }
            .hydratedStateOf(
                initialValue =
                    selectedUserInteractor.isCurrentUserHeadlessSystemUser.value &&
                        !windowRootViewBlurInteractor.isBlurCurrentlySupported.value
            )

    val addShadow: Boolean
        get() =
            if (enableSurfaceShadow()) {
                resources.getBoolean(com.android.internal.R.bool.config_enableSurfaceShadow)
            } else {
                addShadowInternal
            }

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    val alignmentOnWideScreens: Alignment.Horizontal
        get() = shadeModeInteractor.notificationStackHorizontalAlignment

    /** @see ShadeModeInteractor.isDualShade */
    val isDualShade: Boolean
        get() = shadeModeInteractor.isDualShade

    /** @see SystemBarUtilsState.statusBarHeight */
    @Deprecated("Remove once unified_shade_dimensions is enabled by default")
    val statusBarHeightPx: Int by
        systemBarUtilsState.statusBarHeight.hydratedStateOf(
            traceName = "NotificationsShadeOverlayContentViewModel#statusBarHeight",
            initialValue = resources.getDimensionPixelSize(R.dimen.status_bar_height),
        )

    /**
     * Calculates the blur radius to apply to the overlay.
     *
     * @param transitionState The current transition state of the scene (from its `ContentScope`)
     * @return The blur radius to apply to the scene UI, in pixels.
     */
    fun calculateTargetBlurRadius(transitionState: TransitionState): Float {
        return when {
            !windowRootViewBlurInteractor.isBlurCurrentlySupported.value -> 0f
            Overlays.NotificationsShade !in transitionState.currentOverlays -> 0f
            Overlays.Bouncer in transitionState.currentOverlays -> blurConfig.maxBlurRadiusPx
            else -> 0f
        }
    }

    val mediaUiBehavior =
        MediaUiBehavior(
            isCarouselDismissible = true,
            carouselVisibility = MediaCarouselVisibility.WhenAnyCardIsActive,
        )

    fun onMediaSwipeToDismiss() = mediaCarouselInteractor.onSwipeToDismiss()

    /**
     * Monitors changes to the shade touchable state that would make this overlay stale, and
     * collapses it as necessary.
     *
     * Since this should only run while the overlay is shown, it shouldn't be part of
     * [onActivated()] while this overlay uses `alwaysCompose`.
     */
    suspend fun detectIsShadeTouchable() {
        shadeInteractor.isShadeTouchable
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                withContext(mainDispatcher) {
                    shadeInteractor.collapseNotificationsShade(
                        loggingReason = "device became non-interactive"
                    )
                }
            }
        awaitCancellation()
    }

    /**
     * Notifies that this overlay may need to be replaced by a scene. This can happen when the
     * device is folded.
     */
    fun replaceOverlayIfStale() {
        if (!isDualShade && Overlays.NotificationsShade in sceneInteractor.currentOverlaysAsState) {
            sceneInteractor.snapToScene(
                Scenes.Shade,
                loggingReason = "Fold while on notifications shade",
                hideOverlays = HideSome(Overlays.NotificationsShade),
            )
        }
    }

    fun onScrimClicked() {
        shadeInteractor.collapseNotificationsShade(loggingReason = "shade scrim clicked")
    }

    fun onClockClicked() {
        shadeInteractor.collapseNotificationsShade(
            loggingReason = "shade clock clicked",
            transitionKey = SlightlyFasterShadeTransition,
        )
        clockInteractor.launchClockActivity()
    }

    /** Notifies that the bounds of the shade panel have changed. */
    fun onShadeOverlayBoundsChanged(bounds: Rect?) {
        val boundsRect = bounds?.let {
            android.graphics.Rect(
                it.left.roundToInt(),
                it.top.roundToInt(),
                it.right.roundToInt(),
                it.bottom.roundToInt(),
            )
        }
        shadeInteractor.setShadeOverlayBounds(boundsRect)
    }

    @AssistedFactory
    interface Factory {
        fun create(): NotificationsShadeOverlayContentViewModel
    }
}
