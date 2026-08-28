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
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class HasProfileOfTypeTest {

    private fun createOpContext(context: Context): ApiOperationContext {
        val mockApiContext = mock<ApiContext>()
        return ApiOperationContext(context, mockApiContext, parameters = ValidatedKeyParameters.EMPTY)
    }

    private class TestHasProfileOfType(
        includeDisabled: Boolean = false,
        reasonRes: Int? = null,
        reasonString: String? = null,
        private val supported: Boolean = true,
        private val isTypeMatch: Boolean = true
    ) : HasProfileOfType(includeDisabled, reasonRes, reasonString) {

        override val isSupported: Boolean = supported

        override fun getDescription(context: Context): String = "Test description"

        override suspend fun isProfileOfType(
            context: Context,
            parentUserManager: UserManager,
            userHandle: UserHandle
        ): Boolean = isTypeMatch

        override fun buildDisallowed(context: Context, reason: String) =
            Custom(reason, Stability.UNSTABLE)

        override fun buildDisallowed(context: Context, reasonRes: Int) =
            Custom(reasonRes, Stability.UNSTABLE)
    }

    @Test
    fun init_bothReasonsProvided_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            TestHasProfileOfType(reasonRes = 123, reasonString = "Duplicate")
        }
    }

    @Test
    fun evaluate_notSupported_returnsDisallowed() = runTest {
        val mockContext = mock<Context>()
        val precondition = TestHasProfileOfType(supported = false, reasonString = "Not supported")
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("Not supported")
    }

    @Test
    fun evaluate_profileMatchesType_returnsAllowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0))
        }

        val precondition = TestHasProfileOfType(isTypeMatch = true)
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun evaluate_noMatchingProfileType_returnsDisallowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0))
        }

        val precondition = TestHasProfileOfType(isTypeMatch = false, reasonString = "No match")
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("No match")
    }

    @Test
    fun evaluate_includeDisabledTrue_queriesAllProfiles() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { userProfiles } doReturn emptyList()
            on { allProfiles } doReturn listOf(UserHandle.of(0))
        }

        val precondition = TestHasProfileOfType(includeDisabled = true, isTypeMatch = true)
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun evaluate_includeDisabledFalse_queriesUserProfilesOnly() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { userProfiles } doReturn emptyList()
            on { allProfiles } doReturn listOf(UserHandle.of(0))
        }

        val precondition =
            TestHasProfileOfType(
                includeDisabled = false,
                isTypeMatch = true,
                reasonString = "No active profile"
            )
        val result = precondition.evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("No active profile")
    }
}
