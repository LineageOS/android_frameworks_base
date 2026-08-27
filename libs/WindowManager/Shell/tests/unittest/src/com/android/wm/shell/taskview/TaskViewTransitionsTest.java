/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.wm.shell.taskview;

import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_NONE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;

import static com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_ANYTHING;
import static com.android.wm.shell.Flags.FLAG_FIX_TASK_VIEW_ROTATION_BOUNDS;
import static com.android.wm.shell.bubbles.util.BubbleTestUtils.verifyExitBubbleTransaction;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.testing.TestableLooper;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.annotation.Nullable;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.MockToken;
import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.bubbles.BubbleHelper;
import com.android.wm.shell.transition.Transitions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tests of {@link TaskViewTransitions}.
 *
 * Build/Install/Run:
 *  atest WMShellUnitTests:TaskViewTransitionsTest
 */
@SmallTest
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class TaskViewTransitionsTest extends ShellTestCase {

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf(FLAG_FIX_TASK_VIEW_ROTATION_BOUNDS);
    }

    @Mock
    Transitions mTransitions;
    TaskViewTaskController mTaskViewTaskController;
    WindowContainerToken mToken;
    @Mock
    ShellTaskOrganizer mOrganizer;
    @Mock
    BubbleHelper mBubbleHelper;
    private final FakeTaskViewRootTask mTaskViewRootTask = new FakeTaskViewRootTask();

    TestShellExecutor mTaskOrganizerExecutor = new TestShellExecutor();
    private final TestShellExecutor mShellExecutor = new TestShellExecutor();

    ActivityManager.RunningTaskInfo mTaskInfo;
    TaskViewRepository mTaskViewRepository;
    TaskViewTransitions mTaskViewTransitions;

    public TaskViewTransitionsTest(FlagsParameterization flags) {}

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mTransitions.getMainExecutor()).thenReturn(mShellExecutor);

        mToken = new MockToken().token();

        mTaskInfo = createMockTaskInfo(314, mToken);

        mTaskViewRepository = new TaskViewRepository();
        mTaskOrganizerExecutor.mIsCurrentThread = true;
        when(mOrganizer.getExecutor()).thenReturn(mTaskOrganizerExecutor::execute);
        mTaskViewTransitions = spy(new TaskViewTransitions(mTransitions, mTaskViewRepository,
                mOrganizer, Optional.of(mBubbleHelper), Optional.of(mTaskViewRootTask)));
        mTaskViewTaskController = createMockTaskController(mTaskInfo);
        mTaskViewTransitions.registerTaskView(mTaskViewTaskController);
    }

    @Test
    public void testMoveTaskViewToFullscreen_resetsInterceptBackPressed() {
        mTaskViewTransitions.moveTaskViewToFullscreen(mTaskViewTaskController);

        ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mTransitions).startTransition(anyInt(), wctCaptor.capture(), any());
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_ANYTHING)
    @Test
    public void testMoveTaskViewToFullscreen_chatBubble() {
        final Binder captionInsetsOwner = new Binder();
        when(mTaskViewTaskController.getCaptionInsetsOwner()).thenReturn(captionInsetsOwner);
        when(mBubbleHelper.isAppBubbleTask(mTaskInfo)).thenReturn(false);

        mTaskViewTransitions.moveTaskViewToFullscreen(mTaskViewTaskController);

        final TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pending).isNotNull();
        final WindowContainerTransaction wct = pending.mWct;
        assertThat(wct).isNotNull();
        verifyExitBubbleTransaction(wct, mToken.asBinder(), captionInsetsOwner, true);

        WindowContainerTransaction.Change chg = wct.getChanges().get(mToken.asBinder());
        assertThat(chg).isNotNull();
        assertThat(chg.getForceExcludedFromRecents()).isFalse();
    }

    @EnableFlags(FLAG_ENABLE_BUBBLE_ANYTHING)
    @Test
    public void testMoveTaskViewToFullscreen_appBubble() {
        final Binder captionInsetsOwner = new Binder();
        when(mTaskViewTaskController.getCaptionInsetsOwner()).thenReturn(captionInsetsOwner);
        when(mBubbleHelper.isAppBubbleTask(mTaskInfo)).thenReturn(true);
        final WindowContainerToken rootToken = new MockToken().token();
        when(mBubbleHelper.getAppBubbleRootTaskToken()).thenReturn(rootToken);

        mTaskViewTransitions.moveTaskViewToFullscreen(mTaskViewTaskController);

        final TaskViewTransitions.PendingTransition pending = mTaskViewTransitions.findPending(
                mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pending).isNotNull();
        final WindowContainerTransaction wct = pending.mWct;
        assertThat(wct).isNotNull();
        verifyExitBubbleTransaction(wct, mToken.asBinder(), captionInsetsOwner, true);
    }

    @Test
    public void testSetTaskBounds_taskNotVisible_noTransaction() {
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, false);
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));

        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE))
                .isNull();
    }

    @Test
    public void testSetTaskBounds_taskVisible_boundsChangeTransaction() {
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);

        // Consume the pending transaction from visibility change
        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending).isNotNull();
        mTaskViewTransitions.startAnimation(pending.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));
        // Verify it was consumed
        TaskViewTransitions.PendingTransition pending2 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending2).isNull();

        // Test that set bounds creates a new transaction
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE))
                .isNotNull();
    }

    @Test
    public void testSetTaskBounds_taskVisibleWithPending_noTransaction() {
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending).isNotNull();

        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE))
                .isNull();
    }

    @Test
    public void testSetTaskBounds_withPendingUnclaimed_updatesInPlace() {
        // Make visible and consume TO_FRONT
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingToFront =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        mTaskViewTransitions.startAnimation(
                pendingToFront.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Call setTaskBounds first time (queues C1, unclaimed)
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, new Rect(0, 0, 100, 100));

        // Verify C1 is queued and unclaimed
        TaskViewTransitions.PendingTransition pending1 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pending1).isNotNull();
        assertThat(pending1.mClaimed).isNull();

        // Clear invocations to check if updateTaskViewTaskBounds is called again
        clearInvocations(mTaskViewTransitions);

        // Call setTaskBounds second time with different bounds
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, new Rect(0, 0, 200, 200));

        if (Flags.fixTaskViewRotationBounds()) {
            // Should update in-place
            verify(mTaskViewTransitions)
                    .updateTaskViewTaskBounds(any(), any(), eq(new Rect(0, 0, 200, 200)));
        } else {
            // Should skip (old behavior)
            verify(mTaskViewTransitions, never()).updateTaskViewTaskBounds(any(), any(), any());
        }
    }

    @Test
    public void testSetTaskBounds_withPendingClaimed_queuesChange() {
        // Make visible and consume TO_FRONT
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingToFront =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        mTaskViewTransitions.startAnimation(
                pendingToFront.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Stub startTransition to claim the transition
        IBinder token = new Binder();
        when(mTransitions.startTransition(eq(TRANSIT_CHANGE), any(), eq(mTaskViewTransitions)))
                .thenReturn(token);

        // Call setTaskBounds first time (queues C1, and it gets claimed immediately)
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, new Rect(0, 0, 100, 100));

        // Verify C1 is queued and claimed
        TaskViewTransitions.PendingTransition pending1 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pending1).isNotNull();
        assertThat(pending1.mClaimed).isEqualTo(token);

        // Call setTaskBounds second time
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, new Rect(0, 0, 200, 200));

        TaskViewTransitions.PendingTransition latestPending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);

        if (Flags.fixTaskViewRotationBounds()) {
            // Should queue a new CHANGE transition (C2, unclaimed)
            assertThat(latestPending).isNotNull();
            assertThat(latestPending.mClaimed).isNull();
            assertThat(latestPending).isNotEqualTo(pending1);
        } else {
            // Should skip (old behavior, returns C1)
            assertThat(latestPending).isNotNull();
            assertThat(latestPending.mClaimed).isEqualTo(token);
            assertThat(latestPending).isEqualTo(pending1);
        }
    }

    @Test
    public void testSetTaskBounds_sameBounds_noTransaction() {
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);

        // Consume the pending transaction from visibility change
        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending).isNotNull();
        mTaskViewTransitions.startAnimation(pending.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));
        // Verify it was consumed
        TaskViewTransitions.PendingTransition pending2 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending2).isNull();

        // Test that set bounds creates a new transaction
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));
        TaskViewTransitions.PendingTransition pendingBounds =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pendingBounds).isNotNull();

        // Consume the pending bounds transaction
        mTaskViewTransitions.startAnimation(pendingBounds.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));
        // Verify it was consumed
        TaskViewTransitions.PendingTransition pendingBounds1 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pendingBounds1).isNull();

        // Test that setting the same bounds doesn't creates a new transaction
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));
        TaskViewTransitions.PendingTransition pendingBounds2 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_CHANGE);
        assertThat(pendingBounds2).isNull();
    }

    @Test
    public void testSetTaskVisibility_taskRemoved_noNPE() {
        mTaskViewTransitions.unregisterTaskView(mTaskViewTaskController);

        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, false);
    }

    @Test
    public void testSetTaskVisibility_reorderNoHiddenVisibilitySync_resetsAlwaysOnTopAndReorder() {
        final Rect bounds = new Rect(0, 0, 100, 100);
        mTaskViewRepository.byTaskView(mTaskViewTaskController).mBounds = bounds;
        mTaskViewRepository.byTaskView(mTaskViewTaskController).mVisible = true;
        final IBinder mockBinder = mock(IBinder.class);
        when(mToken.asBinder()).thenReturn(mockBinder);

        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, false /* visible */,
                true /* reorder */, false /* syncHiddenWithVisibilityOnReorder */);

        final TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_BACK);
        assertThat(pending).isNotNull();
        final Map<IBinder, WindowContainerTransaction.Change> chgs = pending.mWct.getChanges();
        assertThat(chgs.keySet()).containsExactly(mockBinder);
        assertThat(chgs.get(mockBinder).getConfiguration().windowConfiguration.getBounds())
                .isEqualTo(bounds);
        assertThat(chgs.get(mockBinder).getHidden()).isFalse();
        final List<WindowContainerTransaction.HierarchyOp> ops = pending.mWct.getHierarchyOps();
        assertThat(ops).hasSize(2);
        assertThat(ops.get(0).isAlwaysOnTop()).isFalse();
        assertThat(ops.get(1).getToTop()).isFalse();
    }

    @Test
    public void testSetTaskBounds_taskRemoved_noNPE() {
        mTaskViewTransitions.unregisterTaskView(mTaskViewTaskController);

        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController,
                new Rect(0, 0, 100, 100));
    }

    @Test
    public void testSetTaskViewVisible_withOverrideTransaction_updatesBounds() {
        final Rect bounds = new Rect(0, 0, 100, 100);
        mTaskViewRepository.byTaskView(mTaskViewTaskController).mBounds = bounds;
        mTaskViewRepository.byTaskView(mTaskViewTaskController).mVisible = false;
        final IBinder mockBinder = mock(IBinder.class);
        when(mToken.asBinder()).thenReturn(mockBinder);

        final WindowContainerTransaction overrideWct = new WindowContainerTransaction();
        mTaskViewTransitions.setTaskViewVisible(
                mTaskViewTaskController,
                true /* visible */,
                false /* reorder */,
                false /* syncHiddenWithVisibilityOnReorder */,
                false /* nonBlockingIfPossible */,
                overrideWct);

        final TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending).isNotNull();
        assertThat(pending.mWct).isSameInstanceAs(overrideWct);
        final Map<IBinder, WindowContainerTransaction.Change> chgs = pending.mWct.getChanges();
        assertThat(chgs.keySet()).contains(mockBinder);
        assertThat(chgs.get(mockBinder).getConfiguration().windowConfiguration.getBounds())
                .isEqualTo(bounds);
    }

    @Test
    public void testReorderTask_movedToFrontTransaction() {
        mTaskViewTransitions.reorderTaskViewTask(mTaskViewTaskController, true);
        // Consume the pending transaction from order change
        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending).isNotNull();
        mTaskViewTransitions.startAnimation(pending.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Verify it was consumed
        TaskViewTransitions.PendingTransition pending2 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pending2).isNull();
    }

    @Test
    public void testReorderTask_movedToBackTransaction() {
        mTaskViewTransitions.reorderTaskViewTask(mTaskViewTaskController, false);
        // Consume the pending transaction from order change
        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_BACK);
        assertThat(pending).isNotNull();
        mTaskViewTransitions.startAnimation(pending.mClaimed,
                mock(TransitionInfo.class),
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Verify it was consumed
        TaskViewTransitions.PendingTransition pending2 =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_BACK);
        assertThat(pending2).isNull();
    }

    @Test
    public void test_startAnimation_setsTaskNotFound() {
        TransitionInfo.Change change = mock(TransitionInfo.Change.class);
        when(change.getTaskInfo()).thenReturn(mTaskInfo);
        when(change.getMode()).thenReturn(TRANSIT_OPEN);

        List<TransitionInfo.Change> changes = new ArrayList<>();
        changes.add(change);

        TransitionInfo info = mock(TransitionInfo.class);
        when(info.getChanges()).thenReturn(changes);

        mTaskViewTransitions.startTaskView(new WindowContainerTransaction(),
                mTaskViewTaskController,
                mock(IBinder.class));

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_OPEN);
        assertThat(pending).isNotNull();

        mTaskViewTransitions.startAnimation(pending.mClaimed,
                info,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        verify(mTaskViewTaskController).setTaskNotFound();
    }

    @Test
    public void updateBoundsForUnfold_taskNotFound_doesNothing() {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.token = mock(WindowContainerToken.class);
        taskInfo.taskId = 666;
        Rect bounds = new Rect(100, 50, 200, 250);
        SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);
        assertThat(
                mTaskViewTransitions.updateBoundsForUnfold(bounds, startTransaction,
                        finishTransaction, taskInfo, mock(SurfaceControl.class)))
                .isFalse();

        verify(startTransaction, never()).reparent(any(), any());
    }

    @Test
    public void updateBoundsForUnfold_noPendingTransition_doesNothing() {
        Rect bounds = new Rect(100, 50, 200, 250);
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, bounds);
        assertThat(mTaskViewTransitions.hasPending()).isFalse();

        SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);
        assertThat(
                mTaskViewTransitions.updateBoundsForUnfold(bounds, startTransaction,
                        finishTransaction, mTaskInfo, mock(SurfaceControl.class)))
                .isFalse();
        verify(startTransaction, never()).reparent(any(), any());
    }

    @Test
    public void updateBoundsForUnfold() {
        Rect bounds = new Rect(100, 50, 200, 250);
        mTaskViewTransitions.updateVisibilityState(mTaskViewTaskController, /* visible= */ true);
        mTaskViewTransitions.setTaskBounds(mTaskViewTaskController, bounds);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        SurfaceControl.Transaction startTransaction = createMockTransaction();
        SurfaceControl.Transaction finishTransaction = createMockTransaction();
        assertThat(
                mTaskViewTransitions.updateBoundsForUnfold(bounds, startTransaction,
                        finishTransaction, mTaskInfo, mock(SurfaceControl.class)))
                .isTrue();
        assertThat(mTaskViewRepository.byTaskView(mTaskViewTaskController).mBounds)
                .isEqualTo(bounds);
    }

    @Test
    public void externalTransitionPending_alreadyFinished_removed() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        // enqueue an external transition, that when started returns a null token as if it has
        // already finished
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> null);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        mTaskViewTransitions.onExternalDone(transition);

        assertThat(mTaskViewTransitions.hasPending()).isFalse();
    }

    @Test
    public void removePendingTransitions_removePerTask() {
        WindowContainerToken otherToken = new MockToken().token();
        ActivityManager.RunningTaskInfo otherTaskInfo = createMockTaskInfo(999, otherToken);
        TaskViewTaskController otherController = createMockTaskController(otherTaskInfo);
        mTaskViewTransitions.registerTaskView(otherController);

        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        mTaskViewTransitions.setTaskViewVisible(otherController, true);

        // There should be two pending transitions, one for each task
        assertThat(mTaskViewTransitions.hasPending()).isTrue();
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController,
                TRANSIT_TO_FRONT)).isNotNull();
        assertThat(mTaskViewTransitions.findPending(otherController, TRANSIT_TO_FRONT)).isNotNull();

        // Remove pending for one task, keep the other
        mTaskViewTransitions.removePendingTransitions(mTaskViewTaskController);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController,
                TRANSIT_TO_FRONT)).isNull();
        assertThat(mTaskViewTransitions.findPending(otherController, TRANSIT_TO_FRONT)).isNotNull();

        // Remove the last one
        mTaskViewTransitions.removePendingTransitions(otherController);
        assertThat(mTaskViewTransitions.hasPending()).isFalse();
    }

    @Test
    public void removePendingTransitions_runsOnMainExecutor() {
        mTaskOrganizerExecutor.mIsCurrentThread = false;
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        mTaskViewTransitions.removePendingTransitions(mTaskViewTaskController);

        // removal is dispatched to the main executor, so the transition should still be pending
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        mTaskOrganizerExecutor.flushAll();
        assertThat(mTaskViewTransitions.hasPending()).isFalse();
    }

    @Test
    public void enqueueRunningExternal_clearedFromPendingWithoutStarting() {
        // Add a normal transition to the queue first.
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController,
                TRANSIT_TO_FRONT)).isNotNull();

        // Simulate an already running external transition by adding its binder ref.
        IBinder externalTransition = new Binder();
        mTaskViewTransitions.enqueueRunningExternal(mTaskViewTaskController, externalTransition);

        // Verify that both transitions are in the pending queue.
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController,
                TRANSIT_TO_FRONT)).isNotNull();
        assertThat(mTaskViewTransitions.findPending(externalTransition)).isNotNull();

        // Now, clear the external gate transition.
        mTaskViewTransitions.onExternalDone(externalTransition);

        // Verify that the external gate is removed, but the original transition is still pending.
        assertThat(mTaskViewTransitions.findPending(externalTransition)).isNull();
        assertThat(mTaskViewTransitions.findPending(mTaskViewTaskController,
                TRANSIT_TO_FRONT)).isNotNull();
        assertThat(mTaskViewTransitions.hasPending()).isTrue();
    }

    @Test
    public void transitionWithNoChanges_shouldNotBeHandled() {
        IBinder transition = new Binder();
        TransitionInfo transitionInfo = new TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0);
        boolean handled = mTaskViewTransitions.startAnimation(transition, transitionInfo,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        assertThat(handled).isFalse();
    }

    @Test
    public void transitionWithNoChanges_tvtManaged_shouldStartNextTransition() {
        // enqueue an empty transition managed by TaskViewTransitions
        IBinder transition = new Binder();
        TransitionInfo transitionInfo = new TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0);
        mTaskViewTransitions.enqueueRunningExternal(mTaskViewTaskController, transition);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        // enqueue a normal transition
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingTransition =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingTransition).isNotNull();
        assertThat(pendingTransition.mClaimed).isNull();

        IBinder pendingTransitionToken = new Binder();
        when(mTransitions.startTransition(pendingTransition.mType, pendingTransition.mWct,
                mTaskViewTransitions)).thenReturn(pendingTransitionToken);

        // dispatch the empty transition
        mTaskViewTransitions.startAnimation(transition, transitionInfo,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // check that the next transition was dispatched
        assertThat(pendingTransition.mClaimed).isNotNull();
    }

    @Test
    public void transitionWithNoChanges_nonTvtManaged_shouldNotStartNextTransition() {
        // enqueue a normal transition
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingTransition =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingTransition).isNotNull();
        assertThat(pendingTransition.mClaimed).isNull();

        // dispatch an empty transition which is not managed by TaskViewTransitions
        IBinder transition = new Binder();
        TransitionInfo transitionInfo = new TransitionInfo(TRANSIT_CLOSE, /* flags= */ 0);
        mTaskViewTransitions.startAnimation(transition, transitionInfo,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // check that the next transition was not dispatched
        assertThat(pendingTransition.mClaimed).isNull();
    }

    @Test
    public void transitionWithNoTaskViewChanges_shouldNotBeHandled() {
        // Create an open transition for a task that is not in a taskView
        IBinder transition = new Binder();
        TransitionInfo info = new TransitionInfo(TRANSIT_OPEN, /* flags= */ 0);
        ActivityManager.RunningTaskInfo otherTask = createMockTaskInfo(8, new MockToken().token());
        SurfaceControl taskLeash = new SurfaceControl.Builder().setName("otherLeash").build();
        TransitionInfo.Change chg = new TransitionInfo.Change(otherTask.token, taskLeash);
        chg.setTaskInfo(otherTask);
        chg.setMode(TRANSIT_OPEN);
        info.addChange(chg);
        SurfaceControl rootLeash = new SurfaceControl.Builder().setName("rootLeash").build();
        info.addRoot(new TransitionInfo.Root(0, rootLeash, 0, 0));

        Boolean[] finishCalled = {false};
        Transitions.TransitionFinishCallback finishCallback = wct -> {
            finishCalled[0] = true;
        };

        // Check that TaskViewTransitions does not try to animate it
        boolean handled = mTaskViewTransitions.startAnimation(transition, info,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                finishCallback);

        assertThat(handled).isFalse();
        assertThat(finishCalled[0]).isFalse();
    }

    @Test
    public void testUpdateTaskViewTaskBounds_rootTask() {
        WindowContainerToken rootTaskToken = new MockToken().token();
        ActivityManager.RunningTaskInfo rootTaskInfo = createMockTaskInfo(100, rootTaskToken);
        WindowContainerToken taskToken = new MockToken().token();
        ActivityManager.RunningTaskInfo taskInfo = createMockTaskInfo(101, taskToken);
        Rect bounds = new Rect(0, 0, 10, 10);

        WindowContainerTransaction wct = mock(WindowContainerTransaction.class);
        mTaskViewTransitions.updateTaskViewTaskBounds(wct, taskInfo, bounds);
        verify(wct).setBounds(eq(taskToken), eq(bounds));

        clearInvocations(wct);
        mTaskViewRootTask.rootTaskInfo = rootTaskInfo;
        taskInfo.parentTaskId = rootTaskInfo.taskId;
        mTaskViewTransitions.updateTaskViewTaskBounds(wct, taskInfo, bounds);
        verify(wct).setBounds(eq(rootTaskToken), eq(bounds));

        clearInvocations(wct);
        taskInfo.parentTaskId = 10;
        mTaskViewTransitions.updateTaskViewTaskBounds(wct, taskInfo, bounds);
        verify(wct).setBounds(eq(taskToken), eq(bounds));
    }

    @Test
    public void bubbleTrampoline_shouldNotBeHandled() {
        IBinder trampolineToken = new Binder();
        TransitionInfo trampoline = createBubbleTrampolineTransition();
        boolean handled = mTaskViewTransitions.startAnimation(trampolineToken, trampoline,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        assertThat(handled).isFalse();
    }

    @Test
    public void bubbleTrampoline_tvtManaged_shouldStartNextTransition() {
        // enqueue a trampoline transition managed by TaskViewTransitions
        IBinder trampolineToken = new Binder();
        mTaskViewTransitions.enqueueRunningExternal(mTaskViewTaskController, trampolineToken);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        // enqueue a normal transition
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingTransition =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingTransition).isNotNull();
        assertThat(pendingTransition.mClaimed).isNull();

        IBinder pendingTransitionToken = new Binder();
        when(mTransitions.startTransition(pendingTransition.mType, pendingTransition.mWct,
                mTaskViewTransitions)).thenReturn(pendingTransitionToken);

        // dispatch the bubble trampoline transition
        TransitionInfo trampoline = createBubbleTrampolineTransition();
        mTaskViewTransitions.startAnimation(trampolineToken, trampoline,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // check that the next transition was dispatched
        assertThat(pendingTransition.mClaimed).isNotNull();
    }

    @Test
    public void bubbleTrampoline_notTvtManaged_shouldNotStartNextTransition() {
        // enqueue a normal transition
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);
        TaskViewTransitions.PendingTransition pendingTransition =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingTransition).isNotNull();
        assertThat(pendingTransition.mClaimed).isNull();

        // dispatch the bubble trampoline transition
        IBinder trampolineToken = new Binder();
        TransitionInfo trampoline = createBubbleTrampolineTransition();
        mTaskViewTransitions.startAnimation(trampolineToken, trampoline,
                new SurfaceControl.Transaction(),
                new SurfaceControl.Transaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // check that the next transition was not dispatched
        assertThat(pendingTransition.mClaimed).isNull();
    }

    @EnableFlags(Flags.FLAG_TASK_VIEW_CLEAR_PENDING)
    @Test
    public void unregisterTaskView_pendingTransitionsRemoved() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        mTaskViewTransitions.unregisterTaskView(mTaskViewTaskController);
        assertThat(mTaskViewTransitions.hasPending()).isFalse();
    }

    @EnableFlags(Flags.FLAG_TASK_VIEW_CLEAR_PENDING)
    @Test
    public void removeTaskView_pendingTransitionsRemoved() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);
        assertThat(mTaskViewTransitions.hasPending()).isTrue();

        TaskViewTransitions.PendingTransition pending = mTaskViewTransitions.findPending(
                mTaskViewTaskController, TRANSIT_NONE, true /* includeExternal */);
        assertThat(pending).isNotNull();

        mTaskViewTransitions.removeTaskView(mTaskViewTaskController,
                mTaskViewTaskController.getTaskToken());

        // Previous pending should be removed
        TaskViewTransitions.PendingTransition pending2 = mTaskViewTransitions.findPending(
                mTaskViewTaskController, TRANSIT_NONE, true /* includeExternal */);
        assertThat(pending2).isNull();

        // Should still have a pending transition for the close transition
        assertThat(mTaskViewTransitions.hasPending()).isTrue();
        TaskViewTransitions.PendingTransition pendingClose = mTaskViewTransitions.findPending(
                mTaskViewTaskController, TRANSIT_CLOSE, true /* includeExternal */);
        assertThat(pendingClose).isNotNull();
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void startTransition_flagEnabled_registersTimeoutHandler() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(
                        mTaskViewTaskController, TRANSIT_NONE, /* includeExternal= */ true);
        assertThat(pending).isNotNull();
        assertThat(pending.mOnTimeout).isNotNull();
        assertThat(mShellExecutor.hasCallback(pending.mOnTimeout)).isTrue();
    }

    @DisableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void startTransition_flagDisabled_doesNotRegisterTimeoutHandler() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(
                        mTaskViewTaskController, TRANSIT_NONE, /* includeExternal= */ true);
        assertThat(pending).isNotNull();
        assertThat(pending.mOnTimeout).isNull();
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void transitionTimesOut_shouldBeRemovedFromQueue() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(
                        mTaskViewTaskController, TRANSIT_NONE, /* includeExternal= */ true);
        assertThat(pending).isNotNull();
        assertThat(pending.mOnTimeout).isNotNull();
        assertThat(mShellExecutor.hasCallback(pending.mOnTimeout)).isTrue();

        // flush the executor to run the timeout handler
        mShellExecutor.flushAll();
        assertThat(mTaskViewTransitions.hasPending()).isFalse();
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void transitionTimesOut_shouldPlayNextTransition() {
        // enqueue an external transition and a visibility transition
        IBinder externalTransition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> externalTransition);
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);

        IBinder visibilityTransition = mock(IBinder.class);
        when(mTransitions.startTransition(eq(TRANSIT_TO_FRONT), any(), eq(mTaskViewTransitions)))
                .thenReturn(visibilityTransition);

        // verify the external transition started and has a timeout handler
        TaskViewTransitions.PendingTransition pendingExternal =
                mTaskViewTransitions.findPending(externalTransition);
        assertThat(pendingExternal).isNotNull();
        assertThat(pendingExternal.mOnTimeout).isNotNull();
        assertThat(pendingExternal.mClaimed).isNotNull();
        assertThat(mShellExecutor.hasCallback(pendingExternal.mOnTimeout)).isTrue();

        // verify the visibility transition is pending and not started
        TaskViewTransitions.PendingTransition pendingVisibility =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingVisibility).isNotNull();
        assertThat(pendingVisibility.mClaimed).isNull();

        // flush the executor to run the timeout handler for transition1
        mShellExecutor.flushAll();

        // verify that the visibility transition started after the previous transition timed out
        assertThat(pendingVisibility.mClaimed).isEqualTo(visibilityTransition);
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void transitionTimeoutHandler_shouldBeRegisteredWhenTransitionStarts() {
        // enqueue an external transition and a visibility transition
        IBinder externalTransition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> externalTransition);
        mTaskViewTransitions.setTaskViewVisible(mTaskViewTaskController, true);

        IBinder visibilityTransition = mock(IBinder.class);
        when(mTransitions.startTransition(eq(TRANSIT_TO_FRONT), any(), eq(mTaskViewTransitions)))
                .thenReturn(visibilityTransition);

        // verify the visibility transition is pending and has no timeout handler
        TaskViewTransitions.PendingTransition pendingVisibility =
                mTaskViewTransitions.findPending(mTaskViewTaskController, TRANSIT_TO_FRONT);
        assertThat(pendingVisibility).isNotNull();
        assertThat(pendingVisibility.mOnTimeout).isNull();

        // finish the external transition so that the visibility transition starts
        mTaskViewTransitions.onExternalDone(externalTransition);

        assertThat(pendingVisibility.mOnTimeout).isNotNull();
        assertThat(mShellExecutor.hasCallback(pendingVisibility.mOnTimeout)).isTrue();
    }

    @EnableFlags(Flags.FLAG_ENABLE_BUBBLES_TASK_VIEW_TRANSITIONS_CLEANUP)
    @Test
    public void transitionPlays_shouldClearTimeoutHandler() {
        IBinder transition = mock(IBinder.class);
        mTaskViewTransitions.enqueueExternal(mTaskViewTaskController, () -> transition);

        TaskViewTransitions.PendingTransition pending =
                mTaskViewTransitions.findPending(
                        mTaskViewTaskController, TRANSIT_NONE, /* includeExternal= */ true);
        assertThat(pending).isNotNull();
        Runnable timeoutHandler = pending.mOnTimeout;
        assertThat(timeoutHandler).isNotNull();
        assertThat(mShellExecutor.hasCallback(timeoutHandler)).isTrue();

        mTaskViewTransitions.onExternalDone(transition);
        assertThat(pending.mOnTimeout).isNull();
        assertThat(mShellExecutor.hasCallback(timeoutHandler)).isFalse();
    }

    private ActivityManager.RunningTaskInfo createMockTaskInfo(int taskId,
            WindowContainerToken token) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.token = token;
        taskInfo.taskId = taskId;
        taskInfo.taskDescription = mock(ActivityManager.TaskDescription.class);
        return taskInfo;
    }

    private TaskViewTaskController createMockTaskController(
            ActivityManager.RunningTaskInfo taskInfo) {
        TaskViewTaskController controller = mock(TaskViewTaskController.class);
        when(controller.getTaskInfo()).thenReturn(taskInfo);
        when(controller.getTaskToken()).thenReturn(taskInfo.token);
        return controller;
    }

    private SurfaceControl.Transaction createMockTransaction() {
        SurfaceControl.Transaction transaction = mock(SurfaceControl.Transaction.class);
        when(transaction.reparent(any(), any())).thenReturn(transaction);
        when(transaction.setPosition(any(), anyFloat(), anyFloat())).thenReturn(transaction);
        when(transaction.setWindowCrop(any(), anyInt(), anyInt())).thenReturn(transaction);
        return transaction;
    }

    private TransitionInfo createBubbleTrampolineTransition() {
        final SurfaceControl leash = new SurfaceControl.Builder().setName("testLeash").build();
        final ActivityManager.RunningTaskInfo openingBubbleTask = createFakeAppBubbleTaskInfo();
        final TransitionInfo.Change openingBubble =
                new TransitionInfo.Change(openingBubbleTask.token, leash);
        openingBubble.setTaskInfo(openingBubbleTask);
        openingBubble.setMode(TRANSIT_OPEN);

        final ActivityManager.RunningTaskInfo closingBubbleTask = createFakeAppBubbleTaskInfo();
        final TransitionInfo.Change closingBubble =
                new TransitionInfo.Change(closingBubbleTask.token, leash);
        closingBubble.setTaskInfo(closingBubbleTask);
        closingBubble.setMode(TRANSIT_CLOSE);

        TransitionInfo info = new TransitionInfo(TRANSIT_CLOSE, 0);
        info.addChange(openingBubble);
        info.addChange(closingBubble);

        when(mBubbleHelper.containsBubbleSwitch(info)).thenReturn(true);

        return info;
    }

    private ActivityManager.RunningTaskInfo createFakeAppBubbleTaskInfo() {
        ActivityManager.RunningTaskInfo appBubble = new ActivityManager.RunningTaskInfo();
        appBubble.token = new MockToken().token();
        return appBubble;
    }

    private static class FakeTaskViewRootTask implements TaskViewRootTask {

        public ActivityManager.RunningTaskInfo rootTaskInfo;

        @Nullable
        @Override
        public ActivityManager.RunningTaskInfo getRootTaskInfo() {
            return rootTaskInfo;
        }
    }
}
