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

package com.android.systemui.qs.tiles.impl.camera.domain.interactor

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Handler
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.camera.data.repository.FakeCameraSensorPrivacyRepository
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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
class CameraTileDataInteractorTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()
    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()

    private val testUser = UserHandle.of(6)
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var devicePolicyManager: DevicePolicyManager
    @Mock private lateinit var mockContext: Context
    private val cameraSensorPrivacyRepository = FakeCameraSensorPrivacyRepository()

    private lateinit var underTest: CameraTileDataInteractor

    @Before
    fun setUp() {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)

        underTest =
            CameraTileDataInteractor(
                mockContext,
                packageManager,
                cameraSensorPrivacyRepository,
                devicePolicyManager,
                Handler(context.mainLooper),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun available_whenAllConditionsMet() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        cameraSensorPrivacyRepository.setEnabled(testUser, false)

        val latest by collectLastValue(underTest.availability(testUser))
        assertThat(latest).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun unavailable_whenFlagDisabled() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        cameraSensorPrivacyRepository.setEnabled(testUser, false)

        val latest by collectLastValue(underTest.availability(testUser))
        assertThat(latest).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun unavailable_whenNoCamera() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(false)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        cameraSensorPrivacyRepository.setEnabled(testUser, false)

        val latest by collectLastValue(underTest.availability(testUser))
        assertThat(latest).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun tileData_unavailable_whenDisabledByAdmin() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(true)
        cameraSensorPrivacyRepository.setEnabled(testUser, false)
        whenever(packageManager.resolveActivityAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(ResolveInfo())

        val latest by
            collectLastValue(underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest)))
        assertThat(latest?.enabled).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun tileData_unavailable_whenSensorPrivacyEnabled() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        cameraSensorPrivacyRepository.setEnabled(testUser, true)
        whenever(packageManager.resolveActivityAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(ResolveInfo())

        val latest by
            collectLastValue(underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest)))
        assertThat(latest?.enabled).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_CAMERA_TILE)
    fun tileDataUpdates_whenAdminRestrictionChanges() = testScope.runTest {
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            .thenReturn(true)
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(false)
        cameraSensorPrivacyRepository.setEnabled(testUser, false)
        whenever(packageManager.resolveActivityAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(ResolveInfo())

        val latest by
            collectLastValue(underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest)))
        assertThat(latest?.enabled).isTrue()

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

        // Disable camera by admin
        whenever(devicePolicyManager.getCameraDisabled(anyOrNull(), eq(testUser.identifier)))
            .thenReturn(true)
        receiver.onReceive(
            mockContext,
            Intent(DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED),
        )

        assertThat(latest?.enabled).isFalse()
    }
}
