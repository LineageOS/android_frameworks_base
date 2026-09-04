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

package com.android.server.security.authenticationpolicy.agent;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;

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
import java.util.UUID;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class CDMAgentMonitorTest {

    private static final int USER_ID = 10;
    private static final String SERVICE_NAME = "CDMAgentMonitor_" + USER_ID;
    private static final String TEST_PACKAGE_NAME = "pkg";

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private Context mMockContext;
    @Mock
    private ICompanionDeviceManager mMockService;
    @Mock
    private CDMAgentMonitor.Listener mMockListener;

    private CompanionDeviceManager mCompanionDeviceManager;
    private Handler mHandler;
    private CDMAgentMonitor mMonitor;

    private TestableLooper mTestableLooper;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getUserId()).thenReturn(USER_ID);
        when(mMockContext.getOpPackageName()).thenReturn(TEST_PACKAGE_NAME);
        when(mMockService.getAllAssociationsForUser(anyInt())).thenReturn(Collections.emptyList());

        mCompanionDeviceManager = new CompanionDeviceManager(mMockService, mMockContext);
        mTestableLooper = TestableLooper.get(this);
        mHandler = new Handler(mTestableLooper.getLooper());

        mMonitor = new CDMAgentMonitor(
                mHandler, USER_ID, mCompanionDeviceManager, mMockListener);

        mMonitor.start();
        mTestableLooper.processAllMessages();
    }

    @Test
    public void testStart_subscribesToAssociations() throws RemoteException {
        verify(mMockService).addOnAssociationsChangedListener(any(), eq(USER_ID));
    }

    @Test
    public void testAssociationsChanged_subscribesToPresence() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        AssociationInfo association = createAssociation(1, true);

        captor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        verify(mMockService).setOnDevicePresenceEventListener(
                eq(new int[]{1}), eq(SERVICE_NAME), any(), eq(USER_ID));
    }

    @Test
    public void testAssociationsChanged_ignoresNonAgentAssociations() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        AssociationInfo association = createAssociation(1, false);

        captor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        // Should NOT call setOnDevicePresenceEventListener, but instead remove any existing ones
        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void testAssociationsChanged_mixOfAssociations_subscribesOnlyToAgents()
            throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        AssociationInfo agent = createAssociation(1, true);
        AssociationInfo nonAgent = createAssociation(2, false);

        captor.getValue().onAssociationsChanged(List.of(agent, nonAgent));
        mTestableLooper.processAllMessages();

        // Verify that only the agent's ID is passed to the presence listener
        verify(mMockService).setOnDevicePresenceEventListener(
                eq(new int[]{1}), eq(SERVICE_NAME), any(), eq(USER_ID));
    }

    @Test
    public void testPresenceEvent_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStarted(associationId);
    }

    @Test
    public void testDisconnectedEvent_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();
        verify(mMockListener).onAgentConnectionStarted(associationId);

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStopped(associationId);
    }

    @Test
    public void testPresenceEvent_bleAppeared_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_APPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStarted(associationId);
    }

    @Test
    public void testPresenceEvent_selfManagedAppeared_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStarted(associationId);
    }

    @Test
    public void testDisconnectedEvent_bleDisappeared_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_APPEARED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();
        verify(mMockListener).onAgentConnectionStarted(associationId);

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_DISAPPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStopped(associationId);
    }

    @Test
    public void testDisconnectedEvent_selfManagedDisappeared_triggersListener()
            throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();
        verify(mMockListener).onAgentConnectionStarted(associationId);

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStopped(associationId);
    }

    @Test
    public void testDisconnectedEvent_associationRemoved_triggersListener() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();
        verify(mMockListener).onAgentConnectionStarted(associationId);

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_ASSOCIATION_REMOVED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStopped(associationId);
    }

    @Test
    public void testStop_unsubscribes() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        mMonitor.stop();
        mTestableLooper.processAllMessages();

        verify(mMockService).removeOnAssociationsChangedListener(eq(captor.getValue()),
                eq(USER_ID));
    }

    @Test
    public void testPresenceEvent_Connected_requestsTransportActivation() throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        DevicePresenceEvent event = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(event);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));

        ActionRequest request = actionCaptor.getValue();
        assertThat(request.getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(request.getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
    }

    @Test
    public void testPresenceEvent_Disconnected_requestsTransportDeactivation() throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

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
        mTestableLooper.processAllMessages();

        // 2. Now disconnect
        DevicePresenceEvent disconnectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build();

        presenceCaptor.getValue().onDevicePresence(disconnectEvent);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(2)).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));

        List<ActionRequest> requests = actionCaptor.getAllValues();
        assertThat(requests.get(0).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(0).getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
        assertThat(requests.get(1).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(1).getOperation()).isEqualTo(ActionRequest.OP_DEACTIVATE);
    }

    @Test
    public void testPresenceEvent_selfManaged_requestsTransportActivationAndDeactivation()
            throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        // 1. Trigger self-managed appeared
        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();

        // 2. Trigger self-managed disappeared
        DevicePresenceEvent disconnectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(disconnectEvent);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(2)).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));

        List<ActionRequest> requests = actionCaptor.getAllValues();
        assertThat(requests.get(0).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(0).getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
        assertThat(requests.get(1).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(1).getOperation()).isEqualTo(ActionRequest.OP_DEACTIVATE);
    }

    @Test
    public void testPresenceEvent_ble_requestsTransportActivationAndDeactivation()
            throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        // 1. Trigger BLE appeared
        DevicePresenceEvent connectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_APPEARED)
                .build();
        presenceCaptor.getValue().onDevicePresence(connectEvent);
        mTestableLooper.processAllMessages();

        // 2. Trigger BLE disappeared
        DevicePresenceEvent disconnectEvent = new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_DISAPPEARED)
                .build();

        presenceCaptor.getValue().onDevicePresence(disconnectEvent);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(2)).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));

        List<ActionRequest> requests = actionCaptor.getAllValues();
        assertThat(requests.get(0).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(0).getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
        assertThat(requests.get(1).getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(requests.get(1).getOperation()).isEqualTo(ActionRequest.OP_DEACTIVATE);
    }

    @Test
    public void testMultiProtocolPresence_sessionBoundaryMaintainedAcrossProtocols()
            throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        // 1. BLE appears -> session started, transport activated
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_APPEARED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, times(1)).onAgentConnectionStarted(associationId);
        ArgumentCaptor<ActionRequest> activateCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(1)).requestAction(
                activateCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));
        assertThat(activateCaptor.getValue().getOperation())
                .isEqualTo(ActionRequest.OP_ACTIVATE);

        // 2. BT connects while BLE is active -> session already created, no additional callbacks
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, times(1)).onAgentConnectionStarted(associationId);
        verify(mMockService, times(1)).requestAction(any(), any(), any(), any());

        // 3. BT disconnects while BLE is still active -> session remains active
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, never()).onAgentConnectionStopped(associationId);
        verify(mMockService, times(1)).requestAction(any(), any(), any(), any());

        // 4. BLE disappears -> no protocols active, session destroyed and transport deactivated
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BLE_DISAPPEARED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, times(1)).onAgentConnectionStopped(associationId);
        ArgumentCaptor<ActionRequest> allActionsCaptor =
                ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService, times(2)).requestAction(
                allActionsCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));
        assertThat(allActionsCaptor.getAllValues().get(1).getOperation())
                .isEqualTo(ActionRequest.OP_DEACTIVATE);
    }

    @Test
    public void testInitialPresence_detectedViaProtocol_activatesTransportAndStartsSession()
            throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        // Mock protocol-specific initial presence: BLE is present, BT and self-managed are false
        when(mMockService.isDevicePresentByProtocol(
                eq(associationId), eq(CompanionDeviceManager.PROTOCOL_BLE))).thenReturn(true);
        when(mMockService.isDevicePresentByProtocol(
                eq(associationId), eq(CompanionDeviceManager.PROTOCOL_BT))).thenReturn(false);
        when(mMockService.isDevicePresentByProtocol(
                eq(associationId),
                eq(CompanionDeviceManager.PROTOCOL_SELF_MANAGED_APPEARED))).thenReturn(false);

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        verify(mMockListener).onAgentConnectionStarted(associationId);

        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));
        assertThat(actionCaptor.getValue().getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(actionCaptor.getValue().getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);
    }

    @Test
    public void testRedundantPresenceEvents_ignored() throws Exception {
        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));

        int associationId = 123;
        AssociationInfo association = createAssociation(associationId, true);
        when(mMockService.getAllAssociationsForUser(eq(USER_ID))).thenReturn(List.of(association));

        assocCaptor.getValue().onAssociationsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IOnDevicePresenceEventListener> presenceCaptor =
                ArgumentCaptor.forClass(IOnDevicePresenceEventListener.class);
        verify(mMockService).setOnDevicePresenceEventListener(
                any(), eq(SERVICE_NAME), presenceCaptor.capture(), eq(USER_ID));

        // Disconnect event for an association that is not present should not trigger callbacks
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, never()).onAgentConnectionStopped(anyInt());
        verify(mMockService, never()).requestAction(any(), any(), any(), any());

        // Connect BT
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, times(1)).onAgentConnectionStarted(associationId);
        verify(mMockService, times(1)).requestAction(any(), any(), any(), any());

        // Duplicate connect BT
        presenceCaptor.getValue().onDevicePresence(new DevicePresenceEvent.Builder()
                .setAssociationId(associationId)
                .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                .build());
        mTestableLooper.processAllMessages();

        verify(mMockListener, times(1)).onAgentConnectionStarted(associationId);
        verify(mMockService, times(1)).requestAction(any(), any(), any(), any());
    }

    private AssociationInfo createAssociation(int id, boolean isAgent) {
        AssociationInfo.Builder builder =
                new AssociationInfo.Builder(id, USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Device");
        if (isAgent) {
            builder.setTrusted(true)
                    .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                    .setDeviceId(new DeviceId.Builder().setCustomId(String.valueOf(id)).build());
        }
        return builder.build();
    }

    @Test
    public void testAssociationsChanged_untrustedAgent_ignored() throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        AssociationInfo untrustedAssociation =
                new AssociationInfo.Builder(1, USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Device")
                        .setTrusted(false)
                        .setTrustTypes(
                                new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                        .build();

        captor.getValue().onAssociationsChanged(List.of(untrustedAssociation));
        mTestableLooper.processAllMessages();

        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void testAssociationsChanged_agentWithoutScreenAutomationTrust_ignored()
            throws RemoteException {
        ArgumentCaptor<IOnAssociationsChangedListener> captor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockService).addOnAssociationsChangedListener(captor.capture(), eq(USER_ID));

        AssociationInfo associationNoScreenAutomation =
                new AssociationInfo.Builder(1, USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Device")
                        .setTrusted(true)
                        .setTrustTypes(new int[]{})
                        .build();

        captor.getValue().onAssociationsChanged(List.of(associationNoScreenAutomation));
        mTestableLooper.processAllMessages();

        verify(mMockService, atLeastOnce()).removeOnDevicePresenceEventListener(eq(SERVICE_NAME),
                eq(USER_ID));
    }

    @Test
    public void testSendInitiateAuthMessage_untrustedAssociation_throwsException()
            throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo untrustedAssociation = new AssociationInfo.Builder(
                associationId, USER_ID, TEST_PACKAGE_NAME)
                .setDisplayName("Device")
                .setTrusted(false)
                .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                .build();

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(untrustedAssociation);

        final byte[] payload = new byte[]{1, 2, 3};
        assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mMonitor.sendInitiateAuthMessage(deviceId, payload));
    }

    @Test
    public void testSendInitiateAuthMessage_noScreenAutomationTrust_throwsException()
            throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo associationNoScreenAutomation = new AssociationInfo.Builder(
                associationId, USER_ID, TEST_PACKAGE_NAME)
                .setDisplayName("Device")
                .setTrusted(true)
                .setTrustTypes(new int[]{})
                .build();

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(associationNoScreenAutomation);

        final byte[] payload = new byte[]{1, 2, 3};
        assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mMonitor.sendInitiateAuthMessage(deviceId, payload));
    }

    @Test
    public void testOnMessageReceived_untrustedAssociation_ignored() throws Exception {
        final int associationId = 123;
        final AssociationInfo untrustedAssociation = new AssociationInfo.Builder(
                associationId, USER_ID, TEST_PACKAGE_NAME)
                .setDisplayName("Device")
                .setTrusted(false)
                .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                .build();

        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(untrustedAssociation));

        ArgumentCaptor<IOnMessageReceivedListener> msgCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockService).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                msgCaptor.capture());

        final byte[] payload = new byte[]{1, 2, 3};
        msgCaptor.getValue().onMessageReceived(associationId, payload);
        mTestableLooper.processAllMessages();

        verify(mMockListener, never()).onMessageReceived(anyInt(), any());
    }

    @Test
    public void testOnMessageReceived_noScreenAutomationTrust_ignored()
            throws Exception {
        final int associationId = 123;
        final AssociationInfo associationNoScreenAutomation = new AssociationInfo.Builder(
                associationId, USER_ID, TEST_PACKAGE_NAME)
                .setDisplayName("Device")
                .setTrusted(true)
                .setTrustTypes(new int[]{})
                .build();

        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(associationNoScreenAutomation));

        ArgumentCaptor<IOnMessageReceivedListener> msgCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockService).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                msgCaptor.capture());

        final byte[] payload = new byte[]{1, 2, 3};
        msgCaptor.getValue().onMessageReceived(associationId, payload);
        mTestableLooper.processAllMessages();

        verify(mMockListener, never()).onMessageReceived(anyInt(), any());
    }

    @Test
    public void testSendInitiateAuthMessage_transportReady_sendsMessage() throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAssociationByDeviceId(eq(USER_ID), eq(deviceId)))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(true);

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(deviceId, payload);
        mTestableLooper.processAllMessages();

        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{associationId})
        );
    }

    @Test
    public void testSendInitiateAuthMessage_transportNotReady_queuesAndFlushes() throws Exception {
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
        verify(mMockService).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(deviceId, payload);
        mTestableLooper.processAllMessages();

        // Verify message NOT sent yet
        verify(mMockService, never()).sendMessage(anyInt(), any(), any());

        // Verify transport activation requested
        final ArgumentCaptor<ActionRequest> actionCaptor =
                ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));
        assertThat(actionCaptor.getValue().getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(actionCaptor.getValue().getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);

        // Simulate transport connected
        transportsListener.onTransportsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        // Verify message is now sent (flushed)
        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{associationId})
        );
    }

    @Test
    public void testSendInitiateAuthMessage_byId_transportReady_sendsMessage() throws Exception {
        final int associationId = 123;
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(association));
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(true);

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(associationId, payload);
        mTestableLooper.processAllMessages();

        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{associationId})
        );
    }

    @Test
    public void testSendInitiateAuthMessage_byId_transportNotReady_queuesAndFlushes() throws Exception {
        final int associationId = 123;
        final AssociationInfo association = createAssociation(associationId, true);

        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(association));
        when(mMockService.isSystemDataTransportAttached(associationId))
                .thenReturn(false);

        final ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockService).addOnTransportsChangedListener(transportCaptor.capture());
        final IOnTransportsChangedListener transportsListener = transportCaptor.getValue();

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(associationId, payload);
        mTestableLooper.processAllMessages();

        // Verify message NOT sent yet
        verify(mMockService, never()).sendMessage(anyInt(), any(), any());

        // Verify transport activation requested
        ArgumentCaptor<ActionRequest> actionCaptor = ArgumentCaptor.forClass(ActionRequest.class);
        verify(mMockService).requestAction(
                actionCaptor.capture(), eq(SERVICE_NAME), eq(TEST_PACKAGE_NAME),
                eq(new int[]{associationId}));
        assertThat(actionCaptor.getValue().getAction()).isEqualTo(ActionRequest.REQUEST_TRANSPORT);
        assertThat(actionCaptor.getValue().getOperation()).isEqualTo(ActionRequest.OP_ACTIVATE);

        // Simulate transport connected
        transportsListener.onTransportsChanged(List.of(association));
        mTestableLooper.processAllMessages();

        // Verify message is now sent (flushed)
        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{associationId})
        );
    }

    @Test
    public void testGetDeviceIdForAssociation_success() throws Exception {
        final int associationId = 123;
        final DeviceId deviceId = new DeviceId.Builder()
                .setCustomId("device_123")
                .build();
        final AssociationInfo association =
                new AssociationInfo.Builder(associationId, USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Device")
                        .setTrusted(true)
                        .setTrustTypes(
                                new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                        .setDeviceId(deviceId)
                        .build();
        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(association));

        final DeviceId result = mMonitor.getDeviceIdForAssociation(associationId);
        assertThat(result).isEqualTo(deviceId);
    }

    @Test
    public void testGetDeviceIdForAssociation_nullDeviceId_returnsFallback()
            throws Exception {
        final int associationId = 123;
        final AssociationInfo association =
                new AssociationInfo.Builder(associationId, USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Device")
                        .setTrusted(true)
                        .setTrustTypes(
                                new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                        .build();
        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(List.of(association));

        final DeviceId result = mMonitor.getDeviceIdForAssociation(associationId);
        assertThat(result).isNotNull();
        assertThat(result.getCustomId()).isEqualTo(String.valueOf(associationId));
    }

    @Test
    public void testGetDeviceIdForAssociation_associationNotFound_returnsFallback()
            throws Exception {
        final int associationId = 123;
        when(mMockService.getAllAssociationsForUser(eq(USER_ID)))
                .thenReturn(Collections.emptyList());

        final DeviceId result = mMonitor.getDeviceIdForAssociation(associationId);
        assertThat(result).isNotNull();
        assertThat(result.getCustomId()).isEqualTo(String.valueOf(associationId));
    }

    @Test
    public void testSendInitiateAuthMessage_success() throws Exception {
        final UUID associationToken = UUID.randomUUID();
        final AssociationInfo association = createAssociation(123, true);
        when(mMockService.getAssociationByAssociationToken(
                eq(USER_ID), eq(new ParcelUuid(associationToken))))
                .thenReturn(association);
        when(mMockService.isSystemDataTransportAttached(123)).thenReturn(true);

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(association, payload);
        mTestableLooper.processAllMessages();

        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{123})
        );
    }

    @Test
    public void testGetAssociationByAssociationTokenOrThrow_success() throws Exception {
        final UUID associationToken = UUID.randomUUID();
        final AssociationInfo association = createAssociation(123, true);
        when(mMockService.getAssociationByAssociationToken(
                eq(USER_ID), eq(new ParcelUuid(associationToken))))
                .thenReturn(association);

        final AssociationInfo result =
                mMonitor.getAssociationByAssociationTokenOrThrow(associationToken);
        assertThat(result).isEqualTo(association);
    }

    @Test
    public void
            testGetAssociationByAssociationTokenOrThrow_notFound_throwsException()
            throws Exception {
        final UUID associationToken = UUID.randomUUID();
        when(mMockService.getAssociationByAssociationToken(
                eq(USER_ID), eq(new ParcelUuid(associationToken))))
                .thenReturn(null);

        assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mMonitor.getAssociationByAssociationTokenOrThrow(associationToken));
    }

    @Test
    public void testSendInitiateAuthMessage_withAssociationInfo_success() throws Exception {
        final AssociationInfo association = createAssociation(123, true);
        when(mMockService.isSystemDataTransportAttached(123)).thenReturn(true);

        final byte[] payload = new byte[]{1, 2, 3};
        mMonitor.sendInitiateAuthMessage(association, payload);
        mTestableLooper.processAllMessages();

        verify(mMockService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(payload),
                eq(new int[]{123})
        );
    }
}
