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

package com.android.systemui.deviceentry

import android.content.Context
import android.os.UserManager
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.lockPatternUtils
import com.android.systemui.Flags.FLAG_USER_PRESENT_BROADCAST
import com.android.systemui.SysuiTestCase
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.android.systemui.statusbar.policy.domain.interactor.deviceProvisioningInteractor
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.FakeUserRepository
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.util.initializationChecker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class DeviceEntryUserPresentStartableTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val userManager = mock(UserManager::class.java)

    private lateinit var underTest: DeviceEntryUserPresentStartable

    @Before
    fun setUp() {
        mContext.addMockSystemService(Context.USER_SERVICE, userManager)
        whenever(userManager.getProfileIdsWithDisabled(anyInt())).thenReturn(intArrayOf(USER_ID))
        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(false)

        underTest =
            DeviceEntryUserPresentStartable(
                context = mContext,
                backgroundScope = kosmos.backgroundScope,
                deviceEntryInteractor = kosmos.deviceEntryInteractor,
                selectedUserInteractor = kosmos.selectedUserInteractor,
                lockPatternUtils = kosmos.lockPatternUtils,
                userManager = userManager,
                powerInteractor = kosmos.powerInteractor,
                deviceProvisioningInteractor = kosmos.deviceProvisioningInteractor,
                keyguardInteractor = kosmos.keyguardInteractor,
                initializationChecker = kosmos.initializationChecker,
            )
    }

    @Test
    fun start_emitsUserPresent_whenBootComplete() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
        kosmos.sceneInteractor.snapToScene(
            Scenes.Gone,
            "snap to gone for DeviceEntryUserPresentStartableTest",
        )
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    fun start_defersUserPresent_untilBootComplete() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        underTest.start()
        runCurrent()

        kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
        kosmos.sceneInteractor.snapToScene(
            Scenes.Gone,
            "snap to gone for DeviceEntryUserPresentStartableTest",
        )
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(anyInt())

        underTest.onBootCompleted()
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenDisabled_emitsUserPresent_onWakingUp() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        whenever(kosmos.lockPatternUtils.isSecure(USER_ID)).thenReturn(true)
        kosmos.fakeKeyguardRepository.setSystemReady(true)
        runCurrent()
        verify(kosmos.lockPatternUtils, never()).userPresent(any())

        whenever(kosmos.lockPatternUtils.isLockScreenDisabled(USER_ID)).thenReturn(true)

        kosmos.powerInteractor.setAsleepForTest()
        runCurrent()
        kosmos.powerInteractor.setAwakeForTest()
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun deviceProvisioned_emitsUserPresent() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        whenever(kosmos.lockPatternUtils.isSecure(USER_ID)).thenReturn(true)
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(false)
        kosmos.fakeKeyguardRepository.setSystemReady(true)
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(any())

        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenDisabled_doesNotEmitUserPresent_onWakingUp_beforeSystemReady() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        kosmos.fakeKeyguardRepository.setSystemReady(false)
        kosmos.powerInteractor.setAwakeForTest()
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(any())

        kosmos.fakeKeyguardRepository.setSystemReady(true)
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenDisabled_emitsUserPresent_onSystemReady() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        kosmos.fakeKeyguardRepository.setSystemReady(false)
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        whenever(kosmos.lockPatternUtils.isLockScreenDisabled(USER_ID)).thenReturn(true)
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(any())

        kosmos.fakeKeyguardRepository.setSystemReady(true)
        runCurrent()

        verify(kosmos.lockPatternUtils).userPresent(USER_ID)
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenEnabled_doesNotEmitUserPresent_onSystemReady() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        kosmos.fakeKeyguardRepository.setSystemReady(false)
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        whenever(kosmos.lockPatternUtils.isLockScreenDisabled(USER_ID)).thenReturn(false)
        whenever(kosmos.lockPatternUtils.isSecure(USER_ID)).thenReturn(true)
        runCurrent()

        kosmos.fakeKeyguardRepository.setSystemReady(true)
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(any())
    }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenEnabled_notSecureAndNotProvisioned_emitsUserPresent_onSystemReady() =
        kosmos.runTest {
            kosmos.fakeUserRepository.asMainUser()
            kosmos.fakeKeyguardRepository.setSystemReady(false)
            underTest.start()
            underTest.onBootCompleted()
            runCurrent()

            whenever(kosmos.lockPatternUtils.isLockScreenDisabled(USER_ID)).thenReturn(false)
            whenever(kosmos.lockPatternUtils.isSecure(USER_ID)).thenReturn(false)
            kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(false)
            runCurrent()

            verify(kosmos.lockPatternUtils, never()).userPresent(any())

            kosmos.fakeKeyguardRepository.setSystemReady(true)
            runCurrent()

            verify(kosmos.lockPatternUtils).userPresent(USER_ID)
        }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun lockscreenEnabled_notSecureAndProvisioned_doesNotEmitUserPresent_onSystemReady() =
        kosmos.runTest {
            kosmos.fakeUserRepository.asMainUser()
            kosmos.fakeKeyguardRepository.setSystemReady(false)
            underTest.start()
            underTest.onBootCompleted()
            runCurrent()

            whenever(kosmos.lockPatternUtils.isLockScreenDisabled(USER_ID)).thenReturn(false)
            whenever(kosmos.lockPatternUtils.isSecure(USER_ID)).thenReturn(false)
            kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
            runCurrent()

            verify(kosmos.lockPatternUtils, never()).userPresent(any())

            kosmos.fakeKeyguardRepository.setSystemReady(true)
            runCurrent()

            verify(kosmos.lockPatternUtils, never()).userPresent(any())
        }

    @Test
    @EnableFlags(FLAG_USER_PRESENT_BROADCAST)
    fun alreadyProvisioned_doesNotEmitUserPresent_onBoot() = kosmos.runTest {
        kosmos.fakeUserRepository.asMainUser()
        kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        underTest.start()
        underTest.onBootCompleted()
        runCurrent()

        verify(kosmos.lockPatternUtils, never()).userPresent(anyInt())
    }

    companion object {
        private const val USER_ID = FakeUserRepository.MAIN_USER_ID
    }
}
