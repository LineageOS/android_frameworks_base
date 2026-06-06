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

import android.annotation.NonNull;
import android.app.TaskStackListener;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Slog;

import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.List;
import java.util.Objects;

/**
 * Responsible for broadcasting recent tasks on the current device to the user's
 *
 * <p>other devices via {@link CompanionDeviceManager}.
 */
public class TaskBroadcaster extends TaskStackListener
        implements ActivityTaskManagerInternal.HandoffEnablementListener {

    private static final String TAG = TaskBroadcaster.class.getSimpleName();

    private final TaskContinuityMessenger mTaskContinuityMessenger;
    private final LocalTaskStore mLocalTaskStore;

    public TaskBroadcaster(
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull LocalTaskStore localTaskStore) {

        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
        mLocalTaskStore = Objects.requireNonNull(localTaskStore);
    }

    public void onDeviceConnected() {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "onDeviceConnected");
        broadcastTaskStack();
        Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
    }

    @Override
    public void onTaskStackChanged() throws RemoteException {
        Slog.v(TAG, "onTaskStackChanged");
        broadcastTaskStack();
    }

    @Override
    public void onHandoffEnabledChanged(int taskId, boolean isHandoffEnabled) {
        Slog.v(
                TAG,
                "onHandoffEnabledChanged: taskId="
                        + taskId
                        + ", isHandoffEnabled="
                        + isHandoffEnabled);

        broadcastTaskStack();
    }

    private void broadcastTaskStack() {
        TaskStackBroadcastMessage.Builder taskStackBroadcastMessageBuilder =
                new TaskStackBroadcastMessage.Builder();
        List<RemoteTaskInfo> remoteTaskInfos = mLocalTaskStore.getLocalTasks();
        for (RemoteTaskInfo remoteTaskInfo : remoteTaskInfos) {
            taskStackBroadcastMessageBuilder.addRemoteTask(remoteTaskInfo);
        }

        mTaskContinuityMessenger.sendMessage(
                new TaskContinuityMessage.Builder()
                        .setTaskStackBroadcastMessage(taskStackBroadcastMessageBuilder.build())
                        .build());
    }
}
