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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.AppOpsManager;
import android.app.HandoffActivityParams;
import android.content.ComponentName;
import android.content.pm.PackageManager.NameNotFoundException;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffOptions;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

@Presubmit
public class LocalTaskStoreTest extends TaskContinuityTest {

    private LocalTaskStore mLocalTaskStore;

    @Before
    public void setUp() {
        mLocalTaskStore = new LocalTaskStore(USER_ID, mMockContext);
    }

    @Test
    public void testGetLocalTasks_returnsAvailableTasks() {
        FakeTask[] tasks = {
            new FakeTask(
                    1,
                    USER_ID,
                    "com.example.app1",
                    100,
                    new HandoffOptions(true, true),
                    AppOpsManager.MODE_ALLOWED),
            new FakeTask(
                    2,
                    USER_ID,
                    "com.example.app3",
                    100,
                    new HandoffOptions(true, false),
                    AppOpsManager.MODE_ALLOWED),
            new FakeTask(
                    3,
                    USER_ID,
                    "com.example.app2",
                    200,
                    new HandoffOptions(false, true),
                    AppOpsManager.MODE_ALLOWED),
            new FakeTask(
                    4,
                    1000,
                    "com.example.app4",
                    400,
                    new HandoffOptions(true, true),
                    AppOpsManager.MODE_IGNORED),
        };
        setupRunningTasks(tasks);

        List<RemoteTaskInfo> localTasks = mLocalTaskStore.getLocalTasks();

        assertThat(localTasks)
                .containsExactly(tasks[0].toRemoteTaskInfo(), tasks[1].toRemoteTaskInfo());
    }

    @Test
    public void testGetLocalTasks_appOpsIgnored_doesNotReturnTask() {
        FakeTask[] tasks = {
            new FakeTask(
                    1,
                    USER_ID,
                    "com.example.app1",
                    100,
                    new HandoffOptions(true, true),
                    AppOpsManager.MODE_IGNORED),
        };
        setupRunningTasks(tasks);

        List<RemoteTaskInfo> localTasks = mLocalTaskStore.getLocalTasks();

        assertThat(localTasks).isEmpty();
    }

    @Test
    public void testGetLocalTasks_appOpsDefault_returnsTask() {
        FakeTask[] tasks = {
            new FakeTask(
                    1,
                    USER_ID,
                    "com.example.app1",
                    100,
                    new HandoffOptions(true, true),
                    AppOpsManager.MODE_DEFAULT),
        };
        setupRunningTasks(tasks);

        List<RemoteTaskInfo> localTasks = mLocalTaskStore.getLocalTasks();

        assertThat(localTasks).containsExactly(tasks[0].toRemoteTaskInfo());
    }

    @Test
    public void testGetLocalTasks_appOpsAllowed_returnsTask() {
        FakeTask[] tasks = {
            new FakeTask(
                    1,
                    USER_ID,
                    "com.example.app1",
                    100,
                    new HandoffOptions(true, true),
                    AppOpsManager.MODE_ALLOWED),
        };
        setupRunningTasks(tasks);

        List<RemoteTaskInfo> localTasks = mLocalTaskStore.getLocalTasks();

        assertThat(localTasks).containsExactly(tasks[0].toRemoteTaskInfo());
    }

    private record FakeTask(
            int taskId,
            int userId,
            String packageName,
            long lastActiveTime,
            HandoffOptions handoffOptions,
            int continueAcrossDevicesOpMode) {

        public RemoteTaskInfo toRemoteTaskInfo() {
            return new RemoteTaskInfo(taskId, packageName, true, lastActiveTime, handoffOptions);
        }
    }

    private void setupRunningTasks(FakeTask... tasks) {
        List<RunningTaskInfo> runningTaskInfos = new ArrayList<>();
        for (FakeTask task : tasks) {
            runningTaskInfos.add(setupTask(task));
        }

        doReturn(runningTaskInfos).when(mMockActivityTaskManager).getTasks(Integer.MAX_VALUE, true);
    }

    private RunningTaskInfo setupTask(FakeTask task) {
        RunningTaskInfo taskInfo = new RunningTaskInfo();
        taskInfo.taskId = task.taskId;
        taskInfo.userId = task.userId;
        taskInfo.baseActivity = new ComponentName(task.packageName, "com.example.app.MainActivity");
        taskInfo.lastActiveTime = task.lastActiveTime;
        taskInfo.isFocused = true;
        when(mMockActivityTaskManagerInternal.isHandoffEnabledForTask(task.taskId))
                .thenReturn(task.handoffOptions.isHandoffEnabled());
        when(mMockActivityTaskManagerInternal.getHandoffActivityParamsForTask(task.taskId))
                .thenReturn(
                        new HandoffActivityParams.Builder()
                                .setAllowHandoffWithoutPackageInstalled(
                                        !task.handoffOptions.requirePackageInstalled())
                                .build());
        int uid = 10000 + task.taskId;
        try {
            when(mMockPackageManager.getPackageUidAsUser(task.packageName, task.userId))
                    .thenReturn(uid);
        } catch (NameNotFoundException e) {
            // Do nothing.
        }

        when(mMockAppOpsManager.checkOpNoThrow(
                        AppOpsManager.OP_CONTINUE_ACROSS_DEVICES, uid, task.packageName))
                .thenReturn(task.continueAcrossDevicesOpMode);
        return taskInfo;
    }
}
