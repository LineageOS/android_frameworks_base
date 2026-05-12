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

package com.android.systemui.securelockdevice.domain.interactor

import android.hardware.fingerprint.FingerprintSensorProperties.TYPE_POWER_BUTTON
import android.platform.test.annotations.EnableFlags
import android.security.Flags.FLAG_SECURE_LOCK_DEVICE
import android.security.Flags.FLAG_SECURE_LOCK_DEVICE_FLEXIGLASS
import android.security.authenticationpolicy.authenticationPolicyManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.LockPatternUtils.StrongAuthTracker.PRIMARY_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE
import com.android.internal.widget.LockPatternUtils.StrongAuthTracker.STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE
import com.android.internal.widget.lockPatternUtils
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.fakeFacePropertyRepository
import com.android.systemui.biometrics.data.repository.fakeFingerprintPropertyRepository
import com.android.systemui.biometrics.faceSensorPropertiesInternal
import com.android.systemui.biometrics.fingerprintSensorPropertiesInternal
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.BiometricModality
import com.android.systemui.biometrics.shared.model.toFaceSensorInfo
import com.android.systemui.biometrics.shared.model.toFingerprintSensorInfo
import com.android.systemui.biometrics.ui.viewmodel.PromptAuthState
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.biometricSettingsRepository
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.fakeSceneDataSource
import com.android.systemui.securelockdevice.data.repository.fakeSecureLockDeviceRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_SECURE_LOCK_DEVICE)
class SecureLockDeviceInteractorTest : SysuiTestCase() {
    @JvmField @Rule var mockitoRule: MockitoRule = MockitoJUnit.rule()

    private val kosmos = testKosmos()
    private val underTest by lazy { kosmos.secureLockDeviceInteractor }

    @Before
    fun setup() {
        kosmos.biometricSettingsRepository.setIsFingerprintAuthEnrolledAndEnabled(true)
        kosmos.biometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
    }

    @Test
    fun secureLockDeviceStateUpdates_acrossAuthenticationProgress() =
        kosmos.runTest {
            val isSecureLockDeviceEnabled by collectLastValue(underTest.isSecureLockDeviceEnabled)
            val requiresPrimaryAuthForSecureLockDevice by
                collectLastValue(underTest.requiresPrimaryAuthForSecureLockDevice)
            val requiresStrongBiometricAuthForSecureLockDevice by
                collectLastValue(underTest.requiresStrongBiometricAuthForSecureLockDevice)
            runCurrent()

            fakeSecureLockDeviceRepository.onSecureLockDeviceEnabled()
            runCurrent()

            assertThat(isSecureLockDeviceEnabled).isEqualTo(true)
            assertThat(requiresPrimaryAuthForSecureLockDevice).isEqualTo(true)
            assertThat(requiresStrongBiometricAuthForSecureLockDevice).isEqualTo(false)

            fakeSecureLockDeviceRepository.onSuccessfulPrimaryAuth()
            runCurrent()

            assertThat(isSecureLockDeviceEnabled).isEqualTo(true)
            assertThat(requiresPrimaryAuthForSecureLockDevice).isEqualTo(false)
            assertThat(requiresStrongBiometricAuthForSecureLockDevice).isEqualTo(true)

            fakeSecureLockDeviceRepository.onSecureLockDeviceDisabled()
            runCurrent()

            assertThat(isSecureLockDeviceEnabled).isEqualTo(false)
            assertThat(requiresPrimaryAuthForSecureLockDevice).isEqualTo(false)
            assertThat(requiresStrongBiometricAuthForSecureLockDevice).isEqualTo(false)
        }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_SECURE_LOCK_DEVICE_FLEXIGLASS)
    fun onSceneChangedToGone_whenSecureLockDeviceEnabled_disablesSecureLockDevice() =
        kosmos.runTest {
            underTest.start()
            val isSecureLockDeviceEnabled by collectLastValue(underTest.isSecureLockDeviceEnabled)
            fakeSecureLockDeviceRepository.onSecureLockDeviceEnabled()
            runCurrent()

            assertThat(isSecureLockDeviceEnabled).isTrue()

            fakeSceneDataSource.changeScene(Scenes.Gone)
            runCurrent()

            verify(authenticationPolicyManager)
                .disableSecureLockDevice(
                    eq(kosmos.selectedUserInteractor.getSelectedUserId()),
                    any(),
                )
        }

    @Test
    fun updatesModalitiesFromInteractor_strongFp() =
        kosmos.runTest {
            val modalities by collectLastValue(underTest.enrolledStrongBiometricModalities)
            val fpSensorInfo =
                fingerprintSensorPropertiesInternal(sensorType = TYPE_POWER_BUTTON)
                    .first()
                    .toFingerprintSensorInfo()
            assertThat(modalities).isEqualTo(BiometricModalities())

            biometricSettingsRepository.setIsFingerprintAuthEnrolledAndEnabled(true)
            fakeFingerprintPropertyRepository.supportsSideFps()
            runCurrent()

            assertThat(modalities).isEqualTo(BiometricModalities(fpSensorInfo, null))
        }

    @Test
    fun updatesModalitiesFromInteractor_strongFace() =
        kosmos.runTest {
            val modalities by collectLastValue(underTest.enrolledStrongBiometricModalities)
            val faceSensorInfo = faceSensorPropertiesInternal().first().toFaceSensorInfo()
            assertThat(modalities).isEqualTo(BiometricModalities())

            biometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            fakeFacePropertyRepository.setSensorInfo(faceSensorInfo)
            runCurrent()

            assertThat(modalities).isEqualTo(BiometricModalities(null, faceSensorInfo))
        }

    @Test
    fun updatesModalitiesFromInteractor_strongCoex() =
        kosmos.runTest {
            val modalities by collectLastValue(underTest.enrolledStrongBiometricModalities)
            val fpSensorInfo =
                fingerprintSensorPropertiesInternal(sensorType = TYPE_POWER_BUTTON)
                    .first()
                    .toFingerprintSensorInfo()
            val faceSensorInfo = faceSensorPropertiesInternal().first().toFaceSensorInfo()
            assertThat(modalities).isEqualTo(BiometricModalities())

            biometricSettingsRepository.setIsFingerprintAuthEnrolledAndEnabled(true)
            biometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            fakeFingerprintPropertyRepository.supportsSideFps()
            fakeFacePropertyRepository.setSensorInfo(faceSensorInfo)
            runCurrent()

            assertThat(modalities).isEqualTo(BiometricModalities(fpSensorInfo, faceSensorInfo))
        }

    @Test
    fun updatesSuppressBouncerMessageUpdatesFromRepository() =
        kosmos.runTest {
            val suppressBouncerMessageUpdates by
                collectLastValue(underTest.suppressBouncerMessageUpdates)

            fakeSecureLockDeviceRepository.suppressBouncerMessageUpdates.value = true
            runCurrent()
            assertThat(suppressBouncerMessageUpdates).isTrue()

            fakeSecureLockDeviceRepository.suppressBouncerMessageUpdates.value = false
            runCurrent()
            assertThat(suppressBouncerMessageUpdates).isFalse()
        }

    @Test
    fun showsConfirmButtonOnPendingFaceAuth_hidesOnBiometricAuthHidden() =
        kosmos.runTest {
            val showingConfirmButton by collectLastValue(underTest.showConfirmBiometricAuthButton)

            underTest.onBiometricAuthRequested()
            runCurrent()
            assertThat(showingConfirmButton).isFalse()

            underTest.onBiometricAuthenticatedStateUpdated(
                PromptAuthState(
                    isAuthenticated = true,
                    authenticatedModality = BiometricModality.Face,
                    needsUserConfirmation = true,
                )
            )
            runCurrent()
            assertThat(showingConfirmButton).isTrue()

            underTest.onBiometricAuthUiHidden()
            runCurrent()
            assertThat(showingConfirmButton).isFalse()
        }

    @Test
    fun showsTryAgainWhenRetryAvailable() =
        kosmos.runTest {
            val showingTryAgainButton by collectLastValue(underTest.showTryAgainButton)

            underTest.onBiometricAuthRequested()
            runCurrent()
            assertThat(showingTryAgainButton).isFalse()

            underTest.onRetryAvailableChanged(true)
            runCurrent()
            assertThat(showingTryAgainButton).isTrue()

            underTest.onUserRequestedRetry()
            runCurrent()

            assertThat(showingTryAgainButton).isFalse()
        }

    @Test
    fun stopsListeningForBiometricAuth_whileConfirmButtonIsShown() =
        kosmos.runTest {
            val shouldListenForBiometricAuth by
                collectLastValue(underTest.shouldListenForBiometricAuth)
            val showingConfirmButton by collectLastValue(underTest.showConfirmBiometricAuthButton)

            fakeSecureLockDeviceRepository.setRequiresStrongBiometricAuthForSecureLockDevice(true)
            underTest.onBiometricAuthRequested()
            runCurrent()
            assertThat(shouldListenForBiometricAuth).isTrue()

            underTest.onBiometricAuthenticatedStateUpdated(
                PromptAuthState(
                    isAuthenticated = true,
                    authenticatedModality = BiometricModality.Face,
                    needsUserConfirmation = true,
                )
            )
            runCurrent()
            assertThat(showingConfirmButton).isTrue()
            assertThat(shouldListenForBiometricAuth).isFalse()
        }

    @Test
    fun onBiometricAuthRequested_resetsStateAndShowsBiometricAuthUi() =
        kosmos.runTest {
            val isBiometricAuthVisible by collectLastValue(underTest.isBiometricAuthVisible)
            val showConfirmBiometricAuthButton by
                collectLastValue(underTest.showConfirmBiometricAuthButton)
            val showTryAgainButton by collectLastValue(underTest.showTryAgainButton)
            val showingError by collectLastValue(underTest.showingError)
            val suppressBouncerMessageUpdates by
                collectLastValue(underTest.suppressBouncerMessageUpdates)

            underTest.onBiometricAuthRequested()
            runCurrent()

            assertThat(isBiometricAuthVisible).isTrue()
            assertThat(showConfirmBiometricAuthButton).isFalse()
            assertThat(showTryAgainButton).isFalse()
            assertThat(showingError).isFalse()
            assertThat(suppressBouncerMessageUpdates).isFalse()
        }

    @Test
    fun onBiometricAuthUiHiddenWithoutAuthenticationComplete_resetsUIState() =
        kosmos.runTest {
            val isBiometricAuthVisible by collectLastValue(underTest.isBiometricAuthVisible)
            val showConfirmBiometricAuthButton by
                collectLastValue(underTest.showConfirmBiometricAuthButton)
            val showTryAgainButton by collectLastValue(underTest.showTryAgainButton)
            val showingError by collectLastValue(underTest.showingError)
            val suppressBouncerMessageUpdates by
                collectLastValue(underTest.suppressBouncerMessageUpdates)

            // Sample state, pending face auth confirmation, suppressing bouncer message updates
            underTest.onBiometricAuthRequested()
            underTest.onBiometricAuthenticatedStateUpdated(
                PromptAuthState(
                    isAuthenticated = true,
                    authenticatedModality = BiometricModality.Face,
                    needsUserConfirmation = true,
                )
            )
            underTest.suppressBouncerMessages()
            runCurrent()

            assertThat(isBiometricAuthVisible).isTrue()
            assertThat(showConfirmBiometricAuthButton).isTrue()
            assertThat(showingError).isFalse()
            assertThat(suppressBouncerMessageUpdates).isTrue()

            // Biometric auth UI is hidden without confirmation (e.g. screen turned off)
            underTest.onBiometricAuthUiHidden()
            runCurrent()

            assertThat(isBiometricAuthVisible).isFalse()
            assertThat(showConfirmBiometricAuthButton).isFalse()
            assertThat(showTryAgainButton).isFalse()
            assertThat(showingError).isFalse()
            assertThat(suppressBouncerMessageUpdates).isFalse()
        }

    @Test
    fun onGoneTransitionFinished_resetsUIState() =
        kosmos.runTest {
            val isBiometricAuthVisible by collectLastValue(underTest.isBiometricAuthVisible)
            val isFullyUnlockedAndReadyToDismiss by
                collectLastValue(underTest.isFullyUnlockedAndReadyToDismiss)
            val showConfirmBiometricAuthButton by
                collectLastValue(underTest.showConfirmBiometricAuthButton)
            val showTryAgainButton by collectLastValue(underTest.showTryAgainButton)
            val showingError by collectLastValue(underTest.showingError)
            val suppressBouncerMessageUpdates by
                collectLastValue(underTest.suppressBouncerMessageUpdates)

            // Authentication complete, animations played, ready to dismiss
            underTest.onBiometricAuthRequested()
            underTest.onBiometricAuthenticatedStateUpdated(
                PromptAuthState(
                    isAuthenticated = true,
                    authenticatedModality = BiometricModality.Face,
                    needsUserConfirmation = true,
                )
            )
            underTest.suppressBouncerMessages()
            underTest.onReadyToDismissBiometricAuth()
            runCurrent()

            assertThat(isBiometricAuthVisible).isTrue()
            assertThat(isFullyUnlockedAndReadyToDismiss).isTrue()

            underTest.onGoneTransitionFinished()
            runCurrent()

            verify(kosmos.authenticationPolicyManager)
                .disableSecureLockDevice(
                    eq(kosmos.selectedUserInteractor.getSelectedUserId()),
                    any(),
                )
            assertThat(isBiometricAuthVisible).isFalse()
            assertThat(isFullyUnlockedAndReadyToDismiss).isFalse()
            assertThat(showConfirmBiometricAuthButton).isFalse()
            assertThat(showTryAgainButton).isFalse()
            assertThat(showingError).isFalse()
            assertThat(suppressBouncerMessageUpdates).isFalse()
        }

    @EnableFlags(FLAG_SECURE_LOCK_DEVICE_FLEXIGLASS)
    @Test
    fun shouldShowBiometricAuth_isTrueWhenIsExitingIsTrue() =
        kosmos.runTest {
            val shouldShowBiometricAuth by collectLastValue(underTest.shouldShowBiometricAuth)
            runCurrent()

            assertThat(shouldShowBiometricAuth).isFalse()

            underTest.onExitStatusChanged(true)
            runCurrent()

            assertThat(shouldShowBiometricAuth).isTrue()

            underTest.onExitStatusChanged(false)
            runCurrent()

            assertThat(shouldShowBiometricAuth).isFalse()
        }

    @Test
    fun onBiometricAuthUiHidden_requiresStrongBiometricAuth() =
        kosmos.runTest {
            underTest.onBiometricAuthRequested()
            runCurrent()

            underTest.onBiometricAuthUiHidden()
            runCurrent()

            verify(kosmos.lockPatternUtils)
                .requireStrongAuth(
                    eq(
                        PRIMARY_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE or
                            STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE
                    ),
                    eq(kosmos.selectedUserInteractor.getSelectedUserId()),
                )
        }
}
