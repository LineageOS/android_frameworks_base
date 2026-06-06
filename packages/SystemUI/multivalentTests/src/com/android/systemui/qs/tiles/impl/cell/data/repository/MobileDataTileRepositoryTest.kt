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

package com.android.systemui.qs.tiles.impl.cell.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.settings.FakeUserFileManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MobileDataTileRepositoryTest : SysuiTestCase() {

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val userFileManager = FakeUserFileManager()

    private val underTest = MobileDataTileRepositoryImpl(userFileManager, testDispatcher)

    @Test
    fun isDontAskAgainEnabled_defaultIsFalse() =
        testScope.runTest {
            val result = underTest.isDontAskAgainEnabled(USER_ID_1)
            assertThat(result).isFalse()
        }

    @Test
    fun setDontAskAgainEnabled_true_isDontAskAgainEnabledReturnsTrue() =
        testScope.runTest {
            underTest.setDontAskAgainEnabled(USER_ID_1, true)

            val result = underTest.isDontAskAgainEnabled(USER_ID_1)
            assertThat(result).isTrue()
        }

    @Test
    fun setDontAskAgainEnabled_false_isDontAskAgainEnabledReturnsFalse() =
        testScope.runTest {
            underTest.setDontAskAgainEnabled(USER_ID_1, true)
            underTest.setDontAskAgainEnabled(USER_ID_1, false)

            val result = underTest.isDontAskAgainEnabled(USER_ID_1)
            assertThat(result).isFalse()
        }

    @Test
    fun setDontAskAgainEnabled_trueForOneUser_remainsFalseForAnotherUser() =
        testScope.runTest {
            underTest.setDontAskAgainEnabled(USER_ID_1, true)

            val resultUser2 = underTest.isDontAskAgainEnabled(USER_ID_2)
            assertThat(resultUser2).isFalse()
        }

    private companion object {
        const val USER_ID_1 = 10
        const val USER_ID_2 = 11
    }
}
