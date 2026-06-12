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

import static android.app.HandoffFailureCode.HANDOFF_FAILURE_TIMEOUT;
import static android.app.HandoffFailureCode.HANDOFF_FAILURE_UNKNOWN_TASK;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_TASK_NOT_FOUND;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_FAILURE_TIMEOUT;
import static android.companion.datatransfer.continuity.TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS;

import android.annotation.NonNull;
import android.app.HandoffActivityData;
import android.app.IHandoffTaskDataReceiver;
import android.os.Binder;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffActivityDataMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Responsible for receiving a single handoff request from another device and passing back data
 * needed to reinflate the task on the remote device.
 */
public class InboundHandoffRequestHandler extends IHandoffTaskDataReceiver.Stub {

    private static final String TAG = InboundHandoffRequestHandler.class.getSimpleName();

    private final int mAssociationId;
    private final int mTaskId;
    private final TaskContinuityMessenger mTaskContinuityMessenger;
    private final Consumer<InboundHandoffRequestHandler> mOnFinished;

    private boolean mIsFinished = false;

    public InboundHandoffRequestHandler(
            int associationId,
            int taskId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull Consumer<InboundHandoffRequestHandler> onFinished) {
        mAssociationId = associationId;
        mTaskId = taskId;
        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
        mOnFinished = Objects.requireNonNull(onFinished);
    }

    /** Starts the handoff request. */
    public void start() {
        Slog.i(TAG, "Requesting handoff data for task " + mTaskId);
        LocalServices.getService(ActivityTaskManagerInternal.class)
                .requestHandoffTaskData(mTaskId, this);
    }

    @Override
    public void onHandoffTaskDataRequestSucceeded(
            int taskId, List<HandoffActivityData> handoffActivityDataList) {
        final long ident = Binder.clearCallingIdentity();
        try {
            synchronized (this) {
                if (mIsFinished) {
                    Slog.w(
                            TAG,
                            "onHandoffTaskDataRequestSucceeded called for already finished task "
                                    + taskId);
                    return;
                }
            }

            Slog.v(TAG, "onHandoffTaskDataRequestSucceeded for " + taskId);
            List<HandoffActivityDataMessage> handoffActivityDataMessages = new ArrayList<>();
            for (HandoffActivityData handoffActivityData : handoffActivityDataList) {
                handoffActivityDataMessages.add(
                        new HandoffActivityDataMessage(handoffActivityData, List.of()));
            }

            finishRequest(
                    new HandoffRequestResultMessage(
                            taskId, HANDOFF_REQUEST_RESULT_SUCCESS, handoffActivityDataMessages));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    public void onHandoffTaskDataRequestFailed(int taskId, int errorCode) {
        final long ident = Binder.clearCallingIdentity();
        try {
            synchronized (this) {
                if (mIsFinished) {
                    Slog.w(
                            TAG,
                            "onHandoffTaskDataRequestFailed called for already finished task "
                                    + taskId);
                    return;
                }
            }

            Slog.v(TAG, "onHandoffTaskDataRequestFailed for " + taskId);
            finishRequest(
                    new HandoffRequestResultMessage(
                            taskId,
                            getStatusCodeFromHandoffTaskDataReceiverCode(errorCode),
                            List.of()));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private void finishRequest(HandoffRequestResultMessage handoffRequestResultMessage) {
        synchronized (this) {
            if (mIsFinished) {
                return;
            }
            mIsFinished = true;
        }

        Slog.i(TAG, "Sending result message to association " + mAssociationId);
        mTaskContinuityMessenger.sendMessage(
                mAssociationId,
                new TaskContinuityMessage.Builder()
                        .setHandoffRequestResultMessage(handoffRequestResultMessage)
                        .build());
        mOnFinished.accept(this);
    }

    private static int getStatusCodeFromHandoffTaskDataReceiverCode(
            int handoffTaskDataReceiverCode) {

        switch (handoffTaskDataReceiverCode) {
            case HANDOFF_FAILURE_TIMEOUT:
                return HANDOFF_REQUEST_RESULT_FAILURE_TIMEOUT;
            case HANDOFF_FAILURE_UNKNOWN_TASK:
                return HANDOFF_REQUEST_RESULT_FAILURE_TASK_NOT_FOUND;
            default:
                return HANDOFF_REQUEST_RESULT_FAILURE_NO_DATA_PROVIDED_BY_TASK;
        }
    }
}
