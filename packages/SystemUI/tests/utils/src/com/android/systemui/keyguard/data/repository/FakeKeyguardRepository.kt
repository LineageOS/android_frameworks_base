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
 *
 */

package com.android.systemui.keyguard.data.repository

import android.graphics.Point
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.shared.model.BiometricUnlockMode
import com.android.systemui.keyguard.shared.model.BiometricUnlockModel
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.keyguard.shared.model.CameraLaunchSourceModel
import com.android.systemui.keyguard.shared.model.DismissAction
import com.android.systemui.keyguard.shared.model.DozeTransitionModel
import com.android.systemui.keyguard.shared.model.DreamStartReason
import com.android.systemui.keyguard.shared.model.DreamingModel
import com.android.systemui.keyguard.shared.model.KeyguardDone
import com.android.systemui.keyguard.shared.model.LockAfterDelayTimerState
import com.android.systemui.keyguard.shared.model.StatusBarState
import dagger.Binds
import dagger.Module
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Fake implementation of [KeyguardRepository] */
@SysUISingleton
class FakeKeyguardRepository @Inject constructor() : KeyguardRepository {
    private val _deferKeyguardDone: MutableSharedFlow<KeyguardDone> = MutableSharedFlow()
    override val keyguardDone: Flow<KeyguardDone> = _deferKeyguardDone

    private val _keyguardDoneAnimationsFinished: MutableSharedFlow<Unit> =
        MutableSharedFlow(extraBufferCapacity = 1)
    override val keyguardDoneAnimationsFinished: Flow<Unit> = _keyguardDoneAnimationsFinished

    private val _dismissAction = MutableStateFlow<DismissAction>(DismissAction.None)
    override val dismissAction: StateFlow<DismissAction> = _dismissAction

    private val _animateBottomAreaDozingTransitions = MutableStateFlow(false)
    override val animateBottomAreaDozingTransitions: StateFlow<Boolean> =
        _animateBottomAreaDozingTransitions

    private val _isKeyguardShowing = MutableStateFlow(false)
    override val isKeyguardShowing: StateFlow<Boolean> = _isKeyguardShowing

    private val _isKeyguardUnlocked = MutableStateFlow(false)
    override val isKeyguardDismissible: StateFlow<Boolean> = _isKeyguardUnlocked.asStateFlow()

    private val _hasTrust = MutableStateFlow(false)
    override val hasTrust: StateFlow<Boolean> = _hasTrust.asStateFlow()

    private val _isKeyguardOccluded = MutableStateFlow(false)
    override val isKeyguardOccluded: StateFlow<Boolean> = _isKeyguardOccluded

    private val _isDozing = MutableStateFlow(false)
    override val isDozing: StateFlow<Boolean> = _isDozing

    private val _dozeTimeTick = MutableStateFlow<Long>(0L)
    override val dozeTimeTick = _dozeTimeTick

    override val showDismissibleKeyguard = MutableStateFlow<Long>(0L)

    private val _lastDozeTapToWakePosition = MutableStateFlow<Point?>(null)
    override val lastDozeTapToWakePosition = _lastDozeTapToWakePosition.asStateFlow()

    private val _lastDoubleTapToSleepPosition = MutableStateFlow<Point?>(null)
    override val lastDoubleTapToSleepPosition = _lastDoubleTapToSleepPosition.asStateFlow()

    private val _isAodAvailable = MutableStateFlow(false)
    override val isAodAvailable: StateFlow<Boolean> = _isAodAvailable

    private val _dreamingModel = MutableStateFlow(DreamingModel())
    override val dreamingModel: StateFlow<DreamingModel> = _dreamingModel

    private val _isDreaming = MutableStateFlow(false)
    @Deprecated("Use dreamingModel instead")
    override val isDreaming: MutableStateFlow<Boolean> = _isDreaming

    @Deprecated("Use dreamingModel instead")
    override val isDreamingWithOverlay: Flow<Boolean> =
        dreamingModel.map { it.isOverlayActive }.distinctUntilChanged()

    private val _statusBarState = MutableStateFlow(StatusBarState.SHADE)
    override val statusBarState: StateFlow<StatusBarState> = _statusBarState

    private val _dozeTransitionModel = MutableStateFlow(DozeTransitionModel())
    override val dozeTransitionModel: StateFlow<DozeTransitionModel> = _dozeTransitionModel

    private val _isUdfpsSupported = MutableStateFlow(false)

    override val isKeyguardGoingAway = MutableStateFlow(false)

    private val _biometricUnlockState =
        MutableStateFlow(BiometricUnlockModel(BiometricUnlockMode.NONE, null, -1))
    override val biometricUnlockState: StateFlow<BiometricUnlockModel> =
        _biometricUnlockState.asStateFlow()

    private val _fingerprintSensorLocation = MutableStateFlow<Point?>(null)
    override val fingerprintSensorLocation: Flow<Point?> = _fingerprintSensorLocation

    private val _faceSensorLocation = MutableStateFlow<Point?>(null)
    override val faceSensorLocation: Flow<Point?> = _faceSensorLocation

    private val _isQuickSettingsVisible = MutableStateFlow(false)
    override val isQuickSettingsVisible: Flow<Boolean> = _isQuickSettingsVisible.asStateFlow()

    private val _keyguardAlpha = MutableStateFlow(1f)
    override val keyguardAlpha: StateFlow<Float> = _keyguardAlpha

    override val panelAlpha: MutableStateFlow<Float> = MutableStateFlow(1f)
    override val zoomOut: MutableStateFlow<Float> = MutableStateFlow(0f)

    override val lastRootViewTapPosition: MutableStateFlow<Point?> = MutableStateFlow(null)

    override val ambientIndicationVisible: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val _isEncryptedOrLockdown = MutableStateFlow(true)
    override val isEncryptedOrLockdown: Flow<Boolean> = _isEncryptedOrLockdown

    private val _isKeyguardEnabledPerKeyguardService = MutableStateFlow(true)
    override val isKeyguardEnabledPerKeyguardService: StateFlow<Boolean> =
        _isKeyguardEnabledPerKeyguardService.asStateFlow()

    private val _isSystemReady = MutableStateFlow(false)
    override val isSystemReady: StateFlow<Boolean> = _isSystemReady.asStateFlow()

    override val topClippingBounds = MutableStateFlow<Int?>(null)

    private val _canIgnoreAuthAndReturnToGone = MutableStateFlow(false)
    override val canIgnoreAuthAndReturnToGone = _canIgnoreAuthAndReturnToGone.asStateFlow()

    override val onCameraLaunchDetected = MutableStateFlow(CameraLaunchSourceModel())

    override val lockAfterDelayState = MutableStateFlow(LockAfterDelayTimerState.INACTIVE)

    private var _isSignOutButtonOnStatusBarEnabledInConfig: Boolean = false
    override val isSignOutButtonOnStatusBarEnabledInConfig: Boolean
        get() = _isSignOutButtonOnStatusBarEnabledInConfig

    fun setIsSignOutButtonOnStatusBarEnabledInConfig(value: Boolean) {
        _isSignOutButtonOnStatusBarEnabledInConfig = value
    }

    override fun setQuickSettingsVisible(isVisible: Boolean) {
        _isQuickSettingsVisible.value = isVisible
    }

    override fun isKeyguardShowing(): Boolean {
        return _isKeyguardShowing.value
    }

    override fun setAnimateDozingTransitions(animate: Boolean) {
        _animateBottomAreaDozingTransitions.tryEmit(animate)
    }

    fun setKeyguardShowing(isShowing: Boolean) {
        _isKeyguardShowing.value = isShowing
    }

    fun setKeyguardGoingAway(isGoingAway: Boolean) {
        isKeyguardGoingAway.value = isGoingAway
    }

    fun setKeyguardOccluded(isOccluded: Boolean) {
        _isKeyguardOccluded.value = isOccluded
    }

    fun setKeyguardDismissible(isUnlocked: Boolean) {
        _isKeyguardUnlocked.value = isUnlocked
    }

    fun setHasTrust(hasTrust: Boolean) {
        _hasTrust.value = hasTrust
    }

    override fun setIsDozing(isDozing: Boolean) {
        _isDozing.value = isDozing
    }

    override fun dozeTimeTick() {
        _dozeTimeTick.value = _dozeTimeTick.value + 1
    }

    override fun setDismissAction(dismissAction: DismissAction): DismissAction {
        return _dismissAction.getAndUpdate { dismissAction }
    }

    override suspend fun setKeyguardDone(timing: KeyguardDone) {
        _deferKeyguardDone.emit(timing)
    }

    override fun keyguardDoneAnimationsFinished() {
        _keyguardDoneAnimationsFinished.tryEmit(Unit)
    }

    override fun setKeyguardEnabledPerKeyguardService(enabled: Boolean) {
        _isKeyguardEnabledPerKeyguardService.value = enabled
    }

    override fun setSystemReady(value: Boolean) {
        _isSystemReady.value = value
    }

    fun dozeTimeTick(millis: Long) {
        _dozeTimeTick.value = millis
    }

    override fun showDismissibleKeyguard() {
        showDismissibleKeyguard.value = showDismissibleKeyguard.value + 1
    }

    override fun setLastDozeTapToWakePosition(position: Point) {
        _lastDozeTapToWakePosition.value = position
    }

    override fun setLastDoubleTapToSleepPosition(position: Point) {
        _lastDoubleTapToSleepPosition.value = position
    }

    override fun setAodAvailable(value: Boolean) {
        _isAodAvailable.value = value
    }

    override fun setDreaming(isDreaming: Boolean, dreamStartReason: DreamStartReason) {
        _dreamingModel.update { current ->
            if (isDreaming) {
                current.copy(isDreaming = true, lastStartReason = dreamStartReason)
            } else {
                current.copy(isDreaming = false)
            }
        }
        _isDreaming.value = isDreaming
    }

    override fun setDreamOverlayActive(isOverlayActive: Boolean) {
        _dreamingModel.update { it.copy(isOverlayActive = isOverlayActive) }
    }

    fun setDreamingWithOverlay(isDreaming: Boolean) {
        setDreamOverlayActive(isDreaming)
    }

    override fun setBiometricUnlockState(
        mode: BiometricUnlockMode,
        source: BiometricUnlockSource?,
        userId: Int,
    ) {
        _biometricUnlockState.tryEmit(BiometricUnlockModel(mode, source, userId))
    }

    fun setBiometricUnlockState(mode: BiometricUnlockMode, source: BiometricUnlockSource?) {
        setBiometricUnlockState(mode, source, -1)
    }

    fun setBiometricUnlockState(mode: BiometricUnlockMode, userId: Int = -1) {
        setBiometricUnlockState(mode, BiometricUnlockSource.FINGERPRINT_SENSOR, userId)
    }

    fun setBiometricUnlockSource(source: BiometricUnlockSource?, userId: Int = -1) {
        setBiometricUnlockState(BiometricUnlockMode.NONE, source, userId)
    }

    fun setFaceSensorLocation(location: Point?) {
        _faceSensorLocation.tryEmit(location)
    }

    fun setFingerprintSensorLocation(location: Point?) {
        _fingerprintSensorLocation.tryEmit(location)
    }

    fun setDozeTransitionModel(model: DozeTransitionModel) {
        _dozeTransitionModel.value = model
    }

    fun setStatusBarState(state: StatusBarState) {
        _statusBarState.value = state
    }

    override fun isUdfpsSupported(): Boolean {
        return _isUdfpsSupported.value
    }

    override fun setKeyguardAlpha(alpha: Float) {
        _keyguardAlpha.value = alpha
    }

    override fun setPanelAlpha(alpha: Float) {
        panelAlpha.value = alpha
    }

    override fun setZoomOut(zoomOutFromShadeRadius: Float) {
        zoomOut.value = zoomOutFromShadeRadius
    }

    fun setIsEncryptedOrLockdown(value: Boolean) {
        _isEncryptedOrLockdown.value = value
    }

    override fun setCanIgnoreAuthAndReturnToGone(canWake: Boolean) {
        _canIgnoreAuthAndReturnToGone.value = canWake
    }
}

@Module
interface FakeKeyguardRepositoryModule {
    @Binds fun bindFake(fake: FakeKeyguardRepository): KeyguardRepository
}
