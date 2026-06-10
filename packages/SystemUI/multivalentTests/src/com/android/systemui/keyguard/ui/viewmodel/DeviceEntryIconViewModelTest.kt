/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyguard.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.authentication.data.repository.FakeAuthenticationRepository
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.domain.interactor.authenticationInteractor
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.authentication.shared.model.AuthenticationResult
import com.android.systemui.biometrics.data.repository.FakeFingerprintPropertyRepository
import com.android.systemui.biometrics.data.repository.fingerprintPropertyRepository
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.coroutines.collectValues
import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.FakeDeviceEntryFingerprintAuthRepository
import com.android.systemui.keyguard.data.repository.FakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeDeviceEntryFingerprintAuthRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryIconViewModel.Companion.ICON_TYPE_LOCK_DELAY_MS
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryIconViewModel.Companion.UNLOCKED_DELAY_MS
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DeviceEntryIconViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private lateinit var keyguardRepository: FakeKeyguardRepository
    private lateinit var fingerprintPropertyRepository: FakeFingerprintPropertyRepository
    private lateinit var fingerprintAuthRepository: FakeDeviceEntryFingerprintAuthRepository
    private lateinit var deviceEntryIconTransition: FakeDeviceEntryIconTransition
    private lateinit var sceneInteractor: SceneInteractor
    private lateinit var underTest: DeviceEntryIconViewModel

    @Before
    fun setUp() {
        keyguardRepository = kosmos.fakeKeyguardRepository
        fingerprintPropertyRepository = kosmos.fingerprintPropertyRepository
        fingerprintAuthRepository = kosmos.fakeDeviceEntryFingerprintAuthRepository
        deviceEntryIconTransition = kosmos.fakeDeviceEntryIconViewModelTransition
        sceneInteractor = kosmos.sceneInteractor
        underTest = kosmos.deviceEntryIconViewModel
    }

    @Test
    fun isLongPressEnabled_udfpsRunning() =
        testScope.runTest {
            val isLongPressEnabled by collectLastValue(underTest.isLongPressEnabled)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)
            assertThat(isLongPressEnabled).isFalse()
        }

    @Test
    fun isLongPressEnabled_unlocked() =
        testScope.runTest {
            val isLongPressEnabled by collectLastValue(underTest.isLongPressEnabled)
            setUpState(isUdfpsSupported = true, hasTrust = true)
            assertThat(isLongPressEnabled).isTrue()
        }

    @Test
    fun isLongPressEnabled_lock() =
        testScope.runTest {
            val isLongPressEnabled by collectLastValue(underTest.isLongPressEnabled)
            setUpState(isUdfpsSupported = true)

            // udfps supported
            assertThat(isLongPressEnabled).isTrue()

            // udfps isn't supported
            fingerprintPropertyRepository.supportsRearFps()
            assertThat(isLongPressEnabled).isFalse()
        }

    @Test
    @DisableSceneContainer
    fun isVisible() =
        testScope.runTest {
            val isVisible by collectLastValue(underTest.isVisible)
            deviceEntryIconTransitionAlpha(1f)
            assertThat(isVisible).isTrue()

            deviceEntryIconTransitionAlpha(0f)
            assertThat(isVisible).isFalse()

            deviceEntryIconTransitionAlpha(.5f)
            assertThat(isVisible).isTrue()
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_toAod() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(
                toScene = Scenes.Lockscreen,
                loggingReason = "test: deviceEntryViewAlpha_toAod",
            )
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.UNDEFINED,
                to = KeyguardState.AOD,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_toDozing() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(
                toScene = Scenes.Lockscreen,
                loggingReason = "test: deviceEntryViewAlpha_toDozing",
            )
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.UNDEFINED,
                to = KeyguardState.DOZING,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_fromAodToShade() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(toScene = Scenes.Lockscreen, loggingReason = "test")
            sceneInteractor.changeScene(toScene = Scenes.Shade, loggingReason = "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.UNDEFINED,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(1f)
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_fromAodToGone() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(toScene = Scenes.Lockscreen, loggingReason = "test")
            unlockDeviceAndEnterToGone()
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.UNDEFINED,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_fromDozingToGone() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(toScene = Scenes.Lockscreen, loggingReason = "test")
            unlockDeviceAndEnterToGone()
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.DOZING,
                to = KeyguardState.UNDEFINED,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun deviceEntryViewAlpha_aodToLockscreen() =
        testScope.runTest {
            val deviceEntryViewAlpha by collectLastValue(underTest.deviceEntryViewAlpha)
            sceneInteractor.changeScene(
                toScene = Scenes.Lockscreen,
                loggingReason = "test: deviceEntryViewAlpha_aodToLockscreen",
            )
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.LOCKSCREEN,
                testScope = testScope,
            )
            assertThat(deviceEntryViewAlpha).isEqualTo(1f)
        }

    @Test
    fun iconType_fingerprint() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.FINGERPRINT)
        }

    @Test
    @DisableSceneContainer
    fun iconType_locked() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState()
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.LOCK)
        }

    @Test
    @DisableSceneContainer
    fun iconType_unlocked() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(hasTrust = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.UNLOCK)
        }

    @Test
    @DisableSceneContainer
    fun iconType_none() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true, hasTrust = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.NONE)
        }

    @Test
    @EnableSceneContainer
    fun iconType_fingerprint_withSceneContainer() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.FINGERPRINT)
        }

    @Test
    @EnableSceneContainer
    fun iconType_locked_withSceneContainer() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState()
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.LOCK)
        }

    @Test
    @EnableSceneContainer
    fun iconType_unlocked_withSceneContainer() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(hasTrust = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.UNLOCK)
        }

    @Test
    @EnableSceneContainer
    fun iconType_none_withSceneContainer() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true, hasTrust = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.NONE)
        }

    @Test
    @EnableSceneContainer
    fun iconType_fingerprint_toUnlock() =
        testScope.runTest {
            val iconType by collectLastValue(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.FINGERPRINT)

            setUpState(hasTrust = true) // UNLOCKED
            assertThat(iconType).isEqualTo(DeviceEntryIconView.IconType.UNLOCK)
        }

    @Test
    @EnableSceneContainer
    fun iconType_fingerprint_doesNotChangeToLockOnFingerprintUnlock() =
        testScope.runTest {
            val iconTypes by collectValues(underTest.iconType)
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)
            assertThat(iconTypes).isEqualTo(listOf(DeviceEntryIconView.IconType.FINGERPRINT))

            // Fingerprint stops running
            fingerprintAuthRepository.setIsRunning(false)
            val deviceUnlockStatus by
                collectLastValue(kosmos.deviceUnlockedInteractor.deviceUnlockStatus)

            // Device becomes unlocked
            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )
            assertThat(deviceUnlockStatus?.isUnlocked).isTrue()

            // Scene changes to Gone
            sceneInteractor.changeScene(Scenes.Gone, "reason")

            advanceTimeBy(ICON_TYPE_LOCK_DELAY_MS * 2)
            runCurrent()

            // Icon transitions to unlocked but not to LOCK
            assertThat(iconTypes)
                .isEqualTo(
                    listOf(
                        DeviceEntryIconView.IconType.FINGERPRINT,
                        DeviceEntryIconView.IconType.UNLOCK,
                    )
                )
        }

    fun accessibilityDelegateHint_accessibilityNotEnabled() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = false
            assertThat(accessibilityDelegateHint)
                .isEqualTo(DeviceEntryIconView.AccessibilityHintType.NONE)
        }

    @Test
    fun accessibilityDelegateHint_accessibilityEnabled_locked() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = true

            val expectedHint =
                if (SceneContainerFlag.isEnabled) {
                    DeviceEntryIconView.AccessibilityHintType.ENTER_PIN
                } else {
                    DeviceEntryIconView.AccessibilityHintType.ENTER_SCREEN_LOCK
                }

            // interactive lock icon
            setUpState(isUdfpsSupported = true)

            assertThat(accessibilityDelegateHint).isEqualTo(expectedHint)

            // udfps running
            setUpState(isUdfpsSupported = true, isUdfpsRunning = true)

            assertThat(accessibilityDelegateHint).isEqualTo(expectedHint)

            // non-interactive lock icon
            fingerprintPropertyRepository.supportsRearFps()

            assertThat(accessibilityDelegateHint).isEqualTo(expectedHint)
        }

    @EnableSceneContainer
    @Test
    fun accessibilityDelegateHint_accessibilityEnabled_locked_pin() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = true
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pin
            )

            advanceTimeBy(ICON_TYPE_LOCK_DELAY_MS * 2)
            assertThat(accessibilityDelegateHint)
                .isEqualTo(DeviceEntryIconView.AccessibilityHintType.ENTER_PIN)
        }

    @EnableSceneContainer
    @Test
    fun accessibilityDelegateHint_accessibilityEnabled_locked_password() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = true
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Password
            )

            advanceTimeBy(ICON_TYPE_LOCK_DELAY_MS * 2)
            assertThat(accessibilityDelegateHint)
                .isEqualTo(DeviceEntryIconView.AccessibilityHintType.ENTER_PASSWORD)
        }

    @EnableSceneContainer
    @Test
    fun accessibilityDelegateHint_accessibilityEnabled_locked_pattern() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = true
            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.Pattern
            )

            advanceTimeBy(ICON_TYPE_LOCK_DELAY_MS * 2)
            assertThat(accessibilityDelegateHint)
                .isEqualTo(DeviceEntryIconView.AccessibilityHintType.ENTER_PATTERN)
        }

    @Test
    fun accessibilityDelegateHint_accessibilityEnabled_unlocked() =
        testScope.runTest {
            val accessibilityDelegateHint by collectLastValue(underTest.accessibilityDelegateHint)
            kosmos.fakeAccessibilityRepository.isEnabled.value = true

            // interactive unlock icon
            setUpState(isUdfpsSupported = true, hasTrust = true)

            assertThat(accessibilityDelegateHint)
                .isEqualTo(DeviceEntryIconView.AccessibilityHintType.ENTER)
        }

    private fun deviceEntryIconTransitionAlpha(alpha: Float) {
        deviceEntryIconTransition.setDeviceEntryParentViewAlpha(alpha)
    }

    private suspend fun TestScope.setUpState(
        isUdfpsSupported: Boolean = false,
        isUdfpsRunning: Boolean = false,
        hasTrust: Boolean = false,
    ) {
        if (isUdfpsSupported) {
            fingerprintPropertyRepository.supportsUdfps()
        }
        if (isUdfpsRunning) {
            check(isUdfpsSupported) { "Cannot set UDFPS as running if it's not supported!" }
            fingerprintAuthRepository.setIsRunning(true)
        } else {
            fingerprintAuthRepository.setIsRunning(false)
        }
        if (hasTrust) {
            setHasTrust()
        } else {
            if (!SceneContainerFlag.isEnabled) {
                keyguardRepository.setHasTrust(false)
            }
        }
        advanceTimeBy(ICON_TYPE_LOCK_DELAY_MS * 2)
        runCurrent()
    }

    private suspend fun TestScope.setHasTrust() {
        if (SceneContainerFlag.isEnabled) {
            // Need to set up a collection for the authentication to be propagated.
            val unused by collectLastValue(kosmos.deviceUnlockedInteractor.deviceUnlockStatus)
            runCurrent()
            assertThat(
                    kosmos.authenticationInteractor.authenticate(
                        FakeAuthenticationRepository.DEFAULT_PIN
                    )
                )
                .isEqualTo(AuthenticationResult.SUCCEEDED)
        } else {
            keyguardRepository.setHasTrust(true)
            advanceTimeBy(UNLOCKED_DELAY_MS * 2) // wait for unlocked delay
        }
    }

    private fun TestScope.unlockDeviceAndEnterToGone() {
        val deviceUnlockStatus by
            collectLastValue(kosmos.deviceUnlockedInteractor.deviceUnlockStatus)

        kosmos.biometricUnlockInteractor.setBiometricUnlockState(
            unlockStateInt = BiometricUnlockController.MODE_DISMISS,
            biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
            userId = 0,
        )
        assertThat(deviceUnlockStatus?.isUnlocked).isTrue()
        sceneInteractor.changeScene(Scenes.Gone, "reason")
        runCurrent()
    }
}
