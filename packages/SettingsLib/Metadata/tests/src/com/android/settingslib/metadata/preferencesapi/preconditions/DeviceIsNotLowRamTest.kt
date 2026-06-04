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

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@RunWith(AndroidJUnit4::class)
class DeviceIsNotLowRamTest {

    private val realContext = ApplicationProvider.getApplicationContext<Context>()
    private val mockContext = mock(Context::class.java)
    private val mockActivityManager = mock(ActivityManager::class.java)
    private val apiContext = mock(ApiContext::class.java)

    private lateinit var apiOperationContext: ApiOperationContext
    private val precondition = DeviceIsNotLowRam()

    @Before
    fun setUp() {
        whenever(mockContext.getSystemService(ActivityManager::class.java))
            .thenReturn(mockActivityManager)
        apiOperationContext = ApiOperationContext(
            context = mockContext,
            apiContext = apiContext,
            parameters = ValidatedKeyParameters.EMPTY
        )
    }

    @Test
    fun getDescription_returnsCorrectString() {
        assertThat(precondition.getDescription(realContext))
            .isEqualTo("The device must not be a low-RAM device.")
    }

    @Test
    fun evaluate_whenNotLowRam_returnsAllowed() = runTest {
        whenever(mockActivityManager.isLowRamDevice).thenReturn(false)

        val result = precondition.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun evaluate_whenLowRam_returnsHardwareUnsupported() = runTest {
        whenever(mockActivityManager.isLowRamDevice).thenReturn(true)

        val result = precondition.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
        assertThat((result as HardwareUnsupported).getReason(mockContext))
            .isEqualTo("The device must not be a low-RAM device.")
    }

    @Test
    fun evaluate_whenActivityManagerNull_returnsHardwareUnsupported() = runTest {
        whenever(mockContext.getSystemService(ActivityManager::class.java)).thenReturn(null)

        val result = precondition.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(HardwareUnsupported::class.java)
    }
}
