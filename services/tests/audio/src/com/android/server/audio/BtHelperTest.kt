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

package com.android.server.audio

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothVolumeControl
import android.content.AttributionSource
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Process
import android.platform.test.annotations.DisabledOnRavenwood
import android.platform.test.ravenwood.RavenwoodRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.modules.utils.testing.ExtendedMockitoRule
import com.android.server.audio.BtHelper.AmScoHelper
import java.util.concurrent.Executor
import java.util.function.Consumer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.argThat
import org.mockito.Mockito.after
import org.mockito.Mockito.timeout
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions

@SmallTest
@Suppress("DEPRECATION")
@RunWith(AndroidJUnit4::class)
class BtHelperTest {

    @get:Rule
    val extendedMockitoRule: TestRule =
        if (RavenwoodRule.isOnRavenwood()) {
            TestRule { base, _ -> base }
        } else {
            ExtendedMockitoRule.Builder(this).build()
        }

    // --- AmScoHelper Tests ---

    private val mHfp = mock<AmScoHelper.BluetoothHeadsetProxy>()
    private val mBroadcaster = mock<Consumer<Intent?>>()
    private val mAmScoHelper = AmScoHelper(mHfp, mBroadcaster)

    @Test
    fun testStartBluetoothSco_forBluetooth() {
        val client = AttributionSource.Builder(Process.BLUETOOTH_UID).build()

        mAmScoHelper.startBluetoothSco(client)

        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
        verifyNoMoreInteractions(mHfp)
    }

    @Test
    fun testStartBluetoothSco_telecomCall() {
        val client =
            AttributionSource.Builder(Process.SYSTEM_UID)
                .setPackageName("com.android.server.telecom")
                .build()

        mAmScoHelper.startBluetoothSco(client)

        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
        verifyNoMoreInteractions(mHfp)
    }

    @Test
    fun testStartBluetoothSco_virtualCall() {
        val client = AttributionSource.Builder(12345).build()

        mAmScoHelper.startBluetoothSco(client)

        verify(mHfp).startScoUsingVirtualVoiceCall()
        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
    }

    @Test
    fun testStartBluetoothSco_managedCall_idempotent() {
        val client1 = AttributionSource.Builder(Process.BLUETOOTH_UID).build()
        val client2 = AttributionSource.Builder(Process.BLUETOOTH_UID).build()

        mAmScoHelper.startBluetoothSco(client1)
        mAmScoHelper.startBluetoothSco(client2)

        val inOrder = inOrder(mBroadcaster)
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
        verifyNoMoreInteractions(mHfp)
    }

    @Test
    fun testStartBluetoothSco_virtualCall_idempotent() {
        val client1 = AttributionSource.Builder(12345).build()
        val client2 = AttributionSource.Builder(67890).build()

        mAmScoHelper.startBluetoothSco(client1)
        mAmScoHelper.startBluetoothSco(client2)

        verify(mHfp, times(1)).startScoUsingVirtualVoiceCall()
        val inOrder = inOrder(mBroadcaster)
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
    }

    @Test
    fun testStartBluetoothSco_virtualToManagedTransition() {
        val virtualClient = AttributionSource.Builder(12345).build()
        val managedClient = AttributionSource.Builder(Process.BLUETOOTH_UID).build()

        mAmScoHelper.startBluetoothSco(virtualClient)
        verify(mHfp, times(1)).startScoUsingVirtualVoiceCall()
        mAmScoHelper.startBluetoothSco(managedClient)
        verify(mHfp, times(1)).stopScoUsingVirtualVoiceCall()

        val inOrder = inOrder(mBroadcaster)
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
        verify(mBroadcaster, never()).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
    }

    @Test
    fun testStartBluetoothSco_managedToVirtualTransition() {
        val managedClient = AttributionSource.Builder(Process.BLUETOOTH_UID).build()
        val virtualClient = AttributionSource.Builder(12345).build()

        mAmScoHelper.startBluetoothSco(managedClient)
        mAmScoHelper.startBluetoothSco(virtualClient)

        verify(mHfp).startScoUsingVirtualVoiceCall()

        val inOrder = inOrder(mBroadcaster)
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder
            .verify(mBroadcaster, times(1))
            .accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))
        verify(mBroadcaster, never()).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))

        mAmScoHelper.stopBluetoothSco()
        verify(mHfp).stopScoUsingVirtualVoiceCall()
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
    }

    @Test
    fun testStopBluetoothSco_forTelecom() {
        val client =
            AttributionSource.Builder(Process.SYSTEM_UID)
                .setPackageName("com.android.server.telecom")
                .build()

        mAmScoHelper.startBluetoothSco(client)
        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))

        mAmScoHelper.stopBluetoothSco()

        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
        verify(mHfp, never()).stopScoUsingVirtualVoiceCall()
    }

    @Test
    fun testStopBluetoothSco_virtualCall() {
        val client = AttributionSource.Builder(12345).build()
        mAmScoHelper.startBluetoothSco(client)
        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))

        mAmScoHelper.stopBluetoothSco()

        verify(mHfp).stopScoUsingVirtualVoiceCall()
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
    }

    @Test
    fun testStopBluetoothSco_notStarted() {
        mAmScoHelper.stopBluetoothSco()

        verifyNoMoreInteractions(mHfp)
        verifyNoMoreInteractions(mBroadcaster)
    }

    @Test
    fun testStopBluetoothSco_idempotent() {
        val client = AttributionSource.Builder(12345).build()
        mAmScoHelper.startBluetoothSco(client)
        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))

        mAmScoHelper.stopBluetoothSco()
        mAmScoHelper.stopBluetoothSco()

        verify(mHfp, times(1)).stopScoUsingVirtualVoiceCall()
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
    }

    @Test
    fun testResetBluetoothSco_fromVirtual() {
        val client = AttributionSource.Builder(12345).build()
        mAmScoHelper.startBluetoothSco(client)
        val inOrder = inOrder(mBroadcaster)
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTING))
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_CONNECTED))

        mAmScoHelper.resetBluetoothSco()

        verify(mHfp).stopScoUsingVirtualVoiceCall()
        inOrder.verify(mBroadcaster).accept(hasIntent(AudioManager.SCO_AUDIO_STATE_DISCONNECTED))
    }

    // --- BtHelper In-Band Ringtone (IBR) Policy Tests ---

    private val mContext: Context = mock {
        on { mainExecutor } doReturn Executor { it.run() }
    }
    private val mBroker: AudioDeviceBroker = mock {
        on { isScoManagedByAudio } doReturn true
        on { context } doReturn mContext
    }
    private val mBtHelper by lazy { BtHelper(mBroker) }
    private val mTestDevice: BluetoothDevice by lazy {
        BluetoothAdapter.getDefaultAdapter().getRemoteDevice("00:11:22:33:44:55")
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun getInBandRingtonePolicyAsync_headset_queriesProxy() {
        val headset: BluetoothHeadset = mock {
            on { isInbandRingingEnabled } doReturn true
        }
        mBtHelper.onBtProfileConnected(BluetoothProfile.HEADSET, headset)

        val callback = mock<Consumer<Boolean>>()
        mBtHelper.getInBandRingtonePolicyAsync(mTestDevice, BluetoothProfile.HEADSET, callback)

        verify(callback, timeout(2000)).accept(true)
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun getInBandRingtonePolicyAsync_leAudio_queriesProxyWithGroupId() {
        val leAudio: BluetoothLeAudio = mock {
            on { getGroupId(mTestDevice) } doReturn 10
            on { isInbandRingtoneEnabled(10) } doReturn true
        }
        mBtHelper.onBtProfileConnected(BluetoothProfile.LE_AUDIO, leAudio)

        val callback = mock<Consumer<Boolean>>()
        mBtHelper.getInBandRingtonePolicyAsync(mTestDevice, BluetoothProfile.LE_AUDIO, callback)

        verify(callback, timeout(2000)).accept(true)
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun getInBandRingtonePolicyAsync_unsupportedProfile_noOp() {
        val callback = mock<Consumer<Boolean>>()
        mBtHelper.getInBandRingtonePolicyAsync(mTestDevice, BluetoothProfile.A2DP, callback)

        verify(callback, after(100).never()).accept(any())
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun removeInBandRingtonePolicyAsync_dispatchesCallback() {
        val onRemove = mock<Runnable>()
        mBtHelper.removeInBandRingtonePolicyAsync(mTestDevice, BluetoothProfile.HEADSET, onRemove)

        verify(onRemove, timeout(2000)).run()
    }

    // --- BluetoothVolumeControl Profile Tests ---

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun onBtProfileConnected_volumeControl_registersCallbackAndPostsVolumeApplied() {
        val volumeControl = mock<BluetoothVolumeControl>()
        val captor = argumentCaptor<BluetoothVolumeControl.Callback>()

        mBtHelper.onBtProfileConnected(BluetoothProfile.VOLUME_CONTROL, volumeControl)

        verify(volumeControl).registerCallback(any<Executor>(), captor.capture())

        val testVolume = 15
        val testDevice: BluetoothDevice = mock {
            on { address } doReturn "00:11:22:33:44:55"
        }
        captor.firstValue.onDeviceVolumeChanged(testDevice, testVolume)

        verify(mBroker).postBluetoothDeviceVolumeApplied(testDevice, testVolume)
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun onBtProfileDisconnected_volumeControl_unregistersCallback() {
        val volumeControl = mock<BluetoothVolumeControl>()
        val captor = argumentCaptor<BluetoothVolumeControl.Callback>()

        mBtHelper.onBtProfileConnected(BluetoothProfile.VOLUME_CONTROL, volumeControl)
        verify(volumeControl).registerCallback(any<Executor>(), captor.capture())

        mBtHelper.onBtProfileDisconnected(BluetoothProfile.VOLUME_CONTROL)

        verify(volumeControl).unregisterCallback(captor.firstValue)
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun onBtProfileConnected_volumeControl_unregistersPreviousProxyWhenReplaced() {
        val oldVolumeControl = mock<BluetoothVolumeControl>()
        val newVolumeControl = mock<BluetoothVolumeControl>()
        val captorOld = argumentCaptor<BluetoothVolumeControl.Callback>()

        mBtHelper.onBtProfileConnected(BluetoothProfile.VOLUME_CONTROL, oldVolumeControl)
        verify(oldVolumeControl).registerCallback(any<Executor>(), captorOld.capture())

        mBtHelper.onBtProfileConnected(BluetoothProfile.VOLUME_CONTROL, newVolumeControl)

        verify(oldVolumeControl).unregisterCallback(captorOld.firstValue)
        verify(newVolumeControl).registerCallback(
            any<Executor>(),
            any<BluetoothVolumeControl.Callback>()
        )
    }

    @Test
    @DisabledOnRavenwood(reason = "BluetoothAdapter not supported on Ravenwood")
    fun onBtProfileConnected_volumeControl_invalidProxy_ignored() {
        val invalidProxy = mock<BluetoothProfile>()

        mBtHelper.onBtProfileConnected(BluetoothProfile.VOLUME_CONTROL, invalidProxy)

        verify(mBroker, never()).postBluetoothDeviceVolumeApplied(any(), any())
    }

    private fun hasIntent(state: Int): Intent? {
        val prevState =
            when (state) {
                AudioManager.SCO_AUDIO_STATE_CONNECTING -> AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                AudioManager.SCO_AUDIO_STATE_CONNECTED -> AudioManager.SCO_AUDIO_STATE_CONNECTING
                AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> AudioManager.SCO_AUDIO_STATE_CONNECTED
                else -> throw IllegalArgumentException("Unexpected state: " + state)
            }
        return argThat { intent ->
            intent != null &&
                intent.action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED &&
                intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == state &&
                intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, -1) == prevState
        }
    }
}
