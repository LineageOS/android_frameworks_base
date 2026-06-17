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
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.FakeRemoteTaskListener;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.LocalTaskStore;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.RemoteTaskFactory;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.RemoteTaskListenerHolder;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.TaskBroadcaster;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.verification.VerificationMode;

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
                        mMockTaskContinuityMessenger,
                        mMockLocalTaskStore,
                        mMockInboundHandoffRequestHandlerFactory,
                        mMockOutboundHandoffRequestHandler,
                        mRemoteTaskListenerHolder);
        mHandoffController.mTaskBroadcaster.set(mMockTaskBroadcaster);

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
                new TaskContinuityMessage.Builder()
                        .setHandoffRequestMessage(handoffRequestMessage)
                        .build());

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
                new TaskContinuityMessage.Builder()
                        .setHandoffRequestResultMessage(handoffRequestResultMessage)
                        .build());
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
    public void onEnableAndDisable_associationConnected_registersAndUnregistersListeners() {
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));
        mHandoffController.enable();
        verifyTaskStackBroadcasterRegistered(times(1));

        mHandoffController.disable();
        verifyTaskStackBroadcasterUnregistered(times(1));
    }

    @Test
    public void onEnableAndDisable_associationNotConnected_doesNotListenToActivityTaskManager() {
        when(mMockTaskContinuityMessenger.getConnectedAssociations()).thenReturn(List.of());
        mHandoffController.enable();
        verifyTaskStackBroadcasterRegistered(never());

        mHandoffController.disable();
        verifyTaskStackBroadcasterUnregistered(never());
    }

    @Test
    public void onDisable_notifiesOfTaskListChanged() {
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
    public void registerRemoteTaskListener_registersListener() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);

        // Verify the listener was notified.
        fakeRemoteTaskListener.verifyListenerEvents(List.of());
    }

    @Test
    public void unregisterRemoteTaskListener_unregistersListener() {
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
    public void onAssociationsChanged_notifiesStoreAndBroadcaster() {
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        notifyAssociationsChanged(associationInfo);
        verify(mMockTaskBroadcaster).onDeviceConnected();
        verifyTaskStackBroadcasterRegistered(times(1));
    }

    @Test
    public void onAssociationsChangedTwice_onlyRegistersListenersOnce() {
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        notifyAssociationsChanged(associationInfo);
        notifyAssociationsChanged(associationInfo);
        verifyTaskStackBroadcasterRegistered(times(1));
    }

    @Test
    public void onAssociationsChangedToEmpty_notifiesStoreAndBroadcaster() {
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        notifyAssociationsChanged(associationInfo);
        when(mMockTaskContinuityMessenger.getConnectedAssociations()).thenReturn(List.of());
        mHandoffController.onAssociationsChanged(List.of());
        fakeRemoteTaskListener.verifyListenerEvents(List.of());
        verifyTaskStackBroadcasterUnregistered(times(1));
    }

    @Test
    public void onAssociationsChanged_notListening_doesNotUnregisterListeners() {
        mHandoffController.onAssociationsChanged(List.of());
        verifyTaskStackBroadcasterUnregistered(never());
    }

    @Test
    public void onTaskStackBroadcastMessageReceived_setsTasks() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        String packageName = "package_name";
        AssociationInfo associationInfo = createAssociationInfo(USER_ID, 1);
        when(mMockTaskContinuityMessenger.getAssociationInfo(associationInfo.getId()))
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
    public void onTaskStackBroadcastMessageReceived_nullDisplayName_doesNotCrash() {
        FakeRemoteTaskListener fakeRemoteTaskListener = new FakeRemoteTaskListener();
        mHandoffController.registerTaskListener(fakeRemoteTaskListener);
        String packageName = "package_name";
        // Create association with null display name, but with a MAC address to satisfy builder validation
        AssociationInfo associationInfo = new AssociationInfo.Builder(1, USER_ID, COMPANION_APP_PACKAGE_NAME)
                .setDisplayName(null)
                .setDeviceMacAddress(android.net.MacAddress.fromString("00:01:02:03:04:05"))
                .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_TASK_CONTINUITY)
                .build();
        when(mMockTaskContinuityMessenger.getAssociationInfo(associationInfo.getId()))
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
        when(mMockTaskContinuityMessenger.getConnectedAssociations()).thenReturn(list);
        mHandoffController.onAssociationsChanged(list);
    }

    private void verifyTaskStackBroadcasterRegistered(VerificationMode verificationMode) {
        verify(mMockActivityTaskManager, verificationMode)
                .registerTaskStackListener(mMockTaskBroadcaster);
        verify(mMockActivityTaskManagerInternal, verificationMode)
                .registerHandoffEnablementListener(mMockTaskBroadcaster);
    }

    private void verifyTaskStackBroadcasterUnregistered(VerificationMode verificationMode) {
        verify(mMockActivityTaskManager, verificationMode)
                .unregisterTaskStackListener(mMockTaskBroadcaster);
        verify(mMockActivityTaskManagerInternal, verificationMode)
                .unregisterHandoffEnablementListener(mMockTaskBroadcaster);
    }
}
