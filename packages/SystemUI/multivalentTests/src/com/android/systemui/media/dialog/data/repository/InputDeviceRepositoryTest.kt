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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.media.InputRouteManager
import com.android.settingslib.media.MediaDevice
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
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
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class InputDeviceRepositoryTest : SysuiTestCase() {

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope

    private val inputRouteManager = mock<InputRouteManager>()

    private lateinit var inputDeviceRepository: InputDeviceRepository

    @Before
    fun setUp() {
        inputDeviceRepository = InputDeviceRepository(inputRouteManager, testDispatcher)
    }

    @Test
    fun inputDevices_beforeCollection_callbackNotRegistered() =
        testScope.runTest { verify(inputRouteManager, never()).registerCallback(any()) }

    @Test
    fun inputDevices_onCollection_registersCallback() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<InputRouteManager.InputDeviceCallback>()

            backgroundScope.launch { inputDeviceRepository.getInputDevices().collect {} }
            runCurrent()

            verify(inputRouteManager).registerCallback(callbackCaptor.capture())
            assertThat(callbackCaptor.firstValue).isNotNull()
        }

    @Test
    fun inputDevices_emitsMappedModels() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<InputRouteManager.InputDeviceCallback>()
            var latestDevices: List<MediaDeviceModel>? = null
            backgroundScope.launch {
                inputDeviceRepository.getInputDevices().collect { latestDevices = it }
            }
            runCurrent()
            verify(inputRouteManager).registerCallback(callbackCaptor.capture())
            val capturedCallback = callbackCaptor.firstValue
            val device1 = setUpDevice(id = "id1", name = "name1", isSelected = true)
            val device2 = setUpDevice(id = "id2", name = "name2")

            capturedCallback.onInputDeviceListUpdated(listOf(device1, device2))
            runCurrent()

            assertThat(latestDevices).hasSize(2)
            assertThat(latestDevices?.get(0)?.id).isEqualTo("id1")
            assertThat(latestDevices?.get(0)?.isSelected).isTrue()
            assertThat(latestDevices?.get(1)?.id).isEqualTo("id2")
            assertThat(latestDevices?.get(1)?.isSelected).isFalse()
        }

    @Test
    fun selectDevice_callsManagerWithId() =
        testScope.runTest {
            inputDeviceRepository.selectDevice("id2")

            verify(inputRouteManager).selectDeviceById("id2")
        }

    @Test
    fun inputDevices_onClosing_unregistersCallbackAndDestroysManager() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<InputRouteManager.InputDeviceCallback>()
            val job = backgroundScope.launch { inputDeviceRepository.getInputDevices().collect {} }
            runCurrent()
            verify(inputRouteManager).registerCallback(callbackCaptor.capture())
            val capturedCallback = callbackCaptor.firstValue

            job.cancel()
            runCurrent()

            verify(inputRouteManager).unregisterCallback(capturedCallback)
            verify(inputRouteManager).destroy()
        }

    private fun setUpDevice(id: String, name: String, isSelected: Boolean = false): MediaDevice {
        return mock<MediaDevice> {
            on { getId() } doReturn id
            on { getName() } doReturn name
            on { isSelected() } doReturn isSelected
        }
    }
}
