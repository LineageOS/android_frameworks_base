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
import android.bluetooth.BluetoothLeBroadcastAssistant
import android.bluetooth.BluetoothLeBroadcastMetadata
import android.bluetooth.BluetoothLeBroadcastReceiveState
import android.bluetooth.BluetoothLeBroadcastSink
import android.bluetooth.BluetoothLeBroadcastSinkSettings
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiopolicy.AudioMix
import android.media.audiopolicy.AudioPolicy
import android.os.Handler
import android.os.Looper
import android.view.accessibility.CaptioningManager
import com.android.settingslib.testutils.shadow.ShadowBluetoothAdapter
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@Implements(AudioPolicy::class)
class ShadowAudioPolicy {
    @Implementation
    fun createAudioRecordSink(mix: AudioMix): AudioRecord? {
        val mockRecord = mockAudioRecord ?: mock(AudioRecord::class.java)
        `when`(mockRecord.read(any<ByteArray>(), anyInt(), anyInt())).thenReturn(AudioRecord.ERROR)
        return mockRecord
    }

    companion object {
        var mockAudioRecord: AudioRecord? = null
    }
}

@Implements(LocalBluetoothManager::class)
class ShadowLocalBluetoothManager {
    companion object {
        var mockInstance: LocalBluetoothManager? = null

        @Implementation
        @JvmStatic
        fun getInstance(
            context: Context,
            onInitCallback: LocalBluetoothManager.BluetoothManagerCallback?,
        ): LocalBluetoothManager? {
            return mockInstance
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    shadows =
        [
            ShadowBluetoothAdapter::class,
            ShadowAudioPolicy::class,
            ShadowLocalBluetoothManager::class,
        ]
)
class BroadcastSinkControllerTest {

    private lateinit var context: Context
    @Mock lateinit var device: BluetoothDevice
    @Mock lateinit var localBtManager: LocalBluetoothManager
    @Mock lateinit var profileManager: LocalBluetoothProfileManager
    @Mock lateinit var localLeBroadcastSinkProfile: LocalBluetoothLeBroadcastSink
    @Mock lateinit var localLeBroadcastAssistantProfile: LocalBluetoothLeBroadcastAssistant
    @Mock lateinit var localLeBroadcastProfile: LocalBluetoothLeBroadcast
    @Mock lateinit var serviceSink: BluetoothLeBroadcastSink
    @Mock lateinit var serviceAssistant: BluetoothLeBroadcastAssistant
    @Mock lateinit var captioningManager: CaptioningManager
    @Mock lateinit var audioManager: AudioManager
    @Mock lateinit var packageManager: PackageManager
    @Mock lateinit var audioRecord: AudioRecord
    @Mock lateinit var callback: BroadcastSinkController.Callback
    @Mock lateinit var eventManager: BluetoothEventManager
    private lateinit var bluetoothCallback: BluetoothCallback

    private lateinit var controller: BroadcastSinkController
    private lateinit var sinkCallback: BluetoothLeBroadcastSink.Callback
    private lateinit var assistantCallback: BluetoothLeBroadcastAssistant.Callback
    private lateinit var serviceListener: LocalBluetoothProfileManager.ServiceListener
    private var mockitoSession: AutoCloseable? = null

    // Pre-created non-null dummy objects to bypass Kotlin caller-side null checks
    private val dummyExecutor = Executor {}
    private val dummySettings =
        BluetoothLeBroadcastSinkSettings.Builder().setBroadcastId(1).setSelectedChannels(1L).build()

    private val dummySinkCallback =
        object : BluetoothLeBroadcastSink.Callback {
            override fun onSearchStarted() {}

            override fun onSearchStopped(reason: Int) {}

            override fun onSourceFound(metadata: BluetoothLeBroadcastMetadata) {}

            override fun onSourceLost(broadcastId: Int) {}

            override fun onSourceStreamSynced(broadcastId: Int, reason: Int) {}

            override fun onSourceStreamSyncFailed(broadcastId: Int, reason: Int) {}

            override fun onSourceStreamUnsynced(broadcastId: Int, reason: Int) {}

            override fun onSourceStreamUnsyncFailed(broadcastId: Int, reason: Int) {}

            override fun onSourceMetadataChanged(
                broadcastId: Int,
                metadata: BluetoothLeBroadcastMetadata,
            ) {}
        }

    private val dummyAssistantCallback =
        object : BluetoothLeBroadcastAssistant.Callback {
            override fun onSourceAdded(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSearchStarted(reason: Int) {}

            override fun onSearchStartFailed(reason: Int) {}

            override fun onSearchStopped(reason: Int) {}

            override fun onSearchStopFailed(reason: Int) {}

            override fun onSourceFound(source: BluetoothLeBroadcastMetadata) {}

            override fun onSourceAddFailed(
                sink: BluetoothDevice,
                source: BluetoothLeBroadcastMetadata,
                reason: Int,
            ) {}

            override fun onSourceModified(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSourceModifyFailed(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSourceRemoved(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSourceRemoveFailed(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onReceiveStateChanged(
                sink: BluetoothDevice,
                sourceId: Int,
                state: BluetoothLeBroadcastReceiveState,
            ) {}
        }

    private fun captureExecutor(captor: ArgumentCaptor<Executor>): Executor {
        captor.capture()
        return dummyExecutor
    }

    private fun captureSinkCallback(
        captor: ArgumentCaptor<BluetoothLeBroadcastSink.Callback>
    ): BluetoothLeBroadcastSink.Callback {
        captor.capture()
        return dummySinkCallback
    }

    private fun captureAssistantCallback(
        captor: ArgumentCaptor<BluetoothLeBroadcastAssistant.Callback>
    ): BluetoothLeBroadcastAssistant.Callback {
        captor.capture()
        return dummyAssistantCallback
    }

    private fun anySettings(): BluetoothLeBroadcastSinkSettings {
        Mockito.any(BluetoothLeBroadcastSinkSettings::class.java)
        return dummySettings
    }

    @Before
    fun setUp() {
        mockitoSession = MockitoAnnotations.openMocks(this)
        ShadowLocalBluetoothManager.mockInstance = localBtManager
        `when`(localBtManager.eventManager).thenReturn(eventManager)
        `when`(audioRecord.read(any<ByteArray>(), anyInt(), anyInt())).thenReturn(AudioRecord.ERROR)
        ShadowAudioPolicy.mockAudioRecord = audioRecord
        val realContext =
            androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        context = spy(realContext)

        `when`(localBtManager.profileManager).thenReturn(profileManager)
        `when`(profileManager.leAudioBroadcastSinkProfile).thenReturn(localLeBroadcastSinkProfile)
        `when`(profileManager.leAudioBroadcastAssistantProfile)
            .thenReturn(localLeBroadcastAssistantProfile)
        `when`(profileManager.leAudioBroadcastProfile).thenReturn(localLeBroadcastProfile)

        // Initially profiles are not ready during construction
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(false)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(false)

        doReturn(captioningManager).`when`(context).getSystemService(CaptioningManager::class.java)
        doReturn(audioManager).`when`(context).getSystemService(AudioManager::class.java)
        doReturn(packageManager).`when`(context).packageManager

        Mockito.doThrow(Resources.NotFoundException())
            .`when`(context)
            .getString(com.android.internal.R.string.config_systemBluetoothStack)

        // Mock package info for AudioManager setup
        val packageInfo = PackageInfo()
        val appInfo = ApplicationInfo()
        appInfo.uid = SYSTEM_UID
        packageInfo.applicationInfo = appInfo
        `when`(packageManager.getPackageInfo(anyString(), anyInt())).thenReturn(packageInfo)

        val serviceListenerCaptor =
            ArgumentCaptor.forClass(LocalBluetoothProfileManager.ServiceListener::class.java)
        controller =
            BroadcastSinkController(context, profileManager, Handler(Looper.getMainLooper()))
        controller.registerCallback(callback) // Register callback BEFORE service connection
        controller.startMonitoring()

        verify(profileManager).addServiceListener(serviceListenerCaptor.capture())
        serviceListener = serviceListenerCaptor.value

        // Now profiles become ready when service connects
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(true)

        val executorCaptor1 = ArgumentCaptor.forClass(Executor::class.java)
        val sinkCallbackCaptor =
            ArgumentCaptor.forClass(BluetoothLeBroadcastSink.Callback::class.java)
        val executorCaptor2 = ArgumentCaptor.forClass(Executor::class.java)
        val assistantCallbackCaptor =
            ArgumentCaptor.forClass(BluetoothLeBroadcastAssistant.Callback::class.java)

        serviceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()

        verify(localLeBroadcastSinkProfile)
            .registerCallback(
                captureExecutor(executorCaptor1),
                captureSinkCallback(sinkCallbackCaptor),
            )
        sinkCallback = sinkCallbackCaptor.value

        verify(localLeBroadcastAssistantProfile)
            .registerServiceCallBack(
                captureExecutor(executorCaptor2),
                captureAssistantCallback(assistantCallbackCaptor),
            )
        assistantCallback = assistantCallbackCaptor.value

        val bluetoothCallbackCaptor = ArgumentCaptor.forClass(BluetoothCallback::class.java)
        verify(eventManager).registerCallback(bluetoothCallbackCaptor.capture())
        bluetoothCallback = bluetoothCallbackCaptor.value
    }

    @After
    fun tearDown() {
        ShadowAudioPolicy.mockAudioRecord = null
        ShadowLocalBluetoothManager.mockInstance = null
        mockitoSession?.close()
    }

    @Test
    fun onServiceConnected_registersCallbacksAndNotifies() {
        verify(callback).onSinkProfileConnected()
    }

    @Test
    fun onServiceDisconnected_unregistersAssistantCallbackAndNotifies() {
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(false)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(false)
        serviceListener.onServiceDisconnected()
        shadowOf(Looper.getMainLooper()).idle()

        verify(localLeBroadcastAssistantProfile).unregisterServiceCallBack(assistantCallback)
        verify(callback).onSinkProfileDisconnected()
    }

    @Test
    fun onBluetoothAssistantDisconnected_triggersReconcile() {
        // Setup: Synced state
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)
        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(controller.isLocalSinkSynced).isTrue()

        // Mock assistant disconnected when we query it next time in reconcile
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(emptyList())
        `when`(localLeBroadcastSinkProfile.unsyncSourceStream(TEST_BROADCAST_ID))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        // Trigger BASS disconnect callback
        val mockDevice = mock(BluetoothDevice::class.java)
        val cachedDevice = mock(CachedBluetoothDevice::class.java)
        `when`(cachedDevice.device).thenReturn(mockDevice)
        bluetoothCallback.onProfileConnectionStateChanged(
            cachedDevice,
            BluetoothAdapter.STATE_DISCONNECTED,
            BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT,
        )
        shadowOf(Looper.getMainLooper()).idle()

        // Verify that reconcile was triggered and it initiated unsync
        verify(localLeBroadcastSinkProfile).unsyncSourceStream(TEST_BROADCAST_ID)
    }

    @Test
    fun onBluetoothAssistantDisconnected_duringSync_triggersUnsync() {
        // Setup: Start sync but don't complete it
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify sync is in progress
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Mock assistant disconnected when we query it next time in reconcile
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(emptyList())
        `when`(localLeBroadcastSinkProfile.unsyncSourceStream(TEST_BROADCAST_ID))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        // Trigger BASS disconnect callback
        val mockDevice = mock(BluetoothDevice::class.java)
        val cachedDevice = mock(CachedBluetoothDevice::class.java)
        `when`(cachedDevice.device).thenReturn(mockDevice)
        bluetoothCallback.onProfileConnectionStateChanged(
            cachedDevice,
            BluetoothAdapter.STATE_DISCONNECTED,
            BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT,
        )
        shadowOf(Looper.getMainLooper()).idle()

        // Verify that unsync was triggered because we were in progress
        verify(localLeBroadcastSinkProfile).unsyncSourceStream(TEST_BROADCAST_ID)
    }

    @Test
    fun onServiceDisconnected_withActiveSync_clearsSyncStateAndUnregistersAudioPolicy() {
        // 1. Setup active sync state
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(controller.isLocalSinkSynced).isTrue()
        verify(audioManager).registerAudioPolicy(any())

        // 2. Trigger disconnect
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(false)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(false)
        serviceListener.onServiceDisconnected()
        shadowOf(Looper.getMainLooper()).idle()

        // 3. Verify cleanup
        assertThat(controller.isLocalSinkSynced).isFalse()
        verify(audioManager).unregisterAudioPolicy(any())
        verify(callback).onSinkProfileDisconnected()
    }

    @Test
    fun close_unregistersCallbacksAndClearsSession() {
        controller.close()

        verify(profileManager).removeServiceListener(serviceListener)
        verify(localLeBroadcastSinkProfile).unregisterCallback(sinkCallback)
        verify(localLeBroadcastAssistantProfile).unregisterServiceCallBack(assistantCallback)
        verify(captioningManager).removeCaptioningChangeListener(any())
        verify(eventManager).unregisterCallback(bluetoothCallback)
    }

    @Test
    fun registerCallback_addsCallback() {
        val extraCallback = mock(BroadcastSinkController.Callback::class.java)
        controller.registerCallback(extraCallback)

        // Trigger disconnect to reset isCallbackRegistered state
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(false)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(false)
        serviceListener.onServiceDisconnected()
        shadowOf(Looper.getMainLooper()).idle()

        // Re-stub to true for connection
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.isProfileReady).thenReturn(true)
        // Connect connection event should notify both
        serviceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()
        verify(callback, times(2)).onSinkProfileConnected()
        verify(extraCallback).onSinkProfileConnected()
    }

    @Test
    fun unregisterCallback_removesCallback() {
        controller.unregisterCallback(callback)
        clearInvocations(callback) // Clear invocations recorded during setUp()

        // Connect connection event should not notify the removed callback
        serviceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()
        verify(callback, never()).onSinkProfileConnected()
    }

    private fun mockReceiveState(
        broadcastId: Int,
        bisSync: Long = 1L,
        address: String = "00:11:22:33:44:55",
    ): BluetoothLeBroadcastReceiveState {
        val state = mock(BluetoothLeBroadcastReceiveState::class.java)
        `when`(state.broadcastId).thenReturn(broadcastId)
        `when`(state.bisSyncState).thenReturn(listOf(bisSync))
        val device = mock(BluetoothDevice::class.java)
        `when`(device.address).thenReturn(address)
        `when`(state.sourceDevice).thenReturn(device)
        return state
    }

    private fun setupSyncConditions(
        broadcastId: Int,
        isEnabled: Boolean = true,
        bisSync: Long = 1L,
    ): BluetoothLeBroadcastReceiveState {
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(isEnabled)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(broadcastId, bisSync = bisSync)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        return receiveState
    }

    @Test
    fun reconcileLocalSinkState_syncNotNeeded_unsyncsIfSynced() {
        // Step 1: Sync to TEST_BROADCAST_ID first
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify sync called
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Complete sync
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(controller.isLocalSinkSynced).isTrue()

        // Step 2: Disable Live Caption to trigger Unsync
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(false)
        `when`(localLeBroadcastSinkProfile.unsyncSourceStream(TEST_BROADCAST_ID))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify unsync called and local sink marked as unsynced
        verify(localLeBroadcastSinkProfile).unsyncSourceStream(TEST_BROADCAST_ID)
        sinkCallback.onSourceStreamUnsynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(controller.isLocalSinkSynced).isFalse()
    }

    @Test
    fun reconcileLocalSinkState_alreadySyncedToCorrectId_doesNothing() {
        // Step 1: Sync to TEST_BROADCAST_ID
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        clearInvocations(localLeBroadcastSinkProfile)

        // Step 2: Reconcile again, should do nothing
        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
        verify(localLeBroadcastSinkProfile, never()).unsyncSourceStream(anyInt())
    }

    @Test
    fun reconcileLocalSinkState_syncedToWrongId_unsyncsFirstAndThenSyncs() {
        // Step 1: Sync to TEST_BROADCAST_ID
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Step 2: Switch streaming ID to OTHER_BROADCAST_ID
        setupSyncConditions(OTHER_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.unsyncSourceStream(TEST_BROADCAST_ID))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Simulate stack callback indicating unsync completed
        sinkCallback.onSourceStreamUnsynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Verify: Unsynced TEST_BROADCAST_ID first, then synced OTHER_BROADCAST_ID
        verify(localLeBroadcastSinkProfile).unsyncSourceStream(TEST_BROADCAST_ID)
        verify(localLeBroadcastSinkProfile, times(2)).syncSourceStream(anySettings())
    }

    @Test
    fun reconcileLocalSinkState_localBroadcastId_doesNotSync() {
        // Stub localLeBroadcastProfile to return TEST_BROADCAST_ID (our own broadcast ID)
        `when`(localLeBroadcastProfile.latestBroadcastId).thenReturn(TEST_BROADCAST_ID)

        // Setup streaming state targeting our own broadcast ID
        setupSyncConditions(TEST_BROADCAST_ID)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify sync is NOT executed
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun reconcileLocalSinkState_headsetsPaused_unsyncsImmediately() {
        // Step 1: Sync to TEST_BROADCAST_ID
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Step 2: Headsets stop streaming (empty list of sources)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device)).thenReturn(emptyList())
        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify unsync is called immediately
        verify(localLeBroadcastSinkProfile).unsyncSourceStream(TEST_BROADCAST_ID)
    }

    @Test
    fun reconcileLocalSinkState_multiChannelStereo_preservesChannelBitmask() {
        val multiChannelBitmask = 3L // 0b11 (Channel 1 and 2 synced)
        setupSyncConditions(TEST_BROADCAST_ID, bisSync = multiChannelBitmask)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Capture settings to verify the bitmask wasn't truncated
        val settingsCaptor = argumentCaptor<BluetoothLeBroadcastSinkSettings>()
        verify(localLeBroadcastSinkProfile).syncSourceStream(settingsCaptor.capture())
        assertThat(settingsCaptor.firstValue.selectedChannels).isEqualTo(multiChannelBitmask)
    }

    @Test
    fun reconcileLocalSinkState_profileNull_abortsCleanly() {
        val badProfileManager = mock(LocalBluetoothProfileManager::class.java)
        `when`(badProfileManager.leAudioBroadcastSinkProfile).thenReturn(null)
        `when`(badProfileManager.leAudioBroadcastAssistantProfile)
            .thenReturn(localLeBroadcastAssistantProfile)
        val badController = BroadcastSinkController(context, badProfileManager)

        setupSyncConditions(TEST_BROADCAST_ID)

        // Reconcile - should abort cleanly without throwing NPE
        badController.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun reconcileLocalSinkState_profileUnready_abortsCleanly() {
        // Step 1: Set profile to unready
        `when`(localLeBroadcastSinkProfile.isProfileReady).thenReturn(false)
        setupSyncConditions(TEST_BROADCAST_ID)

        // Reconcile - should abort cleanly without throwing exceptions
        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify no sync action was attempted
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun registerAudioPolicy_customBluetoothPackageName_resolvesCorrectly() {
        doReturn("com.google.android.bluetooth")
            .`when`(context)
            .getString(com.android.internal.R.string.config_systemBluetoothStack)

        val packageInfo = PackageInfo()
        val appInfo = ApplicationInfo()
        appInfo.uid = 12345
        packageInfo.applicationInfo = appInfo
        `when`(packageManager.getPackageInfo("com.google.android.bluetooth", 0))
            .thenReturn(packageInfo)

        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify it fetched package info using the custom package name resolved from resources
        verify(packageManager).getPackageInfo("com.google.android.bluetooth", 0)
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())
    }

    @Test
    fun registerAudioPolicy_defaultBluetoothPackageName_whenResourceNotFound() {
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify it falls back to default "com.android.bluetooth" package name
        verify(packageManager).getPackageInfo("com.android.bluetooth", 0)
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())
    }

    @Test
    fun registerAudioPolicy_failsWhenUidNotFound_doesNotSync() {
        `when`(packageManager.getPackageInfo("com.android.bluetooth", 0))
            .thenThrow(PackageManager.NameNotFoundException())

        setupSyncConditions(TEST_BROADCAST_ID)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify: sync failed and syncSourceStream was not called
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun reconcileLocalSinkState_syncNeeded_registersAudioPolicy() {
        setupSyncConditions(TEST_BROADCAST_ID)
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        verify(audioManager).registerAudioPolicy(any())
    }

    @Test
    fun registerAudioPolicy_registrationFails_doesNotSync() {
        // Mock audioManager.registerAudioPolicy to return ERROR
        `when`(audioManager.registerAudioPolicy(any())).thenReturn(AudioManager.ERROR)

        setupSyncConditions(TEST_BROADCAST_ID)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify syncSourceStream is NOT called
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun reconcileLocalSinkState_unsyncNeeded_unregistersAudioPolicy() {
        val packageInfo = PackageInfo()
        val appInfo = ApplicationInfo()
        appInfo.uid = SYSTEM_UID
        packageInfo.applicationInfo = appInfo
        `when`(packageManager.getPackageInfo("com.android.bluetooth", 0)).thenReturn(packageInfo)

        // Step 1: Sync to TEST_BROADCAST_ID
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()
        sinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        verify(audioManager).registerAudioPolicy(any())

        // Step 2: Trigger Unsync (Live Caption disabled)
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(false)
        `when`(localLeBroadcastSinkProfile.unsyncSourceStream(TEST_BROADCAST_ID))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Complete unsync JNI callback
        sinkCallback.onSourceStreamUnsynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        verify(audioManager).unregisterAudioPolicy(any())
        verify(audioRecord, atLeastOnce()).release()
    }

    private fun mockMetadata(broadcastId: Int): BluetoothLeBroadcastMetadata {
        val metadata = mock(BluetoothLeBroadcastMetadata::class.java)
        `when`(metadata.broadcastId).thenReturn(broadcastId)
        return metadata
    }

    @Test
    fun syncSourceStream_invalidBroadcastId_triggersSearchFallback() {
        // Sync to TEST_BROADCAST_ID
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.ERROR_LE_BROADCAST_INVALID_BROADCAST_ID)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify it starts fallback search
        verify(localLeBroadcastSinkProfile).startSearchingForSources(eq(emptyList()), eq(null))
    }

    @Test
    fun searchTimeout_noSourceFound_stopsSearchAndResetsTracking() {
        // Step 1: Start search (by reconciling when target metadata not found yet)
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        // Mock syncSourceStream to fail, so it falls back to search
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.ERROR_UNKNOWN)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify search was started
        verify(localLeBroadcastSinkProfile).startSearchingForSources(eq(emptyList()), eq(null))

        // Step 2: Advance time by 15 seconds to trigger search timeout
        shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(BroadcastSinkController.SEARCH_TIMEOUT_MS))

        // Verify search was stopped on timeout
        verify(localLeBroadcastSinkProfile).stopSearchingForSources()

        // Clear invocations to check that calling onSourceFound after timeout is ignored
        clearInvocations(localLeBroadcastSinkProfile)

        // Verify onSourceFound is ignored after search is stopped on timeout
        val metadata = mockMetadata(TEST_BROADCAST_ID)
        sinkCallback.onSourceFound(metadata)
        shadowOf(Looper.getMainLooper()).idle()
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun startSearchingForSources_failsToStart_schedulesRetry() {
        // Step 1: Start search, but mock search startup to fail
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.ERROR_UNKNOWN)
        `when`(localLeBroadcastSinkProfile.startSearchingForSources(eq(emptyList()), eq(null)))
            .thenReturn(BluetoothStatusCodes.ERROR_UNKNOWN)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify search startup was attempted
        verify(localLeBroadcastSinkProfile).startSearchingForSources(eq(emptyList()), eq(null))

        // Clear localLeBroadcastSinkProfile invocations to check retry
        clearInvocations(localLeBroadcastSinkProfile)

        // Step 2: Advance time by 5 seconds to trigger retry
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))

        // Verify retry reconciliation triggered search again
        verify(localLeBroadcastSinkProfile).startSearchingForSources(eq(emptyList()), eq(null))
    }

    @Test
    fun handleSyncFailure_asyncFailure_schedulesRetry() {
        // Step 1: Sync succeeds synchronously, targeting TEST_BROADCAST_ID
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify it attempted sync
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Clear mock invocations to verify retry invocation count
        clearInvocations(localLeBroadcastSinkProfile)

        // Step 2: Trigger asynchronous sync failure callback
        sinkCallback.onSourceStreamSyncFailed(TEST_BROADCAST_ID, BluetoothStatusCodes.ERROR_UNKNOWN)
        shadowOf(Looper.getMainLooper()).idle()

        // Verify sync is NOT executed immediately on callback, and callback is not notified
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
        verify(callback, never()).onSourceStreamSyncFailed(anyInt(), anyInt())

        // Step 3: Advance looper time by 5 seconds to trigger scheduled retry
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))

        // Verify retry initiated sync again
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())
    }

    @Test
    fun handleSyncFailure_reachedMaxRetryLimit_abortsAndClearsTarget() {
        // Setup: Start sync to TEST_BROADCAST_ID
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controller.reconcileLocalSinkState()
        shadowOf(Looper.getMainLooper()).idle()

        // Verify initial sync attempt
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // We will trigger failure and retry 3 times (MAX_RETRY_LIMIT is 3)
        // Failure 1 -> retry count becomes 1
        clearInvocations(localLeBroadcastSinkProfile)
        sinkCallback.onSourceStreamSyncFailed(TEST_BROADCAST_ID, BluetoothStatusCodes.ERROR_UNKNOWN)
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Failure 2 -> retry count becomes 2
        clearInvocations(localLeBroadcastSinkProfile)
        sinkCallback.onSourceStreamSyncFailed(TEST_BROADCAST_ID, BluetoothStatusCodes.ERROR_UNKNOWN)
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Failure 3 -> retry count becomes 3
        clearInvocations(localLeBroadcastSinkProfile)
        sinkCallback.onSourceStreamSyncFailed(TEST_BROADCAST_ID, BluetoothStatusCodes.ERROR_UNKNOWN)
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))
        verify(localLeBroadcastSinkProfile).syncSourceStream(anySettings())

        // Failure 4 -> should abort (since retry count is 3 >= MAX_RETRY_LIMIT)
        clearInvocations(localLeBroadcastSinkProfile)
        sinkCallback.onSourceStreamSyncFailed(TEST_BROADCAST_ID, BluetoothStatusCodes.ERROR_UNKNOWN)
        shadowOf(Looper.getMainLooper()).idle()

        // Verify it notifies callbacks of ultimate failure (only once on final abort)
        verify(callback, times(1))
            .onSourceStreamSyncFailed(eq(TEST_BROADCAST_ID), eq(BluetoothStatusCodes.ERROR_UNKNOWN))

        // Advance looper to confirm no 4th retry is scheduled
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RETRY_DELAY_MS))
        verify(localLeBroadcastSinkProfile, never()).syncSourceStream(anySettings())
    }

    @Test
    fun syncSourceStream_usesBackgroundHandler() {
        val mockHandler = mock(Handler::class.java)
        val mockLooper = mock(Looper::class.java)
        `when`(mockHandler.looper).thenReturn(mockLooper)

        val controllerWithMockHandler =
            BroadcastSinkController(context, profileManager, mockHandler)
        controllerWithMockHandler.startMonitoring()

        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))

        controllerWithMockHandler.reconcileLocalSinkState()

        verify(mockHandler).post(any())
    }

    @Test
    fun syncSourceStream_whenExecutedOnWrongThread_abortsSync() {
        val mockHandler = mock(Handler::class.java)
        val mockLooper = mock(Looper::class.java)
        `when`(mockHandler.looper).thenReturn(mockLooper)

        val controllerWithMockHandler =
            BroadcastSinkController(context, profileManager, mockHandler)
        controllerWithMockHandler.registerCallback(callback)
        controllerWithMockHandler.startMonitoring()

        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))

        controllerWithMockHandler.reconcileLocalSinkState()

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mockHandler).post(runnableCaptor.capture())

        // Execute the task on the main thread (which is not the mockLooper thread)
        runnableCaptor.value.run()
        shadowOf(Looper.getMainLooper()).idle()

        verify(callback)
            .onSourceStreamSyncFailed(eq(TEST_BROADCAST_ID), eq(BluetoothStatusCodes.ERROR_UNKNOWN))
    }

    @Test
    fun executeLocalSinkUnsync_usesBackgroundHandler() {
        val mockHandler = mock(Handler::class.java)
        val mockLooper = mock(Looper::class.java)
        `when`(mockHandler.looper).thenReturn(mockLooper)

        clearInvocations(localLeBroadcastSinkProfile)

        val serviceListenerCaptor =
            ArgumentCaptor.forClass(LocalBluetoothProfileManager.ServiceListener::class.java)
        val controllerWithMockHandler =
            BroadcastSinkController(context, profileManager, mockHandler)
        controllerWithMockHandler.startMonitoring()

        verify(profileManager, times(2)).addServiceListener(serviceListenerCaptor.capture())
        val mockServiceListener = serviceListenerCaptor.allValues[1]
        mockServiceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()

        val executorCaptor = ArgumentCaptor.forClass(Executor::class.java)
        val sinkCallbackCaptor =
            ArgumentCaptor.forClass(BluetoothLeBroadcastSink.Callback::class.java)
        verify(localLeBroadcastSinkProfile)
            .registerCallback(
                captureExecutor(executorCaptor),
                captureSinkCallback(sinkCallbackCaptor),
            )
        val mockSinkCallback = sinkCallbackCaptor.value

        clearInvocations(mockHandler)

        // Sync first
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        controllerWithMockHandler.reconcileLocalSinkState()

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mockHandler).post(runnableCaptor.capture())
        `when`(mockHandler.looper).thenReturn(Looper.getMainLooper())
        runnableCaptor.value.run()
        shadowOf(Looper.getMainLooper()).idle()

        mockSinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Trigger unsync
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(false)
        `when`(mockHandler.looper).thenReturn(mockLooper)
        clearInvocations(mockHandler)

        controllerWithMockHandler.reconcileLocalSinkState()

        verify(mockHandler).post(any())
    }

    @Test
    fun stopSearching_usesBackgroundHandler() {
        val mockHandler = mock(Handler::class.java)
        val mockLooper = mock(Looper::class.java)
        `when`(mockHandler.looper).thenReturn(mockLooper)

        clearInvocations(localLeBroadcastSinkProfile)

        // Setup sync conditions BEFORE controller creation so onServiceConnected runs it
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.ERROR_LE_BROADCAST_INVALID_BROADCAST_ID)

        val serviceListenerCaptor =
            ArgumentCaptor.forClass(LocalBluetoothProfileManager.ServiceListener::class.java)
        val controllerWithMockHandler =
            BroadcastSinkController(context, profileManager, mockHandler)
        controllerWithMockHandler.startMonitoring()

        // Trigger service connection which automatically runs reconcile and posts sync (Post #1)
        verify(profileManager, times(2)).addServiceListener(serviceListenerCaptor.capture())
        val mockServiceListener = serviceListenerCaptor.allValues[1]
        mockServiceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()

        // Capture and execute the sync task (fails and posts startSearchFallback - Post #2)
        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mockHandler).post(runnableCaptor.capture())
        `when`(mockHandler.looper).thenReturn(Looper.getMainLooper())
        runnableCaptor.value.run()

        // Revert mock looper before idle so startSearchingInBackground posts
        `when`(mockHandler.looper).thenReturn(mockLooper)
        shadowOf(Looper.getMainLooper()).idle()

        // Verify both posts occurred (sync + unregister + start search)
        verify(mockHandler, times(3)).post(any())

        // Trigger stop searching (disable Live Caption)
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(false)
        clearInvocations(mockHandler)

        controllerWithMockHandler.reconcileLocalSinkState()

        verify(mockHandler).post(any())
    }

    @Test
    fun unregisterAudioPolicy_usesBackgroundHandler() {
        val mockHandler = mock(Handler::class.java)
        val mockLooper = mock(Looper::class.java)
        `when`(mockHandler.looper).thenReturn(mockLooper)

        val packageInfo = PackageInfo()
        val appInfo = ApplicationInfo()
        appInfo.uid = SYSTEM_UID
        packageInfo.applicationInfo = appInfo
        `when`(packageManager.getPackageInfo("com.android.bluetooth", 0)).thenReturn(packageInfo)

        clearInvocations(localLeBroadcastSinkProfile)

        // Setup sync conditions BEFORE controller creation so onServiceConnected runs it
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(true)
        `when`(localLeBroadcastAssistantProfile.connectedDevices).thenReturn(listOf(device))
        val receiveState = mockReceiveState(TEST_BROADCAST_ID)
        `when`(localLeBroadcastAssistantProfile.getAllSources(device))
            .thenReturn(listOf(receiveState))
        `when`(localLeBroadcastSinkProfile.syncSourceStream(anySettings()))
            .thenReturn(BluetoothStatusCodes.SUCCESS)

        val serviceListenerCaptor =
            ArgumentCaptor.forClass(LocalBluetoothProfileManager.ServiceListener::class.java)
        val controllerWithMockHandler =
            BroadcastSinkController(context, profileManager, mockHandler)
        controllerWithMockHandler.startMonitoring()

        // Trigger service connection which automatically runs reconcile and posts sync (Post #1)
        verify(profileManager, times(2)).addServiceListener(serviceListenerCaptor.capture())
        val mockServiceListener = serviceListenerCaptor.allValues[1]
        mockServiceListener.onServiceConnected()
        shadowOf(Looper.getMainLooper()).idle()

        // Capture and execute the sync task
        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mockHandler).post(runnableCaptor.capture())
        `when`(mockHandler.looper).thenReturn(Looper.getMainLooper())
        runnableCaptor.value.run()
        shadowOf(Looper.getMainLooper()).idle()

        // Capture sink callback
        val executorCaptor = ArgumentCaptor.forClass(Executor::class.java)
        val sinkCallbackCaptor =
            ArgumentCaptor.forClass(BluetoothLeBroadcastSink.Callback::class.java)
        verify(localLeBroadcastSinkProfile)
            .registerCallback(
                captureExecutor(executorCaptor),
                captureSinkCallback(sinkCallbackCaptor),
            )
        val mockSinkCallback = sinkCallbackCaptor.value

        // Notify synced
        mockSinkCallback.onSourceStreamSynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Verify state is synced and audio policy registered
        assertThat(controllerWithMockHandler.isLocalSinkSynced).isTrue()
        verify(audioManager).registerAudioPolicy(any())

        // Trigger Unsync and Unregister Audio Policy
        `when`(captioningManager.isSystemAudioCaptioningEnabled).thenReturn(false)
        `when`(mockHandler.looper).thenReturn(mockLooper)
        clearInvocations(mockHandler)

        controllerWithMockHandler.reconcileLocalSinkState()

        // 1. Verify and execute unsync task (Post #1)
        val unsyncRunnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(mockHandler).post(unsyncRunnableCaptor.capture())
        `when`(mockHandler.looper).thenReturn(Looper.getMainLooper())
        unsyncRunnableCaptor.value.run()
        shadowOf(Looper.getMainLooper()).idle()

        // 2. Trigger JNI callback for unsync
        `when`(mockHandler.looper).thenReturn(mockLooper)
        mockSinkCallback.onSourceStreamUnsynced(TEST_BROADCAST_ID, BluetoothStatusCodes.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // 3. Verify unregister audio policy task is posted to mockHandler (Post #2)
        verify(mockHandler, times(2)).post(any())
    }

    companion object {
        private const val SYSTEM_UID = 1000
        private const val TEST_BROADCAST_ID = 123
        private const val OTHER_BROADCAST_ID = 456
        private const val RETRY_DELAY_MS = 5000L
    }
}
