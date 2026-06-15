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

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.HardwareUnsupported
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
class DeviceIsNotLowRamTest {

    private val realContext = ApplicationProvider.getApplicationContext<Context>()
    private val mockContext = mock<Context>()
    private val mockActivityManager = mock<ActivityManager>()
    private val apiContext = mock<ApiContext>()

    private lateinit var apiOperationContext: ApiOperationContext

    @Before
    fun setUp() {
        mockContext.stub {
            on { getSystemService(ActivityManager::class.java) } doReturn mockActivityManager
        }
        apiOperationContext = ApiOperationContext(
            context = mockContext,
            apiContext = apiContext,
            parameters = ValidatedKeyParameters.EMPTY
        )
    }

    @Test
    fun getDescription_returnsCorrectString() {
        assertThat(DeviceIsNotLowRam.getDescription(realContext))
            .isEqualTo("The device must not be a low-RAM device.")
    }

    @Test
    fun evaluate_whenNotLowRam_returnsAllowed() = runTest {
        mockActivityManager.stub {
            on { isLowRamDevice } doReturn false
        }

        val result = DeviceIsNotLowRam.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun evaluate_whenLowRam_returnsHardwareUnsupported_withDefaultReason() = runTest {
        mockActivityManager.stub {
            on { isLowRamDevice } doReturn true
        }

        val result = DeviceIsNotLowRam.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(mockContext))
            .isEqualTo("The device must not be a low-RAM device.")
    }

    @Test
    fun evaluate_whenLowRam_returnsHardwareUnsupported_withCustomReasonRes() = runTest {
        mockActivityManager.stub {
            on { isLowRamDevice } doReturn true
        }
        val customReasonRes = R.string.preconditions_description1
        val preconditionWithCustomReason = DeviceIsNotLowRam(reasonRes = customReasonRes)

        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason"
        }

        val result = preconditionWithCustomReason.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(mockContext)).isEqualTo("Custom Reason")
    }

    @Test
    fun evaluate_whenLowRam_returnsHardwareUnsupported_withCustomReasonString() = runTest {
        mockActivityManager.stub {
            on { isLowRamDevice } doReturn true
        }
        val preconditionWithCustomReason = DeviceIsNotLowRam(reasonString = "Custom Reason String")

        val result = preconditionWithCustomReason.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(mockContext)).isEqualTo("Custom Reason String")
    }

    @Test
    fun evaluate_whenActivityManagerNull_returnsHardwareUnsupported() = runTest {
        mockContext.stub {
            on { getSystemService(ActivityManager::class.java) } doReturn null
        }

        val result = DeviceIsNotLowRam.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
    }
}
