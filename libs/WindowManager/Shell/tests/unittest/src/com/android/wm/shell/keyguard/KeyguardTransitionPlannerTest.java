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

package com.android.wm.shell.keyguard;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_DREAM;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_APPEARING;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_GOING_AWAY;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_LOCKED;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_OCCLUDING;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_UNOCCLUDING;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;
import static android.window.TransitionInfo.FLAG_IS_TASK_DISPLAY_AREA;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.Binder;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.IRemoteTransition;
import android.window.TransitionInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.transition.AnimationPlan;
import com.android.wm.shell.transition.ITransitionAnimation;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the {@link KeyguardTransitionPlanner}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:KeyguardTransitionPlannerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class KeyguardTransitionPlannerTest extends ShellTestCase {

    private final TestShellExecutor mTestExecutor = new TestShellExecutor();
    private KeyguardTransitionHandler mHandler;
    private KeyguardTransitionPlanner mPlanner;
    private IRemoteTransition mExitTransition;
    private IRemoteTransition mAppearTransition;
    private IRemoteTransition mOccludeTransition;
    private IRemoteTransition mOccludeByDreamTransition;
    private IRemoteTransition mUnoccludeTransition;

    @Before
    public void setUp() {
        mHandler = mock(KeyguardTransitionHandler.class);
        mExitTransition = mock(IRemoteTransition.class);
        mAppearTransition = mock(IRemoteTransition.class);
        mOccludeTransition = mock(IRemoteTransition.class);
        mOccludeByDreamTransition = mock(IRemoteTransition.class);
        mUnoccludeTransition = mock(IRemoteTransition.class);

        when(mHandler.getExitTransition()).thenReturn(mExitTransition);
        when(mHandler.getAppearTransition()).thenReturn(mAppearTransition);
        when(mHandler.getOccludeTransition()).thenReturn(mOccludeTransition);
        when(mHandler.getOccludeByDreamTransition()).thenReturn(mOccludeByDreamTransition);
        when(mHandler.getUnoccludeTransition()).thenReturn(mUnoccludeTransition);

        mPlanner = new KeyguardTransitionPlanner(mTestExecutor);
        mPlanner.setHandler(mHandler);
    }

    @Test
    public void testPlansKeyguardGoingAway() {
        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_OPEN)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN,
                TRANSIT_FLAG_KEYGUARD_GOING_AWAY)
                .addChange(openTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(openTask.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansKeyguardAppearing() {
        final TransitionInfo.Change closeTask =
                ChangeBuilder.forTask(
                                new TestRunningTaskInfoBuilder("Task1").build(), TRANSIT_TO_BACK)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_BACK,
                TRANSIT_FLAG_KEYGUARD_APPEARING)
                .addChange(closeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(closeTask.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansKeyguardOccluding() {
        var tdaFront =
                ChangeBuilder.withMode(TRANSIT_TO_FRONT)
                        .setFlags(FLAG_IS_TASK_DISPLAY_AREA)
                        .setDisplayId(DEFAULT_DISPLAY)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_FRONT,
                TRANSIT_FLAG_KEYGUARD_LOCKED | TRANSIT_FLAG_KEYGUARD_OCCLUDING)
                .addChange(tdaFront)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(tdaFront.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansKeyguardUnoccluding() {
        final TransitionInfo.Change tdaBack =
                ChangeBuilder.withMode(TRANSIT_TO_BACK)
                        .setFlags(FLAG_IS_TASK_DISPLAY_AREA)
                        .setDisplayId(DEFAULT_DISPLAY)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_BACK,
                TRANSIT_FLAG_KEYGUARD_LOCKED | TRANSIT_FLAG_KEYGUARD_UNOCCLUDING)
                .addChange(tdaBack)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(tdaBack.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansKeyguardOccludingByDream() {
        var tdaFront =
                ChangeBuilder.withMode(TRANSIT_TO_FRONT)
                        .setFlags(FLAG_IS_TASK_DISPLAY_AREA)
                        .setDisplayId(DEFAULT_DISPLAY)
                        .build();

        final TransitionInfo.Change dreamTask =
                ChangeBuilder.forTask(
                                new TestRunningTaskInfoBuilder("Dream1")
                                        .setActivityType(ACTIVITY_TYPE_DREAM)
                                        .build(),
                                TRANSIT_OPEN)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_FRONT,
                TRANSIT_FLAG_KEYGUARD_LOCKED | TRANSIT_FLAG_KEYGUARD_OCCLUDING)
                .addChange(tdaFront)
                .addChange(dreamTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(tdaFront.getContainer()), any(ITransitionAnimation.class));
        verify(plan).setAnimation(eq(dreamTask.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testIgnoresSimpleTaskChanges() {
        var tdaFront =
                ChangeBuilder.withMode(TRANSIT_TO_FRONT)
                        .setFlags(FLAG_IS_TASK_DISPLAY_AREA)
                        .setDisplayId(DEFAULT_DISPLAY)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_FRONT)
                .addChange(tdaFront)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan, never()).setAnimation(eq(tdaFront.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansEmptyTransition_withKeyguardGoingAway() {
        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN,
                TRANSIT_FLAG_KEYGUARD_GOING_AWAY)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(any(), any(ITransitionAnimation.class));
        verify(mHandler).getExitTransition();
    }
}
