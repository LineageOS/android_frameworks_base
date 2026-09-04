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

package com.android.systemui.biometrics.data.repository

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPromptStyleSpec
import android.hardware.biometrics.Flags.promptAuthPurpose
import android.hardware.biometrics.IBiometricService
import android.hardware.biometrics.IBiometricSysuiCallback
import android.hardware.biometrics.IBiometricSysuiEvents
import android.hardware.biometrics.PromptInfo
import android.os.Handler
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import android.view.SurfaceControlViewHost.SurfacePackage
import com.android.systemui.CoreStartable
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.FallbackOptionModel
import com.android.systemui.biometrics.shared.model.IconType
import com.android.systemui.biometrics.shared.model.PromptKind
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * A repository for the global state of BiometricPrompt.
 *
 * There is never more than one instance of the prompt at any given time.
 */
interface PromptRepository {

    /** If the prompt is showing. */
    val isShowing: Flow<Boolean>

    /** The app-specific details to show in the prompt. */
    val promptInfo: StateFlow<PromptInfo?>

    /** The available modalities in the prompt */
    val modalities: StateFlow<BiometricModalities>

    /** The user that the prompt is for. */
    val userId: StateFlow<Int?>

    /** The request that the prompt is for. */
    val requestId: StateFlow<Long?>

    /** The gatekeeper challenge, if one is associated with this prompt. */
    val challenge: StateFlow<Long?>

    /** The kind of prompt to use (biometric, pin, pattern, etc.). */
    val promptKind: StateFlow<PromptKind>

    /** The package name that the prompt is called from. */
    val opPackageName: StateFlow<String?>

    /** The fallback options set by prompt caller. */
    val fallbackOptions: Flow<List<FallbackOptionModel>>

    /** The authentication purpose for the prompt. */
    val authenticationPurpose: StateFlow<Int>

    /**
     * If explicit confirmation is required.
     *
     * Note: overlaps/conflicts with [PromptInfo.isConfirmationRequested], which needs clean up.
     */
    val isConfirmationRequired: Flow<Boolean>

    /** Update the prompt configuration, which should be set before [isShowing]. */
    fun setPrompt(
        promptInfo: PromptInfo,
        userId: Int,
        modalities: BiometricModalities,
        requestId: Long,
        gatekeeperChallenge: Long?,
        kind: PromptKind,
        opPackageName: String,
    )

    /** Unset the prompt info. */
    fun unsetPrompt(requestId: Long)

    /** Notify BiometricService that the prompt dialog has been dismissed. */
    suspend fun sendDialogDismissed(reason: Int, credentialAttestation: ByteArray? = null)

    /** Notify BiometricService that the user has pressed "try again". */
    suspend fun sendTryAgainPressed()

    /** Notify BiometricService that the user has pressed "use device credential". */
    suspend fun sendDeviceCredentialPressed()

    /** Notify BiometricService of a system event (e.g. early cancel). */
    suspend fun sendSystemEvent(event: Int)

    /** Notify BiometricService that the dialog has finished animating in. */
    suspend fun sendDialogAnimatedIn(startFingerprintNow: Boolean)

    /** Notify BiometricService that fingerprint auth should start now. */
    suspend fun sendStartFingerprintNow()

    /** Notify BiometricService to pause authentication. */
    suspend fun sendPauseAuthentication()

    /** Notify BiometricService to resume authentication. */
    suspend fun sendResumeAuthentication()

    /** Notify BiometricService of an updated prompt style spec. */
    suspend fun sendStyleUpdated(spec: BiometricPromptStyleSpec)

    /** Notify BiometricService that the biometric prompt host token is available. */
    suspend fun sendHostTokenAvailable(
        hostDisplayId: Int,
        hostToken: IBinder,
        maxWidth: Int,
        maxHeight: Int,
    )
}

@SysUISingleton
class PromptRepositoryImpl
@Inject
constructor(
    private val faceSettings: FaceSettingsRepository,
    private val authController: AuthController,
    private val biometricServiceProvider: Provider<IBiometricService?>,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Main private val mainHandler: Handler,
) : PromptRepository, CoreStartable {

    override val isShowing: Flow<Boolean> = conflatedCallbackFlow {
        val callback =
            object : AuthController.Callback {
                override fun onBiometricPromptShown() =
                    trySendWithFailureLogging(true, TAG, "set isShowing")

                override fun onBiometricPromptDismissed() =
                    trySendWithFailureLogging(false, TAG, "unset isShowing")
            }
        authController.addCallback(callback)
        trySendWithFailureLogging(authController.isShowing, TAG, "update isShowing")
        awaitClose { authController.removeCallback(callback) }
    }

    private val _promptInfo: MutableStateFlow<PromptInfo?> = MutableStateFlow(null)
    override val promptInfo = _promptInfo.asStateFlow()

    private val _modalities: MutableStateFlow<BiometricModalities> =
        MutableStateFlow(BiometricModalities())
    override val modalities = _modalities.asStateFlow()

    private val _challenge: MutableStateFlow<Long?> = MutableStateFlow(null)
    override val challenge: StateFlow<Long?> = _challenge.asStateFlow()

    private val _userId: MutableStateFlow<Int?> = MutableStateFlow(null)
    override val userId = _userId.asStateFlow()

    private val _requestId: MutableStateFlow<Long?> = MutableStateFlow(null)
    override val requestId = _requestId.asStateFlow()

    private val _promptKind: MutableStateFlow<PromptKind> = MutableStateFlow(PromptKind.None)
    override val promptKind = _promptKind.asStateFlow()

    private val _opPackageName: MutableStateFlow<String?> = MutableStateFlow(null)
    override val opPackageName = _opPackageName.asStateFlow()

    private val _authenticationPurpose: MutableStateFlow<Int> =
        MutableStateFlow(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)
    override val authenticationPurpose: StateFlow<Int> = _authenticationPurpose.asStateFlow()

    override val fallbackOptions: Flow<List<FallbackOptionModel>> = promptInfo.map { info ->
        info?.fallbackOptions?.map { fallbackOption ->
            FallbackOptionModel(
                fallbackOption.text,
                IconType.entries.first { it.ordinal == fallbackOption.iconType },
            )
        } ?: emptyList()
    }

    private val _faceSettings =
        _userId.map { id -> faceSettings.forUser(id) }.distinctUntilChanged()
    private val _faceSettingAlwaysRequireConfirmation =
        _faceSettings.flatMapLatest { it.alwaysRequireConfirmationInApps }.distinctUntilChanged()

    private val _isConfirmationRequired = _promptInfo.map { it?.isConfirmationRequested ?: false }
    override val isConfirmationRequired =
        combine(_isConfirmationRequired, _faceSettingAlwaysRequireConfirmation) {
                appRequiresConfirmation,
                forceRequireConfirmation ->
                forceRequireConfirmation || appRequiresConfirmation
            }
            .distinctUntilChanged()

    override fun setPrompt(
        promptInfo: PromptInfo,
        userId: Int,
        modalities: BiometricModalities,
        requestId: Long,
        gatekeeperChallenge: Long?,
        kind: PromptKind,
        opPackageName: String,
    ) {
        _promptKind.value = kind
        _userId.value = userId
        _modalities.value = modalities
        _requestId.value = requestId
        _challenge.value = gatekeeperChallenge
        _promptInfo.value = promptInfo
        _opPackageName.value = opPackageName
        _authenticationPurpose.value =
            if (promptAuthPurpose()) {
                promptInfo.authenticationPurpose
            } else {
                BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN
            }
    }

    override fun unsetPrompt(requestId: Long) {
        if (requestId == _requestId.value) {
            _promptInfo.value = null
            _userId.value = null
            _modalities.value = BiometricModalities()
            _requestId.value = null
            _challenge.value = null
            _promptKind.value = PromptKind.None
            _opPackageName.value = null
            _authenticationPurpose.value = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN
            biometricServiceCallback = null
        } else {
            Log.w(TAG, "Ignoring unsetPrompt - requestId mismatch")
        }
    }

    // @Volatile ensures memory visibility between main thread writes and background dispatcher IPC
    // reads
    @Volatile private var biometricServiceCallback: IBiometricSysuiCallback? = null

    override suspend fun sendDialogDismissed(reason: Int, credentialAttestation: ByteArray?) {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onDialogDismissed(reason, credentialAttestation)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendDialogDismissed", e)
            }
        }
    }

    override suspend fun sendTryAgainPressed() {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onTryAgainPressed()
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendTryAgainPressed", e)
            }
        }
    }

    override suspend fun sendDeviceCredentialPressed() {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onDeviceCredentialPressed()
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendDeviceCredentialPressed", e)
            }
        }
    }

    override suspend fun sendSystemEvent(event: Int) {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onSystemEvent(event)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendSystemEvent", e)
            }
        }
    }

    override suspend fun sendDialogAnimatedIn(startFingerprintNow: Boolean) {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onDialogAnimatedIn(startFingerprintNow)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendDialogAnimatedIn", e)
            }
        }
    }

    override suspend fun sendStartFingerprintNow() {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onStartFingerprintNow()
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendStartFingerprintNow", e)
            }
        }
    }

    override suspend fun sendPauseAuthentication() {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onPauseAuthentication()
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendPauseAuthentication", e)
            }
        }
    }

    override suspend fun sendResumeAuthentication() {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onResumeAuthentication()
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendResumeAuthentication", e)
            }
        }
    }

    override suspend fun sendStyleUpdated(spec: BiometricPromptStyleSpec) {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onStyleUpdated(spec)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendStyleUpdated", e)
            }
        }
    }

    override suspend fun sendHostTokenAvailable(
        hostDisplayId: Int,
        hostToken: IBinder,
        maxWidth: Int,
        maxHeight: Int,
    ) {
        withContext(backgroundDispatcher) {
            try {
                biometricServiceCallback?.onHostTokenAvailable(
                    hostDisplayId,
                    hostToken,
                    maxWidth,
                    maxHeight,
                )
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to sendHostTokenAvailable", e)
            }
        }
    }

    private val sysUiEventsStub =
        object : IBiometricSysuiEvents.Stub() {
            override fun showAuthenticationDialog(
                promptInfo: PromptInfo,
                callback: IBiometricSysuiCallback,
                sensorIds: IntArray,
                credentialAllowed: Boolean,
                requireConfirmation: Boolean,
                userId: Int,
                operationId: Long,
                opPackageName: String,
                requestId: Long,
            ) {
                mainHandler.post {
                    biometricServiceCallback = callback
                    authController.showAuthenticationDialog(
                        promptInfo,
                        callback,
                        sensorIds,
                        credentialAllowed,
                        requireConfirmation,
                        userId,
                        operationId,
                        opPackageName,
                        requestId,
                    )
                }
            }

            override fun onBiometricAuthenticated(modality: Int) {
                mainHandler.post { authController.onBiometricAuthenticated(modality) }
            }

            override fun onBiometricHelp(modality: Int, message: String?) {
                mainHandler.post { authController.onBiometricHelp(modality, message) }
            }

            override fun onBiometricError(modality: Int, error: Int, vendorCode: Int) {
                mainHandler.post { authController.onBiometricError(modality, error, vendorCode) }
            }

            override fun hideAuthenticationDialog(requestId: Long) {
                mainHandler.post { authController.hideAuthenticationDialog(requestId) }
            }

            override fun onSurfacePackageAvailable(
                requestId: Long,
                surfacePackage: SurfacePackage?,
                width: Int,
                height: Int,
            ) {
                mainHandler.post {
                    authController.onSurfacePackageAvailable(
                        requestId,
                        surfacePackage,
                        width,
                        height,
                    )
                }
            }

            override fun resumeAuthentication(sessionId: Long) {
                mainHandler.post { authController.resumeAuthentication(sessionId) }
            }

            override fun pauseAuthentication(sessionId: Long) {
                mainHandler.post { authController.pauseAuthentication(sessionId) }
            }

            override fun setIsAuthenticationDelayed(sessionId: Long, isDelayed: Boolean) {
                mainHandler.post { authController.setIsAuthenticationDelayed(sessionId, isDelayed) }
            }

            override fun onNextTranslationOffsetUpdated(requestId: Long, offset: Int) {
                mainHandler.post {
                    authController.onNextTranslationOffsetUpdated(requestId, offset)
                }
            }
        }

    override fun start() {
        try {
            val biometricService = biometricServiceProvider.get()
            if (biometricService != null) {
                biometricService.registerSysuiEvents(sysUiEventsStub)
                Log.d(
                    TAG,
                    "Successfully registered SysUI events with BiometricService from PromptRepository",
                )
            } else {
                Log.w(TAG, "IBiometricService was null during start()")
            }
        } catch (e: RemoteException) {
            Log.e(TAG, "Failed to register SysUI with BiometricService from PromptRepository", e)
        }
    }

    companion object {
        private const val TAG = "PromptRepositoryImpl"
    }
}
