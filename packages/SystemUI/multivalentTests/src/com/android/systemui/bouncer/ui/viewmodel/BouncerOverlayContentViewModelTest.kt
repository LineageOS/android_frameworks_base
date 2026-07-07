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

package com.android.systemui.bouncer.ui.viewmodel

import android.app.lskfreset.flags.Flags.FLAG_ENABLE_LSKF_RESET_MANAGER
import android.content.testableContext
import android.graphics.Point
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.Flags.FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER
import com.android.systemui.Flags.FLAG_MORE_INDICATORS_AND_BUTTONS_ON_PASSWORD_BOUNCER
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.FakeAuthenticationRepository
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.None
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Password
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Pattern
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Pin
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel.Sim
import com.android.systemui.biometrics.data.repository.CameraInfo
import com.android.systemui.biometrics.data.repository.fakeFacePropertyRepository
import com.android.systemui.bouncer.domain.interactor.bouncerInteractor
import com.android.systemui.deviceentry.shared.FaceAuthUiEvent
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.flags.Flags.FULL_SCREEN_USER_SWITCHER
import com.android.systemui.flags.fakeFeatureFlagsClassic
import com.android.systemui.inputdevice.data.repository.fake
import com.android.systemui.inputdevice.data.repository.pointerDeviceRepository
import com.android.systemui.keyguard.data.repository.fakeBiometricSettingsRepository
import com.android.systemui.keyguard.data.repository.fakeDeviceEntryFaceAuthRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.shared.model.DismissAction
import com.android.systemui.keyguard.shared.model.KeyguardDone
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.runOnMainThreadAndWaitForIdleSync
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.window.data.repository.fakeWindowRootViewBlurRepository
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class BouncerOverlayContentViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private lateinit var underTest: BouncerOverlayContentViewModel

    @Before
    fun setUp() {
        kosmos.sceneContainerStartable.start()
        underTest = kosmos.bouncerOverlayContentViewModel
        underTest.activateIn(testScope)
    }

    private suspend fun prepareOnGoBackTest(
        userManagerLogoutEnabled: Boolean,
        mainUserIsUserUnlocked: Boolean,
        deviceIsProvisioned: Boolean,
    ) {
        kosmos.fakeUserRepository.setMainUserIsUserSwitching()
        kosmos.fakeUserRepository.setUserManagerLogoutEnabled(userManagerLogoutEnabled)
        kosmos.fakeUserRepository.setUserUnlocked(
            UserHandle.of(kosmos.fakeUserRepository.mainUserId),
            mainUserIsUserUnlocked,
        )
        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(deviceIsProvisioned)
    }

    @Test
    fun authMethod_nonNullForSecureMethods_nullForNotSecureMethods() =
        kosmos.runTest {
            var authMethodViewModel: AuthMethodBouncerViewModel?

            authMethodsToTest().forEach { authMethod ->
                fakeAuthenticationRepository.setAuthenticationMethod(authMethod)
                runCurrent()
                authMethodViewModel = underTest.authMethodViewModel

                if (authMethod.isSecure) {
                    assertWithMessage("View-model unexpectedly null for auth method $authMethod")
                        .that(authMethodViewModel)
                        .isNotNull()
                } else {
                    assertWithMessage(
                            "View-model unexpectedly non-null for auth method $authMethod"
                        )
                        .that(authMethodViewModel)
                        .isNull()
                }
            }
        }

    @Test
    fun authMethodChanged_doesNotReuseInstances() =
        kosmos.runTest {
            val seen = mutableMapOf<AuthenticationMethodModel, AuthMethodBouncerViewModel>()

            // First pass, populate our "seen" map:
            authMethodsToTest().forEach { authMethod ->
                fakeAuthenticationRepository.setAuthenticationMethod(authMethod)
                runCurrent()
                underTest.authMethodViewModel?.let { seen[authMethod] = it }
            }

            // Second pass, assert same instances are not reused:
            authMethodsToTest().forEach { authMethod ->
                fakeAuthenticationRepository.setAuthenticationMethod(authMethod)
                runCurrent()
                underTest.authMethodViewModel?.let {
                    assertThat(it.authenticationMethod).isEqualTo(authMethod)
                    assertThat(it).isNotSameInstanceAs(seen[authMethod])
                }
            }
        }

    @Test
    fun authMethodUnchanged_reusesInstances() =
        kosmos.runTest {
            authMethodsToTest().forEach { authMethod ->
                fakeAuthenticationRepository.setAuthenticationMethod(authMethod)
                runCurrent()
                val firstInstance: AuthMethodBouncerViewModel? = underTest.authMethodViewModel

                fakeAuthenticationRepository.setAuthenticationMethod(authMethod)
                runCurrent()
                val secondInstance: AuthMethodBouncerViewModel? = underTest.authMethodViewModel

                firstInstance?.let { assertThat(it.authenticationMethod).isEqualTo(authMethod) }
                assertThat(secondInstance).isSameInstanceAs(firstInstance)
            }
        }

    @Test
    fun authMethodsToTest_returnsCompleteSampleOfAllAuthMethodTypes() {
        assertThat(authMethodsToTest().map { it::class }.toSet())
            .isEqualTo(
                AuthenticationMethodModel::class
                    .sealedSubclasses
                    .filter { it != AuthenticationMethodModel.Biometric::class }
                    .toSet()
            )
    }

    @Test
    fun isInputEnabled() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()
            assertThat(underTest.authMethodViewModel?.isInputEnabled()).isEqualTo(true)

            repeat(FakeAuthenticationRepository.MAX_FAILED_AUTH_TRIES_BEFORE_LOCKOUT) {
                bouncerInteractor.authenticate(WRONG_PIN + it)
            }
            runCurrent()
            assertThat(underTest.authMethodViewModel?.isInputEnabled()).isEqualTo(false)

            val lockoutEndTime = authenticationInteractor.lockoutEndTime ?: 0.milliseconds
            advanceTimeBy(lockoutEndTime - testScope.currentTime.milliseconds)
            runCurrent()
            assertThat(underTest.authMethodViewModel?.isInputEnabled()).isEqualTo(true)
        }

    @Test
    fun isOneHandedModeSupported() =
        kosmos.runTest {
            val isOneHandedModeSupported by collectLastValue(underTest.isOneHandedModeSupported)
            fakeFeatureFlagsClassic.set(FULL_SCREEN_USER_SWITCHER, true)
            testableContext.orCreateTestableResources.addOverride(
                R.bool.config_enableBouncerUserSwitcher,
                true,
            )
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            assertThat(isOneHandedModeSupported).isTrue()
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            assertThat(isOneHandedModeSupported).isTrue()

            fakeFeatureFlagsClassic.set(FULL_SCREEN_USER_SWITCHER, false)
            testableContext.orCreateTestableResources.addOverride(
                R.bool.can_use_one_handed_bouncer,
                true,
            )
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            assertThat(isOneHandedModeSupported).isTrue()

            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            assertThat(isOneHandedModeSupported).isFalse()
            testableContext.orCreateTestableResources.removeOverride(
                R.bool.config_enableBouncerUserSwitcher
            )
            testableContext.orCreateTestableResources.removeOverride(
                R.bool.can_use_one_handed_bouncer
            )
        }

    @Test
    fun isFoldSplitRequired() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()
            assertThat(underTest.isFoldSplitRequired).isTrue()
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            runCurrent()
            assertThat(underTest.isFoldSplitRequired).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            runCurrent()
            assertThat(underTest.isFoldSplitRequired).isTrue()
        }

    @Test
    @EnableFlags(FLAG_ENABLE_LSKF_RESET_MANAGER)
    fun showForgetPasswordButton_whenFlagEnabled() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isTrue()

            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isTrue()

            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(None)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Sim)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()
        }

    @Test
    @DisableFlags(FLAG_ENABLE_LSKF_RESET_MANAGER)
    fun showForgetPasswordButton_whenFlagDisabled() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            runCurrent()
            assertThat(underTest.showForgetPasswordButton).isFalse()
        }

    @Test
    fun onForgetPasswordClicked_doesNotShowDialog() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()

            val dialogViewModel by collectLastValue(underTest.dialogViewModel)
            assertThat(dialogViewModel).isNull()

            underTest.onForgetPasswordClicked()
            runCurrent()

            assertThat(dialogViewModel).isNull()
        }

    @Test
    @DisableFlags(FLAG_MORE_INDICATORS_AND_BUTTONS_ON_PASSWORD_BOUNCER)
    fun dontShowSignInButton_whenFlagDisabled() =
        kosmos.runTest {
            testableContext.orCreateTestableResources.addOverride(
                R.bool.config_improveLargeScreenInteractionOnLockscreen,
                true,
            )

            assertThat(underTest.showSignInButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            assertThat(underTest.showSignInButton).isFalse()
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            assertThat(underTest.showSignInButton).isFalse()
            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            assertThat(underTest.showSignInButton).isFalse()
        }

    @Test
    @EnableFlags(FLAG_MORE_INDICATORS_AND_BUTTONS_ON_PASSWORD_BOUNCER)
    fun showSignInButton_whenEnabledInConfig() =
        kosmos.runTest {
            testableContext.orCreateTestableResources.addOverride(
                R.bool.config_improveLargeScreenInteractionOnLockscreen,
                true,
            )

            assertThat(underTest.showSignInButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            runCurrent()
            assertThat(underTest.showSignInButton).isFalse()
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            runCurrent()
            assertThat(underTest.showSignInButton).isTrue()
            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            runCurrent()
            assertThat(underTest.showSignInButton).isFalse()
        }

    @Test
    @EnableFlags(FLAG_MORE_INDICATORS_AND_BUTTONS_ON_PASSWORD_BOUNCER)
    fun dontShowSignInButton_whenDisabledInConfig() =
        kosmos.runTest {
            testableContext.orCreateTestableResources.addOverride(
                R.bool.config_improveLargeScreenInteractionOnLockscreen,
                false,
            )

            assertThat(underTest.showSignInButton).isFalse()

            fakeAuthenticationRepository.setAuthenticationMethod(Pin)
            assertThat(underTest.showSignInButton).isFalse()
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            assertThat(underTest.showSignInButton).isFalse()
            fakeAuthenticationRepository.setAuthenticationMethod(Pattern)
            assertThat(underTest.showSignInButton).isFalse()
        }

    @Test
    fun isSignInButtonEnabled_PasswordBouncer() =
        kosmos.runTest {
            fakeAuthenticationRepository.setAuthenticationMethod(Password)
            runCurrent()

            val passwordBouncerViewModel = underTest.authMethodViewModel as PasswordBouncerViewModel

            assertThat(underTest.isSignInButtonEnabled).isFalse()

            runOnMainThreadAndWaitForIdleSync {
                passwordBouncerViewModel.textFieldState.setTextAndPlaceCursorAtEnd("ab")
            }
            kosmos.runCurrent()
            assertThat(underTest.isSignInButtonEnabled).isTrue()

            runOnMainThreadAndWaitForIdleSync {
                passwordBouncerViewModel.textFieldState.clearText()
            }
            kosmos.runCurrent()
            assertThat(underTest.isSignInButtonEnabled).isFalse()
        }

    @Test
    fun onUiDestroyed_clearsPendingDismissAction() =
        kosmos.runTest {
            val dismissAction by collectLastValue(fakeKeyguardRepository.dismissAction)
            fakeKeyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(dismissAction).isNotEqualTo(DismissAction.None)

            underTest.onUiDestroyed()

            assertThat(dismissAction).isEqualTo(DismissAction.None)
        }

    @Test
    fun isBlurCurrentlySupported_changesBasedOnWhetherBlurIsSupported() =
        kosmos.runTest {
            fakeWindowRootViewBlurRepository.isBlurSupported.value = false
            runCurrent()

            assertThat(underTest.isBlurCurrentlySupported).isFalse()

            fakeWindowRootViewBlurRepository.isBlurSupported.value = true
            runCurrent()

            assertThat(underTest.isBlurCurrentlySupported).isTrue()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun addShadow_changesBasedOnOverlaysAndBlurSupport() =
        kosmos.runTest {
            kosmos.fakeWindowRootViewBlurRepository.isBlurSupported.value = true
            runCurrent()
            assertThat(underTest.addShadow).isFalse()

            kosmos.sceneInteractor.showOverlay(Overlays.NotificationsShade, "add overlay")
            runCurrent()
            assertThat(underTest.addShadow).isFalse()

            kosmos.fakeWindowRootViewBlurRepository.isBlurSupported.value = false
            runCurrent()
            assertThat(underTest.addShadow).isTrue()

            kosmos.sceneInteractor.hideOverlay(Overlays.NotificationsShade, "remove overlay")
            runCurrent()
            assertThat(underTest.addShadow).isFalse()
        }

    @Test
    fun accessibilityActions_offersFaceAuthRetry() =
        kosmos.runTest {
            // Disable face auth
            fakeDeviceEntryFaceAuthRepository.canRunFaceAuth.value = false
            assertThat(underTest.accessibilityActions).isEmpty()

            // Enable face auth
            fakeDeviceEntryFaceAuthRepository.canRunFaceAuth.value = true
            assertThat(underTest.accessibilityActions).hasSize(1)
            assertThat(underTest.accessibilityActions[0].label)
                .isEqualTo(context.getString(R.string.retry_face))

            // Try face auth using a11y action
            underTest.accessibilityActions[0].action()
            assertThat(fakeDeviceEntryFaceAuthRepository.runningAuthRequest.value)
                .isEqualTo(FaceAuthUiEvent.FACE_AUTH_ACCESSIBILITY_ACTION to false)
        }

    @Test
    fun onGoBack_logoutToSystemUser_whenUserIsUnlocked() =
        kosmos.runTest {
            prepareOnGoBackTest(
                userManagerLogoutEnabled = true,
                mainUserIsUserUnlocked = false,
                deviceIsProvisioned = true,
            )

            sceneInteractor.showOverlay(Overlays.Bouncer, "reason")
            runCurrent()
            assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.Bouncer)

            val logoutToSystemUserCount = fakeUserRepository.logOutWithUserManagerCallCount

            underTest.onGoBack()
            runCurrent()

            assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.Bouncer)
            assertThat(fakeUserRepository.logOutWithUserManagerCallCount)
                .isEqualTo(logoutToSystemUserCount + 1)
        }

    @Test
    fun onGoBack_hidesBouncer_whenUserManagerLogoutDisabled() =
        kosmos.runTest {
            prepareOnGoBackTest(
                userManagerLogoutEnabled = false,
                mainUserIsUserUnlocked = false,
                deviceIsProvisioned = true,
            )

            sceneInteractor.showOverlay(Overlays.Bouncer, "reason")
            runCurrent()
            assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.Bouncer)

            val logoutToSystemUserCount = fakeUserRepository.logOutWithUserManagerCallCount

            underTest.onGoBack()
            runCurrent()

            assertThat(sceneInteractor.currentOverlaysAsState).doesNotContain(Overlays.Bouncer)
            assertThat(fakeUserRepository.logOutWithUserManagerCallCount)
                .isEqualTo(logoutToSystemUserCount)
        }

    @Test
    fun onGoBack_hidesBouncer_whenUserIsUnlocked() =
        kosmos.runTest {
            prepareOnGoBackTest(
                userManagerLogoutEnabled = true,
                mainUserIsUserUnlocked = true,
                deviceIsProvisioned = true,
            )

            sceneInteractor.showOverlay(Overlays.Bouncer, "reason")
            runCurrent()
            assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.Bouncer)

            val logoutToSystemUserCount = fakeUserRepository.logOutWithUserManagerCallCount

            underTest.onGoBack()
            runCurrent()

            assertThat(sceneInteractor.currentOverlaysAsState).doesNotContain(Overlays.Bouncer)
            assertThat(fakeUserRepository.logOutWithUserManagerCallCount)
                .isEqualTo(logoutToSystemUserCount)
        }

    @Test
    fun onGoBack_hidesBouncer_whenNotProvisioned() =
        kosmos.runTest {
            prepareOnGoBackTest(
                userManagerLogoutEnabled = true,
                mainUserIsUserUnlocked = true,
                deviceIsProvisioned = false,
            )

            sceneInteractor.showOverlay(Overlays.Bouncer, "reason")
            runCurrent()
            val logoutToSystemUserCount = kosmos.fakeUserRepository.logOutWithUserManagerCallCount

            underTest.onGoBack()
            runCurrent()

            assertThat(kosmos.fakeUserRepository.logOutWithUserManagerCallCount)
                .isEqualTo(logoutToSystemUserCount)
            assertThat(sceneInteractor.currentOverlaysAsState).doesNotContain(Overlays.Bouncer)
        }

    @Test
    @DisableFlags(FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER)
    fun isFaceAuthRetryButtonSupported_flagDisabled_returnsFalse() =
        kosmos.runTest {
            kosmos.pointerDeviceRepository.fake.setIsAnyPointerConnected(true)
            kosmos.fakeBiometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            runCurrent()

            assertThat(underTest.isFaceAuthRetryButtonSupported).isFalse()
        }

    @Test
    @EnableFlags(FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER)
    fun isFaceAuthRetryButtonSupported_noPointerConnected_returnsFalse() =
        kosmos.runTest {
            kosmos.pointerDeviceRepository.fake.setIsAnyPointerConnected(false)
            kosmos.fakeBiometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            runCurrent()

            assertThat(underTest.isFaceAuthRetryButtonSupported).isFalse()
        }

    @Test
    @EnableFlags(FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER)
    fun isFaceAuthRetryButtonSupported_faceAuthNotEnrolled_returnsFalse() =
        kosmos.runTest {
            kosmos.pointerDeviceRepository.fake.setIsAnyPointerConnected(true)
            kosmos.fakeBiometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(false)
            runCurrent()

            assertThat(underTest.isFaceAuthRetryButtonSupported).isFalse()
        }

    @Test
    @EnableFlags(FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER)
    fun isFaceAuthRetryButtonSupported_allConditionsMet_returnsTrue() =
        kosmos.runTest {
            kosmos.pointerDeviceRepository.fake.setIsAnyPointerConnected(true)
            kosmos.fakeBiometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            kosmos.fakeFacePropertyRepository.setCameraInfo(
                CameraInfo(cameraId = "1", cameraPhysicalId = "1", cameraLocation = null)
            )
            runCurrent()

            assertThat(underTest.isFaceAuthRetryButtonSupported).isTrue()
        }

    @Test
    @EnableFlags(FLAG_FACE_UNLOCK_RETRY_BUTTON_ON_BOUNCER)
    fun isFaceAuthRetryButtonSupported_sensorLocatedOnDisplay_returnsFalse() =
        kosmos.runTest {
            kosmos.pointerDeviceRepository.fake.setIsAnyPointerConnected(true)
            kosmos.fakeBiometricSettingsRepository.setIsFaceAuthEnrolledAndEnabled(true)
            kosmos.fakeFacePropertyRepository.setCameraInfo(
                CameraInfo(cameraId = "1", cameraPhysicalId = "1", cameraLocation = Point(1, 2))
            )
            runCurrent()

            assertThat(underTest.isFaceAuthRetryButtonSupported).isFalse()
        }

    private fun authMethodsToTest(): List<AuthenticationMethodModel> {
        return listOf(None, Pin, Password, Pattern, Sim)
    }

    companion object {
        private val WRONG_PIN = FakeAuthenticationRepository.DEFAULT_PIN.map { it + 1 }
    }
}
