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

import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_ROTATE;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.window.TransitionInfo.FLAG_IS_DISPLAY;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.view.Surface;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.shared.TransactionPool;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the {@link RotationPlanner}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:RotationPlannerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class RotationPlannerTest extends ShellTestCase {

    private final DisplayController mDisplayController = mock(DisplayController.class);
    private final TransactionPool mTransactionPool = new MockTransactionPool();
    private final TestShellExecutor mMainExecutor = new TestShellExecutor();
    private final TestShellExecutor mAnimExecutor = new TestShellExecutor();

    private RotationPlanner mPlanner;

    @Before
    public void setUp() {
        mPlanner = new RotationPlanner(mContext, mTransactionPool,
                mDisplayController, mMainExecutor, mAnimExecutor) {
            @Override
            ScreenRotationAnimation createScreenRotationAnimation(Context context,
                    TransactionPool pool, SurfaceControl.Transaction t,
                    TransitionInfo.Change change, SurfaceControl rootLeash,
                    int animHint, int flags) {
                ScreenRotationAnimation mockAnim = mock(ScreenRotationAnimation.class);
                when(mockAnim.buildAnimation(any(), anyFloat(), any())).thenReturn(
                        mock(WindowAnimation.class));
                return mockAnim;
            }
        };
    }

    @After
    public void tearDown() {
        mMainExecutor.flushAll();
    }

    @Test
    public void testPlansDisplayRotation() {
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        final TransitionInfo.Change displayChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .setSnapshot(mockSnapshot, 1.0f)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(displayChange.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testSkipsSeamlessDisplayRotation() {
        final TransitionInfo.Change displayChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_SEAMLESS)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(displayChange.getContainer()),
                any(TransitionWindowAnimation.class));
    }

    @Test
    public void testSkipsJumpcutDisplayRotation() {
        final TransitionInfo.Change displayChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .build();

        final ActivityManager.RunningTaskInfo taskInfo =
                new TestRunningTaskInfoBuilder().setDisplayId(
                        displayChange.getEndDisplayId()).build();

        final TransitionInfo.Change taskChange =
                ChangeBuilder.forTask(taskInfo, TRANSIT_CHANGE)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_JUMPCUT)
                        .build();
        taskChange.setParent(WindowContainerToken.createProxy("Parent"));

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(taskChange)
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(displayChange.getContainer()),
                any(TransitionWindowAnimation.class));
    }

    @Test
    public void testPlansIndependentWindowRotation() {
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        final TransitionInfo.Change windowChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .setSnapshot(mockSnapshot, 1.0f)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(windowChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();
        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(windowChange.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ANIMATE_NON_TOP_ROTATION_CHANGE)
    public void testPlansIndependentWindowFixedRotation() {
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        // Start and end rotation remain the same (0 -> 0), but fixed rotation is present.
        final TransitionInfo.Change windowChange = ChangeBuilder.withMode(TRANSIT_CHANGE)
                .setSnapshot(mockSnapshot, 1.0f)
                .build();
        windowChange.setEndFixedRotation(Surface.ROTATION_90);
        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(windowChange)
                .build();
        final AnimationPlan plan = mock(AnimationPlan.class);
        final SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        verify(plan).setAnimation(eq(windowChange.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testTranslucentOverrideForcesRotation() {
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        final WindowContainerToken displayToken = WindowContainerToken.createProxy("Display");
        final TransitionInfo.Change displayChange =
                ChangeBuilder.forContainer(displayToken, TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .setSnapshot(mockSnapshot, 1.0f)
                        .build();

        final WindowContainerToken closeToken = WindowContainerToken.createProxy("Close");
        final TransitionInfo.Change translucentClose =
                ChangeBuilder.forContainer(closeToken, TRANSIT_CLOSE)
                        .setFlags(FLAG_TRANSLUCENT)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(
                TRANSIT_CLOSE) // Type is not TRANSIT_CHANGE
                .addChange(translucentClose)
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        // Even though the transition type is CLOSE, because it's ONLY translucent changes,
        // we force a display rotation animation instead of just a counter-rotation.
        verify(plan).setAnimation(eq(displayChange.getContainer()),
                any(ITransitionAnimation.class));
    }

    @Test
    public void testCounterRotatorHandledForOpeningClosingTransition() {
        final TransitionInfo.Change displayChange =
                ChangeBuilder.withMode(TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(
                TRANSIT_OPEN) // Type is OPEN, so we counter-rotate
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = new StubTransaction();

        mPlanner.plan(plan, info, token, info, startT);

        // Verify that the display was claimed with an animation to run cleanup.
        verify(plan).setAnimation(eq(displayChange.getContainer()),
                any(TransitionWindowAnimation.class));
    }

    @Test
    public void testOccludesClosingChangesDuringRotation() {
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        final WindowContainerToken displayToken = WindowContainerToken.createProxy("Display");
        final TransitionInfo.Change displayChange =
                ChangeBuilder.forContainer(displayToken, TRANSIT_CHANGE)
                        .setFlags(FLAG_IS_DISPLAY)
                        .setRotate(Surface.ROTATION_90, ROTATION_ANIMATION_ROTATE)
                        .setSnapshot(mockSnapshot, 1.0f)
                        .build();
        final WindowContainerToken closingToken = WindowContainerToken.createProxy("ClosingTask");
        final ActivityManager.RunningTaskInfo taskInfo =
                new TestRunningTaskInfoBuilder().setDisplayId(
                        displayChange.getEndDisplayId()).setToken(closingToken).build();

        final TransitionInfo.Change closingChange =
                ChangeBuilder.forTask(taskInfo, TRANSIT_CLOSE).build();
        closingChange.setParent(displayToken);
        final WindowContainerToken actualClosingToken = closingChange.getContainer();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(closingChange)
                .addChange(displayChange)
                .build();

        AnimationPlan plan = mock(AnimationPlan.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);

        mPlanner.plan(plan, info, token, info, startT);

        // Verify the closing change was hidden to occlude it behind the rotation screenshot
        verify(startT).hide(eq(closingChange.getLeash()));

        // Verify the closing change was officially claimed with TransitionWindowAnimation
        verify(plan).setAnimation(eq(actualClosingToken),
                any(TransitionWindowAnimation.class));
    }
}
