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

import static android.app.HandoffFailureCode.HANDOFF_FAILURE_EMPTY_TASK;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_INTERNAL_ERROR;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_TIMEOUT;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_UNKNOWN_TASK;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_UNSUPPORTED_DEVICE;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_UNSUPPORTED_TASK;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_TASK_NOT_FOUND;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_TIMEOUT;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.HandoffActivityData;
import android.content.ComponentName;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffActivityDataMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.function.Consumer;

@Presubmit
public class InboundHandoffRequestHandlerTest extends TaskContinuityTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int TASK_ID = 2;

    private Consumer<InboundHandoffRequestHandler> mOnFinished;
    private InboundHandoffRequestHandler mInboundHandoffRequestHandler;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        mOnFinished = mock(Consumer.class);
        mInboundHandoffRequestHandler =
                new InboundHandoffRequestHandler(
                        ASSOCIATION_ID, TASK_ID, mMockTaskContinuityMessenger, mOnFinished);
    }

    @Test
    public void start_requestsHandoffData() {
        mInboundHandoffRequestHandler.start();

        verify(mMockActivityTaskManagerInternal, times(1))
                .requestHandoffTaskData(eq(TASK_ID), eq(mInboundHandoffRequestHandler));
    }

    @Test
    public void onHandoffTaskDataRequestSucceeded_sendsSuccessMessage() {
        HandoffActivityData handoffActivityData =
                new HandoffActivityData.Builder(new ComponentName("testPackage", "testActivity"))
                        .build();
        List<HandoffActivityData> handoffData = List.of(handoffActivityData);
        mInboundHandoffRequestHandler.onHandoffTaskDataRequestSucceeded(TASK_ID, handoffData);

        TaskContinuityMessage expectedMessage =
                new TaskContinuityMessage.Builder()
                        .setHandoffRequestResultMessage(
                                new HandoffRequestResultMessage(
                                        TASK_ID,
                                        HANDOFF_REQUEST_RESULT_SUCCESS,
                                        List.of(
                                                new HandoffActivityDataMessage(
                                                        handoffActivityData, List.of()))))
                        .build();
        verify(mMockTaskContinuityMessenger).sendMessage(eq(ASSOCIATION_ID), eq(expectedMessage));
        verify(mOnFinished).accept(eq(mInboundHandoffRequestHandler));
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_timeout() {
        testHandoffFailure(HANDOFF_FAILURE_TIMEOUT, HANDOFF_REQUEST_RESULT_FAILURE_TIMEOUT);
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_unknownTask() {
        testHandoffFailure(
                HANDOFF_FAILURE_UNKNOWN_TASK, HANDOFF_REQUEST_RESULT_FAILURE_TASK_NOT_FOUND);
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_unsupportedTask() {
        testHandoffFailure(
                HANDOFF_FAILURE_UNSUPPORTED_TASK,
                HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK);
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_emptyTask() {
        testHandoffFailure(
                HANDOFF_FAILURE_EMPTY_TASK,
                HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK);
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_unsupportedDevice() {
        testHandoffFailure(
                HANDOFF_FAILURE_UNSUPPORTED_DEVICE,
                HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK);
    }

    @Test
    public void onHandoffTaskDataRequestFailed_sendsFailureMessage_internalError() {
        testHandoffFailure(
                HANDOFF_FAILURE_INTERNAL_ERROR,
                HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK);
    }

    private void testHandoffFailure(int receiverErrorCode, int expectedStatusCode) {
        mInboundHandoffRequestHandler.onHandoffTaskDataRequestFailed(TASK_ID, receiverErrorCode);

        TaskContinuityMessage expectedMessage =
                new TaskContinuityMessage.Builder()
                        .setHandoffRequestResultMessage(
                                new HandoffRequestResultMessage(
                                        TASK_ID, expectedStatusCode, List.of()))
                        .build();
        verify(mMockTaskContinuityMessenger).sendMessage(eq(ASSOCIATION_ID), eq(expectedMessage));
        verify(mOnFinished).accept(eq(mInboundHandoffRequestHandler));
    }
}
