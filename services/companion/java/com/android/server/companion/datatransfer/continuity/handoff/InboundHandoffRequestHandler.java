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
import android.util.ArrayMap;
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

/**
 * Responsible for receiving handoff requests from other devices and passing back data needed to
 * reinflate the tasks on the remote device.
 */
public class InboundHandoffRequestHandler extends IHandoffTaskDataReceiver.Stub {

    private static final String TAG = InboundHandoffRequestHandler.class.getSimpleName();

    // Map of task id to list of association ids that have a pending handoff request for that task.
    private final ArrayMap<Integer, List<Integer>> mPendingHandoffRequests = new ArrayMap<>(0);
    private final TaskContinuityMessenger mTaskContinuityMessenger;

    public InboundHandoffRequestHandler(@NonNull TaskContinuityMessenger taskContinuityMessenger) {
        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
    }

    @Override
    public void onHandoffTaskDataRequestSucceeded(
            int taskId, List<HandoffActivityData> handoffActivityDataList) {
        final long ident = Binder.clearCallingIdentity();
        try {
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

    public void pushTaskToAssociation(int associationId, int taskId) {
        synchronized (mPendingHandoffRequests) {
            if (mPendingHandoffRequests.containsKey(taskId)) {
                // Add this request to the list of pending requests for this task.
                mPendingHandoffRequests.get(taskId).add(associationId);
            } else {
                // Track this as a new request.
                List<Integer> associationIds = new ArrayList<>();
                associationIds.add(associationId);
                mPendingHandoffRequests.put(taskId, associationIds);
            }

            Slog.i(TAG, "Requesting handoff data for task " + taskId);
            LocalServices.getService(ActivityTaskManagerInternal.class)
                    .requestHandoffTaskData(taskId, this);
        }
    }

    private void finishRequest(HandoffRequestResultMessage handoffRequestResultMessage) {
        synchronized (mPendingHandoffRequests) {
            if (!mPendingHandoffRequests.containsKey(handoffRequestResultMessage.taskId())) {
                Slog.w(
                        TAG,
                        "Received HandoffActivityData for task "
                                + handoffRequestResultMessage.taskId()
                                + ", but no pending request were found.");
                return;
            }

            List<Integer> associationIds =
                    mPendingHandoffRequests.get(handoffRequestResultMessage.taskId());
            mPendingHandoffRequests.remove(handoffRequestResultMessage.taskId());

            int[] associationIdsArray = new int[associationIds.size()];
            for (int i = 0; i < associationIds.size(); i++) {
                associationIdsArray[i] = associationIds.get(i);
            }

            Slog.i(TAG, "Sending result message to " + associationIds.size() + " associations.");
            mTaskContinuityMessenger.sendMessage(
                    associationIdsArray,
                    new TaskContinuityMessage.Builder()
                            .setHandoffRequestResultMessage(handoffRequestResultMessage)
                            .build());
        }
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
