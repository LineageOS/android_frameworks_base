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

package com.android.systemui.notifications.intelligence.rules.data.repository

import android.app.notificationManager
import android.app.people.mockIPeopleManager
import android.content.ContentResolver
import android.content.Context
import android.content.applicationContext
import android.content.pm.UserInfo
import android.os.UserHandle
import android.os.userManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.model.SelectedUserModel
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class PerUserServicesRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by
        Kosmos.Fixture {
            PerUserServicesRepositoryImpl(
                applicationContext = context,
                backgroundScope,
                fakeUserRepository,
                startingNotificationManager = notificationManager,
                startingPeopleManager = mockIPeopleManager,
                startingUserManager = userManager,
            )
        }

    @Test
    @EnableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun flagEnabled_selectedUserChanges_allOtherValuesChange() =
        kosmos.runTest {
            underTest.start()

            val startingNotificationManager = notificationManager
            val startingPeopleManager = mockIPeopleManager
            val startingUserManager = userManager

            val newUserMockContext = mock<Context>()
            val newUserMockContentResolver = mock<ContentResolver>()
            whenever(newUserMockContext.contentResolver).thenReturn(newUserMockContentResolver)
            context.prepareCreateContextAsUser(UserHandle.of(12), newUserMockContext)
            fakeUserRepository.selectedUser.value =
                SelectedUserModel(
                    UserInfo(12, "selected user", 0),
                    SelectionStatus.SELECTION_COMPLETE,
                )

            assertThat(underTest.currentUserContext).isEqualTo(newUserMockContext)
            assertThat(underTest.contentResolver).isEqualTo(newUserMockContentResolver)
            assertThat(underTest.notificationManager).isNotEqualTo(startingNotificationManager)
            assertThat(underTest.peopleManager).isNotEqualTo(startingPeopleManager)
            assertThat(underTest.userManager).isNotEqualTo(startingUserManager)
        }

    @Test
    @DisableFlags(NmContextualDisplayLaunch.FLAG_NAME)
    fun flagDisabled_noUpdatesMade() =
        kosmos.runTest {
            underTest.start()

            assertThat(underTest.currentUserContext).isEqualTo(applicationContext)
            assertThat(underTest.contentResolver).isEqualTo(applicationContext.contentResolver)
            assertThat(underTest.notificationManager).isEqualTo(notificationManager)
            assertThat(underTest.peopleManager).isEqualTo(mockIPeopleManager)
            assertThat(underTest.userManager).isEqualTo(userManager)

            fakeUserRepository.selectedUser.value =
                SelectedUserModel(
                    UserInfo(12, "selected user", 0),
                    SelectionStatus.SELECTION_COMPLETE,
                )

            // Assert values are the same because the flag is off
            assertThat(underTest.currentUserContext).isEqualTo(applicationContext)
            assertThat(underTest.contentResolver).isEqualTo(applicationContext.contentResolver)
            assertThat(underTest.notificationManager).isEqualTo(notificationManager)
            assertThat(underTest.peopleManager).isEqualTo(mockIPeopleManager)
            assertThat(underTest.userManager).isEqualTo(userManager)
        }
}
