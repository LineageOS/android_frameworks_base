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

package com.android.systemui.accessibility.domain.interactor

import android.content.pm.UserInfo
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.model.NightDisplayState
import com.android.systemui.accessibility.data.repository.nightDisplayRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class NightDisplayButtonInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    private val Kosmos.underTest by Kosmos.Fixture { nightDisplayButtonInteractor }

    @Before
    fun setUp() {
        kosmos.fakeUserRepository.setUserInfos(USER_INFOS)
    }

    @Test
    fun nightDisplayState_tracksSelectedUser() =
        kosmos.runTest {
            val user100 = UserHandle.of(100)
            val user101 = UserHandle.of(101)

            whenever(nightDisplayRepository.nightDisplayState(eq(user100)))
                .thenReturn(flowOf(NightDisplayState(isActivated = false)))
            whenever(nightDisplayRepository.nightDisplayState(eq(user101)))
                .thenReturn(flowOf(NightDisplayState(isActivated = true)))

            fakeUserRepository.setSelectedUserInfo(USER_INFOS[0]) // user 100
            val state by collectLastValue(underTest.nightDisplayState)
            assertThat(state?.isActivated).isFalse()

            fakeUserRepository.setSelectedUserInfo(USER_INFOS[1]) // user 101
            assertThat(state?.isActivated).isTrue()
        }

    @Test
    fun nightDisplayState_returnsDefaultStateForNullUser() =
        kosmos.runTest {
            val user100 = UserHandle.of(100)

            whenever(nightDisplayRepository.nightDisplayState(eq(user100)))
                .thenReturn(flowOf(NightDisplayState(isActivated = false)))
            whenever(
                    nightDisplayRepository.nightDisplayState(
                        eq(UserHandle.of(UserHandle.USER_NULL))
                    )
                )
                .thenReturn(flowOf(NightDisplayState()))

            val state by collectLastValue(underTest.nightDisplayState)

            // Set selected user to USER_NULL
            val nullUserInfo = UserInfo(UserHandle.USER_NULL, "Null user", 0)
            fakeUserRepository.setUserInfos(USER_INFOS + nullUserInfo)
            fakeUserRepository.setSelectedUserInfo(nullUserInfo)
            assertThat(state).isEqualTo(NightDisplayState())

            // Set selected user to user 100
            fakeUserRepository.setSelectedUserInfo(USER_INFOS[0])
            assertThat(state?.isActivated).isFalse()
        }

    @Test
    fun nightDisplayState_specificUser() =
        kosmos.runTest {
            val user101 = UserHandle.of(101)

            whenever(nightDisplayRepository.nightDisplayState(eq(user101)))
                .thenReturn(flowOf(NightDisplayState(isActivated = true)))

            val state by collectLastValue(underTest.nightDisplayState(user101))
            assertThat(state?.isActivated).isTrue()
        }

    @Test
    fun setNightDisplayActivated_selectedUser() =
        kosmos.runTest {
            fakeUserRepository.setSelectedUserInfo(USER_INFOS[0]) // user 100

            underTest.setNightDisplayActivated(true)

            verify(nightDisplayRepository)
                .setNightDisplayActivated(eq(true), eq(UserHandle.of(100)))
        }

    @Test
    fun setNightDisplayActivated_specificUser() =
        kosmos.runTest {
            val user101 = UserHandle.of(101)

            underTest.setNightDisplayActivated(true, user101)

            verify(nightDisplayRepository).setNightDisplayActivated(eq(true), eq(user101))
        }

    @Test
    fun isNightLightButtonVisible_whenSelectedUserIsNull_isFalse() =
        kosmos.runTest {
            val visible by collectLastValue(underTest.isNightLightButtonVisible)

            // Set selected user to USER_NULL
            val nullUserInfo = UserInfo(UserHandle.USER_NULL, "Null user", 0)
            fakeUserRepository.setUserInfos(USER_INFOS + nullUserInfo)
            fakeUserRepository.setSelectedUserInfo(nullUserInfo)

            assertThat(visible).isFalse()
        }

    companion object {
        private val USER_INFOS =
            listOf(UserInfo(100, "First user", 0), UserInfo(101, "Second user", 0))
    }
}
