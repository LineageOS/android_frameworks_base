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

package com.android.settingslib.metadata.preferencesapi.preconditions

import android.content.Context
import android.os.UserHandle
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@RunWith(AndroidJUnit4::class)
class WorkProfileIsTurnedOnTest {

    private fun createOpContext(context: Context): ApiOperationContext {
        val mockApiContext = mock(ApiContext::class.java)
        return ApiOperationContext(context, mockApiContext, parameters = ValidatedKeyParameters.EMPTY)
    }

    @Test
    fun noManagedProfile_returnsDisallowed() = runTest {
        val mockUserManager = mock(UserManager::class.java)
        val mockContext = mock(Context::class.java)
        whenever(mockContext.getSystemService(UserManager::class.java)).thenReturn(mockUserManager)
        whenever(mockUserManager.userProfiles).thenReturn(listOf(UserHandle.of(0)))
        whenever(mockUserManager.isManagedProfile(0)).thenReturn(false)

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext))
            .isEqualTo("The work profile must be turned on.")
    }

    @Test
    fun quietModeEnabled_returnsDisallowed() = runTest {
        val mockUserManager = mock(UserManager::class.java)
        val mockContext = mock(Context::class.java)
        whenever(mockContext.getSystemService(UserManager::class.java)).thenReturn(mockUserManager)

        val mockWorkProfile = UserHandle.of(10)
        whenever(mockUserManager.userProfiles).thenReturn(listOf(UserHandle.of(0), mockWorkProfile))
        whenever(mockUserManager.isManagedProfile(0)).thenReturn(false)
        whenever(mockUserManager.isManagedProfile(10)).thenReturn(true)
        whenever(mockUserManager.isQuietModeEnabled(mockWorkProfile)).thenReturn(true)

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext))
            .isEqualTo("The work profile must be turned on.")
    }

    @Test
    fun active_returnsAllowed() = runTest {
        val mockUserManager = mock(UserManager::class.java)
        val mockContext = mock(Context::class.java)
        whenever(mockContext.getSystemService(UserManager::class.java)).thenReturn(mockUserManager)

        val mockWorkProfile = UserHandle.of(10)
        whenever(mockUserManager.userProfiles).thenReturn(listOf(UserHandle.of(0), mockWorkProfile))
        whenever(mockUserManager.isManagedProfile(0)).thenReturn(false)
        whenever(mockUserManager.isManagedProfile(10)).thenReturn(true)
        whenever(mockUserManager.isQuietModeEnabled(mockWorkProfile)).thenReturn(false)

        val result = WorkProfileIsTurnedOn.evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }
}
