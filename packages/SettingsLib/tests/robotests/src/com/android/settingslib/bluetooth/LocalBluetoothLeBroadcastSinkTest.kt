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

package com.android.settingslib.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothLeBroadcastSink
import android.bluetooth.BluetoothLeBroadcastSinkSettings
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.android.settingslib.testutils.shadow.ShadowBluetoothAdapter
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowBluetoothAdapter::class])
class LocalBluetoothLeBroadcastSinkTest {

    @Mock lateinit var context: Context
    @Mock lateinit var profileManager: LocalBluetoothProfileManager
    @Mock lateinit var device: BluetoothDevice
    @Mock lateinit var service: BluetoothLeBroadcastSink
    @Mock lateinit var executor: Executor
    @Mock lateinit var callback: BluetoothLeBroadcastSink.Callback

    private lateinit var profile: LocalBluetoothLeBroadcastSink
    private lateinit var serviceListener: BluetoothProfile.ServiceListener
    private lateinit var mockitoSession: AutoCloseable

    @Before
    fun setUp() {
        mockitoSession = MockitoAnnotations.openMocks(this)
        val shadowAdapter =
            Shadow.extract<ShadowBluetoothAdapter>(BluetoothAdapter.getDefaultAdapter())

        profile = LocalBluetoothLeBroadcastSink(context, profileManager)
        serviceListener = shadowAdapter.serviceListener
        serviceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, service)
    }

    @After
    fun tearDown() {
        mockitoSession.close()
    }

    @Test
    fun onServiceConnected_profileBecomesReady() {
        assertThat(profile.isProfileReady).isTrue()
        verify(profileManager).callServiceConnectedListeners()
    }

    @Test
    fun onServiceDisconnected_profileNotReadyAndCacheCleared() {
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)

        serviceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)
        assertThat(profile.isProfileReady).isFalse()
        verify(profileManager).callServiceDisconnectedListeners()

        // Reconnect should NOT register callback again because cache was cleared
        Mockito.clearInvocations(service)
        serviceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, service)
        verify(service, never()).registerCallback(executor, callback)
    }

    @Test
    fun onServiceDisconnected_calledTwice_onlyNotifiesOnce() {
        // First disconnect
        serviceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)
        verify(profileManager).callServiceDisconnectedListeners()

        Mockito.clearInvocations(profileManager)

        // Second disconnect
        serviceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)
        verify(profileManager, never()).callServiceDisconnectedListeners()
    }

    @Test
    fun registerCallback_whenServiceReady_registersOnService() {
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)
    }

    @Test
    fun unregisterCallback_whenServiceReady_unregistersOnService() {
        profile.registerCallback(executor, callback)
        profile.unregisterCallback(callback)
        verify(service).unregisterCallback(callback)
    }

    @Test
    fun startSearchingForSources_forwardsToService() {
        val filters = emptyList<ScanFilter>()
        val settings = mock(ScanSettings::class.java)
        profile.startSearchingForSources(filters, settings)
        verify(service).startSearchingForSources(filters, settings)
    }

    @Test
    fun stopSearchingForSources_forwardsToService() {
        profile.stopSearchingForSources()
        verify(service).stopSearchingForSources()
    }

    @Test
    fun syncSourceStream_forwardsToService() {
        val settings = mock(BluetoothLeBroadcastSinkSettings::class.java)
        profile.syncSourceStream(settings)
        verify(service).syncSourceStream(settings)
    }

    @Test
    fun unsyncSourceStream_forwardsToService() {
        profile.unsyncSourceStream(123)
        verify(service).unsyncSourceStream(123)
    }

    @Test
    fun getConnectionStatus_forwardsToService() {
        Mockito.`when`(service.getConnectionState(device))
            .thenReturn(BluetoothProfile.STATE_CONNECTED)
        assertThat(profile.getConnectionStatus(device)).isEqualTo(BluetoothProfile.STATE_CONNECTED)
    }

    @Test
    fun getConnectedDevices_forwardsToService() {
        val devices = listOf(device)
        Mockito.`when`(service.connectedDevices).thenReturn(devices)
        assertThat(profile.getConnectedDevices()).isEqualTo(devices)
    }

    @Test
    fun registerCallback_beforeServiceConnected_cachesAndRegistersLater() {
        val newProfile = LocalBluetoothLeBroadcastSink(context, profileManager)
        val shadowAdapter =
            Shadow.extract<ShadowBluetoothAdapter>(BluetoothAdapter.getDefaultAdapter())
        val newServiceListener = shadowAdapter.serviceListener

        newProfile.registerCallback(executor, callback)
        verify(service, never()).registerCallback(executor, callback)

        newServiceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, service)
        verify(service).registerCallback(executor, callback)
    }

    @Test
    fun registerCallback_duplicateRegistration_ignoresSecondCall() {
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)

        Mockito.clearInvocations(service)

        profile.registerCallback(executor, callback)
        verify(service, never()).registerCallback(executor, callback)
    }

    @Test
    fun unregisterCallback_duplicateUnregistration_ignoresSecondCall() {
        profile.registerCallback(executor, callback)
        profile.unregisterCallback(callback)
        verify(service).unregisterCallback(callback)

        Mockito.clearInvocations(service)
        profile.unregisterCallback(callback)
        verify(service, never()).unregisterCallback(callback)
    }

    @Test
    fun startSearchingForSources_withNullSettings_forwardsToServiceWithSingleArg() {
        val filters = emptyList<ScanFilter>()
        profile.startSearchingForSources(filters, null)
        verify(service).startSearchingForSources(filters)
    }

    @Test
    fun isEnabled_whenConnected_returnsTrue() {
        Mockito.`when`(service.getConnectionState(device))
            .thenReturn(BluetoothProfile.STATE_CONNECTED)
        assertThat(profile.isEnabled(device)).isTrue()
    }

    @Test
    fun isEnabled_whenDisconnected_returnsFalse() {
        Mockito.`when`(service.getConnectionState(device))
            .thenReturn(BluetoothProfile.STATE_DISCONNECTED)
        assertThat(profile.isEnabled(device)).isFalse()
    }

    @Test
    fun apiCalls_whenServiceDisconnected_doNotCrash() {
        serviceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)

        assertThat(profile.isProfileReady).isFalse()
        profile.startSearchingForSources(emptyList(), null)
        profile.stopSearchingForSources()
        profile.syncSourceStream(mock(BluetoothLeBroadcastSinkSettings::class.java))
        profile.unsyncSourceStream(123)
        assertThat(profile.getConnectionStatus(device))
            .isEqualTo(BluetoothProfile.STATE_DISCONNECTED)
        assertThat(profile.getConnectedDevices()).isEmpty()
        assertThat(profile.isEnabled(device)).isFalse()
    }

    @Test
    fun profileProperties_returnCorrectValues() {
        assertThat(profile.profileId).isEqualTo(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)
        assertThat(profile.accessProfileEnabled()).isFalse()
        assertThat(profile.isAutoConnectable).isTrue()
        assertThat(profile.getConnectionPolicy(device))
            .isEqualTo(BluetoothProfile.CONNECTION_POLICY_FORBIDDEN)
        assertThat(profile.setEnabled(device, true)).isFalse()
        assertThat(profile.ordinal).isEqualTo(1)
        assertThat(profile.getNameResource(device))
            .isEqualTo(com.android.settingslib.R.string.summary_empty)
        assertThat(profile.getDrawableResource(null)).isEqualTo(0)
        assertThat(profile.toString()).isEqualTo(LocalBluetoothLeBroadcastSink.NAME)
    }

    @Test
    fun getSummaryResourceForDevice_returnsCorrectSummary() {
        Mockito.`when`(service.getConnectionState(device))
            .thenReturn(BluetoothProfile.STATE_CONNECTED)
        assertThat(profile.getSummaryResourceForDevice(device))
            .isEqualTo(BluetoothUtils.getConnectionStateSummary(BluetoothProfile.STATE_CONNECTED))
    }

    @Test
    fun onServiceConnected_secondConnectedEventWithSameProxy_doesNotRegisterAgain() {
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)

        Mockito.clearInvocations(service)

        // Trigger onServiceConnected again with the same proxy instance
        serviceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, service)
        verify(service, never()).registerCallback(executor, callback)
    }

    @Test
    fun onServiceConnected_secondConnectedEventWithDifferentProxy_registersAgain() {
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)

        Mockito.clearInvocations(service)

        val newService = mock(BluetoothLeBroadcastSink::class.java)
        // Trigger onServiceConnected again with a different proxy instance
        serviceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, newService)
        verify(newService).registerCallback(executor, callback)
    }

    @Test
    fun onServiceConnected_registrationThrowsIllegalArgumentException_logsAndDoesNotCrash() {
        // Disconnect first to reset connection state
        serviceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK)

        profile.registerCallback(executor, callback)

        Mockito.`when`(service.registerCallback(executor, callback))
            .thenThrow(IllegalArgumentException("Callback already registered"))

        // Trigger connection, which should catch the exception and log instead of crashing
        serviceListener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, service)
        verify(service).registerCallback(executor, callback)
    }

    @Test
    fun registerCallback_registrationThrowsIllegalArgumentException_logsAndDoesNotCrash() {
        Mockito.`when`(service.registerCallback(executor, callback))
            .thenThrow(IllegalArgumentException("Callback already registered"))

        // Call should catch the exception and log instead of crashing
        profile.registerCallback(executor, callback)
        verify(service).registerCallback(executor, callback)
    }

    @Test
    fun unregisterCallback_unregistrationThrowsIllegalArgumentException_logsAndDoesNotCrash() {
        profile.registerCallback(executor, callback)

        Mockito.`when`(service.unregisterCallback(callback))
            .thenThrow(IllegalArgumentException("Callback not registered"))

        // Call should catch the exception and log instead of crashing
        profile.unregisterCallback(callback)
        verify(service).unregisterCallback(callback)
    }
}
