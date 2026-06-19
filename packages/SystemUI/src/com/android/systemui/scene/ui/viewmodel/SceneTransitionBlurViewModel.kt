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

package com.android.systemui.scene.ui.viewmodel

import android.os.Build
import android.util.Log
import android.util.MathUtils.max
import android.view.Display
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.util.lerp
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.content.state.TransitionState.Idle
import com.android.compose.animation.scene.content.state.TransitionState.Transition.ChangeScene
import com.android.compose.animation.scene.content.state.TransitionState.Transition.ReplaceOverlay
import com.android.compose.animation.scene.content.state.TransitionState.Transition.ShowOrHideOverlay
import com.android.systemui.Flags.checkDesktopModeForSpacialModelAppPushback
import com.android.systemui.brightness.domain.interactor.BrightnessMirrorShowingInteractor
import com.android.systemui.communal.domain.interactor.CommunalSettingsInteractor
import com.android.systemui.communal.shared.model.CommunalBackgroundType
import com.android.systemui.desktop.domain.interactor.DesktopModeInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.display.domain.interactor.FocusedDisplayInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState.AOD
import com.android.systemui.keyguard.ui.transitions.BlurConfig
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.scene.shared.flag.DepthControllerCleanupFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeDisplaysInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.wallpapers.domain.interactor.WallpaperInteractor
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.android.systemui.window.logging.BlurLogger
import com.android.systemui.window.shared.model.BlurEffect
import com.android.systemui.window.ui.BlurChoreographer
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import javax.inject.Named
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * View model that maps [TransitionState] to blur radius that needs to applied to the window's
 * background (e.g. the wallpaper, other activities visible behind NotificationShadeWindow).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Stable
class SceneTransitionBlurViewModel
@AssistedInject
constructor(
    @Named("ShadeWindowBlurChoreographer") val blurChoreographer: BlurChoreographer,
    private val wallpaperInteractor: WallpaperInteractor,
    communalSettingsInteractor: CommunalSettingsInteractor,
    private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
    private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val blurConfig: BlurConfig,
    private val logger: BlurLogger,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val focusedDisplayInteractor: FocusedDisplayInteractor,
    brightnessMirrorShowingInteractor: BrightnessMirrorShowingInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val desktopModeInteractor: DesktopModeInteractor,
    private val shadeDisplaysInteractor: ShadeDisplaysInteractor,
) : HydratedActivatable(true) {

    private val isShadeOnDefaultDisplay: Boolean
        get() = shadeDisplaysInteractor.displayId.value == Display.DEFAULT_DISPLAY

    private val disableZoomForMode: Boolean
        get() {
            val displayId = shadeDisplaysInteractor.displayId.value
            return when {
                !isShadeOnDefaultDisplay -> true
                checkDesktopModeForSpacialModelAppPushback() ->
                    desktopModeInteractor.isDisplayInDesktopMode(displayId)
                        ?: shadeModeInteractor.isSplitShade
                else -> shadeModeInteractor.isSplitShade
            }
        }

    private val ignoredSceneChanges: Set<SceneKey> =
        if (DepthControllerCleanupFlag.isEnabled) {
            emptySet()
        } else {
            setOf(Scenes.Shade, Scenes.QuickSettings)
        }
    private val ignoredOverlayChanges: Set<OverlayKey> =
        if (DepthControllerCleanupFlag.isEnabled) {
            setOf(Overlays.QuickActions)
        } else {
            setOf(Overlays.QuickSettingsShade, Overlays.NotificationsShade, Overlays.QuickActions)
        }

    private val isCommunalBackgroundBlurred: Boolean by
        communalSettingsInteractor.communalBackground
            .map { it == CommunalBackgroundType.BLUR }
            .hydratedStateOf(false)

    private val ambientModeSupported: Boolean by
        wallpaperInteractor.wallpaperSupportsAmbientMode.hydratedStateOf(false)

    private val isBlurredWallpaperOnShadeSupported: Boolean
        get() = windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported

    private val isBlurCurrentlySupported: Boolean by
        windowRootViewBlurInteractor.isBlurCurrentlySupported.hydratedStateOf()

    /** Radius of the AOD doze blur, driven dynamically by the doze amount. */
    var aodBlurRadius: Float by mutableFloatStateOf(0f)
        private set

    /** Is brightness slider on shade being used */
    val isBrightnessMirrorShowing: Boolean by
        brightnessMirrorShowingInteractor.isShowing.hydratedStateOf(false)

    override suspend fun onActivated() {
        blurChoreographer.registerOnBlurAppliedListener { blurEffect ->
            if (DepthControllerCleanupFlag.isEnabled) {
                windowRootViewBlurInteractor.setHasBlursActive(blurEffect.radius > 0f)
            } else {
                windowRootViewBlurInteractor.onBlurApplied(blurEffect.radius.toInt())
            }
        }

        if (DepthControllerCleanupFlag.isEnabled) {
            coroutineScope {
                launch {
                    wallpaperInteractor.wallpaperSupportsAmbientMode
                        .flatMapLatest { ambientModeEnabled ->
                            if (ambientModeEnabled) {
                                keyguardInteractor.dozeAmount
                            } else {
                                flowOf(0f)
                            }
                        }
                        .collect { dozeAmount ->
                            aodBlurRadius = blurConfig.blurRadiusOfRatioForAod(dozeAmount)
                        }
                }
            }
        } else {
            windowRootViewBlurInteractor.registerShadeBlurChangedListener {
                v("Applying blur requested by shade", it.radius, it.scale)
                applyBlur(it)
            }
        }
    }

    override suspend fun onDeactivated() {
        blurChoreographer.clearOnBlurAppliedListener()
        if (!DepthControllerCleanupFlag.isEnabled) {
            windowRootViewBlurInteractor.clearShadeBlurChangedListener()
        }
    }

    @Deprecated(
        "Use the overload that takes BlurEffect instead, as part of the " +
            "depth_controller_cleanup flag"
    )
    fun requestWindowBackgroundBlur(transitionState: TransitionState, transitionProgress: Float) {
        enqueueOnActivatedScope { applyWindowBackgroundBlur(transitionState, transitionProgress) }
    }

    /** Calculates the combined transition and AOD doze blur effect. */
    fun calculateBackgroundBlur(
        transitionState: TransitionState,
        transitionProgress: Float,
        aodBlurRadius: Float,
    ): BlurEffect? {
        DepthControllerCleanupFlag.isUnexpectedlyInLegacyMode()

        if (!isBlurCurrentlySupported) {
            return BlurEffect(0f, 1f)
        }

        val blurRadius = computeBlurRadius(transitionState, transitionProgress)
        return blurRadius?.let {
            val scale = transitionState.computeBackgroundBlurScale(blurRadius = it)

            // blur from transition state can be zero while transitioning from lockscreen -> aod,
            // aodBlurRadius accounts for the blur radius based on doze amount.
            val finalBlurRadius = max(it, aodBlurRadius)
            BlurEffect(finalBlurRadius, scale)
        }
    }

    /** Requests the application of the calculated and animated blur effect. */
    fun requestWindowBackgroundBlur(transitionState: TransitionState, blurEffect: BlurEffect) {
        enqueueOnActivatedScope { applyWindowBackgroundBlur(transitionState, blurEffect) }
    }

    private fun applyWindowBackgroundBlur(
        transitionState: TransitionState,
        blurEffect: BlurEffect,
    ) {
        updateEarlyWakeup(transitionState)
        logAndApplyBlur(transitionState, blurEffect)
    }

    @Deprecated(
        "Use the overload that takes BlurEffect instead, as part of the " +
            "depth_controller_cleanup flag"
    )
    private fun applyWindowBackgroundBlur(
        transitionState: TransitionState,
        transitionProgress: Float,
    ) {
        updateEarlyWakeup(transitionState)
        val blurRadius = computeBlurRadius(transitionState, transitionProgress)
        blurRadius?.let {
            val scale = transitionState.computeBackgroundBlurScale()
            logAndApplyBlur(transitionState, BlurEffect(it, scale))
        }
    }

    private fun updateEarlyWakeup(transitionState: TransitionState) {
        if (isBlurCurrentlySupported) {
            // check idle or isTransitioning to handle instant shade expansions.
            val isShadeActive =
                transitionState.isTransitioningOrIn(Scenes.Shade) ||
                    transitionState.isTransitioningOrIn(Overlays.NotificationsShade)
            val isQuickSettingsActive =
                transitionState.isTransitioningOrIn(Scenes.QuickSettings) ||
                    transitionState.isTransitioningOrIn(Overlays.QuickSettingsShade)
            if (
                !deviceEntryInteractor.isDeviceEntered.value ||
                    isShadeActive ||
                    isQuickSettingsActive
            ) {
                blurChoreographer.setPersistentEarlyWakeup(true)
            } else if (
                transitionState is Idle &&
                    transitionState.currentScene == Scenes.Gone &&
                    transitionState.currentOverlays.isEmpty()
            ) {
                blurChoreographer.setPersistentEarlyWakeup(false)
            }
        }
    }

    private fun logAndApplyBlur(transitionState: TransitionState, blurEffect: BlurEffect) {
        if (transitionState is Idle) {
            logger.logRequestWindowBackgroundBlur(
                transitionState.currentScene,
                transitionState.currentOverlays,
                blurEffect,
                isBlurCurrentlySupported,
            )
        }
        v("Applying blur for TransitionState change", blurEffect.radius, blurEffect.scale)
        applyBlur(blurEffect)
    }

    private fun computeBlurRadius(
        transitionState: TransitionState,
        transitionProgress: Float,
    ): Float? {
        return when (transitionState) {
            is Idle -> transitionState.toBlurRadius()
            is ChangeScene -> transitionState.toBlurRadius(transitionProgress)
            is ReplaceOverlay -> transitionState.toBlurRadius(transitionProgress)
            is ShowOrHideOverlay -> transitionState.toBlurRadius(transitionProgress)
        }
    }

    private fun ContentKey.blurRadius(): Float {
        return when (this) {
            is SceneKey ->
                when (this) {
                    Scenes.Communal ->
                        if (isCommunalBackgroundBlurred) {
                            blurConfig.maxBlurRadiusPx
                        } else {
                            blurConfig.minBlurRadiusPx
                        }
                    Scenes.Lockscreen ->
                        if (
                            ambientModeSupported &&
                                keyguardTransitionInteractor.currentKeyguardState.value == AOD
                        ) {
                            blurConfig.maxBlurRadiusPx / 2
                        } else {
                            blurConfig.minBlurRadiusPx
                        }
                    Scenes.QuickSettings,
                    Scenes.Shade ->
                        if (isBlurredWallpaperOnShadeSupported) {
                            blurConfig.maxBlurRadiusPx
                        } else {
                            0f
                        }
                    else -> blurConfig.minBlurRadiusPx
                }

            is OverlayKey ->
                if (this == Overlays.NotificationsShade || this == Overlays.QuickSettingsShade) {
                    if (isBlurredWallpaperOnShadeSupported) {
                        blurConfig.maxBlurRadiusPx
                    } else {
                        0f
                    }
                } else {
                    blurConfig.maxBlurRadiusPx
                }
        }
    }

    private fun transitionProgressToBlurRadius(
        startBlurRadius: Float,
        endBlurRadius: Float,
        transitionProgress: Float,
    ): Float = lerp(startBlurRadius, endBlurRadius, transitionProgress)

    private fun TransitionState.computeBackgroundBlurScale(blurRadius: Float? = null): Float {
        val scaleForBouncerOrCommunal =
            when (this) {
                is ChangeScene ->
                    when {
                        fromScene == Scenes.Lockscreen && toScene == Scenes.Communal ->
                            progress * BLUR_SCALE_COMMUNAL
                        fromScene == Scenes.Communal -> (1f - progress) * BLUR_SCALE_COMMUNAL
                        else -> 0f
                    }
                is ShowOrHideOverlay ->
                    when {
                        fromContent == Scenes.Lockscreen && toContent == Overlays.Bouncer ->
                            progress * BLUR_SCALE_BOUNCER
                        fromContent == Overlays.Bouncer &&
                            (toContent == Scenes.Lockscreen || toContent == Scenes.Gone) ->
                            (1f - progress) * BLUR_SCALE_BOUNCER
                        else -> 0f
                    }
                is Idle ->
                    when {
                        currentScene == Scenes.Communal -> BLUR_SCALE_COMMUNAL
                        currentScene == Scenes.Lockscreen && Overlays.Bouncer in currentOverlays ->
                            BLUR_SCALE_BOUNCER
                        else -> 0f
                    }

                else -> 0f
            }

        val shadeScale =
            if (DepthControllerCleanupFlag.isEnabled) {
                if (disableZoomForMode || blurRadius == null) {
                    0f
                } else {
                    blurConfig.ratioOfBlurRadius(blurRadius) * getPushbackScale()
                }
            } else {
                0f
            }

        return 1f - max(scaleForBouncerOrCommunal, shadeScale)
    }

    private fun getPushbackScale(): Float {
        return if (focusedDisplayInteractor.isHomeFocused) {
            BLUR_SCALE_SHADE_LAUNCHER
        } else {
            BLUR_SCALE_SHADE_APP
        }
    }

    private fun applyBlur(blurEffect: BlurEffect) {
        blurChoreographer.applyBlur(
            if (isBlurCurrentlySupported) {
                blurEffect
            } else {
                BlurEffect(0f, 1f)
            }
        )
    }

    private fun ShowOrHideOverlay.toBlurRadius(transitionProgress: Float): Float? {
        return if (
            overlay in ignoredOverlayChanges ||
                toContent in ignoredOverlayChanges ||
                fromContent in ignoredOverlayChanges
        ) {
            null
        } else {
            transitionProgressToBlurRadius(
                startBlurRadius = max(currentScene.blurRadius(), fromContent.blurRadius()),
                endBlurRadius = max(currentScene.blurRadius(), toContent.blurRadius()),
                transitionProgress,
            )
        }
    }

    private fun ReplaceOverlay.toBlurRadius(transitionProgress: Float): Float? {
        return if (fromOverlay in ignoredOverlayChanges && toOverlay in ignoredOverlayChanges) {
            null
        } else {
            transitionProgressToBlurRadius(
                startBlurRadius = fromOverlay.blurRadius(),
                endBlurRadius = toOverlay.blurRadius(),
                transitionProgress,
            )
        }
    }

    private fun ChangeScene.toBlurRadius(transitionProgress: Float): Float? {
        return if (toScene in ignoredSceneChanges || fromScene in ignoredSceneChanges) {
            null
        } else {
            transitionProgressToBlurRadius(
                startBlurRadius = fromScene.blurRadius(),
                endBlurRadius = toScene.blurRadius(),
                transitionProgress,
            )
        }
    }

    private fun Idle.toBlurRadius(): Float? {
        return if (
            currentOverlays.intersect(ignoredOverlayChanges).isNotEmpty() ||
                currentScene in ignoredSceneChanges
        ) {
            null
        } else {
            max(currentScene.blurRadius(), currentOverlays.maxOfOrNull { it.blurRadius() } ?: 0f)
        }
    }

    private fun v(message: String, blurRadius: Float, blurScale: Float) {
        if (isLoggable) {
            Log.v(TAG, "$message blurRadius=$blurRadius blurScale=$blurScale")
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): SceneTransitionBlurViewModel
    }

    companion object {
        private const val BLUR_SCALE_COMMUNAL = 0.05f
        private const val BLUR_SCALE_BOUNCER = 0.05f
        private const val BLUR_SCALE_SHADE_LAUNCHER = 0.05f
        private const val BLUR_SCALE_SHADE_APP = 0.025f
        private const val TAG = "SceneTransitionBlur"
        private val isLoggable
            get() = Log.isLoggable(TAG, Log.VERBOSE) || Build.IS_ENG
    }
}

/**
 * Translates a ratio from 0 to 1 to a blur radius in pixels for AOD. We use half of the
 * maxBlurRadiusPx for AOD wallpaper blur.
 */
private fun BlurConfig.blurRadiusOfRatioForAod(ratio: Float): Float {
    if (ratio == 0f) return 0f
    return lerp(minBlurRadiusPx, maxBlurRadiusPx / 2, ratio)
}

/** Translates a blur radius in pixels to a ratio between 0 and 1. */
private fun BlurConfig.ratioOfBlurRadius(blur: Float): Float {
    val range = maxBlurRadiusPx - minBlurRadiusPx
    return when {
        blur == 0f -> 0f
        range == 0f -> 0f
        else -> (blur - minBlurRadiusPx) / range
    }
}

private fun TransitionState.isTransitioningOrIn(scene: SceneKey): Boolean {
    return isTransitioning(to = scene) || (this is Idle && currentScene == scene)
}

private fun TransitionState.isTransitioningOrIn(overlay: OverlayKey): Boolean {
    return isTransitioning(to = overlay) || (this is Idle && overlay in currentOverlays)
}
