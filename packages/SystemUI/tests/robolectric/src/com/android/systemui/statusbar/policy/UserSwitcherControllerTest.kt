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

package com.android.systemui.statusbar.policy

import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.statusbar.policy.data.repository.fakeUserSetupRepository
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class UserSwitcherControllerTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    @Before
    fun setUp() {
        kosmos.fakeUserSetupRepository.setUserSetUp(true)
    }

    @Test
    fun exitGuestUser_logoutEnabled_callsLogOut() = kosmos.runTest {
        fakeUserRepository.setUserManagerLogoutEnabled(true)

        userSwitcherController.exitGuestUser(10, 0, false)

        assertThat(fakeUserRepository.logOutWithUserManagerCallCount).isEqualTo(1)
    }

    @Test
    fun exitGuestUser_logoutDisabled_avoidsLogOut() = kosmos.runTest {
        fakeUserRepository.setUserManagerLogoutEnabled(false)

        userSwitcherController.exitGuestUser(10, 0, false)

        assertThat(fakeUserRepository.logOutWithUserManagerCallCount).isEqualTo(0)
    }
}
