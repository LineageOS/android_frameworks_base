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

package com.android.server.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.AdditionalMatchers.aryEq;

import android.companion.ActionRequest;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.companion.DevicePresenceEvent;
import android.companion.ICompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.companion.IOnDevicePresenceEventListener;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportsChangedListener;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.TestLooperManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.companion.CompanionDeviceManagerServiceInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Collections;
import java.util.List;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlCdmMonitorTest {

    private static final int USER_ID = 10;
    private static final String SERVICE_NAME = "ComputerControlCdmMonitor";

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private Context mMockContext;
    @Mock
    private ICompanionDeviceManager mMockService;
    @Mock
    private CompanionDeviceManagerServiceInternal mMockServiceInternal;
    @Mock
    private ComputerControlCdmMonitor.Listener mMockListener;

    private ComputerControlCdmMonitor mMonitor;
    private TestLooperManager mTestLooperManager;
    private HandlerThread mHandlerThread;
    private long mUptimeMillis;

    @Before
    public void setUp() throws Exception {
        mUptimeMillis = SystemClock.uptimeMillis();
        when(mMockContext.getUserId()).thenReturn(USER_ID);
        when(mMockContext.getOpPackageName()).thenReturn("pkg");
        when(mMockService.getAllAssociationsForUser(anyInt())).thenReturn(Collections.emptyList());

        CompanionDeviceManager companionDeviceManager = new CompanionDeviceManager(mMockService,
                mMockContext);

        mHandlerThread = new HandlerThread("ComputerControlCdmMonitorTest");
        mHandlerThread.start();
        Handler handler = mHandlerThread.getThreadHandler();
        mTestLooperManager = InstrumentationRegistry.getInstrumentation().acquireLooperManager(
                mHandlerThread.getLooper());
        mMonitor = new ComputerControlCdmMonitor(handler, () -> mUptimeMillis,
                companionDeviceManager, mMockServiceInternal, USER_ID);
        mMonitor.addListener(mMockListener);
        mMonitor.start();

        flushCurrentMessages();
    }

    @After
    public void tearDown() throws Exception {
        mTestLooperManager.release();
        mHandlerThread.quit();
    }

    @Test
    public void start_subscribesToAssociations() throws RemoteException {
        verify(mMockServiceInternal).addOnAssociationsChangedListener(any(), eq(USER_ID));
    }

    @Test
    public void getUserId_returnsUserId() {
        assertThat(mMonitor.getUserId()).isEqualTo(USER_ID);
    }

    @Test
    public void stop_unsubscribesFromEverything() throws RemoteException {
        // Setup capturing listeners during start()
        ArgumentCaptor<IOnAssociationsChangedListener> associationsCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(associationsCaptor.capture(),
                eq(USER_ID));

        ArgumentCaptor<IOnMessageReceivedListener> messageCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockServiceInternal).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                messageCaptor.capture());

        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockServiceInternal).addOnTransportsChangedListener(transportCaptor.capture());

        mMonitor.stop();
        flushCurrentMessages();

        verify(mMockServiceInternal).removeOnAssociationsChangedListener(
                eq(associationsCaptor.getValue()),
                eq(USER_ID));
        verify(mMockServiceInternal).removeOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                eq(messageCaptor.getValue()));
        verify(mMockServiceInternal).removeOnTransportsChangedListener(
                eq(transportCaptor.getValue()));
    }

    @Test
    public void associationsChanged_subscribesToPresence() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(captor.capture(),
                eq(USER_ID));

        AssociationInfo association = createAssociation(1, true);

        captor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        verify(mMockService).setOnDevicePresenceEventListener(
                aryEq(new int[]{1}), eq(SERVICE_NAME), any(), eq(USER_ID));
    }

    @Test
    public void associationsChanged_ignoresNonAgentAssociations() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(captor.capture(),
                eq(USER_ID));

        AssociationInfo association = createAssociation(1, false);

        captor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        verify(mMockService, never()).setOnDevicePresenceEventListener(
                any(), any(), any(), anyInt());
        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void associationsChanged_ignoresUntrustedAssociations() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(captor.capture(),
                eq(USER_ID));

        AssociationInfo association = createAssociation(1, false /* trusted */,
                new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION});

        captor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        verify(mMockService, never()).setOnDevicePresenceEventListener(
                any(), any(), any(), anyInt());
        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void associationsChanged_ignoresAssociationsWithoutScreenAutomationTrust()
            throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(captor.capture(),
                eq(USER_ID));

        AssociationInfo association = createAssociation(1, true /* trusted */, new int[0]);

        captor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        verify(mMockService, never()).setOnDevicePresenceEventListener(
                any(), any(), any(), anyInt());
        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void associationsChanged_mixOfAssociations_subscribesOnlyToAgents()
            throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(captor.capture(),
                eq(USER_ID));

        AssociationInfo agent = createAssociation(1, true);
        AssociationInfo nonAgent = createAssociation(2, false);

        captor.getValue().onAssociationsChanged(List.of(agent, nonAgent));
        flushCurrentMessages();

        // Verify that only the agent's ID is passed to the presence listener
        verify(mMockService).setOnDevicePresenceEventListener(
                aryEq(new int[]{1}), eq(SERVICE_NAME), any(), eq(USER_ID));
    }

    @Test
    public void onMessageReceived_fromAgent_triggersListener() throws Exception {
        ArgumentCaptor<IOnMessageReceivedListener> captor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockServiceInternal).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                captor.capture());

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        byte[] payload = new byte[]{1, 2, 3};
        captor.getValue().onMessageReceived(associationId, payload);
        flushCurrentMessages();

        verify(mMockListener).onMessageReceived(associationId, payload);
    }

    @Test
    public void onMessageReceived_fromNonAgent_isIgnored() throws Exception {
        ArgumentCaptor<IOnMessageReceivedListener> captor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockServiceInternal).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                captor.capture());

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, false);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        byte[] payload = new byte[]{1, 2, 3};
        captor.getValue().onMessageReceived(associationId, payload);
        flushCurrentMessages();

        verify(mMockListener, never()).onMessageReceived(anyInt(), any());
    }

    @Test
    public void deviceDisconnect_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(assocCaptor.capture(),
                eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        flushCurrentMessages();

        verify(mMockListener).onAgentConnectionStopped(associationId);
    }

    @Test
    public void deviceConnect_requestsTransportActivation() throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(assocCaptor.capture(),
                eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        flushCurrentMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq("pkg"),
                aryEq(new int[]{associationId}));

        ActionRequest request = actionCaptor.getValue();
        assertThat(request.getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(request.getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
    }

    @Test
    public void deviceDisconnect_requestsTransportDeactivation() throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockServiceInternal).addOnAssociationsChangedListener(assocCaptor.capture(),
                eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        flushCurrentMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        // 1. First trigger connection
        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        flushCurrentMessages();

        // 2. Now disconnect
        DevicePresenceEvent disconnectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(disconnectEvent);
        flushCurrentMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(2)).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq("pkg"),
                aryEq(new int[]{associationId}));

        List<ActionRequest> requests = actionCaptor.getAllValues();
        assertThat(requests.get(0).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(0).getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
        assertThat(requests.get(1).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(1).getOperation()).isEqualTo(ActionRequest.OP_DEACTIVATE);
    }

    @Test
    public void sendPayload_transportReady_sendsMessage() throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(true);

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendPayload(deviceId, payload);
        flushCurrentMessages();

        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                eq(payload),
                aryEq(new int[]{associationId})
        );
    }

    @Test
    public void sendPayload_transportNotReady_queuesAndFlushes() throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(false);

        // Capture transport listener
        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockServiceInternal).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendPayload(deviceId, payload);
        flushCurrentMessages();

        // Verify message NOT sent yet
        verify(mMockService, never()).sendMessage(anyInt(), any(), any());

        // Verify transport activation requested
        final ArgumentCaptor<ActionRequest> actionCaptor =
                ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq("pkg"),
                aryEq(new int[]{associationId}));
        assertThat(actionCaptor.getValue().getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(actionCaptor.getValue().getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);

        // Simulate transport connected
        transportsListener.onTransportsChanged(List.of(association));
        flushCurrentMessages();

        // Verify message is now sent (flushed)
        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                eq(payload),
                aryEq(new int[]{associationId})
        );
    }

    @Test
    public void sendPayload_transportNotReady_nonAgentTransportConnected_doesNotFlush()
            throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, false);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(false);

        // Capture transport listener
        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockServiceInternal).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendPayload(deviceId, payload);
        flushCurrentMessages();

        // Simulate transport connected for a non-agent
        transportsListener.onTransportsChanged(List.of(association));
        flushCurrentMessages();

        // Verify message is NOT flushed
        verify(mMockService, never()).sendMessage(anyInt(), any(), any());
    }

    @Test
    public void sendPayload_transportNotReady_queuesAndFlushes_maxSizeEvictsOldest()
            throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(false);

        // Capture transport listener
        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockServiceInternal).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        // Enqueue more than MAX_PENDING_MESSAGES
        for (int i = 0; i <= ComputerControlCdmMonitor.MAX_PENDING_MESSAGES; i++) {
            mMonitor.sendPayload(deviceId, new byte[]{(byte) i});
            flushCurrentMessages();
        }

        // Simulate transport connected
        transportsListener.onTransportsChanged(List.of(association));
        flushCurrentMessages();

        // Should have sent only the last 20 ones (payloads 1 to 20, missing 0)
        ArgumentCaptor<byte[]> payloadCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(mMockService, times(20)).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD),
                payloadCaptor.capture(),
                aryEq(new int[]{associationId})
        );

        List<byte[]> capturedValues = payloadCaptor.getAllValues();
        assertThat(capturedValues.get(0)).isEqualTo(new byte[]{1});
        assertThat(capturedValues.get(19)).isEqualTo(new byte[]{20});
    }

    @Test
    public void sendPayload_transportNotReady_expiresAfterTtl() throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(false);

        // Capture transport listener
        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockServiceInternal).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        // Enqueue item
        mMonitor.sendPayload(deviceId, new byte[]{1, 2, 3});
        flushCurrentMessages();

        // Wait for TTL to ensure it gets naturally/actively evicted
        mUptimeMillis += ComputerControlCdmMonitor.MESSAGE_TTL_MS + 1;
        // Flush looper to execute the active eviction delayed runnable
        flushCurrentMessages();

        // Simulate transport connected
        transportsListener.onTransportsChanged(List.of(association));
        flushCurrentMessages();

        // Verify message was dropped and NOT sent
        verify(mMockService, never()).sendMessage(anyInt(), any(), any());
    }

    private void flushCurrentMessages() {
        Long nextWhen = mTestLooperManager.peekWhen();
        while (nextWhen != null && nextWhen <= mUptimeMillis + 1000L) {
            Message msg = mTestLooperManager.poll();
            if (msg != null) {
                mTestLooperManager.execute(msg);
            }
            nextWhen = mTestLooperManager.peekWhen();
        }
    }

    private static AssociationInfo createAssociation(int id, boolean isAgent) {
        return createAssociation(id, isAgent, isAgent
                ? new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION}
                : new int[0]);
    }

    private static AssociationInfo createAssociation(int id, boolean trusted, int[] trustTypes) {
        return new AssociationInfo.Builder(id, USER_ID, "pkg")
                .setDisplayName("Device")
                .setTrusted(trusted)
                .setTrustTypes(trustTypes)
                .build();
    }
}
