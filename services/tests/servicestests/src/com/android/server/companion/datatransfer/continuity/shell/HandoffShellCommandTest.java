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

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.datatransfer.continuity.RemoteTask;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.companion.datatransfer.continuity.handoff.HandoffController;
import com.android.server.companion.datatransfer.continuity.handoff.HandoffControllerCache;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class HandoffShellCommandTest {

    private static final int USER_ID = 1;

    @Mock private HandoffControllerCache mMockHandoffControllerCache;
    @Mock private HandoffController mMockHandoffController;

    private HandoffShellCommand mHandoffShellCommand;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mHandoffShellCommand = spy(new HandoffShellCommand(mMockHandoffControllerCache));
        when(mMockHandoffControllerCache.getOrCreateResource(anyInt()))
                .thenReturn(mMockHandoffController);
    }

    @Test
    public void testPushTaskCommand() {
        doReturn(String.valueOf(USER_ID))
                .doReturn("2")
                .doReturn("3")
                .when(mHandoffShellCommand)
                .getNextArgRequired();

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_PUSH_TASK);

        verify(mMockHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mMockHandoffController).pushTaskToAssociation(2, 3);
    }

    @Test
    public void testListTasksCommand() {
        doReturn(String.valueOf(USER_ID)).when(mHandoffShellCommand).getNextArgRequired();
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();

        int taskId = 10;
        String packageName = "com.android.test";
        List<RemoteTaskInfo> tasks = new ArrayList<>();
        tasks.add(new RemoteTaskInfo.Builder().setId(taskId).setPackageName(packageName).build());
        when(mMockHandoffController.getLocalTasks()).thenReturn(tasks);

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_LIST_TASKS);

        verify(pw).println(String.format(HandoffShellCommand.STRING_LIST_TASKS_HEADER, USER_ID));
        verify(pw)
                .println(
                        String.format(
                                HandoffShellCommand.STRING_LIST_TASK_ITEM, taskId, packageName));
    }

    @Test
    public void testListTasksCommand_empty() {
        doReturn(String.valueOf(USER_ID)).when(mHandoffShellCommand).getNextArgRequired();
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();
        when(mMockHandoffController.getLocalTasks()).thenReturn(new ArrayList<>());

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_LIST_TASKS);

        verify(pw).println(String.format(HandoffShellCommand.STRING_NO_TASKS, USER_ID));
    }

    @Test
    public void testListRemoteTasksCommand() {
        doReturn(String.valueOf(USER_ID)).when(mHandoffShellCommand).getNextArgRequired();
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();

        int associationId = 2;
        int taskId = 10;
        String packageName = "com.android.test";
        List<RemoteTask> tasks =
                List.of(
                        new RemoteTask.Builder(associationId, taskId)
                                .setPackageName(packageName)
                                .build());
        when(mMockHandoffController.getRemoteTasks()).thenReturn(tasks);

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_LIST_REMOTE_TASKS);

        verify(pw)
                .println(
                        String.format(
                                HandoffShellCommand.STRING_LIST_REMOTE_TASKS_HEADER, USER_ID));
        verify(pw)
                .println(
                        String.format(
                                HandoffShellCommand.STRING_LIST_REMOTE_TASK_ITEM,
                                associationId,
                                taskId,
                                packageName));
    }

    @Test
    public void testListRemoteTasksCommand_empty() {
        doReturn(String.valueOf(USER_ID)).when(mHandoffShellCommand).getNextArgRequired();
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();
        when(mMockHandoffController.getRemoteTasks()).thenReturn(new ArrayList<>());

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_LIST_REMOTE_TASKS);

        verify(pw).println(String.format(HandoffShellCommand.STRING_NO_REMOTE_TASKS, USER_ID));
    }

    @Test
    public void testListControllerStatesCommand() {
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();
        Map<Integer, Boolean> states = new HashMap<>();
        states.put(1, true);
        states.put(2, false);
        when(mMockHandoffControllerCache.getControllerStates()).thenReturn(states);

        mHandoffShellCommand.onCommand(HandoffShellCommand.COMMAND_LIST_CONTROLLER_STATES);

        verify(pw).println("User 1: enabled");
        verify(pw).println("User 2: disabled");
    }

    @Test
    public void testHelp() {
        PrintWriter pw = mock(PrintWriter.class);
        doReturn(pw).when(mHandoffShellCommand).getOutPrintWriter();

        mHandoffShellCommand.onCommand("help");

        verify(pw).println("Handoff feature commands:");
    }
}
