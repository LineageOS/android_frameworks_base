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

package com.android.systemui.keyguard.data.repository

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Point
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.internal.widget.LockPatternUtils
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.keyguard.KeyguardUpdateMonitorCallback
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.data.repository.FacePropertyRepository
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.doze.DozeMachine
import com.android.systemui.doze.DozeTransitionCallback
import com.android.systemui.doze.DozeTransitionListener
import com.android.systemui.keyguard.shared.model.BiometricUnlockMode
import com.android.systemui.keyguard.shared.model.BiometricUnlockModel
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.keyguard.shared.model.CameraLaunchSourceModel
import com.android.systemui.keyguard.shared.model.DismissAction
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.shared.model.DozeTransitionModel
import com.android.systemui.keyguard.shared.model.DreamStartReason
import com.android.systemui.keyguard.shared.model.DreamingModel
import com.android.systemui.keyguard.shared.model.KeyguardDone
import com.android.systemui.keyguard.shared.model.LockAfterDelayTimerState
import com.android.systemui.keyguard.shared.model.StatusBarState
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.util.kotlin.mapDirect
import com.android.systemui.util.time.SystemClock
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** Defines interface for classes that encapsulate application state for the keyguard. */
interface KeyguardRepository {
    /**
     * Observable for whether the bottom area UI should animate the transition out of doze state.
     *
     * To learn more about doze state, please see [isDozing].
     */
    val animateBottomAreaDozingTransitions: StateFlow<Boolean>

    val keyguardAlpha: StateFlow<Float>

    val panelAlpha: MutableStateFlow<Float>

    val zoomOut: StateFlow<Float>

    /**
     * Observable for whether the keyguard is showing.
     *
     * Note: this is also `true` when the lock-screen is occluded with an `Activity` "above" it in
     * the z-order (which is not really above the system UI window, but rather - the lock-screen
     * becomes invisible to reveal the "occluding activity").
     */
    val isKeyguardShowing: StateFlow<Boolean>

    /** Is an activity showing over the keyguard? */
    @Deprecated("Use KeyguardTransitionInteractor + KeyguardState.OCCLUDED")
    val isKeyguardOccluded: StateFlow<Boolean>

    /**
     * Whether the device is locked or unlocked right now. This is true when keyguard has been
     * dismissed or can be dismissed by a swipe
     */
    val isKeyguardDismissible: StateFlow<Boolean>

    /**
     * Whether device entry believes the device is trusted. This can be true or false when keyguard
     * has been dismissed depending on biometric and trust states.
     */
    val hasTrust: StateFlow<Boolean>

    /**
     * Observable for the signal that keyguard is about to go away.
     *
     * TODO(b/278086361): Remove once scene_container flag is removed.
     */
    @Deprecated(
        "Use KeyguardTransitionInteractor flows instead. The closest match for 'going " +
            "away' is isInTransitionToState(GONE), but consider using more specific flows " +
            "whenever possible."
    )
    val isKeyguardGoingAway: MutableSharedFlow<Boolean>

    /**
     * Whether the keyguard is enabled, per [KeyguardService]. If the keyguard is not enabled, the
     * lockscreen cannot be shown and the device will go from AOD/DOZING directly to GONE.
     *
     * Keyguard can be disabeld through KeyguardService by apps that hold permission to do so (such
     * as Phone), or by the system (e.g. for the "lock task mode"). Note that selecting Security:
     * "None" in Settings does *not* cause the keyguard to be disabled through [KeyguardService],
     * and this will remain `true` in that case - keyguard is then disabled through
     * [LockPatternUtils], see [KeyguardEnabledInteractor] for more details.
     */
    val isKeyguardEnabledPerKeyguardService: StateFlow<Boolean>

    /** Whether the system is ready. */
    val isSystemReady: StateFlow<Boolean>

    /** Sets whether the system is ready. */
    fun setSystemReady(value: Boolean)

    /**
     * Whether we can transition directly back to GONE from AOD/DOZING without any authentication
     * events (such as a fingerprint wake and unlock), even though authentication would normally be
     * required. This means that if you tap the screen or press the power button, you'll return
     * directly to the unlocked app content without seeing the lockscreen, even if a secure
     * authentication method (PIN/password/biometrics) is set.
     *
     * This is true in these cases:
     * - The screen timed out, but the "lock after screen timeout" duration (default 5 seconds) has
     *   not yet elapsed.
     * - The power button was pressed, but "power button instantly locks" is not enabled, and the
     *   "lock after screen timeout" duration has not elapsed.
     *
     * Note that this value specifically tells us if we can *ignore* authentication that would
     * otherwise be required to transition from AOD/DOZING -> GONE. AOD/DOZING -> GONE is also
     * possible if keyguard is disabled, either from an app request or because security is set to
     * "none", but in that case, auth is not required so this boolean is not relevant.
     *
     * See [KeyguardWakeToGoneInteractor].
     */
    val canIgnoreAuthAndReturnToGone: StateFlow<Boolean>

    fun setCanIgnoreAuthAndReturnToGone(canWake: Boolean)

    /** Is the always-on display available to be used? */
    val isAodAvailable: StateFlow<Boolean>

    fun setAodAvailable(value: Boolean)

    /**
     * Observable for whether we are in doze state.
     *
     * Doze state is the same as "Always on Display" or "AOD". It is the state that the device can
     * enter to conserve battery when the device is locked and inactive.
     */
    val isDozing: StateFlow<Boolean>

    /** Keyguard can be clipped at the top as the shade is dragged */
    val topClippingBounds: MutableStateFlow<Int?>

    /**
     * Observable for whether the device is dreaming with associated metadata.
     *
     * **Note**: This maps to whether a dream service is running, and **not a dream activity**. See
     * the [DreamingModel] documentation for exactly what this models.
     */
    val dreamingModel: StateFlow<DreamingModel>

    /**
     * Observable for whether the device is dreaming.
     *
     * Dozing/AOD is a specific type of dream, but it is also possible for other non-systemui dreams
     * to be active, such as screensavers.
     */
    @Deprecated("Use dreamingModel instead") val isDreaming: MutableStateFlow<Boolean>

    /** Observable for whether the device is dreaming with an overlay, see [DreamOverlayService] */
    @Deprecated("Use dreamingModel instead") val isDreamingWithOverlay: Flow<Boolean>

    /** Doze state information, as it transitions */
    val dozeTransitionModel: StateFlow<DozeTransitionModel>

    val lastDozeTapToWakePosition: StateFlow<Point?>

    val lastDoubleTapToSleepPosition: StateFlow<Point?>

    /** Last point that [KeyguardRootView] was tapped */
    val lastRootViewTapPosition: MutableStateFlow<Point?>

    /** Is the ambient indication area visible? */
    val ambientIndicationVisible: MutableStateFlow<Boolean>

    /** Observable for the [StatusBarState] */
    val statusBarState: StateFlow<StatusBarState>

    /** Observable for biometric unlock state which includes the mode and unlock source */
    val biometricUnlockState: StateFlow<BiometricUnlockModel>

    fun setBiometricUnlockState(
        unlockMode: BiometricUnlockMode,
        unlockSource: BiometricUnlockSource?,
        userId: Int,
    )

    /** Approximate location on the screen of the fingerprint sensor. */
    val fingerprintSensorLocation: Flow<Point?>

    /** Approximate location on the screen of the face unlock sensor/front facing camera. */
    val faceSensorLocation: Flow<Point?>

    /** Whether quick settings or quick-quick settings is visible. */
    val isQuickSettingsVisible: Flow<Boolean>

    /** Receive an event for doze time tick */
    val dozeTimeTick: Flow<Long>

    /** Receive an event lockscreen being shown in a dismissible state */
    val showDismissibleKeyguard: MutableStateFlow<Long>

    /** Observable for DismissAction */
    val dismissAction: StateFlow<DismissAction>

    /** Observable updated when keyguardDone should be called either now or soon. */
    val keyguardDone: Flow<KeyguardDone>

    /** Last camera launch detection event */
    val onCameraLaunchDetected: MutableStateFlow<CameraLaunchSourceModel>

    /** The state of the "lock after delay timer" */
    val lockAfterDelayState: MutableStateFlow<LockAfterDelayTimerState>

    /**
     * Emits after the keyguard is done animating away.
     *
     * TODO(b/278086361): Remove once scene_container flag is removed.
     */
    @Deprecated(
        "Use KeyguardTransitionInteractor flows instead. The closest match for " +
            "'keyguardDoneAnimationsFinished' is when the Scenes.Gone transition is finished."
    )
    val keyguardDoneAnimationsFinished: Flow<Unit>

    /**
     * Whether the primary authentication is required for the given user due to lockdown or
     * encryption after reboot.
     */
    val isEncryptedOrLockdown: Flow<Boolean>

    /** Whether to enable "Sign out" button on keyguard's status bar */
    val isSignOutButtonOnStatusBarEnabledInConfig: Boolean

    /**
     * Returns `true` if the keyguard is showing; `false` otherwise.
     *
     * Note: this is also `true` when the lock-screen is occluded with an `Activity` "above" it in
     * the z-order (which is not really above the system UI window, but rather - the lock-screen
     * becomes invisible to reveal the "occluding activity").
     */
    fun isKeyguardShowing(): Boolean

    /** Sets whether the bottom area UI should animate the transition out of doze state. */
    fun setAnimateDozingTransitions(animate: Boolean)

    /** Sets the current amount of alpha that should be used for rendering the keyguard. */
    fun setKeyguardAlpha(alpha: Float)

    /** Temporary shim for fading out content when the brightness slider is used */
    fun setPanelAlpha(alpha: Float)

    /** Sets the zoom out scale of spatial model pushback from e.g. pulling down the shade. */
    fun setZoomOut(zoomOutFromShadeRadius: Float)

    /** Sets whether the dream overlay service is currently active. */
    fun setDreamOverlayActive(isOverlayActive: Boolean)

    /** Whether the device is actively dreaming */
    fun setDreaming(
        isDreaming: Boolean,
        dreamStartReason: DreamStartReason = DreamStartReason.UNKNOWN,
    )

    /**
     * Returns whether the keyguard bottom area should be constrained to the top of the lock icon
     */
    fun isUdfpsSupported(): Boolean

    /** Sets whether quick settings or quick-quick settings is visible. */
    fun setQuickSettingsVisible(isVisible: Boolean)

    fun setLastDozeTapToWakePosition(position: Point)

    fun setLastDoubleTapToSleepPosition(position: Point)

    fun setIsDozing(isDozing: Boolean)

    fun dozeTimeTick()

    fun showDismissibleKeyguard()

    /** Atomically update the current action and return the prior dismiss action */
    fun setDismissAction(dismissAction: DismissAction): DismissAction

    suspend fun setKeyguardDone(keyguardDoneType: KeyguardDone)

    /**
     * Updates signal that the keyguard done animations are finished
     *
     * TODO(b/278086361): Remove once scene_container flag is removed.
     */
    @Deprecated(
        "Use KeyguardTransitionInteractor flows instead. The closest match for " +
            "'keyguardDoneAnimationsFinished' is when the Scenes.Gone transition is finished."
    )
    fun keyguardDoneAnimationsFinished()

    /**
     * Sets whether the keyguard is enabled according to KeyguardService (see [isKeyguardEnabled]).
     */
    fun setKeyguardEnabledPerKeyguardService(enabled: Boolean)
}

/** Encapsulates application state for the keyguard. */
@SysUISingleton
class KeyguardRepositoryImpl
@Inject
constructor(
    statusBarStateController: StatusBarStateController,
    private val keyguardStateController: KeyguardStateController,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val dozeTransitionListener: DozeTransitionListener,
    private val authController: AuthController,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Application private val scope: CoroutineScope,
    @Application private val applicationContext: Context,
    private val systemClock: SystemClock,
    facePropertyRepository: FacePropertyRepository,
    private val userTracker: UserTracker,
) : KeyguardRepository {
    private val _dismissAction: MutableStateFlow<DismissAction> =
        MutableStateFlow(DismissAction.None)
    override val dismissAction = _dismissAction.asStateFlow()

    override fun setDismissAction(dismissAction: DismissAction): DismissAction {
        return _dismissAction.getAndUpdate { dismissAction }
    }

    private val _keyguardDone: MutableSharedFlow<KeyguardDone> = MutableSharedFlow()
    override val keyguardDone = _keyguardDone.asSharedFlow()

    override suspend fun setKeyguardDone(keyguardDoneType: KeyguardDone) {
        _keyguardDone.emit(keyguardDoneType)
    }

    override val keyguardDoneAnimationsFinished: MutableSharedFlow<Unit> = MutableSharedFlow()

    override fun keyguardDoneAnimationsFinished() {
        keyguardDoneAnimationsFinished.tryEmit(Unit)
    }

    private val _animateBottomAreaDozingTransitions = MutableStateFlow(false)
    override val animateBottomAreaDozingTransitions =
        _animateBottomAreaDozingTransitions.asStateFlow()

    private val _keyguardAlpha = MutableStateFlow(1f)
    override val keyguardAlpha = _keyguardAlpha.asStateFlow()

    override val onCameraLaunchDetected = MutableStateFlow(CameraLaunchSourceModel())

    override val lockAfterDelayState = MutableStateFlow(LockAfterDelayTimerState.INACTIVE)

    override val panelAlpha: MutableStateFlow<Float> = MutableStateFlow(1f)
    override val zoomOut: MutableStateFlow<Float> = MutableStateFlow(0f)
    override val topClippingBounds = MutableStateFlow<Int?>(null)

    override val isKeyguardShowing: MutableStateFlow<Boolean> =
        MutableStateFlow(keyguardStateController.isShowing)

    private val _isAodAvailable = MutableStateFlow(false)
    override val isAodAvailable: StateFlow<Boolean> = _isAodAvailable.asStateFlow()

    override fun setAodAvailable(value: Boolean) {
        _isAodAvailable.value = value
    }

    override val isKeyguardOccluded: MutableStateFlow<Boolean> =
        MutableStateFlow(keyguardStateController.isOccluded)

    override val isKeyguardDismissible: MutableStateFlow<Boolean> =
        MutableStateFlow(keyguardStateController.isUnlocked)

    override val hasTrust: MutableStateFlow<Boolean> =
        MutableStateFlow(keyguardStateController.canDismissLockScreen())

    @SuppressLint("SharedFlowCreation")
    override val isKeyguardGoingAway: MutableSharedFlow<Boolean> =
        MutableSharedFlow<Boolean>(
            extraBufferCapacity = 3,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /**
     * This represents whether the keyguard is enabled according to KeyguardService. This is `true`
     * on initialization, because the framework will only notify systemui of false after it is
     * initialized / systemui has restarted.
     */
    private val _isKeyguardEnabledPerKeyguardService = MutableStateFlow(true)
    override val isKeyguardEnabledPerKeyguardService: StateFlow<Boolean> =
        _isKeyguardEnabledPerKeyguardService.asStateFlow()

    private val _isSystemReady = MutableStateFlow(false)
    override val isSystemReady: StateFlow<Boolean> = _isSystemReady.asStateFlow()

    private val _canIgnoreAuthAndReturnToGone = MutableStateFlow(false)
    override val canIgnoreAuthAndReturnToGone = _canIgnoreAuthAndReturnToGone.asStateFlow()

    override fun setCanIgnoreAuthAndReturnToGone(canWakeToGone: Boolean) {
        _canIgnoreAuthAndReturnToGone.value = canWakeToGone
    }

    private val _isDozing = MutableStateFlow(statusBarStateController.isDozing)
    override val isDozing: StateFlow<Boolean> = _isDozing.asStateFlow()

    override fun setIsDozing(isDozing: Boolean) {
        _isDozing.value = isDozing
    }

    private val _dozeTimeTick = MutableStateFlow<Long>(0)
    override val dozeTimeTick = _dozeTimeTick.asStateFlow()

    override fun dozeTimeTick() {
        _dozeTimeTick.value = systemClock.uptimeMillis()
    }

    override val showDismissibleKeyguard = MutableStateFlow<Long>(0L)

    override fun showDismissibleKeyguard() {
        showDismissibleKeyguard.value = systemClock.uptimeMillis()
    }

    private val _lastDozeTapToWakePosition = MutableStateFlow<Point?>(null)
    override val lastDozeTapToWakePosition = _lastDozeTapToWakePosition.asStateFlow()

    override fun setLastDozeTapToWakePosition(position: Point) {
        _lastDozeTapToWakePosition.value = position
    }

    private val _lastDoubleTapToSleepPosition = MutableStateFlow<Point?>(null)
    override val lastDoubleTapToSleepPosition = _lastDoubleTapToSleepPosition.asStateFlow()

    override fun setLastDoubleTapToSleepPosition(position: Point) {
        _lastDoubleTapToSleepPosition.value = position
    }

    override val lastRootViewTapPosition: MutableStateFlow<Point?> = MutableStateFlow(null)

    override val ambientIndicationVisible: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val _dreamingModel = MutableStateFlow(DreamingModel())
    override val dreamingModel: StateFlow<DreamingModel> = _dreamingModel.asStateFlow()

    @Deprecated("Use dreamingModel instead")
    override val isDreamingWithOverlay: Flow<Boolean> =
        dreamingModel.map { it.isOverlayActive }.distinctUntilChanged()

    @Deprecated("Use dreamingModel instead")
    override val isDreaming: MutableStateFlow<Boolean> = MutableStateFlow(false)

    override val dozeTransitionModel: StateFlow<DozeTransitionModel> =
        conflatedCallbackFlow {
                val callback =
                    object : DozeTransitionCallback {
                        override fun onDozeTransition(
                            oldState: DozeMachine.State,
                            newState: DozeMachine.State,
                        ) {
                            trySendWithFailureLogging(
                                DozeTransitionModel(
                                    from = dozeMachineStateToModel(oldState),
                                    to = dozeMachineStateToModel(newState),
                                ),
                                TAG,
                                "doze transition model",
                            )
                        }
                    }

                dozeTransitionListener.addCallback(callback)
                trySendWithFailureLogging(
                    DozeTransitionModel(
                        from = dozeMachineStateToModel(dozeTransitionListener.oldState),
                        to = dozeMachineStateToModel(dozeTransitionListener.newState),
                    ),
                    TAG,
                    "initial doze transition model",
                )

                awaitClose { dozeTransitionListener.removeCallback(callback) }
            }
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                DozeTransitionModel(
                    from = dozeMachineStateToModel(dozeTransitionListener.oldState),
                    to = dozeMachineStateToModel(dozeTransitionListener.newState),
                ),
            )

    override val isEncryptedOrLockdown: Flow<Boolean> =
        conflatedCallbackFlow {
                val callback =
                    object : KeyguardUpdateMonitorCallback() {
                        override fun onStrongAuthStateChanged(userId: Int) {
                            trySendWithFailureLogging(userId, TAG, "strong auth state change")
                        }
                    }
                keyguardUpdateMonitor.registerCallback(callback)
                awaitClose { keyguardUpdateMonitor.removeCallback(callback) }
            }
            .filter { userId -> userId == userTracker.userId }
            .onStart { emit(userTracker.userId) }
            .mapDirect { userId -> keyguardUpdateMonitor.isEncryptedOrLockdown(userId) }
            // KeyguardUpdateMonitor#registerCallback needs to be called on the main thread.
            .flowOn(mainDispatcher)

    override fun isKeyguardShowing(): Boolean {
        return keyguardStateController.isShowing
    }

    // TODO(b/297345631): Expose this at the interactor level instead so that it can be powered by
    // [SceneInteractor] when scenes are ready.
    override val statusBarState: StateFlow<StatusBarState> =
        conflatedCallbackFlow {
                val callback =
                    object : StatusBarStateController.StateListener {
                        override fun onStateChanged(state: Int) {
                            trySendWithFailureLogging(
                                statusBarStateIntToObject(state),
                                TAG,
                                "state",
                            )
                        }
                    }

                statusBarStateController.addCallback(callback)
                awaitClose { statusBarStateController.removeCallback(callback) }
            }
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                statusBarStateIntToObject(statusBarStateController.state),
            )

    private val _biometricUnlockState: MutableStateFlow<BiometricUnlockModel> =
        MutableStateFlow(BiometricUnlockModel(BiometricUnlockMode.NONE, null, -1))
    override val biometricUnlockState: StateFlow<BiometricUnlockModel> =
        _biometricUnlockState.asStateFlow()

    override fun setBiometricUnlockState(
        unlockMode: BiometricUnlockMode,
        unlockSource: BiometricUnlockSource?,
        userId: Int,
    ) {
        _biometricUnlockState.value = BiometricUnlockModel(unlockMode, unlockSource, userId)
    }

    override val fingerprintSensorLocation: Flow<Point?> = conflatedCallbackFlow {
        fun sendFpLocation() {
            trySendWithFailureLogging(
                authController.fingerprintSensorLocation,
                TAG,
                "AuthController.Callback#onFingerprintLocationChanged",
            )
        }

        val callback =
            object : AuthController.Callback {
                override fun onFingerprintLocationChanged() {
                    sendFpLocation()
                }
            }

        authController.addCallback(callback)
        sendFpLocation()

        awaitClose { authController.removeCallback(callback) }
    }

    override val faceSensorLocation: Flow<Point?> = facePropertyRepository.sensorLocation

    private val _isQuickSettingsVisible = MutableStateFlow(false)
    override val isQuickSettingsVisible: Flow<Boolean> = _isQuickSettingsVisible.asStateFlow()

    override val isSignOutButtonOnStatusBarEnabledInConfig: Boolean
        get() =
            applicationContext.resources.getBoolean(
                R.bool.config_enableSignOutButtonOnKeyguardStatusBar
            )

    init {
        val callback =
            object : KeyguardStateController.Callback {
                override fun onKeyguardShowingChanged() {
                    isKeyguardShowing.value = keyguardStateController.isShowing
                    isKeyguardOccluded.value = keyguardStateController.isOccluded
                    isKeyguardDismissible.value = keyguardStateController.isUnlocked
                }

                override fun onUnlockedChanged() {
                    hasTrust.value = keyguardStateController.canDismissLockScreen()
                    isKeyguardDismissible.value = keyguardStateController.isUnlocked
                }
            }

        keyguardStateController.addCallback(callback)

        scope
            .launch {
                isKeyguardShowing.collect {
                    // no-op to allow for callback removal
                }
            }
            .invokeOnCompletion { keyguardStateController.removeCallback(callback) }
    }

    override fun setAnimateDozingTransitions(animate: Boolean) {
        _animateBottomAreaDozingTransitions.value = animate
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

    override fun setDreaming(isDreaming: Boolean, dreamStartReason: DreamStartReason) {
        _dreamingModel.update { current ->
            if (isDreaming) {
                current.copy(isDreaming = true, lastStartReason = dreamStartReason)
            } else {
                current.copy(isDreaming = false)
            }
        }
        this.isDreaming.value = isDreaming
    }

    override fun setDreamOverlayActive(isOverlayActive: Boolean) {
        _dreamingModel.update { current -> current.copy(isOverlayActive = isOverlayActive) }
    }

    override fun isUdfpsSupported(): Boolean = keyguardUpdateMonitor.isUdfpsSupported

    override fun setQuickSettingsVisible(isVisible: Boolean) {
        _isQuickSettingsVisible.value = isVisible
    }

    override fun setKeyguardEnabledPerKeyguardService(enabled: Boolean) {
        _isKeyguardEnabledPerKeyguardService.value = enabled
    }

    override fun setSystemReady(value: Boolean) {
        _isSystemReady.value = value
    }

    private fun statusBarStateIntToObject(value: Int): StatusBarState {
        return when (value) {
            0 -> StatusBarState.SHADE
            1 -> StatusBarState.KEYGUARD
            2 -> StatusBarState.SHADE_LOCKED
            else -> throw IllegalArgumentException("Invalid StatusBarState value: $value")
        }
    }

    private fun dozeMachineStateToModel(state: DozeMachine.State): DozeStateModel {
        return when (state) {
            DozeMachine.State.UNINITIALIZED -> DozeStateModel.UNINITIALIZED
            DozeMachine.State.INITIALIZED -> DozeStateModel.INITIALIZED
            DozeMachine.State.DOZE -> DozeStateModel.DOZE
            DozeMachine.State.DOZE_SUSPEND_TRIGGERS -> DozeStateModel.DOZE_SUSPEND_TRIGGERS
            DozeMachine.State.DOZE_AOD -> DozeStateModel.DOZE_AOD
            DozeMachine.State.DOZE_REQUEST_PULSE -> DozeStateModel.DOZE_REQUEST_PULSE
            DozeMachine.State.DOZE_PULSING -> DozeStateModel.DOZE_PULSING
            DozeMachine.State.DOZE_PULSING_WITHOUT_UI -> DozeStateModel.DOZE_PULSING_WITHOUT_UI
            DozeMachine.State.DOZE_PULSING_AUTH_UI -> DozeStateModel.DOZE_PULSING_AUTH_UI
            DozeMachine.State.DOZE_PULSING_BRIGHT -> DozeStateModel.DOZE_PULSING_BRIGHT
            DozeMachine.State.DOZE_PULSE_DONE -> DozeStateModel.DOZE_PULSE_DONE
            DozeMachine.State.FINISH -> DozeStateModel.FINISH
            DozeMachine.State.DOZE_AOD_PAUSED -> DozeStateModel.DOZE_AOD_PAUSED
            DozeMachine.State.DOZE_AOD_PAUSING -> DozeStateModel.DOZE_AOD_PAUSING
            DozeMachine.State.DOZE_AOD_DOCKED -> DozeStateModel.DOZE_AOD_DOCKED
            DozeMachine.State.DOZE_AOD_MINMODE -> DozeStateModel.DOZE_AOD_MINMODE
            else -> throw IllegalArgumentException("Invalid DozeMachine.State: state")
        }
    }

    companion object {
        private const val TAG = "KeyguardRepositoryImpl"
    }
}
