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

import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.media.InputRouteManager
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState
import com.android.settingslib.media.MediaDevice
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.dialog.util.InputRouteManagerFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class InputDeviceRepositoryTest : SysuiTestCase() {

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope

    private val inputRouteManager = mock<InputRouteManager>()

    private val inputRouteManagerFactory =
        mock<InputRouteManagerFactory> {
            on { create(anyOrNull(), anyOrNull(), anyOrNull()) } doReturn inputRouteManager
        }

    private lateinit var inputDeviceRepository: InputDeviceRepository

    @Before
    fun setUp() {
        inputDeviceRepository =
            InputDeviceRepository(
                testScope.backgroundScope,
                packageName = "com.test.pkg",
                token = null,
                userHandle = UserHandle.of(0),
                inputRouteManagerFactory,
                testDispatcher,
            )
    }

    @Test
    fun inputDevices_beforeCollection_callbackNotRegistered() =
        testScope.runTest { verify(inputRouteManager, never()).registerCallback(any()) }

    @Test
    fun inputDeviceFlow_onCollection_registersCallback() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<InputRouteManager.InputDeviceCallback>()

            val devices by collectLastValue(inputDeviceRepository.inputDeviceFlow)
            runCurrent()

            verify(inputRouteManager).registerCallback(callbackCaptor.capture())
            assertThat(callbackCaptor.firstValue).isNotNull()
        }

    @Test
    fun inputDeviceFlow_emitsMappedModels() =
        testScope.runTest {
            val devices by collectLastValue(inputDeviceRepository.inputDeviceFlow)
            runCurrent()
            val capturedCallback = captureCallback()
            val device1 = setUpDevice(id = "id1", name = "name1", isSelected = true)
            val device2 = setUpDevice(id = "id2", name = "name2")

            capturedCallback.onInputDeviceListUpdated(listOf(device1, device2))
            runCurrent()

            assertThat(devices).hasSize(2)
            assertThat(devices?.get(0)?.id).isEqualTo("id1")
            assertThat(devices?.get(0)?.isSelected).isTrue()
            assertThat(devices?.get(1)?.id).isEqualTo("id2")
            assertThat(devices?.get(1)?.isSelected).isFalse()
        }

    @Test
    fun selectDeviceById_callsManagerWithId() =
        testScope.runTest {
            val deviceId = "id2"

            inputDeviceRepository.selectDeviceById(deviceId)
            runCurrent()

            verify(inputRouteManager).selectDeviceById(eq(deviceId))
        }

    @Test
    fun inputDeviceFlow_onClosing_unregistersCallbackAndDestroysManager() =
        testScope.runTest {
            val job = testScope.launch { inputDeviceRepository.inputDeviceFlow.collect {} }

            runCurrent()
            val capturedCallback = captureCallback()

            job.cancel()
            runCurrent()

            verify(inputRouteManager).unregisterCallback(capturedCallback)
            verify(inputRouteManager).destroy()
        }

    private fun setUpDevice(
        id: String = "id",
        name: String = "name",
        isSelected: Boolean = false,
    ): MediaDevice {
        return mock<MediaDevice>().stub {
            on { getId() } doReturn id
            on { getName() } doReturn name
            on { isSelected() } doReturn isSelected
            on { state } doReturn MediaDeviceState.STATE_DISCONNECTED
            on { selectionBehavior } doReturn MediaDevice.SelectionBehavior.SELECTION_BEHAVIOR_NONE
            on { isMutingExpectedDevice } doReturn false
            on { isSelectable } doReturn true
            on { isDeselectable } doReturn true
            on { isTransferable } doReturn true
            on { isInputDevice } doReturn true
            on { hasOngoingSession() } doReturn false
            on { isHostForOngoingSession } doReturn false
            on { isSuggestedDevice } doReturn false
            on { rangeZone } doReturn 0
            on { deviceType } doReturn 0
            on { currentVolume } doReturn 0
            on { maxVolume } doReturn 100
        }
    }

    private fun captureCallback(): InputRouteManager.InputDeviceCallback {
        val captor = argumentCaptor<InputRouteManager.InputDeviceCallback>()
        verify(inputRouteManager).registerCallback(captor.capture())
        return captor.firstValue
    }
}
