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
import android.app.ActivityTaskManager;
import android.app.TaskStackListener;
import android.content.Context;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Slog;
import com.android.internal.annotations.GuardedBy;
import com.android.server.LocalServices;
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
public class TaskBroadcaster {

    private static final String TAG = TaskBroadcaster.class.getSimpleName();

    private final TaskContinuityMessenger mTaskContinuityMessenger;
    private final LocalTaskStore mLocalTaskStore;
    private final ActivityTaskManager mActivityTaskManager;
    private final ActivityTaskManagerInternal mActivityTaskManagerInternal;

    @GuardedBy("this")
    private boolean mIsRegistered = false;

    private final TaskStackListener mTaskStackListener =
            new TaskStackListener() {
                @Override
                public void onTaskStackChanged() throws RemoteException {
                    Slog.v(TAG, "onTaskStackChanged");
                    broadcastTaskStack();
                }
            };

    private final ActivityTaskManagerInternal.HandoffEnablementListener mHandoffEnablementListener =
            new ActivityTaskManagerInternal.HandoffEnablementListener() {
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
            };

    public TaskBroadcaster(
            @NonNull Context context,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull LocalTaskStore localTaskStore) {
        Objects.requireNonNull(context);
        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
        mLocalTaskStore = Objects.requireNonNull(localTaskStore);
        mActivityTaskManager =
                (ActivityTaskManager) context.getSystemService(Context.ACTIVITY_TASK_SERVICE);
        mActivityTaskManagerInternal = LocalServices.getService(ActivityTaskManagerInternal.class);
    }

    /**
     * Updates the registration of the listeners based on whether there are any connected
     * associations.
     */
    public void maybeUpdateRegistration() {
        synchronized (this) {
            boolean shouldBeRegistered =
                    !mTaskContinuityMessenger.getConnectedAssociations().isEmpty();
            if (shouldBeRegistered && !mIsRegistered) {
                Slog.v(TAG, "Registering listeners from ActivityTaskManager");
                mActivityTaskManager.registerTaskStackListener(mTaskStackListener);
                mActivityTaskManagerInternal.registerHandoffEnablementListener(
                        mHandoffEnablementListener);
                mIsRegistered = true;
            } else if (!shouldBeRegistered && mIsRegistered) {
                unregister();
            }
        }
    }

    /** Unregisters the listeners from {@link ActivityTaskManager}. */
    public void unregister() {
        synchronized (this) {
            if (mIsRegistered) {
                Slog.v(TAG, "Unregistering listeners from ActivityTaskManager");
                mActivityTaskManager.unregisterTaskStackListener(mTaskStackListener);
                mActivityTaskManagerInternal.unregisterHandoffEnablementListener(
                        mHandoffEnablementListener);
                mIsRegistered = false;
            }
        }
    }

    /**
     * Called when a device is connected or state changes to update registration and broadcast
     * current task stack if appropriate.
     */
    public void onDeviceConnected() {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "onDeviceConnected");
        maybeUpdateRegistration();
        if (!mTaskContinuityMessenger.getConnectedAssociations().isEmpty()) {
            broadcastTaskStack();
        }
        Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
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
