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
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.test.R
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class IsManagedProfileTest {

    private val realContext = ApplicationProvider.getApplicationContext<Context>()
    private val mockContext = mock<Context>()
    private val mockUserManager = mock<UserManager>()
    private val apiContext = mock<ApiContext>()

    private lateinit var apiOperationContext: ApiOperationContext

    @Before
    fun setUp() {
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        apiOperationContext = ApiOperationContext(
            context = mockContext,
            apiContext = apiContext,
            parameters = ValidatedKeyParameters.EMPTY
        )
    }

    @Test
    fun getDescription_returnsCorrectString() {
        assertThat(IsManagedProfile.getDescription(realContext))
            .isEqualTo("The selected profile must be managed.")
    }

    @Test
    fun evaluate_whenManagedProfile_returnsAllowed() = runTest {
        mockUserManager.stub {
            on { isManagedProfile } doReturn true
        }

        val result = IsManagedProfile.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun evaluate_whenNotManagedProfile_returnsCustomDisallowed_withDefaultReason() = runTest {
        mockUserManager.stub {
            on { isManagedProfile } doReturn false
        }

        val result = IsManagedProfile.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext))
            .isEqualTo("The selected profile must be managed.")
    }

    @Test
    fun evaluate_whenNotManagedProfile_returnsCustomDisallowed_withCustomReasonRes() = runTest {
        mockUserManager.stub {
            on { isManagedProfile } doReturn false
        }
        val customReasonRes = R.string.preconditions_description1
        val preconditionWithCustomReason = IsManagedProfile(reasonRes = customReasonRes)

        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason"
        }

        val result = preconditionWithCustomReason.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("Custom Reason")
    }

    @Test
    fun evaluate_whenNotManagedProfile_returnsCustomDisallowed_withCustomReasonString() = runTest {
        mockUserManager.stub {
            on { isManagedProfile } doReturn false
        }
        val preconditionWithCustomReason = IsManagedProfile(reasonString = "Custom Reason String")

        val result = preconditionWithCustomReason.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("Custom Reason String")
    }
}