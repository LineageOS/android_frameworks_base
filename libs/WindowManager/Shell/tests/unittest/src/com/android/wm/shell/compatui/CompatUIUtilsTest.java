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

package com.android.wm.shell.compatui;

import static android.view.WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP;

import static org.junit.Assert.assertFalse;

import android.app.ActivityManager;
import android.app.TaskInfo;
import android.testing.AndroidTestingRunner;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTestCase;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link CompatUIUtils}.
 *
 * Build/Install/Run:
 *  atest WMShellUnitTests:CompatUIUtilsTest
 */
@RunWith(AndroidTestingRunner.class)
@SmallTest
public class CompatUIUtilsTest extends ShellTestCase {

    private static final int SMALL_SCREEN_WIDTH_DP = LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;

    private static final int TASK_ID = 1;

    @Test
    public void shouldShowSizeCompatForPhoneSizedDisplay_BubbleSmallScreenWidth() {
        TaskInfo taskInfo =
                createTaskInfo(
                        /* parentTaskId= */ 2,
                        /* smallestScreenWidthDp= */ SMALL_SCREEN_WIDTH_DP);
        assertFalse(CompatUIUtils.shouldShowSizeCompatRestartForPhoneScreen(taskInfo,
                taskId -> taskId == 2));
    }

    private static TaskInfo createTaskInfo(int parentTaskId, int smallestScreenWidthDp) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = TASK_ID;
        taskInfo.parentTaskId = parentTaskId;
        taskInfo.configuration.smallestScreenWidthDp = smallestScreenWidthDp;
        return taskInfo;
    }
}
