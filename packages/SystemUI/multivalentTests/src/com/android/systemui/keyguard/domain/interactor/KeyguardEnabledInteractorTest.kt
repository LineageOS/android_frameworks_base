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
 *
 */

package com.android.systemui.keyguard.domain.interactor

import android.content.pm.UserInfo
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.internal.widget.lockPatternUtils
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.data.model.contains
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.Transition
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.whenever

@SmallTest
@EnableSceneContainer
@RunWith(AndroidJUnit4::class)
class KeyguardEnabledInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val underTest = kosmos.keyguardEnabledInteractor

    @Test
    fun keyguardDisabledByLockPatternUtils_updatesOnTransitionToKeyguardScenes() = kosmos.runTest {
        val keyguardScenes =
            listOf(
                Scenes.Lockscreen,
                Scenes.Dream,
                Scenes.Communal,
                Scenes.Occluded,
                Scenes.Supervision,
            )

        for (scene in keyguardScenes) {
            biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )

            val transitionStateFlow =
                MutableStateFlow<ObservableTransitionState>(
                    ObservableTransitionState.Idle(Scenes.Lockscreen)
                )
            sceneInteractor.setTransitionState(transitionStateFlow)
            transitionStateFlow.value = ObservableTransitionState.Idle(Scenes.Gone)

            whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
            underTest.start()

            val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
            assertThat(isKeyguardEnabled).isTrue()

            // Now disable as if by ADB
            whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)

            // Then next transition to a keyguard scene should refresh this value
            transitionStateFlow.value =
                ObservableTransitionState.Transition(
                    fromScene = Scenes.Gone,
                    toScene = scene,
                    currentScene = flowOf(Scenes.Gone),
                    progress = flowOf(0.1f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            runCurrent()
            assertThat(isKeyguardEnabled).isFalse()
        }
    }

    @Test
    fun keyguardDisabledByLockPatternUtils_updatesOnIdleOnKeyguardScenes() = kosmos.runTest {
        val keyguardScenes =
            listOf(
                Scenes.Lockscreen,
                Scenes.Dream,
                Scenes.Communal,
                Scenes.Occluded,
                Scenes.Supervision,
            )

        for (scene in keyguardScenes) {
            biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )

            val transitionStateFlow =
                MutableStateFlow<ObservableTransitionState>(
                    ObservableTransitionState.Idle(Scenes.Lockscreen)
                )
            sceneInteractor.setTransitionState(transitionStateFlow)
            transitionStateFlow.value = ObservableTransitionState.Idle(Scenes.Gone)

            whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
            underTest.start()

            val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
            assertThat(isKeyguardEnabled).isTrue()

            // Now disable as if by ADB
            whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)

            // Then idling on a keyguard scene should refresh this value
            transitionStateFlow.value = ObservableTransitionState.Idle(scene)
            runCurrent()
            assertThat(isKeyguardEnabled).isFalse()
        }
    }

    @Test
    fun keyguardDisabledByLockPatternUtils_doesNotUpdateOnTransitionToNonKeyguardScenes() =
        kosmos.runTest {
            val nonKeyguardScenes = listOf(Scenes.Shade, Scenes.QuickSettings)

            for (scene in nonKeyguardScenes) {
                biometricUnlockInteractor.setBiometricUnlockState(
                    unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                    biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                    userId = 0,
                )

                val transitionStateFlow =
                    MutableStateFlow<ObservableTransitionState>(
                        ObservableTransitionState.Idle(Scenes.Lockscreen)
                    )
                sceneInteractor.setTransitionState(transitionStateFlow)
                transitionStateFlow.value = ObservableTransitionState.Idle(Scenes.Gone)

                whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
                underTest.start()

                val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
                assertThat(isKeyguardEnabled).isTrue()

                // Now disable as if by ADB
                whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)

                // Transition to a non-keyguard scene should NOT refresh this value
                transitionStateFlow.value =
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = scene,
                        currentScene = flowOf(Scenes.Gone),
                        progress = flowOf(0.1f),
                        isInitiatedByUserInput = false,
                        isUserInputOngoing = flowOf(false),
                    )
                runCurrent()
                assertThat(isKeyguardEnabled).isTrue()
            }
        }

    @Test
    fun keyguardDisabledByLockPatternUtils_doesNotUpdateOnIdleOnNonKeyguardScenes() =
        kosmos.runTest {
            val nonKeyguardScenes = listOf(Scenes.Shade, Scenes.QuickSettings)

            for (scene in nonKeyguardScenes) {
                biometricUnlockInteractor.setBiometricUnlockState(
                    unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                    biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                    userId = 0,
                )

                val transitionStateFlow =
                    MutableStateFlow<ObservableTransitionState>(
                        ObservableTransitionState.Idle(Scenes.Lockscreen)
                    )
                sceneInteractor.setTransitionState(transitionStateFlow)
                transitionStateFlow.value = ObservableTransitionState.Idle(Scenes.Gone)

                whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
                underTest.start()

                val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
                assertThat(isKeyguardEnabled).isTrue()

                // Now disable as if by ADB
                whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)

                // Idling on a non-keyguard scene should NOT refresh this value
                transitionStateFlow.value = ObservableTransitionState.Idle(scene)
                runCurrent()
                assertThat(isKeyguardEnabled).isTrue()
            }
        }

    @Test
    fun keyguardDisabledByLockPatternUtils_updates_onSwitchToUserWithNoLockscreen() =
        kosmos.runTest {
            fakeUserRepository.setUserInfos(listOf(systemUser, primaryUser))
            fakeUserRepository.setSelectedUserInfo(primaryUser)

            biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )

            underTest.start()

            val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
            assertThat(isKeyguardEnabled).isTrue()

            // Now switch to a user that has lockscreen disabled as if by Settings -> None security
            whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)
            fakeUserRepository.setSelectedUserInfo(systemUser)

            runCurrent()
            assertThat(isKeyguardEnabled).isFalse()
        }

    @Test
    fun keyguardDisabledByLockPatternUtils_updates_onSwitchToUserWithLockscreen() = kosmos.runTest {
        fakeUserRepository.setUserInfos(listOf(systemUser, primaryUser))
        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)
        fakeUserRepository.setSelectedUserInfo(systemUser)

        biometricUnlockInteractor.setBiometricUnlockState(
            unlockStateInt = BiometricUnlockController.MODE_DISMISS,
            biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
            userId = 0,
        )

        underTest.start()

        val isKeyguardEnabled by collectLastValue(underTest.isKeyguardEnabled)
        assertThat(isKeyguardEnabled).isFalse()

        // Now switch to a user that has lockscreen enabled
        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
        fakeUserRepository.setSelectedUserInfo(primaryUser)

        runCurrent()
        assertThat(isKeyguardEnabled).isTrue()
    }

    @Test
    fun keyguardEnabledRightNow_isEnabled() = kosmos.runTest {
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)

        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
        assertThat(underTest.isKeyguardEnabledRightNow()).isTrue()
    }

    @Test
    fun keyguardEnabledRightNow_isNotEnabled() = kosmos.runTest {
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)

        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)
        assertThat(underTest.isKeyguardEnabledRightNow()).isFalse()
    }

    @Test
    fun keyguardEnabledRightNow_disabledThroughKeyguardService() = kosmos.runTest {
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)

        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(true)
        assertThat(underTest.isKeyguardEnabledRightNow()).isFalse()

        whenever(lockPatternUtils.isLockScreenDisabled(anyInt())).thenReturn(false)
        assertThat(underTest.isKeyguardEnabledRightNow()).isFalse()
    }

    @Test
    fun showKeyguardWhenReenabled_isTrue_whenAsleepAndKeyguardDisabledWithSecureUser() =
        kosmos.runTest {
            val showKeyguardWhenReenabled by collectValues(underTest.showKeyguardWhenReenabled)
            assertThat(showKeyguardWhenReenabled).isEmpty()

            // GIVEN authentication method is secure
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            // GIVEN a device that is unlocked and in Gone scene
            setSceneTransition(ObservableTransitionState.Idle(Scenes.Gone), unlockDevice = true)

            // GIVEN keyguard is disabled, the initial value will become true
            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)
            assertThat(showKeyguardWhenReenabled.size).isEqualTo(1)
            assertThat(showKeyguardWhenReenabled[0]).isTrue()

            // WHEN the device goes to sleep, another true value needs to be emitted
            kosmos.powerInteractor.setAsleepForTest()

            // THEN we should show the keyguard when it's re-enabled
            assertThat(showKeyguardWhenReenabled.size).isEqualTo(2)
            assertThat(showKeyguardWhenReenabled[1]).isTrue()
        }

    @Test
    fun showKeyguardWhenReenabled_doesNotEmit_whenAsleepAndKeyguardEnabled() = kosmos.runTest {
        val showKeyguardWhenReenabled by collectLastValue(underTest.showKeyguardWhenReenabled)
        assertThat(showKeyguardWhenReenabled).isNull()

        // GIVEN keyguard is enabled
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)

        // GIVEN authentication method is secure
        fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)

        // GIVEN a device that is unlocked and in Gone scene
        setSceneTransition(ObservableTransitionState.Idle(Scenes.Gone), unlockDevice = true)

        // WHEN the device goes to sleep
        powerInteractor.setAsleepForTest()

        // THEN sleeping should not have any impact on keyguard enabled state
        assertThat(showKeyguardWhenReenabled).isNull()
    }

    @Test
    fun showKeyguardWhenReenabled_doesNotEmit_whenAsleepAndKeyguardDisabledWithInsecureUser() =
        kosmos.runTest {
            // GIVEN authentication method is insecure
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)

            // GIVEN a device that is unlocked and in Gone scene
            setSceneTransition(ObservableTransitionState.Idle(Scenes.Gone), unlockDevice = true)

            val showKeyguardWhenReenabled by collectValues(underTest.showKeyguardWhenReenabled)
            // Insecure auth should send false to clear any prior value
            assertThat(showKeyguardWhenReenabled[0]).isFalse()

            // GIVEN keyguard is disabled, another coroutine will set the value to true
            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)

            assertThat(showKeyguardWhenReenabled.size).isEqualTo(2)
            assertThat(showKeyguardWhenReenabled[1]).isTrue()

            // WHEN the device goes to sleep
            powerInteractor.setAsleepForTest()

            // THEN sleeping should not have any impact on keyguard enabled state
            assertThat(showKeyguardWhenReenabled.size).isEqualTo(2)
        }

    companion object {
        private val systemUser =
            UserInfo(
                /* id =*/ 0,
                "system user",
                /* iconPath =*/ null,
                UserInfo.FLAG_SYSTEM,
                UserManager.USER_TYPE_SYSTEM_HEADLESS,
            )

        private val primaryUser =
            UserInfo(
                /* id =*/ 10,
                "user with lockscreen",
                UserInfo.FLAG_FULL or UserInfo.FLAG_PRIMARY,
            )
    }
}
