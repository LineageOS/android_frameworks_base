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
package com.android.settingslib.bluetooth;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeBroadcast;
import android.bluetooth.BluetoothLeBroadcastAssistant;
import android.bluetooth.BluetoothLeBroadcastReceiveState;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import com.android.settingslib.testutils.shadow.ShadowBluetoothAdapter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowBluetoothAdapter.class})
public class LocalBluetoothLeBroadcastTest {

    @Mock private CachedBluetoothDeviceManager mDeviceManager;
    @Mock private LocalBluetoothProfileManager mProfileManager;
    @Mock private BluetoothLeBroadcast mBluetoothLeBroadcast;
    @Mock private BluetoothLeBroadcastAssistant mBluetoothLeBroadcastAssistant;

    private Context mContext;
    private LocalBluetoothLeBroadcast mProfile;
    private ShadowBluetoothAdapter mShadowBluetoothAdapter;
    private BluetoothProfile.ServiceListener mServiceListener;
    private BluetoothLeBroadcastAssistant.Callback mAssistantCallback;
    private BluetoothLeBroadcast.Callback mBroadcastCallback;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mContext = spy(ApplicationProvider.getApplicationContext());
        doReturn("com.android.systemui").when(mContext).getPackageName();
        mShadowBluetoothAdapter = Shadow.extract(BluetoothAdapter.getDefaultAdapter());

        mProfile = new LocalBluetoothLeBroadcast(mContext, mDeviceManager, mProfileManager);

        mServiceListener = mShadowBluetoothAdapter.getServiceListener();
        mServiceListener.onServiceConnected(
                BluetoothProfile.LE_AUDIO_BROADCAST, mBluetoothLeBroadcast);

        ArgumentCaptor<BluetoothLeBroadcast.Callback> broadcastCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothLeBroadcast.Callback.class);
        verify(mBluetoothLeBroadcast).registerCallback(any(), broadcastCallbackCaptor.capture());
        mBroadcastCallback = broadcastCallbackCaptor.getValue();

        mServiceListener.onServiceConnected(
                BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT, mBluetoothLeBroadcastAssistant);

        ArgumentCaptor<BluetoothLeBroadcastAssistant.Callback> assistantCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothLeBroadcastAssistant.Callback.class);
        verify(mBluetoothLeBroadcastAssistant)
                .registerCallback(any(), assistantCallbackCaptor.capture());
        mAssistantCallback = assistantCallbackCaptor.getValue();
    }

    @Test
    public void setProgramInfo_null_setsEmptyString() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mProfile.setProgramInfo(null);
        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }

    @Test
    public void setProgramInfo_emptyString_setsEmptyString() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mProfile.setProgramInfo("");
        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }

    @Test
    public void setProgramInfo_validString_setsValidString() {
        String programInfo = "TestProgram";
        mProfile.setProgramInfo(programInfo);
        assertThat(mProfile.getProgramInfo()).isEqualTo(programInfo);
    }

    @Test
    public void onServiceDisconnected_clearsProgramInfo() {
        mProfile.setProgramInfo("TestProgram");
        assertThat(mProfile.getProgramInfo()).isEqualTo("TestProgram");

        mServiceListener.onServiceDisconnected(BluetoothProfile.LE_AUDIO_BROADCAST);

        assertThat(mProfile.getProgramInfo()).isEqualTo("");
    }

    private BluetoothLeBroadcastReceiveState createMockReceiveState(
            int broadcastId, boolean isStreaming) {
        BluetoothLeBroadcastReceiveState state = mock(BluetoothLeBroadcastReceiveState.class);
        when(state.getBroadcastId()).thenReturn(broadcastId);

        // BisSyncState containing 1L means it is streaming
        List<Long> bisSyncState = isStreaming ? List.of(1L) : List.of(0L);
        when(state.getBisSyncState()).thenReturn(bisSyncState);

        BluetoothDevice sourceDevice = mock(BluetoothDevice.class);
        when(sourceDevice.getAddress()).thenReturn("00:11:22:33:44:55");
        when(state.getSourceDevice()).thenReturn(sourceDevice);

        return state;
    }

    @Test
    public void onReceiveStateChanged_duringBroadcastRemoval_isSkipped() {
        int localBroadcastId = 9739;
        mBroadcastCallback.onBroadcastStarted(1, localBroadcastId);

        BluetoothDevice mockSink = mock(BluetoothDevice.class);
        when(mBluetoothLeBroadcastAssistant.getConnectedDevices()).thenReturn(List.of(mockSink));

        BluetoothLeBroadcastReceiveState mockReceiveState =
                createMockReceiveState(localBroadcastId, /* isStreaming= */ true);
        when(mockReceiveState.getSourceId()).thenReturn(1);
        when(mBluetoothLeBroadcastAssistant.getAllSources(mockSink))
                .thenReturn(List.of(mockReceiveState));

        // Trigger stop broadcast -> calls stopLocalSourceReceivers() which adds mockSink to pending
        // removal map
        mBroadcastCallback.onBroadcastStopped(1, localBroadcastId);

        // Trigger onReceiveStateChanged with localBroadcastId
        mAssistantCallback.onReceiveStateChanged(mockSink, 1, mockReceiveState);

        // Verify that ACTION_LE_AUDIO_PRIVATE_BROADCAST_RECEIVED intent was NOT sent
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext, atLeastOnce()).sendBroadcast(intentCaptor.capture());
        boolean hasPrivateBroadcastIntent =
                intentCaptor.getAllValues().stream()
                        .anyMatch(
                                intent ->
                                        LocalBluetoothLeBroadcast
                                                .ACTION_LE_AUDIO_PRIVATE_BROADCAST_RECEIVED
                                                .equals(intent.getAction()));
        assertThat(hasPrivateBroadcastIntent).isFalse();
    }

    @Test
    public void onReceiveStateChanged_newBroadcastAfterSourceRemovalFailure_isNotSkipped() {
        int localBroadcastId = 9739;
        int remoteBroadcastId = 3595007;
        mBroadcastCallback.onBroadcastStarted(1, localBroadcastId);

        BluetoothDevice mockSink = mock(BluetoothDevice.class);
        when(mBluetoothLeBroadcastAssistant.getConnectedDevices()).thenReturn(List.of(mockSink));

        BluetoothLeBroadcastReceiveState localReceiveState =
                createMockReceiveState(localBroadcastId, /* isStreaming= */ true);
        when(localReceiveState.getSourceId()).thenReturn(1);
        when(mBluetoothLeBroadcastAssistant.getAllSources(mockSink))
                .thenReturn(List.of(localReceiveState));

        // Trigger stop broadcast -> adds mockSink to pending removal map
        mBroadcastCallback.onBroadcastStopped(1, localBroadcastId);

        // Trigger source removal failure callback -> cleans up the pending removal map
        mAssistantCallback.onSourceRemoveFailed(mockSink, 1, 0);

        // Now trigger onReceiveStateChanged with the new remoteBroadcastId
        BluetoothLeBroadcastReceiveState remoteReceiveState =
                createMockReceiveState(remoteBroadcastId, /* isStreaming= */ true);
        when(remoteReceiveState.getSourceId()).thenReturn(2);
        mAssistantCallback.onReceiveStateChanged(mockSink, 2, remoteReceiveState);

        // Verify that ACTION_LE_AUDIO_PRIVATE_BROADCAST_RECEIVED intent WAS sent successfully
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext, atLeastOnce()).sendBroadcast(intentCaptor.capture());
        boolean hasPrivateBroadcastIntent =
                intentCaptor.getAllValues().stream()
                        .anyMatch(
                                intent ->
                                        LocalBluetoothLeBroadcast
                                                .ACTION_LE_AUDIO_PRIVATE_BROADCAST_RECEIVED
                                                .equals(intent.getAction()));
        assertThat(hasPrivateBroadcastIntent).isTrue();
    }

    @Test
    public void stopLocalSourceReceivers_nullBroadcastAssistant_doesNotCrash() {
        BluetoothProfile.ServiceListener listener = mShadowBluetoothAdapter.getServiceListener();
        listener.onServiceConnected(BluetoothProfile.LE_AUDIO_BROADCAST, mBluetoothLeBroadcast);

        ArgumentCaptor<BluetoothLeBroadcast.Callback> callbackCaptor =
                ArgumentCaptor.forClass(BluetoothLeBroadcast.Callback.class);
        verify(mBluetoothLeBroadcast, atLeastOnce())
                .registerCallback(any(), callbackCaptor.capture());
        BluetoothLeBroadcast.Callback callback = callbackCaptor.getValue();

        // Trigger onBroadcastStopped while assistant is null, should complete successfully
        callback.onBroadcastStopped(1, 9739);
    }
}
