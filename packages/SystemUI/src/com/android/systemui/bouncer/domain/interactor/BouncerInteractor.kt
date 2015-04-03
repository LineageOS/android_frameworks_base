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

package com.android.systemui.bouncer.domain.interactor

import android.app.StatusBarManager.SESSION_KEYGUARD
import android.app.compat.CompatChanges
import android.content.res.Configuration
import android.os.UserHandle
import android.text.ShowSecretsSetting
import com.android.app.tracing.FlowTracing.traceAsCounter
import com.android.app.tracing.coroutines.asyncTraced as async
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.SceneKey
import com.android.internal.logging.UiEventLogger
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Password
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Pattern
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Pin
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Sim
import com.android.systemui.authentication.shared.model.AuthenticationResult
import com.android.systemui.bouncer.data.repository.BouncerRepository
import com.android.systemui.bouncer.shared.logging.BouncerUiEvent
import com.android.systemui.bouncer.shared.model.BouncerInputSide
import com.android.systemui.classifier.FalsingClassifier
import com.android.systemui.classifier.domain.interactor.FalsingInteractor
import com.android.systemui.common.ui.domain.interactor.ConfigurationInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.ActiveUnlockInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryHapticsInteractor
import com.android.systemui.log.SessionTracker
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.domain.interactor.LargeScreenSpecificBehaviorInteractor
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.domain.interactor.SceneBackInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLockedInteractor
import com.android.systemui.user.domain.interactor.UserLogoutInteractor
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Encapsulates business logic and application state accessing use-cases. */
@SysUISingleton
class BouncerInteractor
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    private val repository: BouncerRepository,
    private val authenticationInteractor: AuthenticationInteractor,
    private val deviceEntryFaceAuthInteractor: DeviceEntryFaceAuthInteractor,
    private val falsingInteractor: FalsingInteractor,
    private val powerInteractor: PowerInteractor,
    private val largeScreenSpecificBehaviorInteractor: LargeScreenSpecificBehaviorInteractor,
    private val uiEventLogger: UiEventLogger,
    private val sessionTracker: SessionTracker,
    sceneInteractor: LegacySceneInteractor,
    sceneBackInteractor: SceneBackInteractor,
    private val activeUnlockInteractor: ActiveUnlockInteractor,
    @ShadeDisplayAware private val configurationInteractor: ConfigurationInteractor,
    private val userLogoutInteractor: UserLogoutInteractor,
    private val userLockedInteractor: UserLockedInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val deviceEntryHapticsInteractor: DeviceEntryHapticsInteractor,
) {
    private val _onIncorrectBouncerInput = MutableSharedFlow<Unit>()
    val onIncorrectBouncerInput: SharedFlow<Unit> = _onIncorrectBouncerInput

    /** Whether a user switch is currently in progress. */
    val isUserSwitching: StateFlow<Boolean> = selectedUserInteractor.isUserSwitching

    /** Whether the auto confirm feature is enabled for the currently-selected user. */
    val isAutoConfirmEnabled: StateFlow<Boolean> = authenticationInteractor.isAutoConfirmEnabled

    /** The length of the hinted PIN, or `null`, if pin length hint should not be shown. */
    val hintedPinLength: StateFlow<Int?> = authenticationInteractor.hintedPinLength

    /** The current pattern size. */
    val patternSize: StateFlow<Byte> = authenticationInteractor.patternSize

    /** Whether the pattern should be visible for the currently-selected user. */
    val isPatternVisible: StateFlow<Boolean> = authenticationInteractor.isPatternVisible

    /** Whether the "enhanced PIN privacy" setting is enabled for the current user. */
    val isPinEnhancedPrivacyEnabled: StateFlow<Boolean> =
        authenticationInteractor.isPinEnhancedPrivacyEnabled

    private fun calculateIsUserSwitcherVisible(authMethod: AuthenticationMethodModel): Boolean {
        return when (authMethod) {
            Sim -> false
            else -> repository.isUserSwitcherEnabledInConfig
        }
    }

    private fun calculateIsOneHandedModeSupported(
        isUserSwitcherVisible: Boolean,
        authMethod: AuthenticationMethodModel,
    ): Boolean {
        return isUserSwitcherVisible ||
            (repository.isOneHandedBouncerSupportedInConfig && authMethod !is Password)
    }

    /** Whether the user switcher should be displayed within the bouncer UI on large screens. */
    val isUserSwitcherVisible: StateFlow<Boolean> =
        authenticationInteractor.authenticationMethod
            .map { authMethod -> calculateIsUserSwitcherVisible(authMethod) }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue =
                    calculateIsUserSwitcherVisible(
                        authenticationInteractor.authenticationMethod.value
                    ),
            )

    /**
     * Whether one handed bouncer mode is supported on large screen devices. This allows user to
     * double tap on the half of the screen to bring the bouncer input to that side of the screen.
     */
    val isOneHandedModeSupported: StateFlow<Boolean> =
        combine(
                isUserSwitcherVisible,
                authenticationInteractor.authenticationMethod,
                configurationInteractor.onAnyConfigurationChange,
            ) { userSwitcherVisible, authMethod, _ ->
                calculateIsOneHandedModeSupported(userSwitcherVisible, authMethod)
            }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue =
                    calculateIsOneHandedModeSupported(
                        isUserSwitcherVisible =
                            calculateIsUserSwitcherVisible(
                                authenticationInteractor.authenticationMethod.value
                            ),
                        authMethod = authenticationInteractor.authenticationMethod.value,
                    ),
            )

    /** Whether characters in password/secret fields should be obfuscated based on input source. */
    val isPasswordObfuscationRequired: Flow<Boolean> =
        combine(
            configurationInteractor.configurationValues,
            authenticationInteractor.isShowPasswordsTouchEnabled,
            authenticationInteractor.isShowPasswordsPhysicalEnabled,
        ) { config, touchEnabled, physicalEnabled ->
            if (
                !CompatChanges.isChangeEnabled(
                    ShowSecretsSetting.SPLIT_SHOW_PASSWORDS_TO_TOUCH_AND_PHYSICAL
                )
            ) {
                false
            } else {
                val keyboardConnected = config.keyboard != Configuration.KEYBOARD_NOKEYS
                val shouldShow = if (keyboardConnected) physicalEnabled else touchEnabled
                !shouldShow
            }
        }

    /** Whether interactions should be improved for large-screen (non-handheld) form factor. */
    val isImproveLargeScreenInteractionEnabled: Boolean
        get() = largeScreenSpecificBehaviorInteractor.isImproveLargeScreenInteractionEnabled

    /**
     * Whether to show a "back" button on bouncer. This is enabled for large screen interaction as
     * these typically don't rely on touch gestures to go back.
     */
    val isBackButtonOnBouncerEnabled: Boolean
        get() = largeScreenSpecificBehaviorInteractor.isBackButtonOnBouncerEnabled

    /** Whether showing the accessibility button on the bouncer is enabled. */
    val isShowAccessibilityButtonOnBouncerEnabled: Boolean =
        repository.isShowAccessibilityButtonOnBouncerEnabledInConfig

    /**
     * Preferred side of the screen where the input area on the bouncer should be. This is
     * applicable for large screen devices (foldables and tablets).
     */
    val preferredBouncerInputSide: Flow<BouncerInputSide?> =
        combine(
            configurationInteractor.onAnyConfigurationChange,
            repository.preferredBouncerInputSide,
        ) { _, _ ->
            // always read the setting as that can change outside of this
            // repository (tests/manual testing)
            val preferredInputSide = repository.getPreferredInputSideSetting()
            when {
                preferredInputSide != null -> preferredInputSide
                repository.isUserSwitcherEnabledInConfig -> BouncerInputSide.RIGHT
                repository.isOneHandedBouncerSupportedInConfig -> BouncerInputSide.LEFT
                else -> null
            }
        }

    private val _onImeHiddenByUser = MutableSharedFlow<Unit>()
    /** Emits a [Unit] each time the IME (keyboard) is hidden by the user. */
    val onImeHiddenByUser: SharedFlow<Unit> = _onImeHiddenByUser

    /** Emits a [Unit] each time a lockout is started for the selected user. */
    val onLockoutStarted: Flow<Unit> =
        authenticationInteractor.onAuthenticationResult
            .filter { result ->
                !result.isSuccessful && authenticationInteractor.lockoutEndTime != null
            }
            .map {}

    /** X coordinate of the last recorded touch position on the lockscreen. */
    val lastRecordedLockscreenTouchPosition = repository.lastRecordedLockscreenTouchPosition

    /** The scene to show when bouncer is dismissed. */
    val dismissDestination: Flow<SceneKey> =
        sceneBackInteractor.backScene.map { it ?: Scenes.Lockscreen }

    /** The amount [0-1] that the Bouncer Overlay has been transitioned to. */
    val bouncerExpansion: Flow<Float> =
        if (SceneContainerFlag.isEnabled) {
                sceneInteractor.transitionStateFlow.flatMapLatestConflated { state ->
                    when (state) {
                        is ObservableTransitionState.Idle ->
                            flowOf(if (Overlays.Bouncer in state.currentOverlays) 1f else 0f)
                        is ObservableTransitionState.Transition ->
                            if (state.toContent == Overlays.Bouncer) {
                                state.progress
                            } else if (state.fromContent == Overlays.Bouncer) {
                                state.progress.map { progress -> 1 - progress }
                            } else {
                                state.currentOverlays().map {
                                    if (Overlays.Bouncer in it) 1f else 0f
                                }
                            }
                    }
                }
            } else {
                flowOf()
            }
            .distinctUntilChanged()
            .traceAsCounter("bouncer_expansion") { (it * 100f).toInt() }

    /** Flow indicating if the user should be signed out when going back on the bouncer. */
    val shouldSignOutOnBouncerBack: Flow<Boolean> =
        combine(
            userLogoutInteractor.isLogoutToSystemUserEnabled,
            userLockedInteractor.isUserUnlocked(UserHandle.CURRENT),
            deviceProvisioningInteractor.isDeviceProvisioned,
        ) { isLogoutEnabled, isUnlocked, isProvisioned ->
            isLogoutEnabled && !isUnlocked && isProvisioned
        }

    /**
     * Returns true if a passive authentication method (such as face authentication or watch unlock)
     * may authenticate the device before the user has the opportunity to enter their
     * pin/pattern/password. Else, false.
     */
    fun passiveAuthMaySucceedBeforeFullyShowingBouncer(): Boolean {
        return authenticationInteractor.authenticationMethod.value != Sim &&
            (deviceEntryFaceAuthInteractor.canFaceAuthRun() ||
                activeUnlockInteractor.canRunActiveUnlock.value)
    }

    /** Notifies that the user has places down a pointer, not necessarily dragging just yet. */
    fun onDown() {
        falsingInteractor.avoidGesture()
    }

    fun isFalseBackgroundTap(): Boolean {
        return falsingInteractor.isFalseTap(FalsingManager.MODERATE_PENALTY)
    }

    /**
     * Notifies that the background of the bouncer was tapped. If the tap is determined not to be a
     * false tap, registers intentional user input.
     */
    fun onBackgroundTap() {
        if (!isFalseBackgroundTap()) {
            onIntentionalUserInput()
        }
    }

    /**
     * Notifies of "intentional" (i.e. non-false) user interaction with the UI which is very likely
     * to be real user interaction with the bouncer and not the result of a false touch in the
     * user's pocket or by the user's face while holding their device up to their ear.
     */
    fun onIntentionalUserInput() {
        deviceEntryFaceAuthInteractor.onPrimaryBouncerUserInput()
        powerInteractor.onUserTouch()
        falsingInteractor.updateFalseConfidence(FalsingClassifier.Result.passed(0.6))
    }

    /**
     * Notifies of false input which is very likely to be the result of a false touch in the user's
     * pocket or by the user's face while holding their device up to their ear.
     */
    fun onFalseUserInput() {
        falsingInteractor.updateFalseConfidence(
            FalsingClassifier.Result.falsed(
                /* confidence= */ 0.7,
                /* context= */ javaClass.simpleName,
                /* reason= */ "empty pattern input",
            )
        )
    }

    /** Update the preferred input side for the bouncer. */
    fun setPreferredBouncerInputSide(inputSide: BouncerInputSide) {
        repository.setPreferredBouncerInputSide(inputSide)
    }

    /**
     * Record the x coordinate of the last touch position on the lockscreen. This will be used to
     * determine which side of the bouncer the input area should be shown.
     */
    fun recordKeyguardTouchPosition(x: Float) {
        // todo (b/375245685) investigate why this is not working as expected when it is
        //  wired up with SBKVM
        repository.recordLockscreenTouchPosition(x)
    }

    /**
     * Attempts to authenticate based on the given user input.
     *
     * If the input is correct, the device will be unlocked and the lock screen and bouncer will be
     * dismissed and hidden.
     *
     * If [tryAutoConfirm] is `true`, authentication is attempted if and only if the auth method
     * supports auto-confirming, and the input's length is at least the required length. Otherwise,
     * `AuthenticationResult.SKIPPED` is returned.
     *
     * @param input The input from the user to try to authenticate with. This can be a list of
     *   different things, based on the current authentication method.
     * @param tryAutoConfirm `true` if called while the user inputs the code, without an explicit
     *   request to validate.
     * @return The result of this authentication attempt.
     */
    suspend fun authenticate(
        input: List<Any>,
        tryAutoConfirm: Boolean = false,
    ): AuthenticationResult {
        if (input.isEmpty()) {
            return AuthenticationResult.SKIPPED
        }

        if (authenticationInteractor.authenticationMethod.value == Sim) {
            // SIM is authenticated in SimBouncerInteractor.
            return AuthenticationResult.SKIPPED
        }

        // Switching to the application scope here since this method is often called from
        // view-models, whose lifecycle (and thus scope) is shorter than this interactor.
        // This allows the task to continue running properly even when the calling scope has been
        // cancelled.
        val authResult =
            applicationScope
                .async { authenticationInteractor.authenticate(input, tryAutoConfirm) }
                .await()

        if (
            authResult == AuthenticationResult.FAILED ||
                (authResult == AuthenticationResult.SKIPPED && !tryAutoConfirm)
        ) {
            _onIncorrectBouncerInput.emit(Unit)
        }

        if (authenticationInteractor.authenticationMethod.value in setOf(Pin, Password, Pattern)) {
            if (authResult == AuthenticationResult.SUCCEEDED) {
                uiEventLogger.log(BouncerUiEvent.BOUNCER_PASSWORD_SUCCESS)
                val uiEventId =
                    when (authenticationInteractor.authenticationMethod.value) {
                        Pin -> BouncerUiEvent.BOUNCER_SUCCESS_PIN
                        Password -> BouncerUiEvent.BOUNCER_SUCCESS_PASSWORD
                        Pattern -> BouncerUiEvent.BOUNCER_SUCCESS_PATTERN
                        else -> null
                    }
                uiEventLogger.log(uiEventId!!, sessionTracker.getSessionId(SESSION_KEYGUARD))
            } else if (authResult == AuthenticationResult.FAILED) {
                uiEventLogger.log(
                    BouncerUiEvent.BOUNCER_PASSWORD_FAILURE,
                    sessionTracker.getSessionId(SESSION_KEYGUARD),
                )
                val uiEventId =
                    when (authenticationInteractor.authenticationMethod.value) {
                        Pin -> BouncerUiEvent.BOUNCER_FAILURE_PIN
                        Password -> BouncerUiEvent.BOUNCER_FAILURE_PASSWORD
                        Pattern -> BouncerUiEvent.BOUNCER_FAILURE_PATTERN
                        else -> null
                    }
                uiEventLogger.log(uiEventId!!, sessionTracker.getSessionId(SESSION_KEYGUARD))
            }
        }

        return authResult
    }

    /** Notifies that the input method editor (software keyboard) has been hidden by the user. */
    suspend fun onImeHiddenByUser() {
        _onImeHiddenByUser.emit(Unit)
    }

    fun shouldPlayUnlockSound() = deviceEntryHapticsInteractor.isEntrySoundEnabled()

    private fun mapBackEventProgressToScale(progress: Float): Float {
        // TODO(b/263819310): Update the interpolator to match spec.
        return MIN_BACK_SCALE + (1 - MIN_BACK_SCALE) * (1 - progress)
    }

    companion object {
        // How much the view scales down to during back gestures.
        private const val MIN_BACK_SCALE: Float = 0.9f
        private const val DEFAULT_SCALE: Float = 1.0f
    }
}
