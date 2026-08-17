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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.HandoffActivityData;
import android.companion.datatransfer.continuity.TaskContinuityManager;
import android.content.ComponentName;
import android.os.PersistableBundle;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffActivityDataMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.tasks.RemoteTaskListenerHolder;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;

public class OutboundHandoffRequestHandlerTest extends TaskContinuityTest {

    @Mock private RemoteTaskListenerHolder mMockRemoteTaskListenerHolder;
    @Mock private HandoffActivityStarter mMockHandoffActivityStarter;

    private OutboundHandoffRequestHandler mOutboundHandoffRequestHandler;

    @Before
    public void setUp() {
        mOutboundHandoffRequestHandler =
                new OutboundHandoffRequestHandler(
                        mMockSystemDataTransportMessenger,
                        mMockRemoteTaskListenerHolder,
                        mMockHandoffActivityStarter);
    }

    @Test
    public void testRequestHandoff_success() throws Exception {
        int associationId = 1;
        int taskId = 1;
        FakeHandoffRequestCallback callbackHolder = new FakeHandoffRequestCallback();
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());

        // Request a handoff to a device.
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callbackHolder);

        // Verify HandoffRequestMessage was sent.
        verify(mMockSystemDataTransportMessenger)
                .sendMessage(
                        eq(associationId),
                        eq(
                                new TaskContinuityMessage.Builder()
                                        .setData(new HandoffRequestMessage(taskId))
                                        .build()));

        // Simulate a response message.
        ComponentName expectedComponentName =
                new ComponentName("com.example.app", "com.example.app.Activity");
        PersistableBundle expectedExtras = new PersistableBundle();
        expectedExtras.putString("key", "value");
        HandoffActivityData handoffActivityData =
                new HandoffActivityData.Builder(expectedComponentName)
                        .setExtras(expectedExtras)
                        .build();
        HandoffActivityDataMessage activityDataMessage =
                new HandoffActivityDataMessage(handoffActivityData, List.of());

        when(mMockHandoffActivityStarter.start(eq(activityDataMessage))).thenReturn(true);

        HandoffRequestResultMessage handoffRequestResultMessage =
                new HandoffRequestResultMessage(
                        taskId,
                        TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS,
                        List.of(activityDataMessage));
        mOutboundHandoffRequestHandler.onHandoffRequestResultMessageReceived(
                associationId, handoffRequestResultMessage);

        // Verify the starter was called.
        verify(mMockHandoffActivityStarter).start(eq(activityDataMessage));

        // Verify the callback was invoked.
        callbackHolder.verifyInvoked(
                associationId, taskId, TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS);

        // Verify the task was removed from the store.
        verify(mMockRemoteTaskListenerHolder).notifyTaskHandedOff(associationId, taskId);
    }

    @Test
    public void testRequestHandoff_associationNotConnected_returnsFailure() {
        int associationId = 1;
        int taskId = 1;
        FakeHandoffRequestCallback callbackHolder = new FakeHandoffRequestCallback();
        doReturn(SystemDataTransportMessenger.SendMessageResult.FAILURE_ASSOCIATION_NOT_FOUND)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());

        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callbackHolder);

        // Verify the callback was invoked.
        callbackHolder.verifyInvoked(
                associationId,
                taskId,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_DEVICE_NOT_FOUND);
    }

    @Test
    public void testRequestHandoff_multipleTimes_sendsMultipleMessages() throws Exception {
        int associationId = 1;
        int taskId = 1;
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());

        // Request handoff multiple times.
        FakeHandoffRequestCallback firstCallback = new FakeHandoffRequestCallback();
        FakeHandoffRequestCallback secondCallback = new FakeHandoffRequestCallback();
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, firstCallback);
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, secondCallback);

        verify(mMockSystemDataTransportMessenger, times(2))
                .sendMessage(
                        eq(associationId),
                        eq(
                                new TaskContinuityMessage.Builder()
                                        .setData(new HandoffRequestMessage(taskId))
                                        .build()));
    }

    @Test
    public void testRequestHandoff_failureStatusCode_returnsFailure() {
        // Request a handoff
        int associationId = 1;
        int taskId = 1;
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callback);

        // Simulate a message failure
        int failureStatusCode = TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_TIMEOUT;
        mOutboundHandoffRequestHandler.onHandoffRequestResultMessageReceived(
                associationId,
                new HandoffRequestResultMessage(taskId, failureStatusCode, List.of()));

        // Verify the callback was invoked.
        callback.verifyInvoked(associationId, taskId, failureStatusCode);

        // Verify no intent was launched.
        verify(mMockActivityTaskManagerInternal, never())
                .startActivityWithConfig(any(), any(), any(), any(), anyInt());
    }

    @Test
    public void testRequestHandoff_noActivities_returnsFailure() {
        // Request a handoff
        int associationId = 1;
        int taskId = 1;
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callback);

        // Return no data for this request.
        mOutboundHandoffRequestHandler.onHandoffRequestResultMessageReceived(
                associationId,
                new HandoffRequestResultMessage(
                        taskId, TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS, List.of()));

        // Verify the callback was invoked.
        callback.verifyInvoked(
                associationId,
                taskId,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_OTHER_INTERNAL_ERROR);

        // Verify no activity was started.
        verify(mMockHandoffActivityStarter, never()).start(any());
    }

    @Test
    public void testRequestHandoff_messageWithNullActivity_returnsFailure() {
        // Request a handoff
        int associationId = 1;
        int taskId = 1;
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callback);

        // Return no data for this request.
        List<HandoffActivityDataMessage> activities = new ArrayList<>();
        activities.add(null);

        mOutboundHandoffRequestHandler.onHandoffRequestResultMessageReceived(
                associationId,
                new HandoffRequestResultMessage(
                        taskId, TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS, activities));

        // Verify the callback was invoked.
        callback.verifyInvoked(
                associationId,
                taskId,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_OTHER_INTERNAL_ERROR);

        // Verify no activity was started.
        verify(mMockHandoffActivityStarter, never()).start(any());
    }

    @Test
    public void testRequestHandoff_serializationFailure_returnsFailure() {
        verifySystemDataTransportMessengerFailureCausesFailure(
                SystemDataTransportMessenger.SendMessageResult.FAILURE_MESSAGE_SERIALIZATION_FAILED,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_OTHER_INTERNAL_ERROR);
    }

    @Test
    public void testRequestHandoff_internalError_returnsFailure() {
        verifySystemDataTransportMessengerFailureCausesFailure(
                SystemDataTransportMessenger.SendMessageResult.FAILURE_INTERNAL_ERROR,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_OTHER_INTERNAL_ERROR);
    }

    @Test
    public void testRequestHandoff_associationNotFound_returnsFailure() {
        verifySystemDataTransportMessengerFailureCausesFailure(
                SystemDataTransportMessenger.SendMessageResult.FAILURE_ASSOCIATION_NOT_FOUND,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_DEVICE_NOT_FOUND);
    }

    @Test
    public void testCancelAllOutboundRequests_notifiesAllCallbacks() {
        int associationId = 1;
        int taskId = 1;
        FakeHandoffRequestCallback callbackHolder = new FakeHandoffRequestCallback();
        doReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callbackHolder);
        mOutboundHandoffRequestHandler.cancelAllOutboundRequests();
        callbackHolder.verifyInvoked(
                associationId,
                taskId,
                TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_HANDOFF_DISABLED);
    }

    private void verifySystemDataTransportMessengerFailureCausesFailure(
            SystemDataTransportMessenger.SendMessageResult sendMessageResult, int expectedStatusCode) {

        int associationId = 1;
        int taskId = 1;
        doReturn(sendMessageResult)
                .when(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), any());
        FakeHandoffRequestCallback callback = new FakeHandoffRequestCallback();
        mOutboundHandoffRequestHandler.requestHandoff(associationId, taskId, callback);
        callback.verifyInvoked(associationId, taskId, expectedStatusCode);
        verify(mMockHandoffActivityStarter, never()).start(any());
    }
}
