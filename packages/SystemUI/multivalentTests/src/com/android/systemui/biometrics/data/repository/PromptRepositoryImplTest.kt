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
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.BiometricPromptStyleSpec
import android.hardware.biometrics.Flags.FLAG_PROMPT_AUTH_PURPOSE
import android.hardware.biometrics.IBiometricService
import android.hardware.biometrics.IBiometricSysuiCallback
import android.hardware.biometrics.IBiometricSysuiEvents
import android.hardware.biometrics.PromptInfo
import android.os.Handler
import android.os.IBinder
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.PromptKind
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.util.mockito.capture
import com.android.systemui.util.mockito.whenever
import com.android.systemui.util.mockito.withArgCaptor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.eq
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit

private const val USER_ID = 9
private const val REQUEST_ID = 9L
private const val WRONG_REQUEST_ID = 10L
private const val CHALLENGE = 90L
private const val OP_PACKAGE_NAME = "biometric.testapp"

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class PromptRepositoryImplTest : SysuiTestCase() {

    @JvmField @Rule var mockitoRule = MockitoJUnit.rule()

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private val faceSettings = FakeFaceSettingsRepository()

    @Mock private lateinit var authController: AuthController
    @Mock private lateinit var biometricService: IBiometricService
    @Mock private lateinit var biometricSysuiCallback: IBiometricSysuiCallback
    @Mock private lateinit var styleSpec: BiometricPromptStyleSpec
    @Mock private lateinit var hostToken: IBinder
    @Captor private lateinit var sysUiEventsCaptor: ArgumentCaptor<IBiometricSysuiEvents>

    private lateinit var mainHandler: Handler
    private lateinit var testableLooper: TestableLooper
    private lateinit var repository: PromptRepositoryImpl

    @Before
    fun setup() {
        testableLooper = TestableLooper.get(this)
        mainHandler = Handler(testableLooper.looper)
        repository =
            PromptRepositoryImpl(
                faceSettings,
                authController,
                { biometricService },
                testDispatcher,
                mainHandler,
            )
    }

    @Test
    fun isShowing() = testScope.runTest {
        whenever(authController.isShowing).thenReturn(true)

        val values = mutableListOf<Boolean>()
        val job = launch { repository.isShowing.toList(values) }
        runCurrent()

        assertThat(values).containsExactly(true)

        withArgCaptor<AuthController.Callback> {
            verify(authController).addCallback(capture())

            value.onBiometricPromptShown(PromptInfo())
            runCurrent()
            assertThat(values).containsExactly(true, true)

            value.onBiometricPromptDismissed(
                BiometricPrompt.DISMISSED_REASON_USER_CANCEL,
                LockPatternUtils.CREDENTIAL_TYPE_PIN,
            )
            runCurrent()
            assertThat(values).containsExactly(true, true, false).inOrder()

            job.cancel()
            runCurrent()
            verify(authController).removeCallback(eq(value))
        }
    }

    @Test
    fun isConfirmationRequired_whenNotForced() = testScope.runTest {
        faceSettings.setUserSettings(USER_ID, alwaysRequireConfirmationInApps = false)
        val isConfirmationRequired by collectLastValue(repository.isConfirmationRequired)

        for (case in listOf(true, false)) {
            repository.setPrompt(
                PromptInfo().apply { isConfirmationRequested = case },
                USER_ID,
                BiometricModalities(),
                REQUEST_ID,
                CHALLENGE,
                PromptKind.Biometric(),
                OP_PACKAGE_NAME,
            )

            assertThat(isConfirmationRequired).isEqualTo(case)
        }
    }

    @Test
    fun isConfirmationRequired_whenForced() = testScope.runTest {
        faceSettings.setUserSettings(USER_ID, alwaysRequireConfirmationInApps = true)
        val isConfirmationRequired by collectLastValue(repository.isConfirmationRequired)

        for (case in listOf(true, false)) {
            repository.setPrompt(
                PromptInfo().apply { isConfirmationRequested = case },
                USER_ID,
                BiometricModalities(),
                REQUEST_ID,
                CHALLENGE,
                PromptKind.Biometric(),
                OP_PACKAGE_NAME,
            )

            assertThat(isConfirmationRequired).isTrue()
        }
    }

    @Test
    fun setsAndUnsetsPrompt_whenRequestIdMatches() = testScope.runTest {
        val kind = PromptKind.Pin
        val promptInfo = PromptInfo()

        repository.setPrompt(
            promptInfo,
            USER_ID,
            BiometricModalities(),
            REQUEST_ID,
            CHALLENGE,
            kind,
            OP_PACKAGE_NAME,
        )

        assertThat(repository.promptKind.value).isEqualTo(kind)
        assertThat(repository.userId.value).isEqualTo(USER_ID)
        assertThat(repository.challenge.value).isEqualTo(CHALLENGE)
        assertThat(repository.promptInfo.value).isSameInstanceAs(promptInfo)
        assertThat(repository.opPackageName.value).isEqualTo(OP_PACKAGE_NAME)

        repository.unsetPrompt(REQUEST_ID)

        assertThat(repository.promptInfo.value).isNull()
        assertThat(repository.userId.value).isNull()
        assertThat(repository.challenge.value).isNull()
        assertThat(repository.promptKind.value).isEqualTo(PromptKind.None)
        assertThat(repository.opPackageName.value).isNull()
    }

    @Test
    fun setsAndUnsetsPrompt_whenRequestIdDoesNotMatch() = testScope.runTest {
        val kind = PromptKind.Pin
        val promptInfo = PromptInfo()

        repository.setPrompt(
            promptInfo,
            USER_ID,
            BiometricModalities(),
            REQUEST_ID,
            CHALLENGE,
            kind,
            OP_PACKAGE_NAME,
        )

        assertThat(repository.promptKind.value).isEqualTo(kind)
        assertThat(repository.userId.value).isEqualTo(USER_ID)
        assertThat(repository.challenge.value).isEqualTo(CHALLENGE)
        assertThat(repository.promptInfo.value).isSameInstanceAs(promptInfo)
        assertThat(repository.opPackageName.value).isEqualTo(OP_PACKAGE_NAME)

        repository.unsetPrompt(WRONG_REQUEST_ID)

        assertThat(repository.promptInfo.value).isNotNull()
        assertThat(repository.userId.value).isNotNull()
        assertThat(repository.challenge.value).isNotNull()
        assertThat(repository.opPackageName.value).isNotNull()
    }

    @EnableFlags(FLAG_PROMPT_AUTH_PURPOSE)
    @Test
    fun authenticationPurpose_whenFlagEnabled() = testScope.runTest {
        val promptInfo =
            PromptInfo().apply {
                setAuthenticationPurpose(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT)
            }

        repository.setPrompt(
            promptInfo,
            USER_ID,
            BiometricModalities(),
            REQUEST_ID,
            CHALLENGE,
            PromptKind.Pin,
            OP_PACKAGE_NAME,
        )

        assertThat(repository.authenticationPurpose.value)
            .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT)

        repository.unsetPrompt(REQUEST_ID)

        assertThat(repository.authenticationPurpose.value)
            .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN)
    }

    @Test
    fun start_registersSysuiEventsWithBiometricService() {
        repository.start()
        verify(biometricService).registerSysuiEvents(capture(sysUiEventsCaptor))
        assertThat(sysUiEventsCaptor.value).isNotNull()
    }

    @Test
    fun sysUiEvents_showAuthenticationDialog_forwardsToAuthController() = testScope.runTest {
        repository.start()
        verify(biometricService).registerSysuiEvents(capture(sysUiEventsCaptor))
        val sysUiEvents = sysUiEventsCaptor.value

        val promptInfo = PromptInfo()
        val sensorIds = intArrayOf(1, 2)

        sysUiEvents.showAuthenticationDialog(
            promptInfo,
            biometricSysuiCallback,
            sensorIds,
            true /* credentialAllowed */,
            false /* requireConfirmation */,
            USER_ID,
            CHALLENGE,
            OP_PACKAGE_NAME,
            REQUEST_ID,
        )

        testableLooper.processAllMessages()

        verify(authController)
            .showAuthenticationDialog(
                promptInfo,
                biometricSysuiCallback,
                sensorIds,
                true,
                false,
                USER_ID,
                CHALLENGE,
                OP_PACKAGE_NAME,
                REQUEST_ID,
            )
    }

    @Test
    fun sysUiEvents_hideAuthenticationDialog_forwardsToAuthController() = testScope.runTest {
        repository.start()
        verify(biometricService).registerSysuiEvents(capture(sysUiEventsCaptor))
        val sysUiEvents = sysUiEventsCaptor.value

        sysUiEvents.hideAuthenticationDialog(REQUEST_ID)
        testableLooper.processAllMessages()

        verify(authController).hideAuthenticationDialog(REQUEST_ID)
    }

    @Test
    fun sendCallbacks_dispatchesToBiometricServiceCallback() = testScope.runTest {
        repository.start()
        verify(biometricService).registerSysuiEvents(capture(sysUiEventsCaptor))
        sysUiEventsCaptor.value.showAuthenticationDialog(
            PromptInfo(),
            biometricSysuiCallback,
            intArrayOf(),
            false,
            false,
            USER_ID,
            CHALLENGE,
            OP_PACKAGE_NAME,
            REQUEST_ID,
        )
        testableLooper.processAllMessages()

        val attestation = byteArrayOf(1, 2, 3)
        repository.sendDialogDismissed(1 /* reason */, attestation)
        runCurrent()
        verify(biometricSysuiCallback).onDialogDismissed(1, attestation)

        repository.sendTryAgainPressed()
        runCurrent()
        verify(biometricSysuiCallback).onTryAgainPressed()

        repository.sendDeviceCredentialPressed()
        runCurrent()
        verify(biometricSysuiCallback).onDeviceCredentialPressed()

        repository.sendSystemEvent(2)
        runCurrent()
        verify(biometricSysuiCallback).onSystemEvent(2)

        repository.sendDialogAnimatedIn(true)
        runCurrent()
        verify(biometricSysuiCallback).onDialogAnimatedIn(true)

        repository.sendStartFingerprintNow()
        runCurrent()
        verify(biometricSysuiCallback).onStartFingerprintNow()

        repository.sendPauseAuthentication()
        runCurrent()
        verify(biometricSysuiCallback).onPauseAuthentication()

        repository.sendResumeAuthentication()
        runCurrent()
        verify(biometricSysuiCallback).onResumeAuthentication()

        repository.sendStyleUpdated(styleSpec)
        runCurrent()
        verify(biometricSysuiCallback).onStyleUpdated(styleSpec)

        repository.sendHostTokenAvailable(1, hostToken, 100, 200)
        runCurrent()
        verify(biometricSysuiCallback).onHostTokenAvailable(1, hostToken, 100, 200)
    }

    @Test
    fun sysUiEvents_forwardsAuthControllerCallbacks() = testScope.runTest {
        repository.start()
        verify(biometricService).registerSysuiEvents(capture(sysUiEventsCaptor))
        val sysUiEvents = sysUiEventsCaptor.value

        sysUiEvents.onBiometricAuthenticated(1)
        testableLooper.processAllMessages()
        verify(authController).onBiometricAuthenticated(1)

        sysUiEvents.onBiometricHelp(1, "help")
        testableLooper.processAllMessages()
        verify(authController).onBiometricHelp(1, "help")

        sysUiEvents.onBiometricError(1, 2, 3)
        testableLooper.processAllMessages()
        verify(authController).onBiometricError(1, 2, 3)

        sysUiEvents.onSurfacePackageAvailable(REQUEST_ID, /* surfacePackage */ null, 100, 200)
        testableLooper.processAllMessages()
        verify(authController)
            .onSurfacePackageAvailable(REQUEST_ID, /* surfacePackage */ null, 100, 200)

        sysUiEvents.resumeAuthentication(100L)
        testableLooper.processAllMessages()
        verify(authController).resumeAuthentication(100L)

        sysUiEvents.pauseAuthentication(100L)
        testableLooper.processAllMessages()
        verify(authController).pauseAuthentication(100L)

        sysUiEvents.setIsAuthenticationDelayed(100L, true)
        testableLooper.processAllMessages()
        verify(authController).setIsAuthenticationDelayed(100L, true)

        sysUiEvents.onNextTranslationOffsetUpdated(REQUEST_ID, 50)
        testableLooper.processAllMessages()
        verify(authController).onNextTranslationOffsetUpdated(REQUEST_ID, 50)
    }
}
