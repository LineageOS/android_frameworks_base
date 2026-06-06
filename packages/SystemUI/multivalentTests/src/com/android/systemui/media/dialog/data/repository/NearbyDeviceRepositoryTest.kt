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

package com.android.systemui.media.dialog.data.repository

import android.media.INearbyMediaDevicesUpdateCallback
import android.media.NearbyDevice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.nearby.NearbyMediaDevicesManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class NearbyDeviceRepositoryTest : SysuiTestCase() {

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope

    private val nearbyMediaDevicesManager = mock<NearbyMediaDevicesManager>()

    private lateinit var nearbyDeviceRepository: NearbyDeviceRepository

    @Before
    fun setUp() {
        nearbyDeviceRepository =
            NearbyDeviceRepository(
                testScope.backgroundScope,
                nearbyMediaDevicesManager,
                testDispatcher,
            )
    }

    @Test
    fun nearbyDeviceFlow_beforeCollection_callbackNotRegistered() =
        testScope.runTest {
            runCurrent()

            verify(nearbyMediaDevicesManager, never()).registerNearbyDevicesCallback(any())
        }

    @Test
    fun nearbyDeviceFlow_onCollection_registersCallback() =
        testScope.runTest {
            val flow = nearbyDeviceRepository.nearbyDeviceFlow

            val nearbyDevices by collectLastValue(flow)
            runCurrent()

            verify(nearbyMediaDevicesManager).registerNearbyDevicesCallback(any())
            assertThat(nearbyDevices).isEmpty()
        }

    @Test
    fun nearbyDeviceFlow_onDevicesUpdated_emitsCorrectMap() =
        testScope.runTest {
            val nearbyDevices by collectLastValue(nearbyDeviceRepository.nearbyDeviceFlow)
            runCurrent()
            val callback = captureCallback()
            val device1 = NearbyDevice("id1", NearbyDevice.RANGE_CLOSE)
            val device2 = NearbyDevice("id2", NearbyDevice.RANGE_FAR)

            callback.onDevicesUpdated(listOf(device1, device2))
            runCurrent()

            assertThat(nearbyDevices).hasSize(2)
            assertThat(nearbyDevices).containsEntry("id1", NearbyDevice.RANGE_CLOSE)
            assertThat(nearbyDevices).containsEntry("id2", NearbyDevice.RANGE_FAR)
        }

    @Test
    fun nearbyDeviceFlow_onClosing_unregistersCallback() =
        testScope.runTest {
            val job = launch { nearbyDeviceRepository.nearbyDeviceFlow.collect {} }
            runCurrent()
            val callback = captureCallback()

            job.cancel()
            runCurrent()

            verify(nearbyMediaDevicesManager).unregisterNearbyDevicesCallback(callback)
        }

    private fun captureCallback(): INearbyMediaDevicesUpdateCallback {
        val captor = argumentCaptor<INearbyMediaDevicesUpdateCallback>()
        verify(nearbyMediaDevicesManager).registerNearbyDevicesCallback(captor.capture())
        return captor.firstValue
    }
}
