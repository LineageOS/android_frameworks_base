/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.wm.shell.splitscreen;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_UNDEFINED;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.view.SurfaceControl;
import android.window.WindowContainerTransaction;

import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.launcher3.icons.IconProvider;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.bubbles.BubbleController;
import com.android.wm.shell.bubbles.BubbleHelper;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.windowdecor.WindowDecorViewModel;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Tests for {@link StageTaskListener}
 * Build/Install/Run:
 * atest WMShellUnitTests:StageTaskListenerTests
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public final class StageTaskListenerTests extends ShellTestCase {

    @Mock
    private ShellTaskOrganizer mTaskOrganizer;
    @Mock
    private StageTaskListener.StageListenerCallbacks mCallbacks;
    @Mock
    private SyncTransactionQueue mSyncQueue;
    @Mock
    private IconProvider mIconProvider;
    @Mock
    private WindowDecorViewModel mWindowDecorViewModel;
    @Mock
    private BubbleController mBubbleController;
    @Mock
    private BubbleHelper mBubbleHelper;
    @Spy
    private WindowContainerTransaction mWct;
    @Captor
    private ArgumentCaptor<SyncTransactionQueue.TransactionRunnable> mRunnableCaptor;
    private SurfaceControl mSurfaceControl;
    private ActivityManager.RunningTaskInfo mRootTask;
    private StageTaskListener mStageTaskListener;

    @Before
    @UiThreadTest
    public void setup() {
        MockitoAnnotations.initMocks(this);
        when(mBubbleController.getBubbleHelper()).thenReturn(mBubbleHelper);
        mStageTaskListener = new StageTaskListener(
                mContext,
                mTaskOrganizer,
                DEFAULT_DISPLAY,
                mCallbacks,
                mSyncQueue,
                mIconProvider,
                Optional.of(mWindowDecorViewModel),
                STAGE_TYPE_UNDEFINED,
                Optional.of(mBubbleController));
        mRootTask = new TestRunningTaskInfoBuilder().build();
        mRootTask.parentTaskId = INVALID_TASK_ID;
        mSurfaceControl = new SurfaceControl.Builder().setName("test").build();
        mStageTaskListener.onTaskAppeared(mRootTask, mSurfaceControl);
        when(mBubbleHelper.isAppBubbleTask(any())).thenReturn(false);
    }

    @Test
    public void testInitsDimLayer() {
        verify(mSyncQueue).runInSync(mRunnableCaptor.capture());
        final SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        mRunnableCaptor.getValue().runWithTransaction(t);
        t.apply();

        assertThat(mStageTaskListener.mDimLayer).isNotNull();
    }

    @Test
    public void testRootTaskAppeared() {
        assertThat(mStageTaskListener.mRootTaskInfo.taskId).isEqualTo(mRootTask.taskId);
        verify(mCallbacks).onRootTaskAppeared();
        verify(mCallbacks, never()).onStageVisibilityChanged(mStageTaskListener);
    }

    @Test
    public void testRootTaskVisible() {
        mStageTaskListener.onTaskVanished(mRootTask);
        mRootTask = new TestRunningTaskInfoBuilder().setVisible(true).build();
        mRootTask.parentTaskId = INVALID_TASK_ID;
        mSurfaceControl = new SurfaceControl.Builder().setName("test").build();
        mStageTaskListener.onTaskAppeared(mRootTask, mSurfaceControl);

        verify(mCallbacks).onStageVisibilityChanged(mStageTaskListener);

    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnknownTaskVanished() {
        final ActivityManager.RunningTaskInfo task = new TestRunningTaskInfoBuilder().build();
        mStageTaskListener.onTaskVanished(task);
    }

    @Test
    public void testTaskInfoChanged_notSupportsMultiWindow() {
        final ActivityManager.RunningTaskInfo childTask =
                new TestRunningTaskInfoBuilder().setParentTaskId(mRootTask.taskId).build();
        childTask.supportsMultiWindow = false;

        mStageTaskListener.onTaskInfoChanged(childTask);
        verify(mCallbacks).onNoLongerSupportMultiWindow(mStageTaskListener, childTask);
    }

    @Test
    public void testEvictAllChildren() {
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageTaskListener.evictAllChildren(wct);
        assertTrue(wct.isEmpty());

        final ActivityManager.RunningTaskInfo childTask =
                new TestRunningTaskInfoBuilder().setParentTaskId(mRootTask.taskId).build();
        mStageTaskListener.onTaskAppeared(childTask, mSurfaceControl);

        mStageTaskListener.evictAllChildren(wct);
        assertFalse(wct.isEmpty());
    }

    @Test
    public void testAddTask() {
        final ActivityManager.RunningTaskInfo task = new TestRunningTaskInfoBuilder().build();
        mStageTaskListener.addTask(task, mWct);

        verify(mWct).reparent(eq(task.token), eq(mRootTask.token), eq(true));
    }

    @Test
    public void testRemoveTask() {
        final ActivityManager.RunningTaskInfo task = new TestRunningTaskInfoBuilder().build();
        assertThat(mStageTaskListener.removeTask(task.taskId, null, mWct)).isFalse();

        mStageTaskListener.mChildrenTaskInfo.put(task.taskId, task);
        assertThat(mStageTaskListener.removeTask(task.taskId, null, mWct)).isTrue();
        verify(mWct).reparent(eq(task.token), isNull(), eq(false));
    }

    @Test
    public void testActiveDeactivate() {
        mStageTaskListener.activate(mWct, true /* reparent */);
        assertThat(mStageTaskListener.isActive()).isTrue();

        mStageTaskListener.deactivate(mWct);
        assertThat(mStageTaskListener.isActive()).isFalse();
    }

    @Test
    public void testGetAllVisibleChildTaskIds() {
        final ActivityManager.RunningTaskInfo taskVisible1 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .setVisible(true)
                        .setVisibleRequested(true)
                        .build();
        final ActivityManager.RunningTaskInfo taskInvisible2 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(2)
                        .setVisible(false)
                        .build();
        final ActivityManager.RunningTaskInfo taskVisible3 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(3)
                        .setVisible(true)
                        .setVisibleRequested(true)
                        .build();
        final ActivityManager.RunningTaskInfo taskVisible4 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(4)
                        .setVisible(true)
                        .setVisibleRequested(true)
                        .build();
        final ActivityManager.RunningTaskInfo taskInvisible5 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(5)
                        .setVisible(false)
                        .build();
        final List<Integer> visibleTaskIds = Arrays.asList(taskVisible1.taskId, taskVisible3.taskId,
                taskVisible4.taskId);

        mStageTaskListener.mChildrenTaskInfo.clear();
        assertThat(mStageTaskListener.mChildrenTaskInfo.size() == 0).isTrue();

        mStageTaskListener.mChildrenTaskInfo.put(taskVisible1.taskId, taskVisible1);
        mStageTaskListener.mChildrenTaskInfo.put(taskInvisible2.taskId, taskInvisible2);
        mStageTaskListener.mChildrenTaskInfo.put(taskVisible3.taskId, taskVisible3);
        mStageTaskListener.mChildrenTaskInfo.put(taskVisible4.taskId, taskVisible4);
        mStageTaskListener.mChildrenTaskInfo.put(taskInvisible5.taskId, taskInvisible5);

        final List<Integer> ids = mStageTaskListener.getAllVisibleChildTaskIds();
        assertThat(ids.size() == 3).isTrue();
        assertTrue("List should contain all visible taskIds",
                ids.containsAll(visibleTaskIds));
        assertFalse("List should not contain invisible taskId2",
                ids.contains(taskInvisible2.taskId));
        assertFalse("List should not contain invisible taskId5",
                ids.contains(taskInvisible5.taskId));

        // Clear the mChildrenTaskInfo.
        mStageTaskListener.mChildrenTaskInfo.clear();
        assertThat(mStageTaskListener.mChildrenTaskInfo.size() == 0).isTrue();
    }

    @Test
    public void testTaskVanished_notifyChildTaskNotPresent() {
        final ActivityManager.RunningTaskInfo task =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .setVisible(true)
                        .setVisibleRequested(true)
                        .build();
        mStageTaskListener.mChildrenTaskInfo.put(task.taskId, task);
        mStageTaskListener.onTaskVanished(task);

        assertThat(mStageTaskListener.containsTask(task.taskId)).isFalse();
        verify(mCallbacks).onChildTaskStatusChanged(mStageTaskListener, task.taskId,
                /* present= */ false, /* visible= */ true);
    }

    @Test
    public void testTaskVanished_bubbleTask_notifyChildTaskMovedToBubble() {
        final ActivityManager.RunningTaskInfo task =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .setVisible(true)
                        .setVisibleRequested(true)
                        .build();
        mStageTaskListener.mChildrenTaskInfo.put(task.taskId, task);

        when(mBubbleHelper.isAppBubbleTask(task)).thenReturn(true);

        mStageTaskListener.onTaskVanished(task);

        assertThat(mStageTaskListener.containsTask(task.taskId)).isFalse();
        verify(mCallbacks).onChildTaskMovedToBubble(mStageTaskListener, task.taskId);
    }

    @Test
    public void testGetTopChildTaskId() {
        assertThat(mStageTaskListener.getTopChildTaskId()).isEqualTo(INVALID_TASK_ID);

        final ActivityManager.RunningTaskInfo task1 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .build();
        task1.topActivityInfo = new android.content.pm.ActivityInfo();
        mStageTaskListener.mChildrenTaskInfo.put(task1.taskId, task1);
        assertThat(mStageTaskListener.getTopChildTaskId()).isEqualTo(task1.taskId);

        final ActivityManager.RunningTaskInfo task2 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(2)
                        .build();
        task2.topActivityInfo = new android.content.pm.ActivityInfo();
        mStageTaskListener.mChildrenTaskInfo.put(task2.taskId, task2);
        // SparseArray valueAt(size - 1) will return task2 since taskId 2 > taskId 1
        assertThat(mStageTaskListener.getTopChildTaskId()).isEqualTo(task2.taskId);
    }

    @Test
    public void testEvictionLifecycle() {
        final ActivityManager.RunningTaskInfo childTask =
                new TestRunningTaskInfoBuilder().setParentTaskId(mRootTask.taskId).build();
        mStageTaskListener.onTaskAppeared(childTask, mSurfaceControl);

        // Verify it is counted initially
        assertThat(mStageTaskListener.getChildCount()).isEqualTo(1);
        assertThat(mStageTaskListener.containsTask(childTask.taskId)).isTrue();

        // Reset mock callback history before the action under test
        clearInvocations(mCallbacks);

        // Evict it locally
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageTaskListener.evictChild(wct, childTask.taskId, "test-evict");

        // Verify it is immediately excluded from active checks
        assertThat(mStageTaskListener.getChildCount()).isEqualTo(0);
        assertThat(mStageTaskListener.containsTask(childTask.taskId)).isFalse();

        // Verify it is ignored in task info changes while evicted
        final ActivityManager.RunningTaskInfo childTaskUpdate =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(childTask.taskId)
                        .setParentTaskId(mRootTask.taskId)
                        .setVisible(true)
                        .build();
        mStageTaskListener.onTaskInfoChanged(childTaskUpdate);
        // Verify no child status callbacks are triggered from the ignored info change
        verify(mCallbacks, never()).onChildTaskStatusChanged(eq(mStageTaskListener),
                eq(childTask.taskId), eq(true), anyBoolean());
        verify(mCallbacks, never()).onChildTaskStatusChanged(eq(mStageTaskListener),
                eq(childTask.taskId), eq(false), anyBoolean());

        // Vanish callback officially arrives
        mStageTaskListener.onTaskVanished(childTask);

        // Verify it dispatches present=false (vanished) child status change
        verify(mCallbacks).onChildTaskStatusChanged(eq(mStageTaskListener),
                eq(childTask.taskId), eq(false), anyBoolean());

        // Verify state is clean and no errors thrown
        assertThat(mStageTaskListener.containsTask(childTask.taskId)).isFalse();
    }

    @Test
    public void testEviction_ignoreInChildLoops() {
        final ActivityManager.RunningTaskInfo childTask1 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .setParentTaskId(mRootTask.taskId)
                        .build();
        final ActivityManager.RunningTaskInfo childTask2 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(2)
                        .setParentTaskId(mRootTask.taskId)
                        .build();

        mStageTaskListener.onTaskAppeared(childTask1, mSurfaceControl);
        mStageTaskListener.onTaskAppeared(childTask2, mSurfaceControl);

        // Evict childTask1
        mStageTaskListener.evictChild(
                new WindowContainerTransaction(), childTask1.taskId, "test");

        // Verify only childTask2 is processed in doForAllChildTasks
        final java.util.ArrayList<Integer> iteratedIds = new java.util.ArrayList<>();
        mStageTaskListener.doForAllChildTasks(iteratedIds::add);
        assertThat(iteratedIds).containsExactly(childTask2.taskId);

        // Verify only childTask2 is processed in doForAllChildTaskInfos
        final java.util.ArrayList<Integer> iteratedTaskIds = new java.util.ArrayList<>();
        mStageTaskListener.doForAllChildTaskInfos(t -> iteratedTaskIds.add(t.taskId));
        assertThat(iteratedTaskIds).containsExactly(childTask2.taskId);
    }

    @Test
    public void testEviction_reappearingRemovesFromEvicted() {
        final ActivityManager.RunningTaskInfo childTask =
                new TestRunningTaskInfoBuilder().setParentTaskId(mRootTask.taskId).build();
        mStageTaskListener.onTaskAppeared(childTask, mSurfaceControl);

        // Evict
        mStageTaskListener.evictChild(
                new WindowContainerTransaction(), childTask.taskId, "test");
        assertThat(mStageTaskListener.getChildCount()).isEqualTo(0);

        // Appears again before vanished callback
        mStageTaskListener.onTaskAppeared(childTask, mSurfaceControl);

        // Verify it is active and counted again
        assertThat(mStageTaskListener.getChildCount()).isEqualTo(1);
        assertThat(mStageTaskListener.containsTask(childTask.taskId)).isTrue();
    }

    @Test
    public void testEviction_getTopChildTaskUidFallback() {
        final ActivityManager.RunningTaskInfo childTask1 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(1)
                        .setUid(101)
                        .setParentTaskId(mRootTask.taskId)
                        .build();
        final ActivityManager.RunningTaskInfo childTask2 =
                new TestRunningTaskInfoBuilder()
                        .setTaskId(2)
                        .setUid(102)
                        .setParentTaskId(mRootTask.taskId)
                        .build();

        mStageTaskListener.onTaskAppeared(childTask1, mSurfaceControl);
        mStageTaskListener.onTaskAppeared(childTask2, mSurfaceControl);

        // Evict childTask2 (the last task in SparseArray since taskId 2 > 1)
        mStageTaskListener.evictChild(
                new WindowContainerTransaction(), childTask2.taskId, "test");

        // Top child UID fallback should default to the last non-evicted task (childTask1)
        assertThat(mStageTaskListener.getTopChildTaskUid()).isEqualTo(101);
    }

    @Test
    public void testEviction_deactivateAddsToEvicted() {
        final ActivityManager.RunningTaskInfo childTask =
                new TestRunningTaskInfoBuilder().setParentTaskId(mRootTask.taskId).build();
        mStageTaskListener.onTaskAppeared(childTask, mSurfaceControl);
        mStageTaskListener.activate(mWct, false /* reparent */);

        // Deactivate
        mStageTaskListener.deactivate(mWct);

        // Verify all child tasks are marked as evicted (childCount is immediately 0)
        assertThat(mStageTaskListener.getChildCount()).isEqualTo(0);
    }
}
