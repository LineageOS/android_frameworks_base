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

import android.hardware.biometrics.BiometricAuthenticator.TYPE_FACE
import android.hardware.biometrics.BiometricAuthenticator.TYPE_FINGERPRINT
import android.hardware.biometrics.BiometricConstants.BIOMETRIC_ERROR_HW_UNAVAILABLE
import android.hardware.biometrics.BiometricConstants.BIOMETRIC_ERROR_LOCKOUT_PERMANENT
import android.hardware.biometrics.BiometricConstants.BIOMETRIC_ERROR_TIMEOUT
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.Flags.FLAG_COMPOSE_BP
import android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API
import android.hardware.biometrics.PromptInfo
import android.os.VibrationAttributes
import android.platform.test.annotations.EnableFlags
import android.view.accessibility.accessibilityManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.promptRepository
import com.android.systemui.biometrics.faceSensorPropertiesInternal
import com.android.systemui.biometrics.fingerprintSensorPropertiesInternal
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.BiometricModality
import com.android.systemui.biometrics.shared.model.PromptKind
import com.android.systemui.biometrics.shared.model.toFaceSensorInfo
import com.android.systemui.biometrics.shared.model.toFingerprintSensorInfo
import com.android.systemui.biometrics.ui.viewmodel.PromptAuthState
import com.android.systemui.biometrics.ui.viewmodel.PromptMessage
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.InteractionProperties
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

private const val USER_ID = 5
private const val REQUEST_ID = 55L
private const val CHALLENGE = 999L
private const val OP_PACKAGE_NAME = "com.android.test"

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_COMPOSE_BP)
class BiometricPromptAuthInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val promptRepository = kosmos.promptRepository
    private val promptSelectorInteractor = kosmos.promptSelectorInteractor
    private val underTest = kosmos.biometricPromptAuthInteractor
    private val fingerprintSensor =
        fingerprintSensorPropertiesInternal().first().toFingerprintSensorInfo()
    private val faceSensor = faceSensorPropertiesInternal().first().toFaceSensorInfo()
    private val fpModalities = BiometricModalities(fingerprintSensorInfo = fingerprintSensor)
    private val faceModalities = BiometricModalities(faceSensorInfo = faceSensor)
    private val coexModalities =
        BiometricModalities(fingerprintSensorInfo = fingerprintSensor, faceSensorInfo = faceSensor)

    @Before
    fun setup() {
        whenever(kosmos.accessibilityManager.getRecommendedTimeoutMillis(any(), any()))
            .thenReturn(2000)
    }

    private fun basicPromptInfo(
        isConfirmationRequested: Boolean = false,
        isDeviceCredentialAllowed: Boolean = true,
    ) =
        PromptInfo().apply {
            title = "Title"
            subtitle = "Subtitle"
            description = "Description"
            this.isConfirmationRequested = isConfirmationRequested
            this.isDeviceCredentialAllowed = isDeviceCredentialAllowed
            authenticators =
                Authenticators.BIOMETRIC_STRONG or
                    (if (isDeviceCredentialAllowed) Authenticators.DEVICE_CREDENTIAL else 0)
        }

    private fun setPrompt(
        info: PromptInfo = basicPromptInfo(),
        modalities: BiometricModalities = fpModalities,
        requestId: Long = REQUEST_ID,
    ) {
        promptRepository.setPrompt(
            promptInfo = info,
            userId = USER_ID,
            modalities = modalities,
            requestId = requestId,
            gatekeeperChallenge = CHALLENGE,
            kind = PromptKind.Biometric(modalities),
            forceConfirmation = false,
            opPackageName = OP_PACKAGE_NAME,
        )
    }

    @Test
    fun initialState_notAuthenticating_notAuthenticated_noMessage() = testScope.runTest {
        val isAuthenticated by collectLastValue(underTest.isAuthenticated)
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val message by collectLastValue(underTest.message)
        val canTryAgainNow by collectLastValue(underTest.canTryAgainNow)
        assertThat(isAuthenticated).isEqualTo(PromptAuthState(false))
        assertThat(isAuthenticating).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Empty)
        assertThat(canTryAgainNow).isFalse()
    }

    @Test
    fun promptShown_startsAuthenticating() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val message by collectLastValue(underTest.message)
        setPrompt()
        runCurrent()
        assertThat(isAuthenticating).isTrue()
        assertThat(message).isInstanceOf(PromptMessage.Help::class.java)
    }

    @Test
    @EnableFlags(FLAG_EMBEDDED_BP_API)
    fun embeddedPromptShown_doesNotStartAuthenticating() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val message by collectLastValue(underTest.message)
        val embeddedInfo = basicPromptInfo().apply { setIsEmbeddedPrompt(true) }
        setPrompt(info = embeddedInfo)
        runCurrent()
        assertThat(isAuthenticating).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Empty)
    }

    @Test
    fun authenticated_withoutConfirmation_setsAuthenticatedTrue_andDismissesAfterDelay() =
        testScope.runTest {
            val isAuthenticated by collectLastValue(underTest.isAuthenticated)
            val isAuthenticating by collectLastValue(underTest.isAuthenticating)
            setPrompt(basicPromptInfo(isConfirmationRequested = false), modalities = fpModalities)
            runCurrent()
            underTest.onBiometricAuthenticated(TYPE_FINGERPRINT)
            runCurrent()
            assertThat(isAuthenticated?.isAuthenticated).isTrue()
            assertThat(isAuthenticated?.authenticatedModality)
                .isEqualTo(BiometricModality.Fingerprint)
            assertThat(isAuthenticated?.needsUserConfirmation).isFalse()
            assertThat(isAuthenticated?.isAuthenticatedAndConfirmed).isTrue()
            assertThat(isAuthenticating).isFalse()
            assertThat(promptRepository.lastDismissedReason).isNull()
            advanceTimeBy(600)
            runCurrent()
            assertThat(promptRepository.lastDismissedReason)
                .isEqualTo(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRM_NOT_REQUIRED)
        }

    @Test
    fun authenticated_withConfirmation_setsPendingConfirmation_untilConfirmed_andDismisses() =
        testScope.runTest {
            val isAuthenticated by collectLastValue(underTest.isAuthenticated)
            val isAuthenticating by collectLastValue(underTest.isAuthenticating)
            setPrompt(basicPromptInfo(isConfirmationRequested = true), modalities = faceModalities)
            runCurrent()
            underTest.onBiometricAuthenticated(TYPE_FACE)
            runCurrent()
            assertThat(isAuthenticated?.isAuthenticated).isTrue()
            assertThat(isAuthenticated?.authenticatedModality).isEqualTo(BiometricModality.Face)
            assertThat(isAuthenticated?.needsUserConfirmation).isTrue()
            assertThat(isAuthenticated?.isAuthenticatedAndConfirmed).isFalse()
            assertThat(isAuthenticating).isFalse()
            underTest.confirmAuthenticated()
            runCurrent()
            assertThat(isAuthenticated?.needsUserConfirmation).isFalse()
            assertThat(isAuthenticated?.isAuthenticatedAndExplicitlyConfirmed).isTrue()
            assertThat(promptRepository.lastDismissedReason).isNull()
            advanceTimeBy(600)
            runCurrent()
            assertThat(promptRepository.lastDismissedReason)
                .isEqualTo(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRMED)
        }

    @Test
    fun coex_faceAuthenticatedRequiringConfirmation_fingerprintAuthConfirms() = testScope.runTest {
        val isAuthenticated by collectLastValue(underTest.isAuthenticated)
        setPrompt(basicPromptInfo(isConfirmationRequested = true), modalities = coexModalities)
        runCurrent()
        // 1. Face authenticates -> needs user confirmation
        underTest.onBiometricAuthenticated(TYPE_FACE)
        runCurrent()
        assertThat(isAuthenticated?.needsUserConfirmation).isTrue()
        // 2. Fingerprint authenticates -> acts as explicit confirmation for face
        underTest.onBiometricAuthenticated(TYPE_FINGERPRINT)
        runCurrent()
        assertThat(isAuthenticated?.needsUserConfirmation).isFalse()
        assertThat(isAuthenticated?.isAuthenticatedAndExplicitlyConfirmed).isTrue()
        advanceTimeBy(600)
        runCurrent()
        assertThat(promptRepository.lastDismissedReason)
            .isEqualTo(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRMED)
    }

    @Test
    fun onIconClick_whenPendingConfirmation_confirmsAuthentication() = testScope.runTest {
        val isAuthenticated by collectLastValue(underTest.isAuthenticated)
        setPrompt(basicPromptInfo(isConfirmationRequested = true), modalities = faceModalities)
        runCurrent()
        underTest.onBiometricAuthenticated(TYPE_FACE)
        runCurrent()
        assertThat(isAuthenticated?.needsUserConfirmation).isTrue()
        underTest.onIconClick()
        runCurrent()
        assertThat(isAuthenticated?.needsUserConfirmation).isFalse()
        assertThat(isAuthenticated?.isAuthenticatedAndExplicitlyConfirmed).isTrue()
        advanceTimeBy(600)
        runCurrent()
        assertThat(promptRepository.lastDismissedReason)
            .isEqualTo(BiometricPrompt.DISMISSED_REASON_BIOMETRIC_CONFIRMED)
    }

    @Test
    fun onIconClick_whenCanTryAgain_retriesAuthentication() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val canTryAgainNow by collectLastValue(underTest.canTryAgainNow)
        setPrompt(modalities = faceModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FACE, BIOMETRIC_ERROR_TIMEOUT, 0)
        runCurrent()
        assertThat(canTryAgainNow).isTrue()
        assertThat(isAuthenticating).isFalse()
        underTest.onIconClick()
        runCurrent()
        assertThat(isAuthenticating).isTrue()
        assertThat(canTryAgainNow).isFalse()
    }

    @Test
    fun onOverlayPressed_andReleased_updatesOverlayTouched() = testScope.runTest {
        val isOverlayTouched by collectLastValue(underTest.isOverlayTouched)
        setPrompt(modalities = fpModalities)
        runCurrent()
        assertThat(isOverlayTouched).isFalse()
        underTest.onOverlayPressed()
        runCurrent()
        assertThat(isOverlayTouched).isTrue()
        underTest.onOverlayReleased()
        runCurrent()
        assertThat(isOverlayTouched).isFalse()
    }

    @Test
    fun helpMessage_emitsMessage_andClearsAfterDelay() = testScope.runTest {
        val message by collectLastValue(underTest.message)
        setPrompt(modalities = faceModalities)
        runCurrent()
        underTest.onBiometricHelp(TYPE_FACE, "Poor lighting")
        runCurrent()
        assertThat(message).isInstanceOf(PromptMessage.Error::class.java)
        assertThat((message as PromptMessage.Error).errorMessage).isEqualTo("Poor lighting")
        advanceTimeBy(2500)
        runCurrent()
        assertThat(message).isEqualTo(PromptMessage.Empty)
    }

    @Test
    fun coex_faceError_showsHelpfulError_andSuppressesSubsequentErrors() = testScope.runTest {
        val message by collectLastValue(underTest.message)
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        setPrompt(modalities = coexModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FACE, BIOMETRIC_ERROR_TIMEOUT, 0)
        runCurrent()
        // 1st face error in coex shows fallback message while fingerprint is still active
        assertThat(message).isInstanceOf(PromptMessage.Error::class.java)
        assertThat((message as PromptMessage.Error).errorMessage).contains("fingerprint")
        assertThat(isAuthenticating).isFalse()
        // 2nd face error while 1st error is active is suppressed
        val firstErrorMessage = message
        underTest.onBiometricError(TYPE_FACE, BIOMETRIC_ERROR_TIMEOUT, 0)
        runCurrent()
        assertThat(message).isEqualTo(firstErrorMessage)
        // After timeout, authentication resumes for fingerprint
        advanceTimeBy(2500)
        runCurrent()
        assertThat(isAuthenticating).isTrue()
        assertThat(message).isInstanceOf(PromptMessage.Help::class.java)
    }

    @Test
    fun standalone_error_stopsAuthenticating() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        setPrompt(modalities = fpModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FINGERPRINT, BIOMETRIC_ERROR_HW_UNAVAILABLE, 0)
        runCurrent()
        assertThat(isAuthenticating).isFalse()
    }

    @Test
    fun fatalError_triggersOnErrorDismissal_afterAccessibilityTimeout() = testScope.runTest {
        setPrompt(modalities = fpModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FINGERPRINT, BIOMETRIC_ERROR_HW_UNAVAILABLE, 0)
        runCurrent()
        assertThat(promptRepository.lastDismissedReason).isNull()
        advanceTimeBy(2500)
        runCurrent()
        assertThat(promptRepository.lastDismissedReason)
            .isEqualTo(BiometricPrompt.DISMISSED_REASON_ERROR)
    }

    @Test
    fun lockout_triggersSwitchToCredential_whenCredentialAllowed() = testScope.runTest {
        val currentView by collectLastValue(promptSelectorInteractor.currentView)
        setPrompt(basicPromptInfo(isDeviceCredentialAllowed = true), modalities = fpModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FINGERPRINT, BIOMETRIC_ERROR_LOCKOUT_PERMANENT, 0)
        runCurrent()
        assertThat(currentView).isEqualTo(BiometricPromptView.CREDENTIAL)
    }

    @Test
    fun tryAgain_resetsErrorAndResumesAuthenticating() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val message by collectLastValue(underTest.message)
        val canTryAgainNow by collectLastValue(underTest.canTryAgainNow)
        setPrompt(modalities = faceModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FACE, BIOMETRIC_ERROR_TIMEOUT, 0)
        runCurrent()
        assertThat(isAuthenticating).isFalse()
        assertThat(canTryAgainNow).isTrue()
        underTest.onTryAgainPressed()
        runCurrent()
        assertThat(isAuthenticating).isTrue()
        assertThat(message).isEqualTo(PromptMessage.Empty)
        assertThat(canTryAgainNow).isFalse()
    }

    @Test
    fun pauseAndResumeAuthentication() = testScope.runTest {
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        setPrompt()
        runCurrent()
        assertThat(isAuthenticating).isTrue()
        underTest.pauseAuthentication()
        runCurrent()
        assertThat(isAuthenticating).isFalse()
        underTest.resumeAuthentication()
        runCurrent()
        assertThat(isAuthenticating).isTrue()
    }

    @Test
    fun promptDismissed_resetsAllAuthStates() = testScope.runTest {
        val isAuthenticated by collectLastValue(underTest.isAuthenticated)
        val isAuthenticating by collectLastValue(underTest.isAuthenticating)
        val message by collectLastValue(underTest.message)
        setPrompt()
        runCurrent()
        underTest.onBiometricAuthenticated(TYPE_FINGERPRINT)
        runCurrent()
        assertThat(isAuthenticated?.isAuthenticated).isTrue()
        promptRepository.unsetPrompt(REQUEST_ID)
        runCurrent()
        assertThat(isAuthenticated).isEqualTo(PromptAuthState(false))
        assertThat(isAuthenticating).isFalse()
        assertThat(message).isEqualTo(PromptMessage.Empty)
    }

    @Test
    fun isSmall_trueForFaceOnly_withoutConfirmation() = testScope.runTest {
        val isSmall by collectLastValue(underTest.isSmall)
        setPrompt(basicPromptInfo(isConfirmationRequested = false), modalities = faceModalities)
        runCurrent()
        assertThat(isSmall).isTrue()
    }

    @Test
    fun isSmall_falseWhenConfirmationRequired() = testScope.runTest {
        val isSmall by collectLastValue(underTest.isSmall)
        setPrompt(basicPromptInfo(isConfirmationRequested = true), modalities = faceModalities)
        runCurrent()
        assertThat(isSmall).isFalse()
    }

    @Test
    fun isSmall_falseForFingerprint() = testScope.runTest {
        val isSmall by collectLastValue(underTest.isSmall)
        setPrompt(basicPromptInfo(isConfirmationRequested = false), modalities = fpModalities)
        runCurrent()
        assertThat(isSmall).isFalse()
    }

    @Test
    fun onDialogAnimatedIn_faceOnly_notifiesDialogAnimatedInWithFingerprintFalse() =
        testScope.runTest {
            setPrompt(modalities = faceModalities)
            runCurrent()
            underTest.onDialogAnimatedIn(startFingerprintNow = true)
            runCurrent()
            assertThat(promptRepository.lastDialogAnimatedInStartFingerprintNow).isEqualTo(false)
        }

    @Test
    fun onDialogAnimatedIn_fingerprint_notifiesDialogAnimatedInWithFingerprintTrue() =
        testScope.runTest {
            setPrompt(modalities = fpModalities)
            runCurrent()
            underTest.onDialogAnimatedIn(startFingerprintNow = true)
            runCurrent()
            assertThat(promptRepository.lastDialogAnimatedInStartFingerprintNow).isEqualTo(true)
        }

    @Test
    fun authenticated_playsMsdlUnlockHapticsWithoutAudio() = testScope.runTest {
        val hapticsToPlay by collectLastValue(underTest.hapticsToPlay)
        setPrompt(basicPromptInfo(isConfirmationRequested = false), modalities = fpModalities)
        runCurrent()
        underTest.onBiometricAuthenticated(TYPE_FINGERPRINT)
        runCurrent()
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.MSDL
        assertThat(haptics.token).isEqualTo(MSDLToken.UNLOCK)
        val soundProps = haptics.properties as InteractionProperties.SoundControlProperties
        assertThat(soundProps.playAudio).isFalse()
        assertThat(soundProps.vibrationAttributes.usage)
            .isEqualTo(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)
    }

    @Test
    fun error_playsMsdlFailureHapticsWithoutAudio() = testScope.runTest {
        val hapticsToPlay by collectLastValue(underTest.hapticsToPlay)
        setPrompt(modalities = fpModalities)
        runCurrent()
        underTest.onBiometricError(TYPE_FINGERPRINT, BIOMETRIC_ERROR_HW_UNAVAILABLE, 0)
        runCurrent()
        val haptics = hapticsToPlay as PromptViewModel.HapticsToPlay.MSDL
        assertThat(haptics.token).isEqualTo(MSDLToken.FAILURE)
        val soundProps = haptics.properties as InteractionProperties.SoundControlProperties
        assertThat(soundProps.playAudio).isFalse()
        assertThat(soundProps.vibrationAttributes.usage)
            .isEqualTo(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)
    }
}
