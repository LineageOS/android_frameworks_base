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

package com.android.server.companion.datatransfer.continuity.shell;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.datatransfer.continuity.IHandoffRequestCallback;
import android.companion.datatransfer.continuity.RemoteTask;
import android.companion.datatransfer.continuity.TaskContinuityManager;
import android.os.ShellCommand;

import java.util.concurrent.TimeUnit;

import com.android.internal.annotations.VisibleForTesting;

import com.android.server.companion.datatransfer.continuity.handoff.HandoffControllerCache;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;

import java.io.PrintWriter;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shell command for Handoff feature. */
public class HandoffShellCommand extends ShellCommand {

    public static final String COMMAND_LIST_CONTROLLER_STATES = "list-controller-states";
    public static final String COMMAND_LIST_TASKS = "list-tasks";
    public static final String COMMAND_LIST_REMOTE_TASKS = "list-remote-tasks";
    public static final String COMMAND_PUSH_TASK = "push-task";
    public static final String COMMAND_PULL_TASK = "pull-task";
    public static final String COMMAND_ENABLE_HANDOFF = "enable-handoff";
    public static final String COMMAND_DISABLE_HANDOFF = "disable-handoff";

    public static final String STRING_NO_TASKS = "No handoff-eligible tasks for user %d";
    public static final String STRING_LIST_TASKS_HEADER = "Handoff-eligible tasks for user %d:";
    public static final String STRING_LIST_TASK_ITEM = "  Task %d: %s";

    public static final String STRING_NO_REMOTE_TASKS = "No remote tasks for user %d";
    public static final String STRING_LIST_REMOTE_TASKS_HEADER = "Remote tasks for user %d:";
    public static final String STRING_LIST_REMOTE_TASK_ITEM = "  [Assoc %d] Task %d: %s";

    private static final int DEFAULT_PULL_TIMEOUT_SECONDS = 5;

    public static final String STRING_HANDOFF_ENABLED = "Handoff enabled for user %d";
    public static final String STRING_HANDOFF_DISABLED = "Handoff disabled for user %d";

    private final HandoffControllerCache mHandoffControllerCache;
    private final OnHandoffShellRequestCallback.Factory mRequestCallbackFactory;

    public HandoffShellCommand(@NonNull HandoffControllerCache handoffControllerCache) {
        this(handoffControllerCache, new OnHandoffShellRequestCallback.Factory());
    }

    @VisibleForTesting
    HandoffShellCommand(
            @NonNull HandoffControllerCache handoffControllerCache,
            @NonNull OnHandoffShellRequestCallback.Factory callbackFactory) {
        mHandoffControllerCache = Objects.requireNonNull(handoffControllerCache);
        mRequestCallbackFactory = Objects.requireNonNull(callbackFactory);
    }

    @Override
    public int onCommand(@Nullable String cmd) {
        switch (cmd) {
            case COMMAND_LIST_CONTROLLER_STATES:
                return runListControllerStates();
            case COMMAND_LIST_TASKS:
                return runListTasks();
            case COMMAND_LIST_REMOTE_TASKS:
                return runListRemoteTasks();
            case COMMAND_PUSH_TASK:
                return runPushTask();
            case COMMAND_PULL_TASK:
                return runPullTask();
            case COMMAND_ENABLE_HANDOFF:
                return runEnableHandoff();
            case COMMAND_DISABLE_HANDOFF:
                return runDisableHandoff();
            default:
                return handleDefaultCommands(cmd);
        }
    }

    private int runDisableHandoff() {
        int userId = Integer.parseInt(getNextArgRequired());
        mHandoffControllerCache.getOrCreateResource(userId).disable();
        getOutPrintWriter().println(String.format(STRING_HANDOFF_DISABLED, userId));
        return 0;
    }

    private int runEnableHandoff() {
        int userId = Integer.parseInt(getNextArgRequired());
        mHandoffControllerCache.getOrCreateResource(userId).enable();
        getOutPrintWriter().println(String.format(STRING_HANDOFF_ENABLED, userId));
        return 0;
    }

    private int runPullTask() {
        int userId = Integer.parseInt(getNextArgRequired());
        int associationId = Integer.parseInt(getNextArgRequired());
        int remoteTaskId = Integer.parseInt(getNextArgRequired());

        String timeoutArg = getNextArg();
        int timeoutSeconds = DEFAULT_PULL_TIMEOUT_SECONDS;
        if (timeoutArg != null) {
            try {
                timeoutSeconds = Integer.parseInt(timeoutArg);
            } catch (NumberFormatException e) {
                getErrPrintWriter()
                        .println(
                                "Invalid timeout value: "
                                        + timeoutArg
                                        + ". Using default of "
                                        + DEFAULT_PULL_TIMEOUT_SECONDS
                                        + "s.");
            }
        }

        OnHandoffShellRequestCallback callback =
                mRequestCallbackFactory.create(getOutPrintWriter(), getErrPrintWriter());

        mHandoffControllerCache
                .getOrCreateResource(userId)
                .requestHandoff(associationId, remoteTaskId, callback);

        try {
            if (!callback.await(timeoutSeconds, TimeUnit.SECONDS)) {
                getErrPrintWriter().println("Timeout waiting for handoff request to finish.");
            }
        } catch (InterruptedException e) {
            getErrPrintWriter().println("Interrupted waiting for handoff request to finish.");
        }

        return 0;
    }

    private int runPushTask() {
        int userId = Integer.parseInt(getNextArgRequired());
        int associationId = Integer.parseInt(getNextArgRequired());
        int taskId = Integer.parseInt(getNextArgRequired());

        mHandoffControllerCache
                .getOrCreateResource(userId)
                .pushTaskToAssociation(associationId, taskId);
        return 0;
    }

    private int runListTasks() {
        int userId = Integer.parseInt(getNextArgRequired());
        final PrintWriter pw = getOutPrintWriter();
        List<RemoteTaskInfo> tasks =
                mHandoffControllerCache.getOrCreateResource(userId).getLocalTasks();
        if (tasks.isEmpty()) {
            pw.println(String.format(STRING_NO_TASKS, userId));
        } else {
            pw.println(String.format(STRING_LIST_TASKS_HEADER, userId));
            for (RemoteTaskInfo task : tasks) {
                pw.println(String.format(STRING_LIST_TASK_ITEM, task.id(), task.packageName()));
            }
        }
        return 0;
    }

    private int runListRemoteTasks() {
        int userId = Integer.parseInt(getNextArgRequired());
        final PrintWriter pw = getOutPrintWriter();
        List<RemoteTask> tasks =
                mHandoffControllerCache.getOrCreateResource(userId).getRemoteTasks();
        if (tasks.isEmpty()) {
            pw.println(String.format(STRING_NO_REMOTE_TASKS, userId));
        } else {
            pw.println(String.format(STRING_LIST_REMOTE_TASKS_HEADER, userId));
            for (RemoteTask task : tasks) {
                pw.println(
                        String.format(
                                STRING_LIST_REMOTE_TASK_ITEM,
                                task.getCompanionDeviceAssociationId(),
                                task.getTaskId(),
                                task.getPackageName()));
            }
        }
        return 0;
    }

    private int runListControllerStates() {
        final PrintWriter pw = getOutPrintWriter();
        Map<Integer, Boolean> states = mHandoffControllerCache.getControllerStates();
        for (Map.Entry<Integer, Boolean> entry : states.entrySet()) {
            pw.println(
                    "User " + entry.getKey() + ": " + (entry.getValue() ? "enabled" : "disabled"));
        }
        return 0;
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Handoff feature commands:");
        pw.println("  help");
        pw.println("      Print this help message.");
        pw.println("  list-controller-states");
        pw.println("      List the state of all handoff controllers.");
        pw.println("  list-tasks <USER_ID>");
        pw.println("      List handoff-eligible tasks for a user.");
        pw.println("  list-remote-tasks <USER_ID>");
        pw.println("      List remote tasks for a user.");
        pw.println("  push-task <USER_ID> <ASSOCIATION_ID> <TASK_ID>");
        pw.println("      Push a task to an association.");
        pw.println("  pull-task <USER_ID> <ASSOCIATION_ID> <REMOTE_TASK_ID> [TIMEOUT_SECONDS]");
        pw.println("      Pull a task from an association.");
        pw.println("  enable-handoff <USER_ID>");
        pw.println("      Enable Handoff for a user.");
        pw.println("  disable-handoff <USER_ID>");
        pw.println("      Disable Handoff for a user.");
        pw.println();
    }
}
