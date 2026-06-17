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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class HasPrivateProfileTest {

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
        assertThat(HasPrivateProfile.getDescription(realContext))
            .isEqualTo("The device must have a private profile.")
    }

    @Test
    fun evaluate_noPrivateProfile_returnsCustomDisallowed() = runTest {
        mockUserManager.stub {
            on { userProfiles } doReturn listOf(UserHandle.of(0))
        }

        val mockUserContext = mock<Context>()
        val mockUserUserManager = mock<UserManager>()

        mockContext.stub {
            on { createContextAsUser(any(), anyInt()) } doReturn mockUserContext
        }
        mockUserContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockUserUserManager
        }
        mockUserUserManager.stub {
            on { isPrivateProfile } doReturn false
        }

        val result = HasPrivateProfile.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext))
            .isEqualTo("The device must have a private profile.")
    }

    @Test
    fun evaluate_hasPrivateProfile_returnsAllowed() = runTest {
        val parentUser = UserHandle.of(0)
        val privateProfileUser = UserHandle.of(10)

        mockUserManager.stub {
            on { userProfiles } doReturn listOf(parentUser, privateProfileUser)
        }

        val mockParentContext = mock<Context>()
        val mockParentUserManager = mock<UserManager>()
        mockParentContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockParentUserManager
        }
        mockParentUserManager.stub {
            on { isPrivateProfile } doReturn false
        }

        val mockPrivateContext = mock<Context>()
        val mockPrivateUserManager = mock<UserManager>()
        mockPrivateContext.stub {
            on { getSystemService(UserManager::class.java) } doReturn mockPrivateUserManager
        }
        mockPrivateUserManager.stub {
            on { isPrivateProfile } doReturn true
        }

        mockContext.stub {
            on { createContextAsUser(parentUser, 0) } doReturn mockParentContext
            on { createContextAsUser(privateProfileUser, 0) } doReturn mockPrivateContext
        }

        val result = HasPrivateProfile.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun init_withBothReasons_throwsIllegalArgumentException() {
        val exception = assertThrows(IllegalArgumentException::class.java) {
            HasPrivateProfile(reasonRes = 123, reasonString = "Custom Reason")
        }
        assertThat(exception.message).isEqualTo("Cannot provide both reasonRes and reasonString")
    }
}
