/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_APPEARING;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_SLEEP;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.window.TransitionInfo.FLAG_SYNC;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;

import static com.android.internal.jank.Cuj.CUJ_DEFAULT_TASK_TO_TASK_ANIMATION;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.animation.AlphaAnimation;
import android.window.ActivityTransitionInfo;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.jank.InteractionJankMonitor;
import com.android.testing.wm.util.ChangeBuilder;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.window.flags.Flags;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.sysui.ShellInit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Optional;

/**
 * Tests for the default animation handler that is used if no other special-purpose handler picks
 * up an animation request.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:DefaultTransitionHandlerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DefaultTransitionHandlerTest extends ShellTestCase {

    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    private final DisplayController mDisplayController = mock(DisplayController.class);
    private final DisplayInsetsController mDisplayInsetsController =
            mock(DisplayInsetsController.class);
    private final TransactionPool mTransactionPool = new MockTransactionPool();
    private final TestShellExecutor mMainExecutor = new TestShellExecutor();
    private final TestShellExecutor mAnimExecutor = new TestShellExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Handler mAnimHandler = mock(Handler.class);

    private ShellInit mShellInit;
    private RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    private DefaultTransitionHandler mTransitionHandler;
    private InteractionJankMonitor mInteractionJankMonitor;

    static final String TAG = "DefaultHandlerTest";

    @Before
    public void setUp() {
        mShellInit = new ShellInit(mMainExecutor);
        mRootTaskDisplayAreaOrganizer = new RootTaskDisplayAreaOrganizer(
                mMainExecutor,
                mContext,
                mShellInit);
        mInteractionJankMonitor = mock(InteractionJankMonitor.class);
        mTransitionHandler = new DefaultTransitionHandler(
                mContext, mShellInit, mDisplayController, mDisplayInsetsController,
                mTransactionPool, mMainExecutor, mMainHandler, mAnimExecutor, mAnimHandler,
                mRootTaskDisplayAreaOrganizer, mInteractionJankMonitor,
                Optional::empty);
        mShellInit.init();
    }

    @After
    public void tearDown() {
        flushHandlers();
    }

    private void flushHandlers() {
        mMainHandler.runWithScissors(() -> {
            mAnimExecutor.flushAll();
            mMainExecutor.flushAll();
        }, 1000L);
    }

    // The flag is only used to verify the initial transformation.
    @EnableFlags(com.android.window.flags.Flags.FLAG_INIT_TRANSFORM_OF_DEFAULT_START_TX)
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
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        // DefaultSurfaceAnimator#buildWindowAnimation initialized the transformation.
        verify(startT).setAlpha(eq(openTask.getLeash()), anyFloat());
        verify(startT).setMatrix(eq(openTask.getLeash()), any(), any());

        mergeSync(mTransitionHandler, token);
        flushHandlers();

        verify(startT).setColor(any(), any());
    }

    @Test
    public void testNoAnimationBackgroundForSingleChangeTransition() {
        // This test verifies that a background color layer is not created when there is only
        // a single change in the transition, even if it's an opaque task. This prevents the
        // background from incorrectly occluding other UI elements.
        final TransitionInfo.Change closeTask = ChangeBuilder.forTask(createTaskInfo(1),
                TRANSIT_TO_BACK).build();

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_TO_BACK)
                .addChange(closeTask)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        mergeSync(mTransitionHandler, token);
        flushHandlers();

        // Verify that no background color is set because there's only one change.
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
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        mergeSync(mTransitionHandler, token);
        flushHandlers();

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
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        mergeSync(mTransitionHandler, token);
        flushHandlers();

        verify(startT, never()).setColor(any(), any());
    }

    @Test
    public void testBuildSurfaceAnimation() {
        final AlphaAnimation animation = new AlphaAnimation(0, 1);
        final long durationMs = 500;
        animation.setDuration(durationMs);
        final long[] lastCurrentPlayTime = new long[1];
        final int[] finishCount = new int[1];
        final Runnable finishCallback = () -> finishCount[0]++;
        final ValueAnimator animator = DefaultSurfaceAnimator.buildSurfaceAnimation(
                animation, finishCallback,
                mTransactionPool, mMainExecutor,
                new DefaultSurfaceAnimator.AnimationAdapter(mock(SurfaceControl.class)) {
                    @Override
                    void applyTransformation(ValueAnimator animator, long currentPlayTime) {
                        lastCurrentPlayTime[0] = currentPlayTime;
                    }
                });
        mAnimExecutor.execute(() -> {
            animator.start();
            animator.end();
        });
        flushHandlers();
        assertEquals(durationMs, lastCurrentPlayTime[0]);
        assertEquals(1f, animator.getAnimatedFraction(), 0f /* delta */);
        assertEquals(1, finishCount[0]);
    }

    @Test
    public void startAnimation_freeformOpenChange_doesntReparentTask() {
        final TransitionInfo.Change openChange = ChangeBuilder.forTask(createTaskInfo(
                /* taskId= */ 1, /* windowingMode= */ WINDOWING_MODE_FULLSCREEN), TRANSIT_OPEN)
                .build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openChange)
                .build();
        final IBinder token = new Binder();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        verify(startT, never()).reparent(any(), any());
    }

    @Test
    public void startAnimation_freeformMinimizeChange_underFullscreenChange_doesntReparentTask() {
        final TransitionInfo.Change openChange = ChangeBuilder.forTask(createTaskInfo(
                /* taskId= */ 1, /* windowingMode= */ WINDOWING_MODE_FULLSCREEN),
                TRANSIT_OPEN).build();
        final TransitionInfo.Change toBackChange = ChangeBuilder.forTask(createTaskInfo(
                /* taskId= */ 2, /* windowingMode= */ WINDOWING_MODE_FREEFORM), TRANSIT_TO_BACK)
                .build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openChange)
                .addChange(toBackChange)
                .build();
        final IBinder token = new Binder();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        verify(startT, never()).reparent(any(), any());
    }

    @Test
    public void startAnimation_neverFindsErrors_animationMode() {
        final TransitionInfo.Change open = ChangeBuilder.withMode(TRANSIT_OPEN).build();
        final TransitionInfo.Change close = ChangeBuilder.withMode(TRANSIT_TO_BACK).build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(open)
                .addChange(close)
                .build();
        final IBinder token = mock(Binder.class);

        TransitionDispatchState dispatchState = new TransitionDispatchState(token, info);

        boolean hasPlayed = mTransitionHandler
                .startAnimation(token, info, dispatchState, MockTransactionPool.create(),
                        MockTransactionPool.create(),
                        mock(Transitions.TransitionFinishCallback.class));

        Log.v(TAG, "dispatchState: \n" + dispatchState.getDebugInfo());
        assertTrue(hasPlayed);
        assertFalse(dispatchState.hasErrors(mTransitionHandler));
    }

    @Test
    public void startAnimation_neverFindsErrors_dataCollectionMode() {
        final TransitionInfo.Change open = ChangeBuilder.withMode(TRANSIT_OPEN).build();
        final TransitionInfo.Change close = ChangeBuilder.withMode(TRANSIT_TO_BACK).build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(open)
                .addChange(close)
                .build();
        final IBinder token = mock(Binder.class);

        TransitionDispatchState dispatchState = new TransitionDispatchState(token, info);

        boolean hasPlayed = mTransitionHandler
                .startAnimation(token, null, dispatchState, MockTransactionPool.create(),
                        MockTransactionPool.create(),
                        mock(Transitions.TransitionFinishCallback.class));

        Log.v(TAG, "dispatchState: \n" + dispatchState.getDebugInfo());
        assertFalse(hasPlayed);
        assertFalse(dispatchState.hasErrors(mTransitionHandler));
    }

    @Test
    public void startAnimation_freeform_minimizeAnimation_reparentsTask() {
        final TransitionInfo.Change openChange = ChangeBuilder.forTask(createTaskInfo(
                /* taskId= */ 1, /* windowingMode= */ WINDOWING_MODE_FREEFORM), TRANSIT_OPEN)
                .build();
        final TransitionInfo.Change toBackChange = ChangeBuilder.forTask(createTaskInfo(
                /* taskId= */ 2, /* windowingMode= */ WINDOWING_MODE_FREEFORM), TRANSIT_TO_BACK)
                .build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openChange)
                .addChange(toBackChange)
                .build();
        final IBinder token = new Binder();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        verify(startT).reparent(any(), any());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_ENABLE_MERGE_ANIMATIONS)
    public void testMergeAnimation_allowedFlag_mergesAnimation() {
        final RunningTaskInfo taskInfo = createTaskInfo(1);
        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(taskInfo, TRANSIT_OPEN).build();
        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();
        final Transitions.TransitionFinishCallback finishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        mTransitionHandler.startAnimation(token, info, startT, finishT, finishCallback);

        final IBinder mergeToken = new Binder();
        final TransitionInfo mergeInfo =
                new TransitionInfoBuilder(TRANSIT_OPEN)
                        .addChange(ChangeBuilder.forTask(taskInfo, TRANSIT_OPEN).build())
                        .build();
        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        mTransitionHandler.mergeAnimation(mergeToken, mergeInfo, MockTransactionPool.create(),
                MockTransactionPool.create(), token, mergeFinishCallback);

        verify(mergeFinishCallback).onTransitionFinished(any());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_ENABLE_MERGE_ANIMATIONS)
    public void testMergeAnimation_disallowedFlag_doesNotMerge() {
        final RunningTaskInfo taskInfo = createTaskInfo(1);
        final TransitionInfo.Change openTask =
                ChangeBuilder.forTask(taskInfo, TRANSIT_OPEN).build();
        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();
        final Transitions.TransitionFinishCallback finishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        mTransitionHandler.startAnimation(token, info, startT, finishT, finishCallback);

        // Should NOT merge for specific transition flags eg. TRANSIT_FLAG_KEYGUARD_APPEARING
        final IBinder mergeToken = new Binder();
        final TransitionInfo mergeInfo =
                new TransitionInfoBuilder(TRANSIT_OPEN, TRANSIT_FLAG_KEYGUARD_APPEARING)
                        .addChange(ChangeBuilder.forTask(taskInfo, TRANSIT_OPEN).build())
                        .build();
        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        mTransitionHandler.mergeAnimation(mergeToken, mergeInfo, MockTransactionPool.create(),
                MockTransactionPool.create(), token, mergeFinishCallback);

        verify(mergeFinishCallback, never()).onTransitionFinished(any());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_CROSS_DISPLAY_TRANSITION_V2)
    public void startAnimation_crossDisplayMoveAnimation() {
        final int startDisplayId = 0;
        final int endDisplayId = 1;

        final TransitionInfo.Change change = ChangeBuilder.forTask(
                createTaskInfo(1, WINDOWING_MODE_FULLSCREEN), TRANSIT_CHANGE).build();
        change.setDisplayId(startDisplayId, endDisplayId);
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        change.setSnapshot(mockSnapshot, 0);
        change.setParent(null);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(change)
                .build();
        info.addRootLeash(startDisplayId, mock(SurfaceControl.class), 0, 0);

        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();
        final Transitions.TransitionFinishCallback finishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        when(mDisplayController.getRelativeTranslationDp(anyInt(), anyInt(), any(), any(),
                anyFloat())).thenReturn(new PointF(1, 0));
        when(mDisplayController.convertDpVectorToPxVector(anyInt(), any()))
                .thenReturn(new PointF(1, 0));

        mTransitionHandler.startAnimation(token, info, startT, finishT, finishCallback);
        flushHandlers();

        verify(startT).setAlpha(change.getLeash(), 0f);
        verify(startT).reparent(eq(mockSnapshot), any());
        verify(startT, times(2)).reparent(any(), any());
        verify(startT).show(mockSnapshot);
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_CROSS_DISPLAY_TRANSITION_V2)
    public void startAnimation_crossDisplayMoveWithoutSnapshot() {
        final int startDisplayId = 0;
        final int endDisplayId = 1;

        final TransitionInfo.Change change = ChangeBuilder.forTask(
                createTaskInfo(1, WINDOWING_MODE_FULLSCREEN), TRANSIT_CHANGE).build();
        change.setDisplayId(startDisplayId, endDisplayId);
        change.setParent(null);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(change)
                .build();
        info.addRootLeash(startDisplayId, mock(SurfaceControl.class), 0, 0);

        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        when(mDisplayController.getRelativeTranslationDp(anyInt(), anyInt(), any(), any(),
                anyFloat())).thenReturn(new PointF(1, 0));
        when(mDisplayController.convertDpVectorToPxVector(anyInt(), any()))
                .thenReturn(new PointF(1, 0));

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));
        flushHandlers();

        verify(startT).setAlpha(change.getLeash(), 0f);
        verify(startT, atMostOnce()).reparent(any(), any());
        verify(startT, never()).show(any());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_CROSS_DISPLAY_TRANSITION_V2)
    public void startAnimation_childTask() {
        // 1. Cross-display move
        final int startDisplayId = 0;
        final int endDisplayId = 1;

        final RunningTaskInfo parentTaskInfo = createTaskInfo(1, WINDOWING_MODE_FREEFORM);
        final TransitionInfo.Change parentChange =
                ChangeBuilder.forTask(parentTaskInfo, TRANSIT_CHANGE).build();

        final RunningTaskInfo childTaskInfo = createTaskInfo(2, WINDOWING_MODE_FREEFORM);
        childTaskInfo.positionInParent = new Point(100, 100);
        final TransitionInfo.Change childChange =
                ChangeBuilder.forTask(childTaskInfo, TRANSIT_CHANGE).build();
        childChange.setDisplayId(startDisplayId, endDisplayId);
        childChange.setParent(parentChange.getContainer());
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        childChange.setSnapshot(mockSnapshot, 0);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(parentChange)
                .addChange(childChange)
                .build();
        info.addRootLeash(startDisplayId, mock(SurfaceControl.class), 0, 0);

        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        when(mDisplayController.getRelativeTranslationDp(anyInt(), anyInt(), any(), any(),
                anyFloat())).thenReturn(new PointF(1, 0));
        when(mDisplayController.convertDpVectorToPxVector(anyInt(), any()))
                .thenReturn(new PointF(1, 0));

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));
        flushHandlers();

        // Should follow display move path: set alpha to 0 and reparent snapshot
        verify(startT).setAlpha(eq(childChange.getLeash()), eq(0f));
        verify(startT).reparent(eq(mockSnapshot), any());

        // 2. Non-cross-display move
        final int sameDisplayId = 0;
        final RunningTaskInfo childTaskInfo2 = createTaskInfo(3, WINDOWING_MODE_FREEFORM);
        final Point positionInParent = new Point(200, 200);
        childTaskInfo2.positionInParent = positionInParent;
        final TransitionInfo.Change childChange2 =
                ChangeBuilder.forTask(childTaskInfo2, TRANSIT_CHANGE).build();
        childChange2.setDisplayId(sameDisplayId, sameDisplayId);
        childChange2.setParent(parentChange.getContainer());

        final IBinder token2 = new Binder();
        final TransitionInfo info2 = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(parentChange)
                .addChange(childChange2)
                .build();

        final SurfaceControl.Transaction startT2 = MockTransactionPool.create();
        mTransitionHandler.startAnimation(token2, info2, startT2, MockTransactionPool.create(),
                mock(Transitions.TransitionFinishCallback.class));
        flushHandlers();

        // Should NOT follow display move path
        verify(startT2, never()).setAlpha(eq(childChange2.getLeash()), anyFloat());
        verify(startT2, never()).reparent(any(), any());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_TRANSITION_HANDLER_CUJ_TAGS)
    public void startAnimation_taskTransition_beginsJankCuj() {
        when(mInteractionJankMonitor.begin(any(), any(), any(), anyInt())).thenReturn(true);

        final IBinder token = new Binder();
        final TransitionInfo.Change openTask = ChangeBuilder.forTask(createTaskInfo(1),
                TRANSIT_OPEN).build();
        final TransitionInfo.Change closeTask = ChangeBuilder.forTask(createTaskInfo(2),
                TRANSIT_CLOSE).build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .addChange(closeTask)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        flushHandlers();

        verify(mInteractionJankMonitor).begin(
                eq(info.getRoot(0).getLeash()),
                eq(mContext),
                eq(mAnimHandler),
                eq(CUJ_DEFAULT_TASK_TO_TASK_ANIMATION));
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_TRANSITION_HANDLER_CUJ_TAGS)
    public void startAnimation_taskTransition_endsJankCuj() {
        when(mInteractionJankMonitor.begin(any(), any(), any(), anyInt())).thenReturn(true);

        final IBinder token = new Binder();
        final TransitionInfo.Change openTask = ChangeBuilder.forTask(createTaskInfo(1),
                TRANSIT_OPEN).build();
        final TransitionInfo.Change closeTask = ChangeBuilder.forTask(createTaskInfo(2),
                TRANSIT_CLOSE).build();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(openTask)
                .addChange(closeTask)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        flushHandlers();

        mergeSync(mTransitionHandler, token);
        flushHandlers();

        verify(mInteractionJankMonitor).end(eq(CUJ_DEFAULT_TASK_TO_TASK_ANIMATION));
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_TRANSITION_HANDLER_CUJ_TAGS)
    public void onTransitionConsumed_cancelsJankCuj() {
        final IBinder token = new Binder();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.onTransitionConsumed(token, false, finishT);

        verify(mInteractionJankMonitor).cancel(eq(CUJ_DEFAULT_TASK_TO_TASK_ANIMATION));
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ANIMATE_NON_TOP_ROTATION_CHANGE)
    public void startAnimation_fixedRotationWithSnapshot_startsRotationAnimation() {
        final IBinder token = new Binder();
        final SurfaceControl snapshot = mock(SurfaceControl.class);
        when(snapshot.isValid()).thenReturn(true);
        final TransitionInfo.Change change = ChangeBuilder.withMode(TRANSIT_CHANGE)
                .setBounds(new Rect(0, 0, 1080, 2400), new Rect(0, 0, 2400, 1080))
                .setSnapshot(snapshot, 1f)
                .build();
        change.setEndFixedRotation(Surface.ROTATION_90);

        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(change)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        assertTrue(mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    public void startAnimation_activityWithOffset_flagEnabled_shiftsClipRect() {
        final int dx = 100;
        final int dy = 200;
        final TransitionInfo.Change taskChange =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_OPEN).build();
        final Rect bounds = new Rect(dx, dy, 500, 800);
        final TransitionInfo.Change activityChange =
                ChangeBuilder.withMode(TRANSIT_OPEN)
                        .setActivityTransitionInfo(new ActivityTransitionInfo(
                                new ComponentName("test.pkg", "TestActivity"), 1))
                        .setBounds(bounds, bounds)
                        .build();
        activityChange.setEndRelOffset(dx, dy);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(taskChange)
                .addChange(activityChange)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        // When the flag is enabled, the clipRect (0, 0, bounds.width(), bounds.height()) is offset
        // by (-dx, -dy), resulting in Rect(-dx, -dy, bounds.width() - dx, bounds.height() - dy).
        final Rect expectedClipRect =
                new Rect(-dx, -dy, bounds.width() - dx, bounds.height() - dy);
        verify(startT).setCrop(any(), eq(expectedClipRect));
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    public void startAnimation_activityWithoutOffset_flagEnabled_keepsClipRectUnshifted() {
        final int dx = 0;
        final int dy = 0;
        final TransitionInfo.Change taskChange =
                ChangeBuilder.forTask(createTaskInfo(1), TRANSIT_OPEN).build();
        final Rect bounds = new Rect(0, 0, 400, 600);
        final TransitionInfo.Change activityChange =
                ChangeBuilder.withMode(TRANSIT_OPEN)
                        .setActivityTransitionInfo(new ActivityTransitionInfo(
                                new ComponentName("test.pkg", "TestActivity"), 1))
                        .setBounds(bounds, bounds)
                        .build();
        activityChange.setEndRelOffset(dx, dy);

        final IBinder token = new Binder();
        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(taskChange)
                .addChange(activityChange)
                .build();
        final SurfaceControl.Transaction startT = MockTransactionPool.create();
        final SurfaceControl.Transaction finishT = MockTransactionPool.create();

        mTransitionHandler.startAnimation(token, info, startT, finishT,
                mock(Transitions.TransitionFinishCallback.class));

        // For non-letterboxed apps where offset is 0, the clipRect remains unshifted at
        // (0, 0, bounds.width(), bounds.height()).
        final Rect expectedClipRect = new Rect(0, 0, bounds.width(), bounds.height());
        verify(startT).setCrop(any(), eq(expectedClipRect));
    }

    private static void mergeSync(Transitions.TransitionHandler handler, IBinder token) {
        handler.mergeAnimation(
                new Binder(),
                new TransitionInfoBuilder(TRANSIT_SLEEP, FLAG_SYNC).build(),
                MockTransactionPool.create(),
                MockTransactionPool.create(),
                token,
                mock(Transitions.TransitionFinishCallback.class));
    }

    private static RunningTaskInfo createTaskInfo(int taskId) {
        return createTaskInfo(taskId, WINDOWING_MODE_FULLSCREEN);
    }

    private static RunningTaskInfo createTaskInfo(int taskId, int windowingMode) {
        RunningTaskInfo taskInfo = new RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.topActivityType = ACTIVITY_TYPE_STANDARD;
        taskInfo.configuration.windowConfiguration.setWindowingMode(windowingMode);
        taskInfo.configuration.windowConfiguration.setActivityType(taskInfo.topActivityType);
        taskInfo.token = mock(WindowContainerToken.class);
        return taskInfo;
    }
}
