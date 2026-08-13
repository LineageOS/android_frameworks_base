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

package com.android.wm.shell.transition;

import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_OPEN;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link LocalAnimationPlanner}
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:LocalAnimationPlannerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class LocalAnimationPlannerTest extends ShellTestCase {

    private ITransitionAnimation mMockAnimation;
    private LocalAnimationPlanner mPlanner;

    @Before
    public void setUp() {
        mMockAnimation = mock(ITransitionAnimation.class);
        mPlanner = new LocalAnimationPlanner(mMockAnimation);
    }

    @Test
    public void testPlan() {
        final TransitionInfo.Change change1 =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_CHANGE).build();
        final TransitionInfo.Change change2 =
                ChangeBuilder.forTask(createTaskInfo(2), TRANSIT_CHANGE).build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(change1)
                .addChange(change2)
                .build();
        AnimationPlan plan = mock(AnimationPlan.class);
        mPlanner.plan(plan, mock(TransitionInfo.class), mock(IBinder.class), info,
                mock(SurfaceControl.Transaction.class));

        verify(plan).setAnimation(eq(change1.getContainer()), eq(mMockAnimation));
        verify(plan).setAnimation(eq(change2.getContainer()), eq(mMockAnimation));
    }

    private static ActivityManager.RunningTaskInfo createTaskInfo(int taskId) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.token = mock(WindowContainerToken.class);
        return taskInfo;
    }
}
