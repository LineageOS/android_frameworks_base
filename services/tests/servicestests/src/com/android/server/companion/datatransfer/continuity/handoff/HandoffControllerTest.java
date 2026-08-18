/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.handoff;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.datatransfer.continuity.TaskContinuityManager;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffOptions;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;
import com.android.server.companion.datatransfer.continuity.handoff.messages.SubscriptionType;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackSubscriptionUpdateMessage;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.FakeRemoteTaskListener;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.LocalTaskStore;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.RemoteTaskFactory;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.RemoteTaskListenerHolder;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.TaskBroadcaster;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.TaskSubscriptionManager;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.List;

@Presubmit
public class HandoffControllerTest extends TaskContinuityTest {

    @Mock private TaskBroadcaster mMockTaskBroadcaster;
    @Mock private OutboundHandoffRequestHandler mMockOutboundHandoffRequestHandler;
    @Mock private LocalTaskStore mMockLocalTaskStore;
    @Mock private InboundHandoffRequestHandlerFactory mMockInboundHandoffRequestHandlerFactory;
    @Mock private InboundHandoffRequestHandler mMockInboundHandoffRequestHandler;
    private RemoteTaskListenerHolder mRemoteTaskListenerHolder;
    private HandoffController mHandoffController;

    @Before
    public void setUp() {
        mRemoteTaskListenerHolder = new RemoteTaskListenerHolder();
        mHandoffController =
                new HandoffController(
                        USER_ID,
                        mMockContext,
                        mMockSystemDataTransportMessenger,
                        mMockLocalTaskStore,
                        mMockInboundHandoffRequestHandlerFactory,
                        mMockOutboundHandoffRequestHandler,
                        mRemoteTaskListenerHolder,
                        mMockTaskBroadcaster,
                        new TaskSubscriptionManager(mMockSystemDataTransportMessenger));

        when(mMockInboundHandoffRequestHandlerFactory.startRequest(anyInt(), anyInt(), any()))
                .thenReturn(mMockInboundHandoffRequestHandler);
    }

    @Test
    public void testRequestHandoff_callsOutboundHandoffRequestHandler() {
        int associationId = 1;
        int remoteTaskId = 2;
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mHandoffController.enable();
        mHandoffController.requestHandoff(associationId, remoteTaskId, callback);
        verify(mMockOutboundHandoffRequestHandler)
                .requestHandoff(associationId, remoteTaskId, callback);
    }

    @Test
    public void testRequestHandoff_handoffDisabled_returnsFailure() {
        int associationId = 1;
        int remoteTaskId = 2;
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mHandoffController.requestHandoff(associationId, remoteTaskId, callback);
        callback.verifyInvoked(
                associationId,
                remoteTaskId,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_HANDOFF_DISABLED);
    }

    @Test
    public void testOnHandoffRequestMessageReceived_startsInboundHandoffRequest() {
        int associationId = 1;
        int taskId = 1;
        HandoffRequestMessage handoffRequestMessage = new HandoffRequestMessage(taskId);
        mHandoffController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder().setData(handoffRequestMessage).build());

        verify(mMockInboundHandoffRequestHandlerFactory)
                .startRequest(eq(associationId), eq(taskId), any());
    }

    @Test
    public void testPushTaskToAssociation_startsInboundHandoffRequest() {
        int associationId = 1;
        int taskId = 2;

        mHandoffController.pushTaskToAssociation(associationId, taskId);

        verify(mMockInboundHandoffRequestHandlerFactory)
                .startRequest(eq(associationId), eq(taskId), any());
    }

    @Test
    public void testGetLocalTasks_returnsTasksFromLocalTaskStore() {
        List<RemoteTaskInfo> expectedTasks =
                List.of(new RemoteTaskInfo(1, "pkg", true, 100, new HandoffOptions(true, false)));
        when(mMockLocalTaskStore.getLocalTasks()).thenReturn(expectedTasks);

        List<RemoteTaskInfo> actualTasks = mHandoffController.getLocalTasks();

        assertEquals(expectedTasks, actualTasks);
    }

    @Test
    public void testOnHandoffRequestResultMessageReceived_callsOutboundHandoffRequestHandler() {
        int associationId = 1;
        HandoffRequestResultMessage handoffRequestResultMessage =
                new HandoffRequestResultMessage(1, 1, List.of());
        mHandoffController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder().setData(handoffRequestResultMessage).build());
        verify(mMockOutboundHandoffRequestHandler)
                .onHandoffRequestResultMessageReceived(associationId, handoffRequestResultMessage);
    }

    @Test
    public void testOnDisabled_cancelsAllOutboundRequests() {
        mHandoffController.enable();
        mHandoffController.disable();
        verify(mMockOutboundHandoffRequestHandler).cancelAllOutboundRequests();
    }

    @Test
    public void testOnEnableAndDisable_associationConnected_registersAndUnregistersListeners() {
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));
        mHandoffController.enable();
        verify(mMockTaskBroadcaster, times(1)).onDeviceConnected();

        mHandoffController.disable();
        verify(mMockTaskBroadcaster, times(1)).unregister();
    }

    @Test
    public void testOnEnableAndDisable_associationNotConnected_stillUpdatesRegistration() {
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(List.of());
        mHandoffController.enable();
        verify(mMockTaskBroadcaster, times(1)).onDeviceConnected();

        mHandoffController.disable();
        verify(mMockTaskBroadcaster, times(1)).unregister();
    }

    @Test
    public void testOnDisable_notifiesOfTaskListChanged() {
        mHandoffController.enable();

        // Register a listener, verify it is notified.
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        fakeRemoteTaskListener.verifyListenerEvents(List.of());

        // Disable the controller, verify the listener was notified again.
        mHandoffController.disable();
        fakeRemoteTaskListener.verifyListenerEvents(List.of(), List.of());
    }

    @Test
    public void testRegisterRemoteTaskListener_registersListener() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);

        // Verify the listener was notified.
        fakeRemoteTaskListener.verifyListenerEvents(List.of());
    }

    @Test
    public void testUnregisterRemoteTaskListener_unregistersListener() {
        // Register a listener, verify it is notified.
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        fakeRemoteTaskListener.verifyListenerEvents(List.of());

        // Unregister the listener
        mHandoffController.unregisterTaskListener(fakeRemoteTaskListener);

        // Send a new task stack broadcast message, verify the listener was not notified.
        TaskStackBroadcastMessage taskStackBroadcastMessage =
                new TaskStackBroadcastMessage(List.of());
        mHandoffController.onTaskStackBroadcastMessageReceived(1, taskStackBroadcastMessage);
        fakeRemoteTaskListener.verifyListenerEvents(List.of());
    }

    @Test
    public void testOnAssociationsChanged_notifiesBroadcaster() {
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        mHandoffController.enable();
        notifyAssociationsChanged(associationInfo);
        verify(mMockTaskBroadcaster, times(2)).onDeviceConnected();
    }

    @Test
    public void testOnAssociationsChangedToEmpty_notifiesBroadcaster() {
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        mHandoffController.enable();
        notifyAssociationsChanged(associationInfo);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(List.of());
        mHandoffController.onAssociationsChanged(List.of());
        fakeRemoteTaskListener.verifyListenerEvents(List.of());
        // once for enable, once for connected, once for empty
        verify(mMockTaskBroadcaster, times(3)).onDeviceConnected();
    }

    @Test
    public void testOnAssociationsChanged_notListening_stillUpdatesRegistration() {
        mHandoffController.onAssociationsChanged(List.of());
        verify(mMockTaskBroadcaster, never()).onDeviceConnected();
        verify(mMockTaskBroadcaster, never()).unregister();
    }

    @Test
    public void testOnTaskStackBroadcastMessageReceived_setsTasks() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        String packageName = "package_name";
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getAssociationInfo(associationInfo.getId()))
                .thenReturn(associationInfo);
        setApplicationInfo(packageName, "label");
        RemoteTaskInfo remoteTaskInfo =
                new RemoteTaskInfo(1, packageName, true, 100, new HandoffOptions(true, false));
        mHandoffController.onTaskStackBroadcastMessageReceived(
                associationInfo.getId(), new TaskStackBroadcastMessage(List.of(remoteTaskInfo)));
        fakeRemoteTaskListener.verifyListenerEvents(
                List.of(),
                List.of(
                        RemoteTaskFactory.create(
                                mMockPackageManager,
                                USER_ID,
                                associationInfo.getId(),
                                associationInfo.getDisplayName().toString(),
                                remoteTaskInfo)));
    }

    @Test
    public void testOnTaskStackBroadcastMessageReceived_nullDisplayName_doesNotCrash() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        String packageName = "package_name";
        // Create association with null display name, but with a MAC address to satisfy builder
        // validation
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(1, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setDisplayName(null)
                        .setDeviceMacAddress(android.net.MacAddress.fromString("00:01:02:03:04:05"))
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_TASK_CONTINUITY)
                        .build();
        when(mMockSystemDataTransportMessenger.getAssociationInfo(associationInfo.getId()))
                .thenReturn(associationInfo);
        setApplicationInfo(packageName, "label");
        RemoteTaskInfo remoteTaskInfo =
                new RemoteTaskInfo(1, packageName, true, 100, new HandoffOptions(true, false));
        mHandoffController.onTaskStackBroadcastMessageReceived(
                associationInfo.getId(), new TaskStackBroadcastMessage(List.of(remoteTaskInfo)));
        fakeRemoteTaskListener.verifyListenerEvents(
                List.of(),
                List.of(
                        RemoteTaskFactory.create(
                                mMockPackageManager,
                                USER_ID,
                                associationInfo.getId(),
                                "",
                                remoteTaskInfo)));
    }

    private void notifyAssociationsChanged(AssociationInfo... associationInfos) {
        List<AssociationInfo> list = List.of(associationInfos);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(list);
        mHandoffController.onAssociationsChanged(list);
    }

    @Test
    public void testEnable_sendsSubscriptionToAllConnectedAssociations() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        mHandoffController.enable();

        verify(mMockSystemDataTransportMessenger)
                .sendMessage(
                        eq(association.getId()),
                        eq(
                                createExpectedSubscriptionMessage(
                                        SubscriptionType.HANDOFF_ELIGIBLE_ONLY)));
    }

    @Test
    public void testDisable_sendsNoneSubscriptionToAllConnectedAssociations() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));
        mHandoffController.enable();

        mHandoffController.disable();

        verify(mMockSystemDataTransportMessenger)
                .sendMessage(
                        eq(association.getId()),
                        eq(createExpectedSubscriptionMessage(SubscriptionType.NONE)));
    }

    @Test
    public void testOnAssociationsChanged_updatesSubscribersAndSendsSubscriptions() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getAssociationInfo(association.getId()))
                .thenReturn(association);
        mHandoffController.enable();

        notifyAssociationsChanged(association);

        verify(mMockSystemDataTransportMessenger)
                .sendMessage(
                        eq(association.getId()),
                        eq(
                                createExpectedSubscriptionMessage(
                                        SubscriptionType.HANDOFF_ELIGIBLE_ONLY)));
    }

    @Test
    public void testOnTaskStackSubscriptionUpdateMessageReceived_updatesSubscriptionType() {
        int associationId = 1;
        TaskStackSubscriptionUpdateMessage message =
                new TaskStackSubscriptionUpdateMessage(SubscriptionType.ALL_TASK_CHANGES);

        mHandoffController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(message).build());

        verify(mMockTaskBroadcaster)
                .updateSubscriber(associationId, SubscriptionType.ALL_TASK_CHANGES);
    }

    private TaskContinuityMessage createExpectedSubscriptionMessage(SubscriptionType type) {
        return new TaskContinuityMessage.Builder()
                .setData(new TaskStackSubscriptionUpdateMessage(type))
                .build();
    }
}
