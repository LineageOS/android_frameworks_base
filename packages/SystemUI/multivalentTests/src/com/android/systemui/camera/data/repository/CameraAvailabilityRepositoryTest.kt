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

package com.android.systemui.camera.data.repository

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Handler
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class CameraAvailabilityRepositoryTest : SysuiTestCase() {

    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()

    private val testUser = UserHandle.of(6)
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var devicePolicyManager: DevicePolicyManager
    @Mock private lateinit var mockContext: Context

    private lateinit var underTest: CameraAvailabilityRepositoryImpl

    @Before
    fun setUp() {
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        whenever(packageManager.resolveActivityAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(ResolveInfo())

        underTest =
            CameraAvailabilityRepositoryImpl(
                mockContext,
                packageManager,
                devicePolicyManager,
                Handler(context.mainLooper),
                kosmos.testDispatcher,
            )
    }

    @Test
    fun available_whenConditionsMet() = testScope.runTest {
        val latest by collectLastValue(underTest.cameraCanLaunchAndNotDisabledByAdmin(testUser))
        assertThat(latest).isTrue()
    }

    @Test
    fun unavailable_whenDisabledByAdmin() = testScope.runTest {
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(true)

        val latest by collectLastValue(underTest.cameraCanLaunchAndNotDisabledByAdmin(testUser))
        assertThat(latest).isFalse()
    }

    @Test
    fun unavailable_whenNoResolvingActivity() = testScope.runTest {
        whenever(packageManager.resolveActivityAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(null)

        val latest by collectLastValue(underTest.cameraCanLaunchAndNotDisabledByAdmin(testUser))
        assertThat(latest).isFalse()
    }

    @Test
    fun updates_whenBroadcastReceived() = testScope.runTest {
        val latest by collectLastValue(underTest.cameraCanLaunchAndNotDisabledByAdmin(testUser))
        assertThat(latest).isTrue()

        val receiverCaptor = argumentCaptor<BroadcastReceiver>()
        verify(mockContext)
            .registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(testUser),
                any(),
                anyOrNull(),
                any(),
            )
        val receiver = receiverCaptor.firstValue

        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(true)
        receiver.onReceive(
            mockContext,
            Intent(DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED),
        )

        assertThat(latest).isFalse()
    }
}
