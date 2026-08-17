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
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.window.TransitionInfo.FLAGS_IS_NON_APP_WINDOW;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.ActivityTransitionInfo;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.MockTransitionAnimation;
import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.shared.TransactionPool;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

/**
 * Tests for the {@link DefaultPlanner}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:DefaultPlannerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DefaultPlannerTest extends ShellTestCase {

    private final DisplayController mDisplayController = mock(DisplayController.class);
    private final DisplayInsetsController mDisplayInsetsController =
            mock(DisplayInsetsController.class);
    private final TransactionPool mTransactionPool = new MockTransactionPool();
    private final TestShellExecutor mMainExecutor = new TestShellExecutor();
    private final TestShellExecutor mAnimExecutor = new TestShellExecutor();
    private DefaultPlanner mPlanner;
    @Mock private SurfaceControl mMockBackground;

    @Before
    public void setUp() {
        mPlanner = new DefaultPlanner(mContext, mTransactionPool,
                mDisplayController, mDisplayInsetsController, mMainExecutor, mAnimExecutor,
                MockTransitionAnimation.createMockTransitionAnimation()) {
            @Override
            void registerEnterpriseResourceReceiver(@NonNull Context context) {
            }

            @Override
            void updateEnterpriseThumbnailDrawable() {
            }

            @Override
            Context getSystemUiContext(int displayId) {
                return mContext;
            }
        };

        SurfaceControl.Builder mockBuilder = mock(SurfaceControl.Builder.class,
                org.mockito.Mockito.RETURNS_SELF);
        when(mockBuilder.build()).thenReturn(mMockBackground);
        mPlanner.mSurfaceControlBuilderSupplier = () -> mockBuilder;
    }

    @After
    public void tearDown() {
        mMainExecutor.flushAll();
    }

    @Test
    public void testPlansCustomAnimation() {
        TransitionInfo.AnimationOptions options =
                TransitionInfo.AnimationOptions.makeScaleUpAnimOptions(
                        0, 0, 100, 100, true);

        final TransitionInfo.Change openActivity =
                ChangeBuilder.withMode(TRANSIT_OPEN)
                        .setActivityTransitionInfo(
                                new ActivityTransitionInfo(new ComponentName("pkg", "class"), 1))
                        .build();
        openActivity.setAnimationOptions(options);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openActivity)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(openActivity.getContainer()), any(ITransitionAnimation.class));
    }

    @Test
    public void testPlansNoAnimationForNonAppWindow() {
        final TransitionInfo.Change change =
                ChangeBuilder.withMode(TRANSIT_OPEN).setFlags(FLAGS_IS_NON_APP_WINDOW).build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(change)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(change.getContainer()), any(NoAnimation.class));
    }

    @Test
    public void testPlansNoAnimationForDependentChange() {
        WindowContainerToken rootContainer = WindowContainerToken.createProxy("root");
        WindowContainerToken childContainer = WindowContainerToken.createProxy("child");

        // Create a root change
        final TransitionInfo.Change rootChange =
                ChangeBuilder.forContainer(rootContainer, TRANSIT_OPEN).build();

        // Create a dependent child change
        final TransitionInfo.Change childChange =
                ChangeBuilder.forContainer(childContainer, TRANSIT_OPEN)
                        .setParent(rootChange.getContainer())
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(rootChange)
                .addChange(childChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(childChange.getContainer()), any(NoAnimation.class));
    }

    @Test
    public void testAnimationBackgroundCreatedForTaskTransition() {
        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_OPEN).build();
        final TransitionInfo.Change closeTask =
                ChangeBuilder.forTask(createTaskInfo(2), TRANSIT_TO_BACK).build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .addChange(closeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class,
                org.mockito.Mockito.RETURNS_SELF);

        mPlanner.plan(plan, info, token, info, startT);

        verify(startT).setColor(same(mMockBackground), any());
    }

    @Test
    public void testNoAnimationBackgroundForSingleChangeTransition() {
        final TransitionInfo.Change closeTask =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_TO_BACK).build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_BACK)
                .addChange(closeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class,
                org.mockito.Mockito.RETURNS_SELF);

        mPlanner.plan(plan, info, token, info, startT);

        verify(startT, never()).setColor(any(), any());
    }

    @Test
    public void testNoAnimationBackgroundForTranslucentTasks() {
        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_OPEN)
                        .setFlags(FLAG_TRANSLUCENT)
                        .build();
        final TransitionInfo.Change closeTask =
                ChangeBuilder.forTask(createTaskInfo(2), TRANSIT_TO_BACK)
                        .setFlags(FLAG_TRANSLUCENT)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .addChange(closeTask)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class,
                org.mockito.Mockito.RETURNS_SELF);

        mPlanner.plan(plan, info, token, info, startT);

        verify(startT, never()).setColor(any(), any());
    }

    @Test
    public void testNoAnimationBackgroundForWallpapers() {
        final TransitionInfo.Change openWallpaper =
                ChangeBuilder.withMode(TRANSIT_OPEN)
                        .setFlags(TransitionInfo.FLAG_IS_WALLPAPER)
                        .build();
        final TransitionInfo.Change closeWallpaper =
                ChangeBuilder.withMode(TRANSIT_TO_BACK)
                        .setFlags(TransitionInfo.FLAG_IS_WALLPAPER)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openWallpaper)
                .addChange(closeWallpaper)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class,
                org.mockito.Mockito.RETURNS_SELF);

        mPlanner.plan(plan, info, token, info, startT);

        verify(startT, never()).setColor(any(), any());
    }

    @Test
    public void testPlansJumpcutForUnhandledChange() {
        final TransitionInfo.Change change =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setBounds(new Rect(0, 0, 100, 100), new Rect(50, 50, 150, 150))
                        .build();

        final TransitionInfo info = new TransitionInfo(TRANSIT_CHANGE, 0);
        info.addRootLeash(change.getEndDisplayId(), mock(SurfaceControl.class), 10, 20);
        info.addChange(change);

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mTransactionPool.acquire();
        mPlanner.plan(plan, info, new Binder(), info, startT);

        verify(plan).setAnimation(eq(change.getContainer()), any(NoAnimation.class));
        verify(startT).setPosition(eq(change.getLeash()), eq(40f), eq(30f));
    }

    @Test
    public void testPlansJumpcutForUnhandledChildChange() {
        WindowContainerToken parentToken = WindowContainerToken.createProxy("parent");

        final TransitionInfo.Change parentChange =
                ChangeBuilder.forContainer(parentToken, TRANSIT_CHANGE)
                        .setBounds(new Rect(0, 0, 200, 200), new Rect(10, 10, 210, 210))
                        .build();

        final TransitionInfo.Change childChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setParent(parentToken)
                        .setBounds(new Rect(0, 0, 100, 100), new Rect(15, 15, 115, 115))
                        .build();
        childChange.setLastParent(WindowContainerToken.createProxy("oldParent"));
        childChange.setEndRelOffset(15, 25);

        final TransitionInfo info = new TransitionInfo(TRANSIT_CHANGE, 0);
        info.addRootLeash(parentChange.getEndDisplayId(), mock(SurfaceControl.class), 0, 0);
        info.addChange(parentChange);
        info.addChange(childChange);

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mTransactionPool.acquire();

        mPlanner.plan(plan, info, new Binder(), info, startT);

        verify(plan).setAnimation(eq(childChange.getContainer()), any(NoAnimation.class));
        verify(startT).setPosition(eq(childChange.getLeash()), eq(15f), eq(25f));
    }

    private static ActivityManager.RunningTaskInfo createTaskInfo(int taskId) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.token = mock(WindowContainerToken.class);
        return taskInfo;
    }
}
