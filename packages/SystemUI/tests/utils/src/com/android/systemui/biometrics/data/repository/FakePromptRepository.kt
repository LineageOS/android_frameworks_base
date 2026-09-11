package com.android.systemui.biometrics.data.repository

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPromptStyleSpec
import android.hardware.biometrics.Flags.promptAuthPurpose
import android.hardware.biometrics.PromptInfo
import android.os.IBinder
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.FallbackOptionModel
import com.android.systemui.biometrics.shared.model.PromptKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Fake implementation of [PromptRepository] for tests. */
class FakePromptRepository : PromptRepository {

    private val _isShowing = MutableStateFlow(false)
    override val isShowing = _isShowing.asStateFlow()

    private val _promptInfo = MutableStateFlow<PromptInfo?>(null)
    override val promptInfo = _promptInfo.asStateFlow()

    private val _modalities = MutableStateFlow(BiometricModalities())
    override val modalities = _modalities.asStateFlow()

    private val _userId = MutableStateFlow<Int?>(null)
    override val userId = _userId.asStateFlow()

    private val _requestId = MutableStateFlow<Long?>(null)
    override val requestId = _requestId.asStateFlow()

    private var _challenge = MutableStateFlow<Long?>(null)
    override val challenge = _challenge.asStateFlow()

    private val _promptKind = MutableStateFlow<PromptKind>(PromptKind.None)
    override val promptKind = _promptKind.asStateFlow()

    private val _isConfirmationRequired = MutableStateFlow(false)
    override val isConfirmationRequired = _isConfirmationRequired.asStateFlow()

    private val _opPackageName: MutableStateFlow<String?> = MutableStateFlow(null)
    override val opPackageName = _opPackageName.asStateFlow()

    private val _fallbackOptions: MutableStateFlow<List<FallbackOptionModel>> =
        MutableStateFlow(emptyList())
    override val fallbackOptions = _fallbackOptions.asStateFlow()

    private val _authenticationPurpose =
        MutableStateFlow(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)
    override val authenticationPurpose: StateFlow<Int> = _authenticationPurpose.asStateFlow()

    override fun setPrompt(
        promptInfo: PromptInfo,
        userId: Int,
        modalities: BiometricModalities,
        requestId: Long,
        gatekeeperChallenge: Long?,
        kind: PromptKind,
        opPackageName: String,
    ) =
        setPrompt(
            promptInfo,
            userId,
            modalities,
            requestId,
            gatekeeperChallenge,
            kind,
            forceConfirmation = false,
            opPackageName = opPackageName,
        )

    fun setPrompt(
        promptInfo: PromptInfo,
        userId: Int,
        modalities: BiometricModalities,
        requestId: Long,
        gatekeeperChallenge: Long?,
        kind: PromptKind,
        forceConfirmation: Boolean = false,
        opPackageName: String? = null,
    ) {
        _promptInfo.value = promptInfo
        _userId.value = userId
        _modalities.value = modalities
        _requestId.value = requestId
        _challenge.value = gatekeeperChallenge
        _promptKind.value = kind
        _isConfirmationRequired.value = promptInfo.isConfirmationRequested || forceConfirmation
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
            _isConfirmationRequired.value = false
            _authenticationPurpose.value = BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN
        }
    }

    fun setIsShowing(showing: Boolean) {
        _isShowing.value = showing
    }

    fun setFallbackOptions(options: List<FallbackOptionModel>) {
        _fallbackOptions.value = options
    }

    override suspend fun sendDialogDismissed(reason: Int, credentialAttestation: ByteArray?) {}

    override suspend fun sendTryAgainPressed() {}

    override suspend fun sendDeviceCredentialPressed() {}

    override suspend fun sendSystemEvent(event: Int) {}

    override suspend fun sendDialogAnimatedIn(startFingerprintNow: Boolean) {}

    override suspend fun sendStartFingerprintNow() {}

    override suspend fun sendPauseAuthentication() {}

    override suspend fun sendResumeAuthentication() {}

    override suspend fun sendStyleUpdated(spec: BiometricPromptStyleSpec) {}

    override suspend fun sendHostTokenAvailable(
        hostDisplayId: Int,
        hostToken: IBinder,
        maxWidth: Int,
        maxHeight: Int,
    ) {}
}
