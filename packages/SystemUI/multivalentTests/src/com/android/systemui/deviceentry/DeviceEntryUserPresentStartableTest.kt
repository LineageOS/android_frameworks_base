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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.internal.widget.lockPatternUtils
import com.android.systemui.SysuiTestCase
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.FakeUserRepository
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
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

        underTest =
            DeviceEntryUserPresentStartable(
                context = mContext,
                backgroundScope = kosmos.backgroundScope,
                deviceEntryInteractor = kosmos.deviceEntryInteractor,
                selectedUserInteractor = kosmos.selectedUserInteractor,
                lockPatternUtils = kosmos.lockPatternUtils,
                userManager = userManager,
            )
    }

    @Test
    fun start_emitsUserPresent_whenBootComplete() =
        kosmos.runTest {
            kosmos.fakeUserRepository.asMainUser()
            underTest.start()
            underTest.onBootCompleted()
            runCurrent()

            kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
            runCurrent()

            sceneInteractor.changeScene(
                Scenes.Gone,
                "Switching to gone for DeviceEntryUserPresentStartableTest",
            )
            sceneInteractor.setTransitionState(flowOf(ObservableTransitionState.Idle(Scenes.Gone)))
            runCurrent()

            verify(kosmos.lockPatternUtils).userPresent(USER_ID)
        }

    @Test
    fun start_defersUserPresent_untilBootComplete() =
        kosmos.runTest {
            kosmos.fakeUserRepository.asMainUser()
            underTest.start()
            runCurrent()

            kosmos.fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
            sceneInteractor.changeScene(
                Scenes.Gone,
                "Switching to gone for DeviceEntryUserPresentStartableTest",
            )
            sceneInteractor.setTransitionState(flowOf(ObservableTransitionState.Idle(Scenes.Gone)))
            runCurrent()

            verify(kosmos.lockPatternUtils, never()).userPresent(anyInt())

            underTest.onBootCompleted()
            runCurrent()

            verify(kosmos.lockPatternUtils).userPresent(USER_ID)
        }

    companion object {
        private const val USER_ID = FakeUserRepository.MAIN_USER_ID
    }
}
