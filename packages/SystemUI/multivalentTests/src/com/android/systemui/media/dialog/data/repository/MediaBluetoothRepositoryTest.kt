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

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.bluetooth.BluetoothCallback
import com.android.settingslib.bluetooth.BluetoothEventManager
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.LocalBluetoothLeBroadcastAssistant
import com.android.settingslib.bluetooth.LocalBluetoothProfileManager
import com.android.systemui.SysuiTestCase
import com.android.systemui.bluetooth.localBluetoothManager
import com.android.systemui.bluetooth.localBluetoothProfileManager
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaBluetoothRepositoryTest : SysuiTestCase() {

    private val kosmos = Kosmos()
    private val testScope = kosmos.testScope
    private val testDispatcher = kosmos.testDispatcher
    private val localBluetoothManager = kosmos.localBluetoothManager!!

    private val eventManager = mock<BluetoothEventManager>()
    private val profileManager = kosmos.localBluetoothProfileManager
    private val assistantProfile = mock<LocalBluetoothLeBroadcastAssistant>()
    private val device = mock<BluetoothDevice>()
    private val cachedDevice = mock<CachedBluetoothDevice>()

    private lateinit var repository: MediaBluetoothRepository

    @Before
    fun setUp() {
        whenever(localBluetoothManager.eventManager).thenReturn(eventManager)
        profileManager.stub { on { leAudioBroadcastAssistantProfile } doReturn assistantProfile }
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_nullManager_emitsFalse() = testScope.runTest {
        repository = MediaBluetoothRepository(null, testDispatcher)
        val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
        runCurrent()
        assertThat(isConnected).isFalse()
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_noAssistantProfile_emitsFalse() = testScope.runTest {
        profileManager.stub { on { leAudioBroadcastAssistantProfile } doReturn null }
        repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
        val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
        runCurrent()
        assertThat(isConnected).isFalse()
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_noConnectedDevices_emitsFalse() = testScope.runTest {
        whenever(assistantProfile.allConnectedDevices).thenReturn(emptyList())
        repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
        val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
        runCurrent()
        assertThat(isConnected).isFalse()
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_hasConnectedDevices_emitsTrue() = testScope.runTest {
        whenever(assistantProfile.allConnectedDevices).thenReturn(listOf(device))
        repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
        val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
        runCurrent()
        assertThat(isConnected).isTrue()
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_serviceStateChanged_updatesState() = testScope.runTest {
        // Start with no profile
        profileManager.stub { on { leAudioBroadcastAssistantProfile } doReturn null }
        repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
        val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
        runCurrent()
        assertThat(isConnected).isFalse()

        // Capture service listener registered to profileManager
        val listenerCaptor = argumentCaptor<LocalBluetoothProfileManager.ServiceListener>()
        verify(profileManager).addServiceListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue

        // Simulate profile becoming available and having connected devices
        profileManager.stub { on { leAudioBroadcastAssistantProfile } doReturn assistantProfile }
        whenever(assistantProfile.allConnectedDevices).thenReturn(listOf(device))

        // Trigger service connected event
        listener.onServiceConnected()
        runCurrent()
        assertThat(isConnected).isTrue()
    }

    @Test
    fun isBroadcastAssistantDeviceConnected_profileConnectionStateChanged_updatesState() =
        testScope.runTest {
            whenever(assistantProfile.allConnectedDevices).thenReturn(emptyList())
            repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
            val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
            runCurrent()
            assertThat(isConnected).isFalse()

            // Capture callback registered to eventManager
            val callbackCaptor = argumentCaptor<BluetoothCallback>()
            verify(eventManager).registerCallback(callbackCaptor.capture())
            val callback = callbackCaptor.firstValue

            // Simulate device connected
            whenever(assistantProfile.allConnectedDevices).thenReturn(listOf(device))

            // Trigger connection state change for LE_AUDIO_BROADCAST_ASSISTANT
            callback.onProfileConnectionStateChanged(
                cachedDevice,
                BluetoothProfile.STATE_CONNECTED,
                BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT,
            )
            runCurrent()
            assertThat(isConnected).isTrue()
        }

    @Test
    fun isBroadcastAssistantDeviceConnected_profileConnectionStateChangedOtherProfile_doesNotUpdateState() =
        testScope.runTest {
            whenever(assistantProfile.allConnectedDevices).thenReturn(emptyList())
            repository = MediaBluetoothRepository(localBluetoothManager, testDispatcher)
            val isConnected by collectLastValue(repository.isBroadcastAssistantDeviceConnected)
            runCurrent()
            assertThat(isConnected).isFalse()

            // Capture callback registered to eventManager
            val callbackCaptor = argumentCaptor<BluetoothCallback>()
            verify(eventManager).registerCallback(callbackCaptor.capture())
            val callback = callbackCaptor.firstValue

            // Simulate device connected (if queried)
            whenever(assistantProfile.allConnectedDevices).thenReturn(listOf(device))

            // Trigger connection state change for other profile (e.g. A2DP)
            callback.onProfileConnectionStateChanged(
                cachedDevice,
                BluetoothProfile.STATE_CONNECTED,
                BluetoothProfile.A2DP,
            )
            runCurrent()
            // Should still be false because we filtered out other profiles in
            // connectionStateChanged flow,
            // and serviceStateChanged flow didn't emit because availability didn't change (still
            // true).
            assertThat(isConnected).isFalse()
        }
}
