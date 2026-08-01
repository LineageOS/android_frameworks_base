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
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class NoUserRestrictionTest {

    private fun createOpContext(context: Context, userHandle: UserHandle = UserHandle.of(0)): ApiOperationContext {
        val mockApiContext = mock<ApiContext>()
        return ApiOperationContext(
            context = context,
            apiContext = mockApiContext,
            userHandle = userHandle,
            parameters = ValidatedKeyParameters.EMPTY,
        )
    }

    @Test
    fun restrictionNotEnforced_returnsAllowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { hasUserRestrictionForUser(eq(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT), any()) } doReturn false
            on { hasUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT) } doReturn false
        }

        val result =
            NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT)
                .evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun restrictionEnforced_returnsDisallowed() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { hasUserRestrictionForUser(eq(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT), any()) } doReturn true
            on { hasUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT) } doReturn true
        }

        val result =
            NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT)
                .evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext))
            .isEqualTo("User restriction '${UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT}' must not be set.")
    }

    @Test
    fun restrictionEnforced_withCustomReasonRes_returnsDisallowedWithCustomReason() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { hasUserRestrictionForUser(eq(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT), any()) } doReturn true
            on { hasUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT) } doReturn true
        }

        val customReasonRes = R.string.preconditions_description1
        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason"
        }

        val result =
            NoUserRestriction(
                UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT,
                reasonRes = customReasonRes,
            ).evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext)).isEqualTo("Custom Reason")
    }

    @Test
    fun restrictionEnforced_withCustomReasonString_returnsDisallowedWithCustomReason() = runTest {
        val mockUserManager = mock<UserManager>()
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserManager
        }
        mockUserManager.stub {
            on { hasUserRestrictionForUser(eq(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT), any()) } doReturn true
            on { hasUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT) } doReturn true
        }

        val result =
            NoUserRestriction(
                UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT,
                reasonString = "Custom Reason String",
            ).evaluate(createOpContext(mockContext))

        assertThat(result).isInstanceOf(EnterpriseRestriction::class.java)
        assertThat((result as EnterpriseRestriction).getReason(mockContext)).isEqualTo("Custom Reason String")
    }

    @Test
    fun userManagerNull_returnsAllowed() = runTest {
        val mockContext = mock<Context>()
        mockContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn null
        }

        val result =
            NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT)
                .evaluate(createOpContext(mockContext))

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun getDescription_returnsExpectedString() {
        val mockContext = mock<Context>()
        val precondition = NoUserRestriction(UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT)
        assertThat(precondition.getDescription(mockContext))
            .isEqualTo("User restriction '${UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT}' must not be set.")
    }
}
