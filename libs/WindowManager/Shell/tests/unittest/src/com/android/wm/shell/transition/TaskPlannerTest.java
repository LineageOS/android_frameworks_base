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
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_OPEN;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.view.SurfaceControl;
import android.window.ActivityTransitionInfo;
import android.window.TransitionInfo;

import androidx.test.filters.SmallTest;

import com.android.internal.policy.TransitionAnimation;
import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.shared.TransactionPool;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the {@link TaskPlanner}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:TaskPlannerTest
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner.class)
public class TaskPlannerTest extends ShellTestCase {

    private final DisplayController mDisplayController = mock(DisplayController.class);
    private final DisplayInsetsController mDisplayInsetsController =
            mock(DisplayInsetsController.class);
    private final TransactionPool mTransactionPool = new MockTransactionPool();
    private final TestShellExecutor mMainExecutor = new TestShellExecutor();
    private final TestShellExecutor mAnimExecutor = new TestShellExecutor();

    private final TransitionAnimation mTransitionAnimation = mock(TransitionAnimation.class);
    private TaskPlanner mPlanner;

    @Before
    public void setUp() {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        mPlanner = new TaskPlanner(mContext, mTransactionPool,
                mDisplayController, mDisplayInsetsController, mMainExecutor, mAnimExecutor,
                mTransitionAnimation);
    }

    @After
    public void tearDown() {
        mMainExecutor.flushAll();
    }

    @Test
    public void testPlansTaskClose() {
        final TransitionInfo.Change closeTask =
                ChangeBuilder.forTask(
                                new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_CLOSE)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CLOSE)
                .addChange(closeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(closeTask.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansTaskOpen() {

        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_OPEN)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(openTask.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testIgnoresActivityOpen() {
        final TransitionInfo.Change openActivity =
                ChangeBuilder.withMode(TRANSIT_OPEN)
                        .setActivityTransitionInfo(
                                new ActivityTransitionInfo(new ComponentName("pkg", "class"), 1))
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openActivity)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan, never()).setAnimation(eq(openActivity.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansTaskChange() {
        final TransitionInfo.Change changeTask = ChangeBuilder.forTask(
                        new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_CHANGE)
                .build();

        // Set different bounds so TaskPlanner doesn't skip the animation
        changeTask.setStartAbsBounds(new Rect(0, 0, 100, 100));
        changeTask.setEndAbsBounds(new Rect(0, 0, 200, 200));

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(changeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(changeTask.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansTaskChange_unchangedBounds_setsNoAnimation() {
        final TransitionInfo.Change changeTask = ChangeBuilder.forTask(
                        new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_CHANGE)
                .build();

        // Set identical start and end bounds so TaskPlanner assigns NoAnimation
        changeTask.setStartAbsBounds(new Rect(0, 0, 100, 100));
        changeTask.setEndAbsBounds(new Rect(0, 0, 100, 100));

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(changeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(changeTask.getContainer()), any(NoAnimation.class));
    }
}
