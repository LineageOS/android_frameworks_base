/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.biometrics.domain.interactor

import android.hardware.biometrics.AuthenticateOptions
import android.hardware.biometrics.IBiometricContextListener
import android.util.Log
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.display.data.repository.DeviceStateRepository
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn

/**
 * Aggregates UI/device state that is not directly related to biometrics, but is often useful for
 * logging or optimization purposes (fold state, screen state, etc.)
 */
interface LogContextInteractor {

    /** If the device is showing aod. */
    val isAod: Flow<Boolean>

    /** If the device is currently awake with the screen on. */
    val isAwake: Flow<Boolean>

    /** Current device fold state, defined as [IBiometricContextListener.FoldState]. */
    val foldState: Flow<Int>

    /** Current display state, defined as [AuthenticateOptions.DisplayState] */
    val displayState: Flow<Int>

    /** If touches on the fingerprint sensor should be ignored by the HAL. */
    val isHardwareIgnoringTouches: Flow<Boolean>

    /**
     * Add a permanent context listener.
     *
     * Use this method for registering remote context listeners. Use the properties exposed via this
     * class directly within SysUI.
     */
    fun addBiometricContextListener(listener: IBiometricContextListener): Job
}

@SysUISingleton
class LogContextInteractorImpl
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    deviceStateRepository: DeviceStateRepository,
    keyguardTransitionInteractor: KeyguardTransitionInteractor,
    udfpsOverlayInteractor: UdfpsOverlayInteractor,
    sceneInteractor: Lazy<LegacySceneInteractor>,
    powerInteractor: Lazy<PowerInteractor>,
) : LogContextInteractor {

    override val displayState: Flow<Int> by lazy {
        if (SceneContainerFlag.isEnabled) {
            combine(
                sceneInteractor.get().currentScene,
                keyguardTransitionInteractor.startedKeyguardTransitionStep,
                powerInteractor.get().isAwake,
            ) { currentScene, transitionStep, isAwake ->
                when (currentScene) {
                    Scenes.Lockscreen ->
                        // Immediately update the display state as soon as the device STARTS waking
                        // up instead of waiting for the AOD/Dozing -> KeyguardState transition
                        // which doesn't get triggered until the device FINISHES waking up
                        // (see Flags.wakefulnessForAnimations()).
                        // If the device isn't waking to the lockscreen, this will eventually be
                        // corrected on the next scene or transitionStep update.
                        if (
                            Flags.wakefulnessForAnimations() &&
                                isAwake &&
                                (transitionStep.to == KeyguardState.AOD ||
                                    transitionStep.to == KeyguardState.DOZING)
                        ) {
                            AuthenticateOptions.DISPLAY_STATE_LOCKSCREEN
                        } else {
                            transitionStep.toAuthenticateOptions(
                                default = AuthenticateOptions.DISPLAY_STATE_LOCKSCREEN
                            )
                        }
                    Scenes.Dream -> AuthenticateOptions.DISPLAY_STATE_SCREENSAVER
                    Scenes.Communal,
                    Scenes.Occluded,
                    Scenes.Shade,
                    Scenes.QuickSettings -> AuthenticateOptions.DISPLAY_STATE_LOCKSCREEN
                    Scenes.Gone -> AuthenticateOptions.DISPLAY_STATE_UNKNOWN
                    else -> AuthenticateOptions.DISPLAY_STATE_UNKNOWN
                }
            }
        } else {
            keyguardTransitionInteractor.startedKeyguardTransitionStep.map { transitionStep ->
                transitionStep.toAuthenticateOptions(
                    default = AuthenticateOptions.DISPLAY_STATE_UNKNOWN
                )
            }
        }
    }

    override val isHardwareIgnoringTouches: Flow<Boolean> =
        udfpsOverlayInteractor.shouldHandleTouches.map { shouldHandle -> !shouldHandle }

    override val isAod =
        displayState.map { it == AuthenticateOptions.DISPLAY_STATE_AOD }.distinctUntilChanged()

    override val isAwake =
        displayState
            .map {
                when (it) {
                    AuthenticateOptions.DISPLAY_STATE_LOCKSCREEN,
                    AuthenticateOptions.DISPLAY_STATE_SCREENSAVER,
                    AuthenticateOptions.DISPLAY_STATE_UNKNOWN -> true
                    else -> false
                }
            }
            .distinctUntilChanged()

    override val foldState: Flow<Int> =
        deviceStateRepository.state
            .map {
                when (it) {
                    DeviceStateRepository.DeviceState.UNFOLDED,
                    DeviceStateRepository.DeviceState.REAR_DISPLAY,
                    DeviceStateRepository.DeviceState.CONCURRENT_DISPLAY ->
                        IBiometricContextListener.FoldState.FULLY_OPENED
                    DeviceStateRepository.DeviceState.FOLDED ->
                        IBiometricContextListener.FoldState.FULLY_CLOSED
                    DeviceStateRepository.DeviceState.HALF_FOLDED ->
                        IBiometricContextListener.FoldState.HALF_OPENED
                    else -> IBiometricContextListener.FoldState.UNKNOWN
                }
            }
            .distinctUntilChanged()
            .shareIn(applicationScope, started = SharingStarted.Eagerly, replay = 1)

    override fun addBiometricContextListener(listener: IBiometricContextListener): Job {
        return applicationScope.launch {
            foldState
                .onEach { state -> listener.onFoldChanged(state) }
                .catch { t -> Log.w(TAG, "failed to notify new fold state", t) }
                .launchIn(this)

            displayState
                .distinctUntilChanged()
                .onEach { state -> listener.onDisplayStateChanged(state) }
                .catch { t -> Log.w(TAG, "failed to notify new display state", t) }
                .launchIn(this)

            isHardwareIgnoringTouches
                .distinctUntilChanged()
                .onEach { state -> listener.onHardwareIgnoreTouchesChanged(state) }
                .catch { t -> Log.w(TAG, "failed to notify new set ignore state", t) }
                .launchIn(this)

            listener.asBinder().linkToDeath({ cancel() }, 0)
        }
    }

    private fun TransitionStep.toAuthenticateOptions(default: Int): Int {
        return when (this.to) {
            KeyguardState.LOCKSCREEN,
            KeyguardState.ALTERNATE_BOUNCER,
            KeyguardState.OCCLUDED,
            KeyguardState.GLANCEABLE_HUB,
            KeyguardState.PRIMARY_BOUNCER -> AuthenticateOptions.DISPLAY_STATE_LOCKSCREEN
            KeyguardState.AOD -> AuthenticateOptions.DISPLAY_STATE_AOD
            KeyguardState.OFF,
            KeyguardState.DOZING -> AuthenticateOptions.DISPLAY_STATE_NO_UI
            KeyguardState.DREAMING -> AuthenticateOptions.DISPLAY_STATE_SCREENSAVER
            KeyguardState.GONE -> AuthenticateOptions.DISPLAY_STATE_UNKNOWN
            else -> default
        }
    }

    companion object {
        private const val TAG = "ContextRepositoryImpl"
    }
}
