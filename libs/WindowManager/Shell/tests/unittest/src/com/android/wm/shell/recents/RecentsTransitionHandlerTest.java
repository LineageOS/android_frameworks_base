/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.wm.shell.recents;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_RECENTS;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_SLEEP;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;
import static android.window.TransitionInfo.FLAG_CHANGED_INTERACTIVE;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;
import static android.window.WindowContainerTransaction.Change.CHANGE_FORCE_NO_PIP;

import static com.android.wm.shell.Flags.FLAG_ADD_ONE_OFF_HANDLER_LEASHES;
import static com.android.wm.shell.Flags.FLAG_ENABLE_PIP2;
import static com.android.wm.shell.recents.RecentsTransitionStateListener.TRANSITION_STATE_ANIMATING;
import static com.android.wm.shell.recents.RecentsTransitionStateListener.TRANSITION_STATE_NOT_RUNNING;
import static com.android.wm.shell.recents.RecentsTransitionStateListener.TRANSITION_STATE_REQUESTED;
import static com.android.wm.shell.transition.Transitions.TRANSIT_END_RECENTS_TRANSITION;
import static com.android.wm.shell.transition.Transitions.TRANSIT_REMOVE_PIP;
import static com.android.wm.shell.transition.Transitions.TRANSIT_START_RECENTS_TRANSITION;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.IApplicationThread;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.RemoteAnimationTarget;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.IResultReceiver;
import com.android.internal.policy.DesktopModeCompatPolicy;
import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.window.flags.Flags;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.bubbles.BubbleHelper;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.TaskStackListenerImpl;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.data.DesktopRepository;
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer;
import com.android.wm.shell.recents.RecentsTransitionHandler.RecentsMixedHandler;
import com.android.wm.shell.shared.R;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.TransitionLeashManager;
import com.android.wm.shell.transition.Transitions;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Tests for {@link RecentTasksController}
 *
 * Usage: atest WMShellUnitTests:RecentsTransitionHandlerTest
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RecentsTransitionHandlerTest extends ShellTestCase {

    private static final int FREEFORM_TASK_CORNER_RADIUS = 32;
    private static final int FREEFORM_TASK_CORNER_RADIUS_ON_CD = 24;
    private static final int CONNECTED_DISPLAY_ID = 1;

    @Mock
    private Context mContext;
    @Mock
    private Resources mResources;
    @Mock
    private TaskStackListenerImpl mTaskStackListener;
    @Mock
    private ShellCommandHandler mShellCommandHandler;
    @Mock
    private RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    @Mock
    private DesktopUserRepositories mDesktopUserRepositories;
    @Mock
    private ActivityTaskManager mActivityTaskManager;
    @Mock
    private DisplayInsetsController mDisplayInsetsController;
    @Mock
    private TaskStackTransitionObserver mTaskStackTransitionObserver;
    @Mock
    private Transitions mTransitions;
    @Mock
    private TransitionLeashManager mTransitionLeashManager;
    @Mock
    private UserManager mUserManager;
    @Mock
    private DesksOrganizer mDesksOrganizer;

    @Mock private DesktopRepository mDesktopRepository;
    @Mock private DisplayController mDisplayController;
    @Mock private Context mConnectedDisplayContext;
    @Mock private Resources mConnectedDisplayResources;
    @Mock private BubbleHelper mBubbleHelper;
    @Mock private DesktopModeCompatPolicy mDesktopModeCompatPolicy;
    @Mock
    private FocusTransitionObserver mFocusTransitionObserver;
    @Mock
    private LayerPropertyTargetHelperFactory mLayerPropertyTargetHelperFactory;
    @Mock
    private LayerPropertyTargetHelper mLayerPropertyTargetHelper;
    @Mock
    private DesktopState mDesktopState;
    private ShellTaskOrganizer mShellTaskOrganizer;
    private RecentTasksController mRecentTasksController;
    private RecentTasksController mRecentTasksControllerReal;
    private RecentsTransitionHandler mRecentsTransitionHandler;
    private ShellInit mShellInit;
    private ShellController mShellController;
    private TestShellExecutor mMainExecutor;
    private AutoCloseable mMocksInit = null;

    @Before
    public void setUp() {
        var desktopState = new FakeDesktopState();
        desktopState.setCanEnterDesktopMode(true);

        mMocksInit = MockitoAnnotations.openMocks(this);

        when(mDesktopState.shouldShowHomeBehindDesktop(anyInt())).thenReturn(false);

        mMainExecutor = new TestShellExecutor();
        when(mContext.getPackageManager()).thenReturn(mock(PackageManager.class));
        when(mContext.getSystemService(KeyguardManager.class))
                .thenReturn(mock(KeyguardManager.class));
        when(mContext.getResources()).thenReturn(mResources);
        when(mResources.getDimensionPixelSize(
                R.dimen.desktop_windowing_freeform_rounded_corner_radius)
        ).thenReturn(FREEFORM_TASK_CORNER_RADIUS);
        when(mDisplayController.getDisplayContext(CONNECTED_DISPLAY_ID)).thenReturn(
                mConnectedDisplayContext);
        when(mConnectedDisplayContext.getResources()).thenReturn(mConnectedDisplayResources);
        when(mConnectedDisplayResources.getDimensionPixelSize(
                R.dimen.desktop_windowing_freeform_rounded_corner_radius)
        ).thenReturn(FREEFORM_TASK_CORNER_RADIUS_ON_CD);
        when(mBubbleHelper.isAppBubbleTask(any())).thenReturn(false);
        when(mTransitions.getLeashManager()).thenReturn(mTransitionLeashManager);
        mShellInit = spy(new ShellInit(mMainExecutor));
        mShellController = spy(new ShellController(mContext, mShellInit, mShellCommandHandler,
                mDisplayInsetsController, mUserManager, mMainExecutor));
        final int userId = mShellController.getCurrentUserId();
        when(mDesktopUserRepositories.getCurrent()).thenReturn(mDesktopRepository);
        when(mDesktopUserRepositories.getProfile(userId)).thenReturn(mDesktopRepository);
        when(mDesktopRepository.getUserId()).thenReturn(userId);
        when(mLayerPropertyTargetHelperFactory.createHelper(notNull()))
                .thenReturn(mLayerPropertyTargetHelper);
        mRecentTasksControllerReal = new RecentTasksController(mContext, mShellInit,
                mShellController, mShellCommandHandler, mTaskStackListener, mActivityTaskManager,
                Optional.of(mDesktopUserRepositories), mTaskStackTransitionObserver,
                mMainExecutor, desktopState, mDesktopModeCompatPolicy,
                mFocusTransitionObserver, mLayerPropertyTargetHelperFactory);
        mRecentTasksController = spy(mRecentTasksControllerReal);
        mShellTaskOrganizer = new ShellTaskOrganizer(mShellInit, mShellCommandHandler,
                mRootTaskDisplayAreaOrganizer, null /* sizeCompatUI */, Optional.empty(),
                Optional.of(mRecentTasksController), mMainExecutor);

        doReturn(mMainExecutor).when(mTransitions).getMainExecutor();
        mRecentsTransitionHandler = new RecentsTransitionHandler(mShellInit, mShellTaskOrganizer,
                mTransitions, mRecentTasksController,
                mDisplayController, mDesksOrganizer, mBubbleHelper, mDesktopState);
        // By default use a mock finish transaction since we are sending transitions that don't have
        // real surface controls
        mRecentsTransitionHandler.setFinishTransactionSupplier(
                () -> mock(SurfaceControl.Transaction.class));

        mShellInit.init();
    }

    @After
    public void tearDown() throws Exception {
        if (mMocksInit != null) {
            mMocksInit.close();
            mMocksInit = null;
        }
    }

    @Test
    public void testStartRecentsTransitionTwiceCancelsFirst() throws Exception {
        final IRecentsAnimationRunner runner1 = mock(IRecentsAnimationRunner.class);
        final IRecentsAnimationRunner runner2 = mock(IRecentsAnimationRunner.class);

        final IBinder transition1 = startRecentsTransition(/* synthetic= */ true, runner1);
        verify(runner1).onAnimationStart(any(), any(), any(), any(), any(), any());

        // Start a new recents transition and verify the original runner is canceled and we don't
        // start the new transition either
        final IBinder transition2 = startRecentsTransition(/* synthetic= */ true, runner2);
        assertNull(transition2);
        verify(runner1).onAnimationCanceled(any(), any());
        verify(runner2, never()).onAnimationStart(any(), any(), any(), any(), any(), any());

        assertNull(mRecentsTransitionHandler.findController(transition1));
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_RECORD_SNAPSHOT_UNDER_TRANSLUCENT)
    public void testStartAnimation_capturesSnapshotUnderTranslucentPausingTask() {
        mRecentsTransitionHandler = spy(mRecentsTransitionHandler);
        doNothing().when(mRecentsTransitionHandler).takeTaskSnapshot(anyInt());
        final int underTranslucentTaskId = 11;

        final IBinder transition = startRecentsTransition(/* synthetic= */ false);

        final TransitionInfo.Change homeChange = createTaskChange(
                ACTIVITY_TYPE_HOME, TRANSIT_TO_FRONT, 1 /* taskId */, 0 /* flags */);
        final TransitionInfo.Change translucentChange = createTaskChange(
                ACTIVITY_TYPE_STANDARD, TRANSIT_TO_BACK, 10 /* taskId */, FLAG_TRANSLUCENT);
        final TransitionInfo.Change underlyingChange = createTaskChange(ACTIVITY_TYPE_STANDARD,
                TRANSIT_TO_BACK, underTranslucentTaskId /* taskId */, 0 /* flags */);

        final TransitionInfo info = new TransitionInfoBuilder(TRANSIT_START_RECENTS_TRANSITION)
                .addChange(homeChange)
                .addChange(translucentChange)
                .addChange(underlyingChange)
                .build();

        mRecentsTransitionHandler.startAnimation(
                transition, info, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        // Verify snapshot is captured for underlyingTask (taskId 11) and not translucentTask (10)
        verify(mRecentsTransitionHandler).takeTaskSnapshot(eq(underTranslucentTaskId));
    }

    private TransitionInfo.Change createTaskChange(int activityType, int mode, int taskId,
            int flags) {
        final ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder()
                .setActivityType(activityType)
                .setTopActivityType(activityType)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
                .build();
        taskInfo.taskId = taskId;
        final TransitionInfo.Change change = new TransitionInfo.Change(
                taskInfo.token, new SurfaceControl());
        change.setMode(mode);
        change.setFlags(flags);
        change.setTaskInfo(taskInfo);
        return change;
    }

    @Test
    public void testStartSyntheticRecentsTransition_callsOnAnimationStartAndFinishCallback() throws Exception {
        final IRecentsAnimationRunner runner = mock(IRecentsAnimationRunner.class);
        final IResultReceiver finishCallback = mock(IResultReceiver.class);

        final IBinder transition = startRecentsTransition(/* synthetic= */ true, runner);
        verify(runner).onAnimationStart(any(), any(), any(), any(), any(), any());

        // Finish and verify no transition remains and that the provided finish callback is called
        mRecentsTransitionHandler.findController(transition).finish(true /* toHome */,
                false /* sendUserLeaveHint */, finishCallback);
        mMainExecutor.flushAll();
        verify(finishCallback).send(anyInt(), any());
        assertNull(mRecentsTransitionHandler.findController(transition));
    }

    @Test
    public void testStartSyntheticRecentsTransition_callsOnAnimationCancel() throws Exception {
        final IRecentsAnimationRunner runner = mock(IRecentsAnimationRunner.class);

        final IBinder transition = startRecentsTransition(/* synthetic= */ true, runner);
        verify(runner).onAnimationStart(any(), any(), any(), any(), any(), any());

        mRecentsTransitionHandler.findController(transition).cancel("test");
        mMainExecutor.flushAll();
        verify(runner).onAnimationCanceled(any(), any());
        assertNull(mRecentsTransitionHandler.findController(transition));
    }

    @Test
    public void testStartTransition_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        startRecentsTransition(/* synthetic= */ false);
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_REQUESTED);
    }

    @Test
    public void testStartAnimation_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_ANIMATING);
    }

    @Test
    public void testStartAnimation_hidesHomeTask() {
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        RecentsTransitionHandler.RecentsController controller =
                mRecentsTransitionHandler.findController(transition);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        SurfaceControl homeLeash = new SurfaceControl();

        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(homeLeash), startT, new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        verify(startT).setAlpha(controller.getLeashMapForTesting().get(homeLeash), 0);
    }

    @Test
    public void testStartAnimation_doesNotHideHomeTask_whenHomeBehindDesk() {
        when(mDesktopState.shouldShowHomeBehindDesktop(anyInt())).thenReturn(true);

        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        RecentsTransitionHandler.RecentsController controller =
                mRecentsTransitionHandler.findController(transition);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        SurfaceControl homeLeash = new SurfaceControl();

        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(homeLeash), startT, new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        verify(startT, never()).setAlpha(controller.getLeashMapForTesting().get(homeLeash), 0);
    }

    @Test
    public void testFinishTransition_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(true /* toHome */,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_NOT_RUNNING);
    }

    @Test
    public void testCancelTransition_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        mRecentsTransitionHandler.findController(transition).cancel("test");
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_NOT_RUNNING);
    }

    @Test
    public void testStartAnimation_synthetic_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        startRecentsTransition(/* synthetic= */ true);
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_ANIMATING);
    }

    @Test
    public void testFinishTransition_synthetic_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        final IBinder transition = startRecentsTransition(/* synthetic= */ true);
        mRecentsTransitionHandler.findController(transition).finish(true /* toHome */,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_NOT_RUNNING);
    }

    @Test
    public void testCancelTransition_synthetic_updatesStateListeners() {
        final TestTransitionStateListener listener = new TestTransitionStateListener();
        mRecentsTransitionHandler.addTransitionStateListener(listener);

        final IBinder transition = startRecentsTransition(/* synthetic= */ true);
        mRecentsTransitionHandler.findController(transition).cancel("test");
        mMainExecutor.flushAll();

        assertThat(listener.getState()).isEqualTo(TRANSITION_STATE_NOT_RUNNING);
    }

    @Test
    public void testMerge_openingTasks_callsOnTasksAppeared() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, new TestRunningTaskInfoBuilder().build())
                .build();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                startT,
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        InOrder inOrder = inOrder(startT, animationRunner);
        inOrder.verify(startT).apply();
        inOrder.verify(animationRunner).onTasksAppeared(
                /* appearedTargets= */ any(), eq(mergeTransitionInfo));
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_openingTasks_createsOneOffLeashes() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, new TestRunningTaskInfoBuilder().build())
                .build();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final SurfaceControl.Transaction startT = new StubTransaction();
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                startT,
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        final ArgumentCaptor<Set<TransitionInfo.Change>> excludedCaptor =
                ArgumentCaptor.forClass(Set.class);
        verify(mTransitionLeashManager).setUpLeashes(
                eq(transition), eq(mergeTransitionInfo), eq(startT), excludedCaptor.capture());
        assertThat(excludedCaptor.getValue()).isEmpty();
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_consumeBookendTransition() throws Exception {
        // Start and finish the transition
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        // Merge the bookend transition
        TransitionInfo mergeTransitionInfo =
                new TransitionInfoBuilder(TRANSIT_END_RECENTS_TRANSITION)
                        .addChange(TRANSIT_OPEN, new TestRunningTaskInfoBuilder().build())
                        .build();
        SurfaceControl.Transaction startT = new StubTransaction();
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        Transitions.TransitionFinishCallback finishCallback
                = mock(Transitions.TransitionFinishCallback.class);

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo, startT, finishT, finishCallback);
        mMainExecutor.flushAll();

        verify(mTransitionLeashManager, never())
                .setUpLeashes(any(), eq(mergeTransitionInfo), any(), any());
        verify(mTransitionLeashManager, never())
                .detachLeashes(any(), eq(mergeTransitionInfo), any());
        // Verify that we've merged
        verify(finishCallback).onTransitionFinished(any());
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_endRecentsTransition_mergesStartTransactionIntoFinishTransaction()
            throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        final SurfaceControl.Transaction initialStartT = new StubTransaction();
        final SurfaceControl.Transaction initialFinishT = mock(SurfaceControl.Transaction.class);
        final Transitions.TransitionFinishCallback initialFinishCB =
                mock(Transitions.TransitionFinishCallback.class);

        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), initialStartT, initialFinishT, initialFinishCB);
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        // Merge the end recents transition
        final TransitionInfo mergeTransitionInfo =
                new TransitionInfoBuilder(TRANSIT_END_RECENTS_TRANSITION)
                        .addChange(TRANSIT_OPEN, new TestRunningTaskInfoBuilder().build())
                        .build();
        final SurfaceControl.Transaction mergeStartT = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction mergeFinishT = mock(SurfaceControl.Transaction.class);
        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo, mergeStartT, mergeFinishT, mergeFinishCallback);
        mMainExecutor.flushAll();

        // Verify startT is not applied directly, but merged into initial finishT
        verify(mergeStartT, never()).apply();
        verify(initialFinishT).merge(mergeStartT);
        verify(mergeFinishCallback).onTransitionFinished(any());
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_pendingBookendTransition_mergesTransition() throws Exception {
        // Start and finish the transition
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        // Merge a new transition while we have a pending finish
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, new TestRunningTaskInfoBuilder().build())
                .build();
        SurfaceControl.Transaction startT = new StubTransaction();
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        Transitions.TransitionFinishCallback finishCallback
                = mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo, startT, finishT, finishCallback);
        mMainExecutor.flushAll();

        verify(mTransitionLeashManager, never())
                .setUpLeashes(any(), eq(mergeTransitionInfo), any(), any());
        verify(mTransitionLeashManager, never())
                .detachLeashes(any(), eq(mergeTransitionInfo), any());
        // Verify that we've cleaned up the original transition
        assertNull(mRecentsTransitionHandler.findController(transition));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testStartAnimation_populatesCornerRadiusOnTargets() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        final TransitionInfo info = createTransitionInfo();
        final ActivityManager.RunningTaskInfo homeTaskInfo = info.getChanges().get(0).getTaskInfo();
        final ActivityManager.RunningTaskInfo appTaskInfo = info.getChanges().get(1).getTaskInfo();

        final float homeCornerRadius = 0f;
        final float appCornerRadius = 10f;
        // Stub the corner radius for both tasks
        when(mLayerPropertyTargetHelper.getCornerRadius(homeTaskInfo.taskId))
                .thenReturn(homeCornerRadius);
        when(mLayerPropertyTargetHelper.getCornerRadius(appTaskInfo.taskId))
                .thenReturn(appCornerRadius);

        mRecentsTransitionHandler.startAnimation(
                transition, info, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        // Verify that the corner radius was populated on the targets
        final ArgumentCaptor<RemoteAnimationTarget[]> appsCaptor =
                ArgumentCaptor.forClass(RemoteAnimationTarget[].class);
        final ArgumentCaptor<RemoteAnimationTarget[]> wallpapersCaptor =
                ArgumentCaptor.forClass(RemoteAnimationTarget[].class);
        verify(animationRunner).onAnimationStart(any(), appsCaptor.capture(),
                wallpapersCaptor.capture(), any(), any(), any());

        boolean foundHome = false;
        boolean foundApp = false;
        for (RemoteAnimationTarget target : appsCaptor.getValue()) {
            if (target.taskId == homeTaskInfo.taskId) {
                assertThat(target.cornerRadius).isEqualTo(homeCornerRadius);
                foundHome = true;
            } else if (target.taskId == appTaskInfo.taskId) {
                assertThat(target.cornerRadius).isEqualTo(appCornerRadius);
                foundApp = true;
            }
        }
        assertTrue(foundHome);
        assertTrue(foundApp);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testMerge_populatesCornerRadiusOnTargets() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        // Merge a new transition with a leaf task
        ActivityManager.RunningTaskInfo leafTaskInfo = new TestRunningTaskInfoBuilder().build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, leafTaskInfo)
                .build();

        // Stub the corner radius for the merged task
        final float cornerRadius = 30f;
        when(mLayerPropertyTargetHelper.getCornerRadius(leafTaskInfo.taskId))
                .thenReturn(cornerRadius);

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo, new StubTransaction(), mock(SurfaceControl.Transaction.class),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        // Verify that the corner radius was populated on the appeared targets
        final ArgumentCaptor<RemoteAnimationTarget[]> appearedCaptor =
                ArgumentCaptor.forClass(RemoteAnimationTarget[].class);
        verify(animationRunner).onTasksAppeared(appearedCaptor.capture(), any());

        boolean foundLeaf = false;
        for (RemoteAnimationTarget target : appearedCaptor.getValue()) {
            if (target.taskId == leafTaskInfo.taskId) {
                assertThat(target.cornerRadius).isEqualTo(cornerRadius);
                foundLeaf = true;
            }
        }
        assertTrue(foundLeaf);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testMergeAndFinish_openingFreeformTasks_setsCornerRadius() {
        ActivityManager.RunningTaskInfo freeformTask =
                new TestRunningTaskInfoBuilder().setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, freeformTask)
                .build();
        SurfaceControl leash = mergeTransitionInfo.getChanges().get(0).getLeash();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                new StubTransaction(),
                finishT,
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        verify(finishT).setCornerRadius(leash, FREEFORM_TASK_CORNER_RADIUS);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testFinish_returningToFreeformTasks_setsCornerRadius() {
        ActivityManager.RunningTaskInfo freeformTask =
                new TestRunningTaskInfoBuilder().setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        TransitionInfo transitionInfo = new TransitionInfoBuilder(TRANSIT_CLOSE)
                .addChange(TRANSIT_CLOSE, freeformTask)
                .build();
        SurfaceControl leash = transitionInfo.getChanges().get(0).getLeash();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, transitionInfo, new StubTransaction(),
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();


        verify(finishT).setCornerRadius(leash, FREEFORM_TASK_CORNER_RADIUS);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testFinish_returningToFreeformTasks_setsCornerRadiusOnConnectedDisplay() {
        ActivityManager.RunningTaskInfo freeformTask =
                new TestRunningTaskInfoBuilder().setWindowingMode(
                        WINDOWING_MODE_FREEFORM).setDisplayId(CONNECTED_DISPLAY_ID).build();
        TransitionInfo transitionInfo = new TransitionInfoBuilder(TRANSIT_CLOSE)
                .addChange(TRANSIT_CLOSE, freeformTask)
                .build();
        SurfaceControl leash = transitionInfo.getChanges().get(0).getLeash();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, transitionInfo, new StubTransaction(),
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();


        verify(finishT).setCornerRadius(leash, FREEFORM_TASK_CORNER_RADIUS_ON_CD);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testFinish_returningToFreeformTasks_setsCornerRadiusToFinish() {
        ActivityManager.RunningTaskInfo freeformTask =
                new TestRunningTaskInfoBuilder().setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        TransitionInfo transitionInfo = new TransitionInfoBuilder(TRANSIT_CLOSE)
                .addChange(TRANSIT_CLOSE, freeformTask)
                .build();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, transitionInfo, new StubTransaction(),
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        verify(mLayerPropertyTargetHelper)
                .setCornerRadiusToFinishTransaction(freeformTask.taskId, finishT);
    }

    @Test
    public void testMerge_consumeNonInterestingChangingTasks() throws Exception {
        // Start recents
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Merge a non-interesting change to a task
        final ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder()
                .setTaskId(123)
                .build();
        final TransitionInfo.Change appChange = new TransitionInfo.Change(taskInfo.token,
                new SurfaceControl());
        appChange.setMode(TRANSIT_CHANGE);
        appChange.setFlags(FLAG_CHANGED_INTERACTIVE);
        appChange.setTaskInfo(taskInfo);
        final TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(appChange)
                .build();
        final SurfaceControl.Transaction startT = new StubTransaction();
        final Transitions.TransitionFinishCallback finishCallback
                = mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                startT,
                new StubTransaction(),
                finishCallback);
        mMainExecutor.flushAll();

        // Verify that we've merged
        verify(finishCallback).onTransitionFinished(any());
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_cancelToHome_onDisplayChange() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        final ActivityManager.RunningTaskInfo appTask = new TestRunningTaskInfoBuilder()
                .setTopActivityType(ACTIVITY_TYPE_STANDARD).build();
        final TransitionInfo.Change appChange = new TransitionInfo.Change(
                appTask.token, new SurfaceControl());
        appChange.setMode(TRANSIT_TO_BACK);
        appChange.setTaskInfo(appTask);
        final TransitionInfo startTransitionInfo = new TransitionInfoBuilder(
                TRANSIT_START_RECENTS_TRANSITION).addChange(appChange).build();
        mRecentsTransitionHandler.startAnimation(transition, startTransitionInfo,
                new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final TransitionInfo.Change displayChange = new TransitionInfo.Change(
                /* container= */ null, new SurfaceControl());
        displayChange.setMode(TRANSIT_CHANGE);
        displayChange.setFlags(TransitionInfo.FLAG_IS_DISPLAY);
        final TransitionInfo.Change newAppChange = new TransitionInfo.Change(
                appTask.token, appChange.getLeash());
        newAppChange.setMode(TRANSIT_CHANGE);
        newAppChange.setTaskInfo(appTask);
        final TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(displayChange).addChange(newAppChange).build();
        SurfaceControl.Transaction startT = new StubTransaction();
        mRecentsTransitionHandler.findController(transition).merge(mergeTransitionInfo,
                startT, new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        verify(mTransitionLeashManager).detachLeashes(transition, mergeTransitionInfo, startT);
        verify(animationRunner).onAnimationCanceled(any(), any());
        // The CHANGE should be updated to TO_BACK because pausing tasks will be occluded by home.
        assertThat(newAppChange.getMode()).isEqualTo(TRANSIT_TO_BACK);
        assertThat(mRecentsTransitionHandler.findController(transition)).isNull();
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_cancelToHome_onTransitSleep() throws Exception {
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_SLEEP)
                .build();
        startTransitionAndMergeThenVerifyCanceled(mergeTransitionInfo, false /* useLeashes */);
    }

    @Test
    @EnableFlags({FLAG_ADD_ONE_OFF_HANDLER_LEASHES, FLAG_ENABLE_PIP2})
    public void testMerge_cancelToHome_onTransitRemovePip() throws Exception {
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_REMOVE_PIP)
                .build();
        startTransitionAndMergeThenVerifyCanceled(mergeTransitionInfo, false /* useLeashes */);
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_cancelBubbleToBack() throws Exception {
        ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder().setTaskId(
                123).build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_TO_BACK)
                .addChange(TRANSIT_TO_BACK, taskInfo)
                .build();
        when(mBubbleHelper.isBubbleTask(taskInfo)).thenReturn(true);
        startTransitionAndMergeThenVerifyCanceled(mergeTransitionInfo, true /* useLeashes */);
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_cancelToHome_onUnmergedTransition() throws Exception {
        ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder().setTaskId(
                123).build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_CHANGE)
                .addChange(TRANSIT_CHANGE, taskInfo)
                .build();
        startTransitionAndMergeThenVerifyCanceled(mergeTransitionInfo, true /* useLeashes */);
    }

    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    @Test
    public void testMerge_cancelOnRecentsVisible() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        final TransitionInfo info = createTransitionInfo();
        final ActivityManager.RunningTaskInfo homeTask = info.getChanges().getFirst().getTaskInfo();
        assertThat(homeTask.getActivityType()).isEqualTo(ACTIVITY_TYPE_HOME);

        // Start a recents transition
        mRecentsTransitionHandler.startAnimation(
                transition, info, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Merge a transition that results in the home opening again
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, new ComponentName("test_pkg", "test_activity_1"))
                .addChange(TRANSIT_CLOSE, new ComponentName("test_pkg", "test_activity_2"))
                .addChange(TRANSIT_OPEN, homeTask)
                .build();

        SurfaceControl.Transaction startT = new StubTransaction();
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                startT,
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        verify(mTransitionLeashManager).detachLeashes(transition, mergeTransitionInfo, startT);
        // Verify that the runner was notified and that the cancel immediately took effect (and the
        // transition is finished)
        verify(animationRunner).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNull();
    }

    @Test
    public void testMergeAndFinish_openingTaskInDesk_setsPositionOfChild() {
        ActivityManager.RunningTaskInfo deskRootTask =
                new TestRunningTaskInfoBuilder()
                        .setWindowingMode(WINDOWING_MODE_FREEFORM)
                        .build();
        ActivityManager.RunningTaskInfo deskChildTask =
                new TestRunningTaskInfoBuilder()
                        .setWindowingMode(WINDOWING_MODE_FREEFORM)
                        .setParentTaskId(deskRootTask.taskId)
                        .build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, deskChildTask)
                .addChange(TRANSIT_OPEN, deskRootTask)
                .build();
        SurfaceControl deskChildLeash = mergeTransitionInfo.getChanges().get(0).getLeash();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                startT,
                finishT,
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        verify(startT).setPosition(deskChildLeash, /* x= */ 0, /* y= */0);
    }

    @Test
    public void testMergeAndFinish_openingTaskInDeskWithSiblings_reordersAllToTop() {
        ActivityManager.RunningTaskInfo deskRootTask =
                new TestRunningTaskInfoBuilder()
                        .setWindowingMode(WINDOWING_MODE_FREEFORM)
                        .build();
        ActivityManager.RunningTaskInfo deskChildTask1 =
                new TestRunningTaskInfoBuilder()
                        .setWindowingMode(WINDOWING_MODE_FREEFORM)
                        .setParentTaskId(deskRootTask.taskId)
                        .build();
        ActivityManager.RunningTaskInfo deskChildTask2 =
                new TestRunningTaskInfoBuilder()
                        .setWindowingMode(WINDOWING_MODE_FREEFORM)
                        .setParentTaskId(deskRootTask.taskId)
                        .build();
        TransitionInfo startTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_TO_BACK, deskChildTask1)
                .addChange(TRANSIT_TO_BACK, deskChildTask2)
                .addChange(TRANSIT_TO_BACK, deskRootTask)
                .build();
        TransitionInfo mergeTransitionInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, deskChildTask2)
                .addChange(TRANSIT_OPEN, deskRootTask)
                .build();
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);
        mRecentsTransitionHandler.startAnimation(
                transition, startTransitionInfo, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransitionInfo,
                new StubTransaction(),
                finishT,
                mock(Transitions.TransitionFinishCallback.class));
        mRecentsTransitionHandler.findController(transition).finish(/* toHome= */ false,
                false /* sendUserLeaveHint */, mock(IResultReceiver.class));
        mMainExecutor.flushAll();

        final ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mTransitions)
                .startTransition(eq(TRANSIT_END_RECENTS_TRANSITION), wctCaptor.capture(), any());
        final WindowContainerTransaction wct = wctCaptor.getValue();
        assertNotNull(wct);
        // Task 2 was opened, so it should be on top.
        assertReorderInOrder(wct, new ArrayList<>(Arrays.asList(deskChildTask1, deskChildTask2)));
        // Both should be shown.
        SurfaceControl deskChild1Leash = startTransitionInfo.getChanges().get(0).getLeash();
        SurfaceControl deskChild2Leash = startTransitionInfo.getChanges().get(1).getLeash();
        verify(finishT).show(deskChild1Leash);
        verify(finishT).show(deskChild2Leash);
    }

    @Test
    public void testMerge_openingNewTaskInPausedDesk_usesIdLogicCorrectly() {
        final int deskId = 100;
        final int taskId = 200;
        ActivityManager.RunningTaskInfo deskRootTask =
                new TestRunningTaskInfoBuilder().setTaskId(deskId).build();

        ActivityManager.RunningTaskInfo deskChildTask =
                new TestRunningTaskInfoBuilder().setTaskId(taskId).setParentTaskId(deskId).build();

        when(mDesksOrganizer.isDeskChange(any())).thenReturn(true);
        when(mDesksOrganizer.getDeskAtEnd(any())).thenReturn(deskId);

        TransitionInfo startInfo = new TransitionInfoBuilder(TRANSIT_START_RECENTS_TRANSITION)
                .addChange(TRANSIT_TO_BACK, deskChildTask)
                .addChange(TRANSIT_TO_BACK, deskRootTask)
                .build();
        IBinder transition = startRecentsTransition(/* synthetic= */ false);

        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.setFinishTransactionSupplier(() -> finishT);

        mRecentsTransitionHandler.startAnimation(
                transition, startInfo, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        TransitionInfo mergeInfo = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN, deskRootTask)
                .addChange(TRANSIT_OPEN, deskChildTask)
                .build();

        mRecentsTransitionHandler.findController(transition).merge(
                mergeInfo,
                new StubTransaction(),
                finishT,
                mock(Transitions.TransitionFinishCallback.class));

        mRecentsTransitionHandler.findController(transition).finish(
                /* toHome= */ false,
                /* sendUserLeaveHint= */ false,
                mock(IResultReceiver.class));

        mMainExecutor.flushAll();

        verify(mTransitions).startTransition(eq(TRANSIT_END_RECENTS_TRANSITION), any(), any());
    }

    @Test
    public void testCancelTransition_disallowFinishingBackToApp() throws Exception {
        final IResultReceiver finishCallback = mock(IResultReceiver.class);
        final RecentsMixedHandler handler = mock(RecentsMixedHandler.class);
        mRecentsTransitionHandler.addMixer(handler);

        // Start the recents transition
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        final TransitionInfo info = createTransitionInfo();
        mRecentsTransitionHandler.startAnimation(
                transition, info, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // Extract the closing app
        WindowContainerToken closingAppToken = null;
        for (int i = 0; i < info.getChanges().size(); i++) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if (change.getMode() == TRANSIT_TO_BACK) {
                closingAppToken = change.getContainer();
            }
        }
        assertNotNull(closingAppToken);

        // Simulate a cancel with screenshots (which depends on Launcher to complete the finishing
        // of the transition)
        mRecentsTransitionHandler.findController(transition).cancel(true /* toHome */,
                true /* withScreenshots */, "test");
        assertNotNull(mRecentsTransitionHandler.findController(transition));

        // Simulate Launcher finishing the transition upon cancel, but with toHome=false
        // (ie. back to app instead)
        mRecentsTransitionHandler.findController(transition).finish(false /* toHome */,
                false /* sendUserLeaveHint */, finishCallback);
        mMainExecutor.flushAll();

        // Verify we didn't actually finish back to app
        final ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(handler).handleFinishRecents(eq(false), wctCaptor.capture(), any());

        // Verify that if sendUserLeaveHint is false that we disable entering pip
        final WindowContainerTransaction wct = wctCaptor.getValue();
        final int changeMask = wct.getChanges().get(closingAppToken.asBinder()).getChangeMask();
        assertThat((changeMask & CHANGE_FORCE_NO_PIP) != 0).isTrue();

        // Verify we still call Launcher's finish callback
        verify(finishCallback).send(anyInt(), any());
        assertNull(mRecentsTransitionHandler.findController(transition));
    }

    @Test
    @EnableFlags(FLAG_ADD_ONE_OFF_HANDLER_LEASHES)
    public void testMerge_reparentsWallpapersToTransitionRoot_twice() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);

        final SurfaceControl wallpaperLeash1 = mock(SurfaceControl.class);
        final WindowContainerToken token1 = mock(WindowContainerToken.class);
        final TransitionInfo.Change wallpaperChange1 =
                new TransitionInfo.Change(token1, wallpaperLeash1);
        wallpaperChange1.setFlags(TransitionInfo.FLAG_IS_WALLPAPER);

        final SurfaceControl wallpaperLeash2 = mock(SurfaceControl.class);
        final WindowContainerToken token2 = mock(WindowContainerToken.class);
        final TransitionInfo.Change wallpaperChange2 =
                new TransitionInfo.Change(token2, wallpaperLeash2);
        wallpaperChange2.setFlags(TransitionInfo.FLAG_IS_WALLPAPER);

        final SurfaceControl wallpaperLeash3 = mock(SurfaceControl.class);
        final WindowContainerToken token3 = mock(WindowContainerToken.class);
        final TransitionInfo.Change wallpaperChange3 =
                new TransitionInfo.Change(token3, wallpaperLeash3);
        wallpaperChange3.setFlags(TransitionInfo.FLAG_IS_WALLPAPER);

        final TransitionInfo startInfo = createTransitionInfo();
        mRecentsTransitionHandler.startAnimation(
                transition, startInfo, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // First merge: Wallpapers 1 and 2
        final TransitionInfo mergeInfo1 = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(wallpaperChange1)
                .addChange(wallpaperChange2)
                .build();
        final SurfaceControl.Transaction startT1 = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.findController(transition).merge(
                mergeInfo1, startT1, new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final TransitionInfo.Change wpChange2_merge2 = new TransitionInfo.Change(
                token2, wallpaperLeash2);
        wpChange2_merge2.setFlags(TransitionInfo.FLAG_IS_WALLPAPER);
        final TransitionInfo.Change wpChange3_merge2 = new TransitionInfo.Change(
                token3, wallpaperLeash3);
        wpChange3_merge2.setFlags(TransitionInfo.FLAG_IS_WALLPAPER);
        final TransitionInfo mergeInfo2 = new TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(wpChange2_merge2)
                .addChange(wpChange3_merge2)
                .build();
        final SurfaceControl.Transaction startT2 = mock(SurfaceControl.Transaction.class);
        mRecentsTransitionHandler.findController(transition).merge(
                mergeInfo2, startT2, new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        // All 3 wallpapers should be reparented to the root leash and assigned unique z-orders
        final SurfaceControl rootLeash = startInfo.getRoot(0).getLeash();
        verify(startT2).reparent(wallpaperLeash2, rootLeash);
        verify(startT2).setLayer(wallpaperLeash2, Integer.MIN_VALUE + 1000);

        verify(startT2).reparent(wallpaperLeash3, rootLeash);
        verify(startT2).setLayer(wallpaperLeash3, Integer.MIN_VALUE + 1000 - 1);

        verify(startT2).reparent(wallpaperLeash1, rootLeash);
        verify(startT2).setLayer(wallpaperLeash1, Integer.MIN_VALUE + 1000 - 2);
    }

    @Test
    public void testOnTransitionReady_withDefaultTransitionInfo_cancelsSyntheticTransition() {
        final IBinder transition = startRecentsTransition(/* synthetic= */ true);
        TransitionInfo info = createTransitionInfo();

        mRecentsTransitionHandler.startAnimation(
                transition, info, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();

        mRecentsTransitionHandler.onTransitionReady(
                transition, info, new StubTransaction(), new StubTransaction());

        assertThat(mRecentsTransitionHandler.findController(transition)).isNull();
    }

    @Test
    public void testOnTransitionReady_withNoStartedAnimation_doesNothing() {
        final IBinder transition = startRecentsTransition(/* synthetic= */ true);
        // Empty transition info with no changes
        TransitionInfo info = new TransitionInfoBuilder(TRANSIT_START_RECENTS_TRANSITION).build();

        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();

        mRecentsTransitionHandler.onTransitionReady(
                transition, info, new StubTransaction(), new StubTransaction());

        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();
    }

    private void startTransitionAndMergeThenVerifyCanceled(
            TransitionInfo mergeTransition, boolean useLeashes)
            throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        SurfaceControl.Transaction startT = new StubTransaction();
        mRecentsTransitionHandler.findController(transition).merge(
                mergeTransition,
                startT,
                new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();

        if (useLeashes) {
            final ArgumentCaptor<Set<TransitionInfo.Change>> excludedCaptor =
                    ArgumentCaptor.forClass(Set.class);
            verify(mTransitionLeashManager).setUpLeashes(
                    eq(transition), eq(mergeTransition), eq(startT), excludedCaptor.capture());
            assertThat(excludedCaptor.getValue()).isEmpty();
            verify(mTransitionLeashManager).detachLeashes(transition, mergeTransition, startT);
        } else {
            verify(mTransitionLeashManager,
                    never()).setUpLeashes(any(), eq(mergeTransition), any(), any());
            verify(mTransitionLeashManager,
                    never()).detachLeashes(any(), eq(mergeTransition), any());
        }
        // Verify that the runner was notified and that the cancel immediately took effect (and the
        // transition is finished)
        verify(animationRunner).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void setInputConsumerEnabled_startsTransitToFrontTransition() {
        final IBinder transition = startRecentsTransition(/* synthetic= */ false);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));
        mMainExecutor.flushAll();
        final RecentsTransitionHandler.RecentsController controller =
                mRecentsTransitionHandler.findController(transition);
        assertNotNull(controller);

        controller.setInputConsumerEnabled(true);
        mMainExecutor.flushAll();

        final ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mTransitions).startTransition(eq(TRANSIT_TO_FRONT), wctCaptor.capture(), any());
        final WindowContainerTransaction wct = wctCaptor.getValue();
        assertNotNull(wct);
        assertThat(wct.getHierarchyOps()).hasSize(1);
        final WindowContainerTransaction.HierarchyOp hop = wct.getHierarchyOps().get(0);
        assertThat(hop.getType())
                .isEqualTo(WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_FOCUS_TOP_TASK);
        assertThat(hop.getDisplayId()).isEqualTo(DEFAULT_DISPLAY);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void merge_focusOnlyTransition_targetsRecents_consumesTransition() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_HOME).build();
        final TransitionInfo.Change change = new TransitionInfo.Change(
                taskInfo.token, new SurfaceControl());
        change.setMode(TRANSIT_CHANGE);
        change.setTaskInfo(taskInfo);
        final TransitionInfo focusInfo = new TransitionInfoBuilder(TRANSIT_TO_FRONT)
                .addChange(change).build();

        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                focusInfo,
                new StubTransaction(),
                new StubTransaction(),
                mergeFinishCallback);
        mMainExecutor.flushAll();

        verify(animationRunner, never()).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();
        verify(mergeFinishCallback).onTransitionFinished(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void merge_focusOnlyTransition_targetsFallbackRecents_consumesTransition()
            throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_RECENTS).build();
        final TransitionInfo.Change change = new TransitionInfo.Change(
                taskInfo.token, new SurfaceControl());
        change.setMode(TRANSIT_CHANGE);
        change.setTaskInfo(taskInfo);
        final TransitionInfo focusInfo = new TransitionInfoBuilder(TRANSIT_TO_FRONT)
                .addChange(change).build();

        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                focusInfo,
                new StubTransaction(),
                new StubTransaction(),
                mergeFinishCallback);
        mMainExecutor.flushAll();

        verify(animationRunner, never()).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();
        verify(mergeFinishCallback).onTransitionFinished(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void merge_focusOnlyTransition_targetsParticipatingApp_consumesTransition()
            throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        final TransitionInfo startInfo = createTransitionInfo();
        final ActivityManager.RunningTaskInfo appTask = startInfo.getChanges().get(1).getTaskInfo();
        mRecentsTransitionHandler.startAnimation(
                transition, startInfo, new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final TransitionInfo.Change change = new TransitionInfo.Change(
                appTask.token, new SurfaceControl());
        change.setMode(TRANSIT_CHANGE);
        change.setTaskInfo(appTask);
        final TransitionInfo focusInfo = new TransitionInfoBuilder(TRANSIT_TO_FRONT)
                .addChange(change).build();

        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                focusInfo,
                new StubTransaction(),
                new StubTransaction(),
                mergeFinishCallback);
        mMainExecutor.flushAll();

        verify(animationRunner, never()).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();
        verify(mergeFinishCallback).onTransitionFinished(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void merge_focusOnlyTransition_doNotTargetRecents_refusesTransition() throws Exception {
        final IRecentsAnimationRunner animationRunner = mock(IRecentsAnimationRunner.class);
        final IBinder transition = startRecentsTransition(/* synthetic= */ false, animationRunner);
        mRecentsTransitionHandler.startAnimation(
                transition, createTransitionInfo(), new StubTransaction(), new StubTransaction(),
                mock(Transitions.TransitionFinishCallback.class));

        final ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_STANDARD).build();
        final TransitionInfo.Change change = new TransitionInfo.Change(
                taskInfo.token, new SurfaceControl());
        change.setMode(TRANSIT_CHANGE);
        change.setTaskInfo(taskInfo);
        final TransitionInfo focusInfo = new TransitionInfoBuilder(TRANSIT_TO_FRONT)
                .addChange(change).build();

        final Transitions.TransitionFinishCallback mergeFinishCallback =
                mock(Transitions.TransitionFinishCallback.class);
        mRecentsTransitionHandler.findController(transition).merge(
                focusInfo,
                new StubTransaction(),
                new StubTransaction(),
                mergeFinishCallback);
        mMainExecutor.flushAll();

        verify(animationRunner, never()).onAnimationCanceled(any(), any());
        assertThat(mRecentsTransitionHandler.findController(transition)).isNotNull();
        verify(mergeFinishCallback, never()).onTransitionFinished(any());
    }

    private IBinder startRecentsTransition(boolean synthetic) {
        return startRecentsTransition(synthetic, mock(IRecentsAnimationRunner.class));
    }

    private IBinder startRecentsTransition(boolean synthetic,
            @NonNull IRecentsAnimationRunner runner) {
        doReturn(new Binder()).when(runner).asBinder();
        final Bundle options = new Bundle();
        options.putBoolean("is_synthetic_recents_transition", synthetic);
        final IBinder transition = new Binder();
        when(mTransitions.startTransition(anyInt(), any(), any())).thenReturn(transition);
        return mRecentsTransitionHandler.startRecentsTransition(
                mock(PendingIntent.class), new Intent(), options, null /* wct */,
                mock(IApplicationThread.class), runner);
    }

    private TransitionInfo createTransitionInfo() {
        return createTransitionInfo(new SurfaceControl());
    }

    private TransitionInfo createTransitionInfo(SurfaceControl homeLeash) {
        final ActivityManager.RunningTaskInfo homeTask = new TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_HOME)
                .setTopActivityType(ACTIVITY_TYPE_HOME)
                .build();
        final ActivityManager.RunningTaskInfo appTask = new TestRunningTaskInfoBuilder()
                .setActivityType(ACTIVITY_TYPE_STANDARD)
                .setTopActivityType(ACTIVITY_TYPE_STANDARD)
                .build();
        final TransitionInfo.Change homeChange = new TransitionInfo.Change(
                homeTask.token, homeLeash);
        homeChange.setMode(TRANSIT_TO_FRONT);
        homeChange.setTaskInfo(homeTask);
        final TransitionInfo.Change appChange = new TransitionInfo.Change(
                appTask.token, new SurfaceControl());
        appChange.setMode(TRANSIT_TO_BACK);
        appChange.setTaskInfo(appTask);
        return new TransitionInfoBuilder(TRANSIT_START_RECENTS_TRANSITION)
                .addChange(homeChange)
                .addChange(appChange)
                .build();
    }

    private void assertReorderInOrder(@NonNull WindowContainerTransaction wct,
            ArrayList<ActivityManager.RunningTaskInfo> tasks) {
        for (WindowContainerTransaction.HierarchyOp op : wct.getHierarchyOps()) {
            if (tasks.isEmpty()) break;
            if (op.getType() == WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER
                    && op.getToTop() && op.getContainer().equals(tasks.get(0).token.asBinder())) {
                tasks.removeFirst();
            }
        }
        assertTrue("Not all tasks were reordered to front in order", tasks.isEmpty());
    }

    private static class TestTransitionStateListener implements RecentsTransitionStateListener {
        @RecentsTransitionState
        private int mState = TRANSITION_STATE_NOT_RUNNING;

        @Override
        public void onTransitionStateChanged(int state, int displayId) {
            mState = state;
        }

        @RecentsTransitionState
        int getState() {
            return mState;
        }
    }
}
