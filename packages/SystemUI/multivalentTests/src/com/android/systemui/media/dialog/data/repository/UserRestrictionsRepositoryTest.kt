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

package com.android.systemui.media.dialog.data.repository

import android.content.Intent
import android.content.pm.UserInfo
import android.os.UserManager
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class UserRestrictionsRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope
    private val userManager = kosmos.userManager
    private val broadcastDispatcher = kosmos.broadcastDispatcher

    private lateinit var repository: UserRestrictionsRepository

    private fun createRepository(): UserRestrictionsRepository =
        UserRestrictionsRepository(
            userManager = userManager,
            userRepository = kosmos.fakeUserRepository,
            broadcastDispatcher = broadcastDispatcher,
            backgroundDispatcher = testDispatcher,
        )

    @Test
    fun isVolumeAdjustmentRestricted_emitsInitialState() =
        testScope.runTest {
            val userHandle = kosmos.fakeUserRepository.getSelectedUserInfo().userHandle
            userManager.stub {
                on {
                    hasUserRestrictionForUser(
                        eq(UserManager.DISALLOW_ADJUST_VOLUME),
                        eq(userHandle),
                    )
                } doReturn true
            }
            repository = createRepository()

            val isRestricted by collectLastValue(repository.isVolumeAdjustmentRestricted())
            runCurrent()

            assertThat(isRestricted).isTrue()
        }

    @Test
    fun isVolumeAdjustmentRestricted_updatesOnBroadcast() =
        testScope.runTest {
            val userHandle = kosmos.fakeUserRepository.getSelectedUserInfo().userHandle
            userManager.stub {
                on {
                    hasUserRestrictionForUser(
                        eq(UserManager.DISALLOW_ADJUST_VOLUME),
                        eq(userHandle),
                    )
                } doReturn false
            }
            repository = createRepository()
            val isRestricted by collectLastValue(repository.isVolumeAdjustmentRestricted())
            runCurrent()
            assertThat(isRestricted).isFalse()

            userManager.stub {
                on {
                    hasUserRestrictionForUser(
                        eq(UserManager.DISALLOW_ADJUST_VOLUME),
                        eq(userHandle),
                    )
                } doReturn true
            }

            val intent = Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED)
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, intent)
            runCurrent()

            assertThat(isRestricted).isTrue()
        }

    @Test
    fun isVolumeAdjustmentRestricted_updatesOnUserChange() =
        testScope.runTest {
            val primaryUser = kosmos.fakeUserRepository.getSelectedUserInfo()
            val secondaryUser = UserInfo(/* id= */ 10, "secondary", /* flags= */ 0)
            kosmos.fakeUserRepository.setUserInfos(listOf(primaryUser, secondaryUser))

            userManager.stub {
                on {
                    hasUserRestrictionForUser(
                        eq(UserManager.DISALLOW_ADJUST_VOLUME),
                        eq(primaryUser.userHandle),
                    )
                } doReturn false

                on {
                    hasUserRestrictionForUser(
                        eq(UserManager.DISALLOW_ADJUST_VOLUME),
                        eq(secondaryUser.userHandle),
                    )
                } doReturn true
            }

            repository = createRepository()
            val isRestricted by collectLastValue(repository.isVolumeAdjustmentRestricted())
            runCurrent()

            assertThat(isRestricted).isFalse()

            kosmos.fakeUserRepository.setSelectedUserInfo(secondaryUser)
            runCurrent()

            assertThat(isRestricted).isTrue()
        }
}
