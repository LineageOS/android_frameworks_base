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
 * limitations under the License.
 */

package com.android.systemui.keyguard.ui.viewmodel

import android.animation.FloatEvaluator
import android.animation.IntEvaluator
import com.android.keyguard.KeyguardViewController
import com.android.keyguard.logging.DeviceEntryIconLogger
import com.android.systemui.accessibility.domain.interactor.AccessibilityInteractor
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntrySourceInteractor
import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.DeviceEntryUdfpsInteractor
import com.android.systemui.keyguard.domain.interactor.BurnInInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.Edge
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.transitions.DeviceEntryIconTransition
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shared.customization.data.SensorLocation
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/** Models the UI state for the containing device entry icon & long-press handling view. */
@SysUISingleton
class DeviceEntryIconViewModel
@Inject
constructor(
    transitions: Set<@JvmSuppressWildcards DeviceEntryIconTransition>,
    burnInInteractor: BurnInInteractor,
    shadeInteractor: ShadeInteractor,
    private val deviceEntryUdfpsInteractor: DeviceEntryUdfpsInteractor,
    transitionInteractor: KeyguardTransitionInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val keyguardViewController: Lazy<KeyguardViewController>,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val deviceEntrySourceInteractor: DeviceEntrySourceInteractor,
    accessibilityInteractor: AccessibilityInteractor,
    @Application private val scope: CoroutineScope,
    logger: DeviceEntryIconLogger,
    private val sceneInteractor: Lazy<LegacySceneInteractor>,
    private val authenticationInteractor: Lazy<AuthenticationInteractor>,
) {
    val isUdfpsSupported: StateFlow<Boolean> = deviceEntryUdfpsInteractor.isUdfpsSupported
    val udfpsLocation: StateFlow<SensorLocation?> =
        deviceEntryUdfpsInteractor.udfpsLocation.stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )
    val scaleFactor: Float
        get() = deviceEntryUdfpsInteractor.scaleFactor

    private val intEvaluator = IntEvaluator()
    private val floatEvaluator = FloatEvaluator()
    private val showingAlternateBouncer: Flow<Boolean> =
        transitionInteractor.startedKeyguardTransitionStep.map { keyguardStep ->
            keyguardStep.to == KeyguardState.ALTERNATE_BOUNCER
        }
    private val qsProgress: Flow<Float> = shadeInteractor.qsExpansionFlow.onStart { emit(0f) }
    private val shadeExpansion: Flow<Float> =
        shadeInteractor.shadeExpansionFlow.onStart { emit(0f) }
    private val transitionAlpha: Flow<Float> =
        transitions
            .map { it.deviceEntryParentViewAlpha }
            .merge()
            .shareIn(scope, SharingStarted.WhileSubscribed())
            .onStart { emit(initialAlphaFromKeyguardState(transitionInteractor.getCurrentState())) }
    private val alphaMultiplierFromShadeExpansion: Flow<Float> =
        combine(showingAlternateBouncer, shadeExpansion, qsProgress) {
                showingAltBouncer,
                shadeExpansion,
                qsProgress ->
                val interpolatedQsProgress = (qsProgress * 2).coerceIn(0f, 1f)
                if (showingAltBouncer) {
                    1f
                } else {
                    (1f - shadeExpansion) * (1f - interpolatedQsProgress)
                }
            }
            .onStart { emit(1f) }
    // Burn-in offsets in AOD
    private val nonAnimatedBurnInOffsets: Flow<BurnInOffsets> =
        combine(
            burnInInteractor.deviceEntryIconXOffset,
            burnInInteractor.deviceEntryIconYOffset,
            burnInInteractor.udfpsProgress,
        ) { fullyDozingBurnInX, fullyDozingBurnInY, fullyDozingBurnInProgress ->
            BurnInOffsets(fullyDozingBurnInX, fullyDozingBurnInY, fullyDozingBurnInProgress)
        }

    private val dozeAmount: Flow<Float> = transitionInteractor.transitionValue(KeyguardState.AOD)
    // Burn-in offsets that animate based on the transition amount to AOD
    private val animatedBurnInOffsets: Flow<BurnInOffsets> =
        combine(nonAnimatedBurnInOffsets, dozeAmount) { burnInOffsets, dozeAmount ->
            BurnInOffsets(
                intEvaluator.evaluate(dozeAmount, 0, burnInOffsets.x),
                intEvaluator.evaluate(dozeAmount, 0, burnInOffsets.y),
                floatEvaluator.evaluate(dozeAmount, 0, burnInOffsets.progress),
            )
        }

    private val showDeviceEntryIcon: Flow<Boolean> =
        deviceEntryUdfpsInteractor.isUdfpsEnrolledAndEnabled.flatMapLatest {
            if (it) {
                // if UDFPS is enrolled, then always show icon in Lockscreen Scene
                flowOf(true)
            } else {
                // if UDFPS isn't enrolled, then don't show icon while in AOD or Dozing
                merge(
                        transitionInteractor.transition(
                            Edge.create(from = null, to = KeyguardState.AOD)
                        ),
                        transitionInteractor.transition(
                            Edge.create(from = null, to = KeyguardState.DOZING)
                        ),
                        transitionInteractor.transition(
                            Edge.create(from = KeyguardState.AOD, to = null)
                        ),
                        transitionInteractor.transition(
                            Edge.create(from = KeyguardState.DOZING, to = null)
                        ),
                    )
                    .map { step ->
                        val goingToAodOrDozing =
                            step.to == KeyguardState.AOD || step.to == KeyguardState.DOZING
                        val leavingAodOrDozingForGone =
                            (step.from == KeyguardState.AOD || step.from == KeyguardState.DOZING) &&
                                step.to == KeyguardState.UNDEFINED &&
                                sceneInteractor.get().currentScene.value == Scenes.Gone
                        !goingToAodOrDozing && !leavingAodOrDozingForGone
                    }
                    .onStart { emit(true) }
            }
        }
    val deviceEntryViewAlpha: Flow<Float> =
        if (SceneContainerFlag.isEnabled) {
            showDeviceEntryIcon.map { if (it) 1f else 0f }
        } else {
            combine(transitionAlpha, alphaMultiplierFromShadeExpansion) { alpha, alphaMultiplier ->
                    alpha * alphaMultiplier
                }
                .stateIn(
                    scope = scope,
                    started = SharingStarted.WhileSubscribed(),
                    initialValue = 0f,
                )
        }

    private fun initialAlphaFromKeyguardState(keyguardState: KeyguardState): Float {
        SceneContainerFlag.assertInLegacyMode()
        return when (keyguardState) {
            KeyguardState.OFF,
            KeyguardState.PRIMARY_BOUNCER,
            KeyguardState.DOZING,
            KeyguardState.DREAMING,
            KeyguardState.GLANCEABLE_HUB,
            KeyguardState.GONE,
            KeyguardState.OCCLUDED -> 0f
            KeyguardState.AOD,
            KeyguardState.ALTERNATE_BOUNCER,
            KeyguardState.LOCKSCREEN -> 1f
            KeyguardState.UNDEFINED -> 0f // shouldn't get here
        }
    }

    val useBackgroundProtection: StateFlow<Boolean> = isUdfpsSupported
    val burnInOffsets: Flow<BurnInOffsets> =
        deviceEntryUdfpsInteractor.isUdfpsEnrolledAndEnabled
            .flatMapLatest { udfpsEnrolled ->
                if (udfpsEnrolled) {
                    combine(
                        transitionInteractor.startedKeyguardTransitionStep,
                        animatedBurnInOffsets,
                        nonAnimatedBurnInOffsets,
                    ) { startedTransitionStep, animatedBurnInOffsets, nonAnimatedBurnInOffsets ->
                        val shadeExpanded = shadeInteractor.isAnyFullyExpanded.value
                        if (startedTransitionStep.to == KeyguardState.AOD) {
                            when (startedTransitionStep.from) {
                                KeyguardState.ALTERNATE_BOUNCER -> animatedBurnInOffsets
                                KeyguardState.LOCKSCREEN ->
                                    if (shadeExpanded) {
                                        nonAnimatedBurnInOffsets
                                    } else {
                                        animatedBurnInOffsets
                                    }
                                else -> nonAnimatedBurnInOffsets
                            }
                        } else if (startedTransitionStep.from == KeyguardState.AOD) {
                            when (startedTransitionStep.to) {
                                KeyguardState.LOCKSCREEN -> animatedBurnInOffsets
                                else -> BurnInOffsets(x = 0, y = 0, progress = 0f)
                            }
                        } else {
                            BurnInOffsets(x = 0, y = 0, progress = 0f)
                        }
                    }
                } else {
                    // If UDFPS isn't enrolled, we don't show any UI on AOD so there's no need
                    // to use burn in offsets at all
                    flowOf(BurnInOffsets(x = 0, y = 0, progress = 0f))
                }
            }
            .distinctUntilChanged()

    private val isUnlocked: Flow<Boolean> =
        if (SceneContainerFlag.isEnabled) {
            deviceEntryInteractor.isUnlocked
        } else {
            keyguardInteractor.hasTrust.flatMapLatest { isUnlocked ->
                if (!isUnlocked) {
                    flowOf(false)
                } else {
                    // delay in case device ends up transitioning away from the lock screen;
                    // we don't want to animate to the unlocked icon and just let the
                    // icon fade with the transition to GONE
                    flow {
                        delay(UNLOCKED_DELAY_MS)
                        emit(true)
                    }
                }
            }
        }

    private val rawIconType =
        combine(deviceEntryUdfpsInteractor.isListeningForUdfps, isUnlocked) {
            isListeningForUdfps,
            isUnlocked ->
            if (isListeningForUdfps) {
                if (isUnlocked) {
                    // Don't show any UI until isUnlocked=false. This covers the case
                    // when the "Power button instantly locks > 0s" or the device doesn't lock
                    // immediately after a screen time.
                    DeviceEntryIconView.IconType.NONE
                } else {
                    DeviceEntryIconView.IconType.FINGERPRINT
                }
            } else if (isUnlocked) {
                DeviceEntryIconView.IconType.UNLOCK
            } else {
                DeviceEntryIconView.IconType.LOCK
            }
        }

    val iconType: Flow<DeviceEntryIconView.IconType> =
        if (SceneContainerFlag.isEnabled) {
            rawIconType
                .transformLatest { iconType ->
                    // Delay the locked state in case fingerprint stops running before the
                    // "unlocked" state gets propagated
                    if (iconType == DeviceEntryIconView.IconType.LOCK) {
                        delay(ICON_TYPE_LOCK_DELAY_MS)
                    }
                    emit(iconType)
                }
                .filter { iconType ->
                    val isIdleGoneOrTransitioningToGone =
                        sceneInteractor.get().transitionState.isIdle(Scenes.Gone) ||
                            sceneInteractor.get().transitionState.isTransitioning(to = Scenes.Gone)

                    if (isIdleGoneOrTransitioningToGone) {
                        logger.d("Suppressing $iconType iconType during GONE transition/idle.")
                        false // suppress icon change
                    } else {
                        true
                    }
                }
        } else {
            rawIconType
        }

    val isVisible: Flow<Boolean> =
        if (SceneContainerFlag.isEnabled) {
            combine(
                sceneInteractor.get().currentOverlays,
                deviceEntryViewAlpha.map { it > 0f }.distinctUntilChanged(),
            ) { currentOverlays, viewShowing ->
                !currentOverlays.contains(Overlays.Bouncer) && viewShowing
            }
        } else {
            deviceEntryViewAlpha.map { it > 0f }.distinctUntilChanged()
        }

    private val isInteractive: Flow<Boolean> =
        combine(iconType, isUdfpsSupported) { deviceEntryStatus, isUdfps ->
            when (deviceEntryStatus) {
                DeviceEntryIconView.IconType.LOCK -> isUdfps
                DeviceEntryIconView.IconType.UNLOCK -> true
                DeviceEntryIconView.IconType.FINGERPRINT,
                DeviceEntryIconView.IconType.NONE -> false
            }
        }
    private val iconAccessibilityHint: Flow<DeviceEntryIconView.AccessibilityHintType> =
        if (SceneContainerFlag.isEnabled) {
            combine(iconType, authenticationInteractor.get().authenticationMethod) { icon, method ->
                when (icon) {
                    DeviceEntryIconView.IconType.FINGERPRINT,
                    DeviceEntryIconView.IconType.LOCK -> getAccessibilityHintForMethod(method)
                    DeviceEntryIconView.IconType.UNLOCK ->
                        DeviceEntryIconView.AccessibilityHintType.ENTER
                    DeviceEntryIconView.IconType.NONE ->
                        DeviceEntryIconView.AccessibilityHintType.NONE
                }
            }
        } else {
            iconType.map { icon ->
                when (icon) {
                    DeviceEntryIconView.IconType.FINGERPRINT,
                    DeviceEntryIconView.IconType.LOCK ->
                        DeviceEntryIconView.AccessibilityHintType.ENTER_SCREEN_LOCK
                    DeviceEntryIconView.IconType.UNLOCK ->
                        DeviceEntryIconView.AccessibilityHintType.ENTER
                    DeviceEntryIconView.IconType.NONE ->
                        DeviceEntryIconView.AccessibilityHintType.NONE
                }
            }
        }

    private fun getAccessibilityHintForMethod(
        method: AuthenticationMethodModel
    ): DeviceEntryIconView.AccessibilityHintType {
        return when (method) {
            AuthenticationMethodModel.Pin -> DeviceEntryIconView.AccessibilityHintType.ENTER_PIN
            AuthenticationMethodModel.Password ->
                DeviceEntryIconView.AccessibilityHintType.ENTER_PASSWORD
            AuthenticationMethodModel.Pattern ->
                DeviceEntryIconView.AccessibilityHintType.ENTER_PATTERN
            else -> DeviceEntryIconView.AccessibilityHintType.ENTER_SCREEN_LOCK
        }
    }

    val accessibilityDelegateHint: Flow<DeviceEntryIconView.AccessibilityHintType> =
        accessibilityInteractor.isEnabled.flatMapLatest { touchExplorationEnabled ->
            if (touchExplorationEnabled) {
                if (SceneContainerFlag.isEnabled) {
                    isVisible.flatMapLatest { isVisible ->
                        if (isVisible) {
                            iconAccessibilityHint
                        } else {
                            flowOf(DeviceEntryIconView.AccessibilityHintType.NONE)
                        }
                    }
                } else {
                    iconAccessibilityHint
                }
            } else {
                flowOf(DeviceEntryIconView.AccessibilityHintType.NONE)
            }
        }

    val isLongPressEnabled: Flow<Boolean> = isInteractive

    val transitioningToDozing: Flow<Boolean> =
        transitionInteractor.startedKeyguardTransitionStep.map { keyguardStep ->
            keyguardStep.to == KeyguardState.DOZING
        }

    val deviceDidNotEnterFromDeviceEntryIcon =
        deviceEntrySourceInteractor.attemptEnterDeviceFromDeviceEntryIcon
            .map { keyguardInteractor.isKeyguardDismissible.value }
            .filterNot { it } // only emit events if the keyguard is not dismissible
            // map to Unit
            .map {}

    val currentAlpha = MutableStateFlow(0f)

    suspend fun onUserInteraction() {
        if (SceneContainerFlag.isEnabled) {
            deviceEntryInteractor.attemptDeviceEntry(
                loggingReason = "Device entry icon",
                skipShowingAlternateBouncer = true,
            )
        } else {
            keyguardViewController
                .get()
                .showPrimaryBouncer(/* scrim */ true, "DeviceEntryIconViewModel#onUserInteraction")
        }
        deviceEntrySourceInteractor.attemptEnterDeviceFromDeviceEntryIcon()
    }

    companion object {
        const val UNLOCKED_DELAY_MS = 50L
        const val ICON_TYPE_LOCK_DELAY_MS = 50L
    }
}

data class BurnInOffsets(
    val x: Int, // current x burn in offset based on the aodTransitionAmount
    val y: Int, // current y burn in offset based on the aodTransitionAmount
    val progress: Float, // current progress based on the aodTransitionAmount
)
