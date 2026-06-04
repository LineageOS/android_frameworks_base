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

package com.android.settingslib.metadata.preferencesapi.preconditions.reusable

import android.content.Context
import android.os.UserHandle
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.test.R
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class WorkProfileIsTurnedOnTest {

    private fun createOpContext(context: Context): ApiOperationContext {
        val mockApiContext = mock<ApiContext>()
        return ApiOperationContext(context, mockApiContext, parameters = ValidatedKeyParameters.EMPTY)
    }

    @Test
    fun noManagedProfile_returnsDisallowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0))
            on { isManagedProfile(0) } doReturn false
        }

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext))
            .isEqualTo("The work profile must be turned on.")
    }

    @Test
    fun quietModeEnabled_returnsDisallowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }

        val mockWorkProfile = UserHandle.of(10)
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0), mockWorkProfile)
            on { isManagedProfile(0) } doReturn false
            on { isManagedProfile(10) } doReturn true
            on { isQuietModeEnabled(mockWorkProfile) } doReturn true
        }

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext))
            .isEqualTo("The work profile must be turned on.")
    }

    @Test
    fun active_returnsAllowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }

        val mockWorkProfile = UserHandle.of(10)
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0), mockWorkProfile)
            on { isManagedProfile(0) } doReturn false
            on { isManagedProfile(10) } doReturn true
            on { isQuietModeEnabled(mockWorkProfile) } doReturn false
        }

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun quietModeEnabled_withCustomReasonRes_returnsDisallowedWithCustomReason() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }

        val mockWorkProfile = UserHandle.of(10)
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0), mockWorkProfile)
            on { isManagedProfile(0) } doReturn false
            on { isManagedProfile(10) } doReturn true
            on { isQuietModeEnabled(mockWorkProfile) } doReturn true
        }

        val customReasonRes = R.string.preconditions_description1
        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason"
        }

        val result = WorkProfileIsTurnedOn(reasonRes = customReasonRes).evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext)).isEqualTo("Custom Reason")
    }

    @Test
    fun quietModeEnabled_withCustomReasonString_returnsDisallowedWithCustomReason() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }

        val mockWorkProfile = UserHandle.of(10)
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0), mockWorkProfile)
            on { isManagedProfile(0) } doReturn false
            on { isManagedProfile(10) } doReturn true
            on { isQuietModeEnabled(mockWorkProfile) } doReturn true
        }

        val result = WorkProfileIsTurnedOn(reasonString = "Custom Reason String").evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext)).isEqualTo("Custom Reason String")
    }
}
