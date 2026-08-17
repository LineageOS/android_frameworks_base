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

package com.android.server.companion.datatransfer.continuity.handoff.tasks;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffOptions;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;
import com.android.server.companion.datatransfer.continuity.handoff.messages.SubscriptionType;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.List;

@Presubmit
public class TaskBroadcasterTest extends TaskContinuityTest {

    private TaskBroadcaster mTaskBroadcaster;

    @Mock private LocalTaskStore mMockLocalTaskStore;

    @Before
    public void setUp() {
        mTaskBroadcaster =
                new TaskBroadcaster(
                        mMockContext, mMockSystemDataTransportMessenger, mMockLocalTaskStore);
    }

    @Test
    public void onDeviceConnected_hasAssociations_sendsMessageToDevice() throws RemoteException {
        List<RemoteTaskInfo> tasks =
                List.of(
                        new RemoteTaskInfo(
                                1, "com.example.app1", true, 100, new HandoffOptions(true, true)),
                        new RemoteTaskInfo(
                                2, "com.example.app3", true, 100, new HandoffOptions(true, false)));
        when(mMockLocalTaskStore.getLocalTasks()).thenReturn(tasks);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));

        mTaskBroadcaster.onDeviceConnected();

        verify(mMockSystemDataTransportMessenger, times(1))
                .sendMessage(eq(createExpectedTaskContinuityMessage(tasks)));
    }

    @Test
    public void maybeUpdateRegistration_hasAssociations_registersListeners() {
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));

        mTaskBroadcaster.maybeUpdateRegistration();

        verify(mMockActivityTaskManager).registerTaskStackListener(any());
        verify(mMockActivityTaskManagerInternal).registerHandoffEnablementListener(any());
    }

    @Test
    public void unregister_hasAssociations_unregistersListeners() {
        // First register
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));
        mTaskBroadcaster.maybeUpdateRegistration();
        verify(mMockActivityTaskManager).registerTaskStackListener(any());

        // Then unregister
        mTaskBroadcaster.unregister();

        verify(mMockActivityTaskManager).unregisterTaskStackListener(any());
        verify(mMockActivityTaskManagerInternal).unregisterHandoffEnablementListener(any());
    }

    @Test
    public void maybeUpdateRegistration_noAssociations_unregistersListeners() {
        // First register
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));
        mTaskBroadcaster.maybeUpdateRegistration();
        verify(mMockActivityTaskManager).registerTaskStackListener(any());

        // Then remove associations
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(List.of());
        mTaskBroadcaster.maybeUpdateRegistration();

        verify(mMockActivityTaskManager).unregisterTaskStackListener(any());
        verify(mMockActivityTaskManagerInternal).unregisterHandoffEnablementListener(any());
    }

    @Test
    public void maybeUpdateRegistration_alreadyRegistered_doesNotRegisterAgain() {
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(createAssociationInfo(USER_ID, 1)));

        mTaskBroadcaster.maybeUpdateRegistration();
        mTaskBroadcaster.maybeUpdateRegistration();

        verify(mMockActivityTaskManager, times(1)).registerTaskStackListener(any());
    }

    @Test
    public void maybeUpdateRegistration_notRegistered_noAssociations_doesNotUnregister() {
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(List.of());

        mTaskBroadcaster.maybeUpdateRegistration();

        verify(mMockActivityTaskManager, never()).unregisterTaskStackListener(any());
    }

    @Test
    public void setSubscriber_updatesMapAndBroadcastsTasks() throws RemoteException {
        List<RemoteTaskInfo> tasks =
                List.of(
                        new RemoteTaskInfo(
                                1, "com.example.app1", true, 100, new HandoffOptions(true, true)));
        when(mMockLocalTaskStore.getLocalTasks()).thenReturn(tasks);

        mTaskBroadcaster.setSubscriber(1, SubscriptionType.HANDOFF_ELIGIBLE_ONLY);

        assertEquals(
                SubscriptionType.HANDOFF_ELIGIBLE_ONLY, mTaskBroadcaster.getSubscriptionType(1));
        verify(mMockSystemDataTransportMessenger, times(1))
                .sendMessage(eq(createExpectedTaskContinuityMessage(tasks)));
    }

    @Test
    public void getSubscriptionType_notFound_returnsNone() {
        assertEquals(SubscriptionType.NONE, mTaskBroadcaster.getSubscriptionType(1));
    }

    @Test
    public void setSubscriber_none_removesFromMap() {
        mTaskBroadcaster.setSubscriber(1, SubscriptionType.ALL_TASK_CHANGES);

        mTaskBroadcaster.setSubscriber(1, SubscriptionType.NONE);

        assertEquals(SubscriptionType.NONE, mTaskBroadcaster.getSubscriptionType(1));
    }

    @Test
    public void pruneSubscribers_prunesInactiveAssociations() {
        mTaskBroadcaster.setSubscriber(1, SubscriptionType.ALL_TASK_CHANGES);
        mTaskBroadcaster.setSubscriber(2, SubscriptionType.HANDOFF_ELIGIBLE_ONLY);

        mTaskBroadcaster.pruneSubscribers(List.of(1));

        assertEquals(SubscriptionType.ALL_TASK_CHANGES, mTaskBroadcaster.getSubscriptionType(1));
        assertEquals(SubscriptionType.NONE, mTaskBroadcaster.getSubscriptionType(2));
    }

    private TaskContinuityMessage createExpectedTaskContinuityMessage(List<RemoteTaskInfo> tasks) {
        TaskStackBroadcastMessage.Builder taskStackBroadcastMessageBuilder =
                new TaskStackBroadcastMessage.Builder();
        for (RemoteTaskInfo task : tasks) {
            taskStackBroadcastMessageBuilder.addRemoteTask(task);
        }

        return new TaskContinuityMessage.Builder()
                .setData(taskStackBroadcastMessageBuilder.build())
                .build();
    }
}
