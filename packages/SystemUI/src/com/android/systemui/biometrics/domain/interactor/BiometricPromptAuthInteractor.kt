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
package com.android.systemui.biometrics.domain.interactor

import android.content.Context
import android.hardware.SensorPrivacyManager
import android.hardware.biometrics.BiometricAuthenticator
import android.hardware.biometrics.BiometricConstants
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.Flags.promptAuthPurpose
import android.hardware.face.FaceManager
import android.hardware.fingerprint.FingerprintManager
import android.os.VibrationAttributes
import android.util.Log
import android.view.accessibility.AccessibilityManager
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.biometrics.data.repository.PromptAuthenticationCallback
import com.android.systemui.biometrics.data.repository.PromptRepository
import com.android.systemui.biometrics.shared.flag.BiometricPromptComposeMode
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.BiometricModality
import com.android.systemui.biometrics.shared.model.asBiometricModality
import com.android.systemui.biometrics.ui.viewmodel.FingerprintStartMode
import com.android.systemui.biometrics.ui.viewmodel.PromptAuthState
import com.android.systemui.biometrics.ui.viewmodel.PromptMessage
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel.HapticsToPlay
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.InteractionProperties
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** Interactor managing biometric sensor authentication for Biometric Prompt */
interface BiometricPromptAuthInteractor {
    // TODO(b/549170150): Bundle flows into one state (isAuthenticated, isAuthenticating, etc)
    /** If the user has successfully authenticated and confirmed (when explicitly required). */
    val isAuthenticated: StateFlow<PromptAuthState>
    /** If the user is currently authenticating (i.e. at least one biometric is scanning). */
    val isAuthenticating: StateFlow<Boolean>
    /** A message to show the user, if there is an error, hint, or help to show. */
    val message: StateFlow<PromptMessage>
    /** If the try again button can be clicked. */
    val canTryAgainNow: StateFlow<Boolean>
    /**
     * Whether the prompt should be displayed in the small mode (Face without confirmation required,
     * before any error or interaction occurs).
     */
    val isSmall: StateFlow<Boolean>
    /** Fingerprint sensor state. */
    val fingerprintStartMode: StateFlow<FingerprintStartMode>
    /** Whether authentication is delayed */
    val isAuthenticationDelayed: Flow<Boolean>
    /** Whether the sensor overlay is touched */
    val isOverlayTouched: StateFlow<Boolean>
    /** Event fired to the view indicating a [HapticsToPlay] */
    val hapticsToPlay: StateFlow<HapticsToPlay>

    /** Clears the [hapticsToPlay] variable by setting its constant to None. */
    fun clearHaptics()

    /** Ensures the fingerprint sensor has started. */
    fun ensureFingerprintHasStarted(isDelayed: Boolean)

    /** Set the prompt's auth state to authenticated and confirmed. */
    fun confirmAuthenticated()

    /** Handles user clicking retry / try again. */
    fun onTryAgainPressed()

    /** Handles click or touch on the biometric sensor icon for confirmation or retry. */
    fun onIconClick()

    /** Handles touch down on the UDFPS / sensor overlay for confirmation or retry. */
    fun onOverlayPressed()

    /** Handles touch up / cancel on the UDFPS / sensor overlay. */
    fun onOverlayReleased()

    /** Transitions the prompt visually back to the delayed/paused state and halts scanning. */
    fun pauseAuthentication()

    /** Transitions the prompt visually from delayed/paused state to active authentication. */
    fun resumeAuthentication()

    /** Overrides the initial start mode of the prompt. */
    fun setIsAuthenticationDelayed(isDelayed: Boolean)

    /** Called when the dialog window has finished animating in */
    fun onDialogAnimatedIn(startFingerprintNow: Boolean)
}

@SysUISingleton
class BiometricPromptAuthInteractorImpl
@Inject
constructor(
    @Application private val context: Context,
    private val promptRepository: PromptRepository,
    private val promptSelectorInteractor: PromptSelectorInteractor,
    private val accessibilityManager: AccessibilityManager,
    private val dismissInteractor: BiometricPromptDismissInteractor,
    @Background private val bgScope: CoroutineScope,
    private val composeMode: BiometricPromptComposeMode,
) : BiometricPromptAuthInteractor, PromptAuthenticationCallback {
    private val _message: MutableStateFlow<PromptMessage> = MutableStateFlow(PromptMessage.Empty)
    override val message: StateFlow<PromptMessage> = _message.asStateFlow()
    private val _isAuthenticating: MutableStateFlow<Boolean> = MutableStateFlow(false)
    override val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()
    private val _isAuthenticated: MutableStateFlow<PromptAuthState> =
        MutableStateFlow(PromptAuthState(false))
    override val isAuthenticated: StateFlow<PromptAuthState> = _isAuthenticated.asStateFlow()
    private val _fingerprintStartMode = MutableStateFlow(FingerprintStartMode.Pending)
    override val fingerprintStartMode: StateFlow<FingerprintStartMode> =
        _fingerprintStartMode.asStateFlow()
    private val _isOverlayTouched = MutableStateFlow(false)
    override val isOverlayTouched: StateFlow<Boolean> = _isOverlayTouched.asStateFlow()
    private val _canTryAgainNow = MutableStateFlow(false)
    override val canTryAgainNow: StateFlow<Boolean> = _canTryAgainNow.asStateFlow()
    private val _forceNotSmall = MutableStateFlow(false)
    override val isSmall: StateFlow<Boolean> =
        combine(
                promptSelectorInteractor.modalities,
                promptSelectorInteractor.isConfirmationRequired,
                _forceNotSmall,
            ) { modalities, isConfirmationRequired, forceNotSmall ->
                val canBeSmall = modalities.hasFace && !isConfirmationRequired
                canBeSmall && !forceNotSmall
            }
            .stateIn(
                scope = bgScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = false,
            )
    private val _isAuthenticationDelayedOverride = MutableStateFlow<Boolean?>(null)
    override val isAuthenticationDelayed: Flow<Boolean> =
        combine(
                promptSelectorInteractor.prompt.map { it?.isDelayedAuthEnabled ?: false },
                _isAuthenticationDelayedOverride,
            ) { isDelayedAuthEnabled, override ->
                override ?: isDelayedAuthEnabled
            }
            .distinctUntilChanged()
    private val authInteractionProperties =
        InteractionProperties.SoundControlProperties(
            playAudio = false,
            vibrationAttributes =
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK),
        )
    private val _hapticsToPlay: MutableStateFlow<HapticsToPlay> =
        MutableStateFlow(HapticsToPlay.None)
    override val hapticsToPlay: StateFlow<HapticsToPlay> = _hapticsToPlay.asStateFlow()
    private var hasFaceFailed: Boolean = false
    private var messageTimerJob: Job? = null

    private fun resetMessageTimer() {
        messageTimerJob?.cancel()
        messageTimerJob = null
    }

    private fun getMessageDelay(): Long =
        accessibilityManager
            .getRecommendedTimeoutMillis(
                BiometricPrompt.HIDE_DIALOG_DELAY,
                AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT,
            )
            .toLong()

    private fun getAuthenticationPurposeValue(): Int {
        if (!promptAuthPurpose()) {
            return BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN
        }
        return promptRepository.promptInfo.value?.authenticationPurpose
            ?: BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN
    }

    private val activeModalities: BiometricModalities
        get() = promptRepository.modalities.value

    private fun supportsRetry(failedModality: BiometricModality) =
        failedModality == BiometricModality.Face

    private fun vibrateOnSuccess() {
        _hapticsToPlay.value = HapticsToPlay.MSDL(MSDLToken.UNLOCK, authInteractionProperties)
    }

    private fun vibrateOnError() {
        _hapticsToPlay.value = HapticsToPlay.MSDL(MSDLToken.FAILURE, authInteractionProperties)
    }

    override fun clearHaptics() {
        _hapticsToPlay.update { HapticsToPlay.None }
    }

    override fun ensureFingerprintHasStarted(isDelayed: Boolean) {
        if (isDelayed && _fingerprintStartMode.value == FingerprintStartMode.Pending) {
            _fingerprintStartMode.value = FingerprintStartMode.Delayed
        } else if (!isDelayed && _fingerprintStartMode.value != FingerprintStartMode.Normal) {
            _fingerprintStartMode.value = FingerprintStartMode.Normal
            promptSelectorInteractor.onDialogAnimatedIn(
                startFingerprintNow = activeModalities.hasFingerprint
            )
        }
    }

    override fun onIconClick() {
        if (_isAuthenticated.value.needsUserConfirmation) {
            confirmAuthenticated()
        } else if (_canTryAgainNow.value) {
            onTryAgainPressed()
        }
    }

    override fun onOverlayPressed() {
        _isOverlayTouched.value = true
        ensureFingerprintHasStarted(isDelayed = false)
        if (_isAuthenticated.value.needsUserConfirmation) {
            confirmAuthenticated()
        } else if (_canTryAgainNow.value) {
            onTryAgainPressed()
        }
    }

    override fun onOverlayReleased() {
        _isOverlayTouched.value = false
    }

    override fun confirmAuthenticated() {
        val authState = _isAuthenticated.value
        if (authState.isNotAuthenticated) {
            Log.w(TAG, "Cannot confirm authenticated when not authenticated")
            return
        }
        _isAuthenticated.value = authState.asExplicitlyConfirmed()
        _message.value = PromptMessage.Empty
        vibrateOnSuccess()
        resetMessageTimer()
    }

    override fun onTryAgainPressed() {
        showAuthenticating(isRetry = true)
        promptSelectorInteractor.onTryAgainPressed()
    }

    private fun showAuthenticating(message: String = "", isRetry: Boolean = false) {
        if (_isAuthenticated.value.isAuthenticated) {
            Log.w(TAG, "Cannot show authenticating after authenticated")
            return
        }
        _isAuthenticating.value = true
        _isAuthenticated.value = PromptAuthState(false)
        _message.value = if (message.isBlank()) PromptMessage.Empty else PromptMessage.Help(message)
        hasFaceFailed = false
        if (isRetry) {
            _canTryAgainNow.value = false
        }
        resetMessageTimer()
    }

    private fun showHelp(message: String) {
        val alreadyAuthenticated = _isAuthenticated.value.isAuthenticated
        if (!alreadyAuthenticated) {
            _forceNotSmall.value = true
            ensureFingerprintHasStarted(isDelayed = false)
            _isAuthenticating.value = false
            _isAuthenticated.value = PromptAuthState(false)
        }
        _message.value =
            if (message.isNotBlank()) PromptMessage.Help(message) else PromptMessage.Empty
        resetMessageTimer()
    }

    private suspend fun showAuthenticated(
        modality: BiometricModality,
        dismissAfterDelay: Long,
        helpMessage: String = "",
    ) {
        if (_isAuthenticated.value.isAuthenticated) {
            // Treat second authentication with a different modality as confirmation for the first
            if (
                _isAuthenticated.value.needsUserConfirmation &&
                    modality != _isAuthenticated.value.authenticatedModality
            ) {
                confirmAuthenticated()
                return
            }
            Log.w(TAG, "Cannot show authenticated after authenticated")
            return
        }
        _isAuthenticating.value = false
        _canTryAgainNow.value = false
        resetMessageTimer()
        val confirmationRequired = promptSelectorInteractor.isConfirmationRequired.first()
        val needsUserConfirmation = (modality == BiometricModality.Face) && confirmationRequired
        _isAuthenticated.value =
            PromptAuthState(
                isAuthenticated = true,
                authenticatedModality = modality,
                needsUserConfirmation = needsUserConfirmation,
                delay = dismissAfterDelay,
            )
        _message.value = PromptMessage.Empty
        if (needsUserConfirmation) {
            if (helpMessage.isNotBlank()) {
                showHelp(helpMessage)
            }
        } else {
            vibrateOnSuccess()
        }
    }

    private fun showTemporaryError(
        message: String,
        messageAfterError: String = "",
        authenticateAfterError: Boolean = false,
        suppressIf: (currentMessage: PromptMessage, hasFaceFailed: Boolean) -> Boolean = { _, _ ->
            false
        },
        hapticFeedback: Boolean = true,
        failedModality: BiometricModality = BiometricModality.None,
        onTimeout: () -> Unit = {
            if (authenticateAfterError) {
                showAuthenticating(messageAfterError)
            } else {
                showHelp(messageAfterError)
            }
        },
    ) {
        if (_isAuthenticated.value.isAuthenticated) {
            if (_isAuthenticated.value.needsUserConfirmation && hapticFeedback) {
                vibrateOnError()
            }
            return
        }
        val suppress = suppressIf(_message.value, hasFaceFailed)
        if (failedModality == BiometricModality.Face) {
            hasFaceFailed = true
        }
        if (suppress) {
            return
        }
        _forceNotSmall.value = true
        _canTryAgainNow.value = supportsRetry(failedModality)
        _isAuthenticating.value = false
        _isAuthenticated.value = PromptAuthState(false)
        _message.value = PromptMessage.Error(message)
        if (hapticFeedback) {
            vibrateOnError()
        }
        resetMessageTimer()
        messageTimerJob =
            bgScope.launch("$TAG#messageTimer") {
                val delayMs = getMessageDelay()
                delay(delayMs)
                onTimeout()
            }
    }

    override fun onBiometricAuthenticated(modality: Int) {
        bgScope.launch("$TAG#onBiometricAuthenticated") {
            val authenticatedModality = modality.asBiometricModality()
            val msgId = getHelpForSuccessfulAuthentication(authenticatedModality, activeModalities)
            showAuthenticated(
                modality = authenticatedModality,
                dismissAfterDelay = DISMISS_DELAY_MS,
                helpMessage = if (msgId != null) context.getString(msgId) else "",
            )
        }
    }

    override fun onBiometricHelp(modality: Int, message: String?) {
        bgScope.launch("$TAG#onBiometricHelp") {
            val help = message ?: ""
            if (!ignoreUnsuccessfulEventsFrom(activeModalities, modality.asBiometricModality())) {
                showTemporaryError(
                    message = help,
                    messageAfterError =
                        activeModalities.asDefaultHelpMessage(
                            context,
                            getAuthenticationPurposeValue(),
                        ),
                    authenticateAfterError = activeModalities.hasFingerprint,
                    hapticFeedback = false,
                )
            }
        }
    }

    override fun onBiometricError(modality: Int, error: Int, vendorCode: Int) {
        bgScope.launch("$TAG#onBiometricError") {
            val errorModality = modality.asBiometricModality()
            val isCameraPrivacy = isCameraPrivacyEnabled(context, error)
            val isLockout =
                (error == BiometricConstants.BIOMETRIC_ERROR_LOCKOUT) ||
                    (error == BiometricConstants.BIOMETRIC_ERROR_LOCKOUT_PERMANENT)
            val isSoftError =
                (error == BiometricConstants.BIOMETRIC_PAUSED_REJECTED ||
                    error == BiometricConstants.BIOMETRIC_ERROR_TIMEOUT ||
                    error == BiometricConstants.BIOMETRIC_ERROR_RE_ENROLL ||
                    error == BiometricConstants.BIOMETRIC_ERROR_UNABLE_TO_PROCESS ||
                    isCameraPrivacy)
            val errorMessage =
                getErrorMessage(context, modality, error, vendorCode, activeModalities)
            if (isLockout) {
                promptSelectorInteractor.onSwitchToCredential()
            } else if (isSoftError) {
                ensureFingerprintHasStarted(isDelayed = true)
                showTemporaryError(
                    message = errorMessage,
                    messageAfterError =
                        activeModalities.asDefaultHelpMessage(
                            context,
                            getAuthenticationPurposeValue(),
                        ),
                    authenticateAfterError = activeModalities.hasFingerprint,
                    suppressIf = { currentMessage, faceFailed ->
                        activeModalities.hasFaceAndFingerprint &&
                            errorModality == BiometricModality.Face &&
                            (currentMessage.isError || faceFailed)
                    },
                    failedModality = errorModality,
                )
            } else {
                if (!ignoreUnsuccessfulEventsFrom(activeModalities, errorModality)) {
                    showTemporaryError(
                        message = errorMessage,
                        failedModality = errorModality,
                        onTimeout = { promptSelectorInteractor.onError() },
                    )
                }
            }
        }
    }

    override fun onPauseAuthentication() {
        setIsAuthenticationDelayed(true)
    }

    override fun onResumeAuthentication() {
        setIsAuthenticationDelayed(false)
    }

    override fun onSetIsAuthenticationDelayed(isDelayed: Boolean) {
        setIsAuthenticationDelayed(isDelayed)
    }

    private fun resetSessionState() {
        resetMessageTimer()
        hasFaceFailed = false
        _isOverlayTouched.value = false
        _isAuthenticating.value = false
        _isAuthenticated.value = PromptAuthState(false)
        _message.value = PromptMessage.Empty
        _canTryAgainNow.value = false
        _fingerprintStartMode.value = FingerprintStartMode.Pending
        _isAuthenticationDelayedOverride.value = null
        _forceNotSmall.value = false
        _hapticsToPlay.value = HapticsToPlay.None
    }

    init {
        if (composeMode.isSupportedOnDevice) {
            promptRepository.setAuthenticationCallback(this)
            bgScope.launch("$TAG#sessionLifecycle") {
                promptSelectorInteractor.prompt.collectLatest { promptRequest ->
                    resetSessionState()
                    if (
                        promptRequest == null ||
                            !composeMode.isSessionSupported(promptRepository.promptInfo.value)
                    ) {
                        return@collectLatest
                    }
                    showAuthenticating(
                        activeModalities.asDefaultHelpMessage(
                            context,
                            getAuthenticationPurposeValue(),
                        )
                    )
                    coroutineScope {
                        launch("$TAG#currentViewPauseResume") {
                            var previousView: BiometricPromptView? = null
                            promptSelectorInteractor.currentView.collect { view ->
                                if (previousView != null) {
                                    if (view == BiometricPromptView.BIOMETRIC) {
                                        resumeAuthentication()
                                    } else {
                                        pauseAuthentication()
                                    }
                                } else if (view != BiometricPromptView.BIOMETRIC) {
                                    pauseAuthentication()
                                }
                                previousView = view
                            }
                        }
                        launch("$TAG#isAuthenticatedDelay") {
                            _isAuthenticated.collectLatest { authState ->
                                if (authState.isAuthenticatedAndConfirmed) {
                                    delay(authState.delay.milliseconds)
                                    if (authState.isAuthenticatedAndExplicitlyConfirmed) {
                                        promptSelectorInteractor.onBiometricConfirmed()
                                    } else {
                                        promptSelectorInteractor.onBiometricAuthenticated()
                                    }
                                }
                            }
                        }
                        launch("$TAG#dismissalEvents") {
                            dismissInteractor.dismissalEvents.collect { trigger ->
                                Log.d(TAG, "Dismissing prompt due to external trigger: $trigger")
                                promptSelectorInteractor.onUserCanceled()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun pauseAuthentication() {
        _isAuthenticating.value = false
        _isAuthenticationDelayedOverride.value = true
        _forceNotSmall.value = true
    }

    override fun resumeAuthentication() {
        _isAuthenticating.value = true
        _isAuthenticationDelayedOverride.value = false
    }

    override fun setIsAuthenticationDelayed(isDelayed: Boolean) {
        _isAuthenticationDelayedOverride.value = isDelayed
    }

    override fun onDialogAnimatedIn(startFingerprintNow: Boolean) {
        if (startFingerprintNow) {
            ensureFingerprintHasStarted(isDelayed = false)
            if (_message.value is PromptMessage.Empty) {
                showAuthenticating(
                    activeModalities.asDefaultHelpMessage(context, getAuthenticationPurposeValue())
                )
            }
        } else {
            ensureFingerprintHasStarted(isDelayed = true)
            showAuthenticating()
            promptSelectorInteractor.onDialogAnimatedIn(startFingerprintNow = false)
        }
    }

    companion object {
        private const val TAG = "BiometricPromptAuthInteractor"
    }
}

private fun getNotRecognizedString(
    context: Context,
    modality: BiometricModality,
    modalities: BiometricModalities,
): String {
    val messageRes =
        if (modalities.hasFaceAndFingerprint) {
            if (modality == BiometricModality.Face) {
                R.string.fingerprint_dialog_use_fingerprint_instead
            } else {
                com.android.internal.R.string.fingerprint_error_not_match
            }
        } else {
            com.android.internal.R.string.biometric_not_recognized
        }
    return context.getString(messageRes)
}

private fun isCameraPrivacyEnabled(context: Context, error: Int): Boolean {
    if (error != BiometricConstants.BIOMETRIC_ERROR_HW_UNAVAILABLE) {
        return false
    }
    val sensorPrivacyManager = context.getSystemService(SensorPrivacyManager::class.java)
    return sensorPrivacyManager?.isSensorPrivacyEnabled(
        SensorPrivacyManager.TOGGLE_TYPE_SOFTWARE,
        SensorPrivacyManager.Sensors.CAMERA,
    ) == true
}

private fun getErrorMessage(
    context: Context,
    modality: Int,
    error: Int,
    vendorCode: Int,
    activeModalities: BiometricModalities,
): String {
    if (isCameraPrivacyEnabled(context, error)) {
        return context.getString(com.android.internal.R.string.face_sensor_privacy_enabled)
    }
    val isHelpError =
        error == BiometricConstants.BIOMETRIC_PAUSED_REJECTED ||
            error == BiometricConstants.BIOMETRIC_ERROR_TIMEOUT ||
            error == BiometricConstants.BIOMETRIC_ERROR_UNABLE_TO_PROCESS
    if (isHelpError) {
        return getNotRecognizedString(context, modality.asBiometricModality(), activeModalities)
    }
    val managerErrorString =
        when (modality) {
            BiometricAuthenticator.TYPE_FACE ->
                FaceManager.getErrorString(context, error, vendorCode)
            BiometricAuthenticator.TYPE_FINGERPRINT ->
                FingerprintManager.getErrorString(context, error, vendorCode)
            else -> null
        }
    return if (!managerErrorString.isNullOrBlank()) {
        managerErrorString
    } else {
        getNotRecognizedString(context, modality.asBiometricModality(), activeModalities)
    }
}

private fun BiometricModalities.asDefaultHelpMessage(
    context: Context,
    authenticationPurpose: Int,
): String =
    when {
        hasFingerprint -> {
            when (authenticationPurpose) {
                BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT ->
                    context.getString(R.string.fingerprint_dialog_touch_sensor_payment)
                BiometricManager.AUTHENTICATION_PURPOSE_LOGIN ->
                    context.getString(R.string.fingerprint_dialog_touch_sensor_login)
                else -> context.getString(R.string.fingerprint_dialog_touch_sensor)
            }
        }
        else -> ""
    }

private fun getHelpForSuccessfulAuthentication(
    authenticatedModality: BiometricModality,
    modalities: BiometricModalities,
): Int? {
    if (authenticatedModality != BiometricModality.Face) {
        return null
    }
    if (modalities.hasUdfps) {
        return R.string.biometric_dialog_tap_confirm_with_face_alt_1
    }
    if (modalities.hasSfps) {
        return R.string.biometric_dialog_tap_confirm_with_face_sfps
    }
    return null
}

private fun ignoreUnsuccessfulEventsFrom(
    modalities: BiometricModalities,
    modality: BiometricModality,
    isLockoutError: Boolean = false,
): Boolean =
    when {
        modalities.hasFaceAndFingerprint ->
            (modality == BiometricModality.Face) && !(modalities.isFaceStrong && isLockoutError)
        else -> false
    }

private const val DISMISS_DELAY_MS = 500L
