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

import static android.app.ActivityManager.RECENT_IGNORE_UNAVAILABLE;
import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;

import static com.android.wm.shell.Flags.FLAG_SKIP_NOTIFY_TASK_TO_FRONT_FROM_TRANSITION_FOR_SPLIT_TASKS;
import static com.android.wm.shell.shared.GroupedTaskInfo.TYPE_DESK;
import static com.android.wm.shell.shared.GroupedTaskInfo.TYPE_FULLSCREEN;
import static com.android.wm.shell.shared.GroupedTaskInfo.TYPE_SPLIT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_50_50;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import static java.lang.Integer.MAX_VALUE;
import static java.util.stream.Collectors.joining;

import android.app.ActivityManager.RecentTaskInfo;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.app.TaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.util.SparseArray;
import android.view.Display;
import android.view.SurfaceControl;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.policy.DesktopModeCompatPolicy;
import com.android.window.flags.Flags;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.TaskStackListenerImpl;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.DesktopWallpaperActivity;
import com.android.wm.shell.desktopmode.data.DesktopRepository;
import com.android.wm.shell.shared.ExtraTaskInfo;
import com.android.wm.shell.shared.GroupedTaskInfo;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.shared.split.SplitBounds;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.windowdecor.OnTaskCornerRadiusChangeListener;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Tests for {@link RecentTasksController}
 *
 * Usage: atest WMShellUnitTests:RecentTasksControllerTest
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RecentTasksControllerTest extends ShellTestCase {
    private static final String SYSTEM_UI_PACKAGE_NAME = "com.android.systemui";

    @Mock
    private Context mContext;
    @Mock
    private TaskStackListenerImpl mTaskStackListener;
    @Mock
    private ShellCommandHandler mShellCommandHandler;
    @Mock
    private RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    @Mock
    private ActivityTaskManager mActivityTaskManager;
    @Mock
    private DisplayInsetsController mDisplayInsetsController;
    @Mock
    private IRecentTasksListener mRecentTasksListener;
    @Mock
    private RecentTasks.AnimationStateListener mAnimationStateListener;
    @Mock
    private TaskStackTransitionObserver mTaskStackTransitionObserver;
    @Mock
    private DesktopUserRepositories mDesktopUserRepositories;
    @Mock
    private DesktopRepository mDesktopRepository;
    @Mock
    private UserManager mUserManager;
    private FakeDesktopState mDesktopState;
    @Mock
    private DesktopModeCompatPolicy mDesktopModeCompatPolicy;
    private ShellTaskOrganizer mShellTaskOrganizer;
    private RecentTasksController mRecentTasksController;
    private RecentTasksController mRecentTasksControllerReal;
    private ShellInit mShellInit;
    private ShellController mShellController;
    private TestShellExecutor mMainExecutor;
    @Mock
    private FocusTransitionObserver mFocusTransitionObserver;
    @Mock
    private LayerPropertyTargetHelperFactory
            mLayerPropertyTargetHelperFactory;
    @Mock
    private LayerPropertyTargetHelper mLayerPropertyTargetHelper;
    private AutoCloseable mMocksInit = null;

    @Before
    public void setUp() {
        mDesktopState = new FakeDesktopState();
        mDesktopState.setCanEnterDesktopMode(true);

        mMocksInit = MockitoAnnotations.openMocks(this);

        mMainExecutor = new TestShellExecutor();
        when(mContext.getPackageManager()).thenReturn(mock(PackageManager.class));
        when(mContext.getSystemService(KeyguardManager.class))
                .thenReturn(mock(KeyguardManager.class));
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
                mMainExecutor, mDesktopState, mDesktopModeCompatPolicy,
                mFocusTransitionObserver, mLayerPropertyTargetHelperFactory);
        mRecentTasksController = spy(mRecentTasksControllerReal);
        mShellTaskOrganizer = new ShellTaskOrganizer(mShellInit, mShellCommandHandler,
                mRootTaskDisplayAreaOrganizer, null /* sizeCompatUI */, Optional.empty(),
                Optional.of(mRecentTasksController), mMainExecutor);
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
    public void instantiateController_addInitCallback() {
        verify(mShellInit, times(1)).addInitCallback(any(), isA(RecentTasksController.class));
    }

    @Test
    public void instantiateController_addDumpCallback() {
        verify(mShellCommandHandler, times(1)).addDumpCallback(any(),
                isA(RecentTasksController.class));
    }

    @Test
    public void instantiateController_addExternalInterface() {
        verify(mShellController, times(1)).addExternalInterface(
                eq(IRecentTasks.DESCRIPTOR), any(), any());
    }

    @Test
    public void onInit_updateDeskRepositoryListeners_addsListenersForInitialUser() {
        verify(mDesktopRepository).addActiveTaskListener(mRecentTasksControllerReal);
        verify(mDesktopRepository).addDeskChangeListener(
                eq(mRecentTasksControllerReal), eq(mMainExecutor));
    }

    @Test
    public void onInit_registersUserChangeListener() {
        verify(mShellController).addUserChangeListener(mRecentTasksControllerReal);
    }

    @Test
    public void testInvalidateExternalInterface_unregistersListener() {
        // Note: We have to use the real instance of the controller here since that is the instance
        // that is passed to ShellController internally, and the instance that the listener will be
        // unregistered from
        mRecentTasksControllerReal.registerRecentTasksListener(new IRecentTasksListener.Default());
        assertTrue(mRecentTasksControllerReal.hasRecentTasksListener());
        // Create initial interface
        mShellController.createExternalInterfaces(new Bundle());
        // Recreate the interface to trigger invalidation of the previous instance
        mShellController.createExternalInterfaces(new Bundle());
        assertFalse(mRecentTasksControllerReal.hasRecentTasksListener());
    }

    @Test
    public void addAnimationStateListener_onTransitionStateChangedAnimating_notifiesTrue() {
        startRecentsAnimationOnDisplayWithId(123);

        verify(mAnimationStateListener)
                .onAnimationStateChanged(/* displayId= */ 123, /* isAnimating= */ true);
    }

    @Test
    public void addAnimationStateListener_onTransitionStateChangedNotRunning_notifiesFalse() {
        stopRecentsAnimationOnDisplayWithId(123);

        verify(mAnimationStateListener)
                .onAnimationStateChanged(/* displayId= */ 123, /* isAnimating= */ false);
    }

    private void startRecentsAnimationOnDisplayWithId(int displayId) {
        setupAnimationStateListener().onTransitionStateChanged(
                RecentsTransitionStateListener.TRANSITION_STATE_ANIMATING, displayId);
    }

    private void stopRecentsAnimationOnDisplayWithId(int displayId) {
        setupAnimationStateListener().onTransitionStateChanged(
                RecentsTransitionStateListener.TRANSITION_STATE_NOT_RUNNING, displayId);
    }

    private RecentsTransitionStateListener setupAnimationStateListener() {
        RecentsTransitionHandler transitionHandler = mock(RecentsTransitionHandler.class);
        mRecentTasksControllerReal.setTransitionHandler(transitionHandler);

        mRecentTasksControllerReal.asRecentTasks().addAnimationStateListener(
                Runnable::run, mAnimationStateListener);
        mMainExecutor.flushAll();

        ArgumentCaptor<RecentsTransitionStateListener> captor =
                ArgumentCaptor.forClass(RecentsTransitionStateListener.class);
        verify(transitionHandler).addTransitionStateListener(captor.capture());

        return captor.getValue();
    }

    @Test
    public void testAddRemoveSplitNotifyChange() {
        reset(mRecentTasksController);
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        setRawList(t1, t2);

        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, mock(SplitBounds.class));
        verify(mRecentTasksController).notifyRecentTasksChanged();

        reset(mRecentTasksController);
        mRecentTasksController.removeSplitPair(t1.taskId);
        verify(mRecentTasksController).notifyRecentTasksChanged();
    }

    @Test
    public void testAddSameSplitBoundsInfoSkipNotifyChange() {
        reset(mRecentTasksController);
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        setRawList(t1, t2);

        // Verify only one update if the split info is the same
        SplitBounds bounds1 = new SplitBounds(new Rect(0, 0, 50, 50),
                new Rect(50, 50, 100, 100), t1.taskId, t2.taskId, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, bounds1);
        SplitBounds bounds2 = new SplitBounds(new Rect(0, 0, 50, 50),
                new Rect(50, 50, 100, 100), t1.taskId, t2.taskId, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, bounds2);
        verify(mRecentTasksController, times(1)).notifyRecentTasksChanged();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME)
    public void testOnFocusedTaskChanged_isFocusedOnDisplayTrue_notifiesChange()
            throws Exception {
        reset(mRecentTasksController);
        mRecentTasksController.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(1);

        mRecentTasksController.onFocusedTaskChanged(taskInfo,
                /* isFocusedOnDisplay= */ true, /* isFocusedGlobally= */ false);

        verify(mRecentTasksController, times(1)).notifyRecentTasksChanged(
                IRecentTasksListener.FLAG_FOCUS);
        verify(mRecentTasksListener, times(1)).onRecentTasksChanged(
                IRecentTasksListener.FLAG_FOCUS);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME)
    public void testOnFocusedTaskChanged_isFocusedOnDisplayFalse_doesNotNotifyChange() {
        reset(mRecentTasksController);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(1);

        mRecentTasksController.onFocusedTaskChanged(taskInfo,
                /* isFocusedOnDisplay= */ false, /* isFocusedGlobally= */ false);

        verify(mRecentTasksController, never()).notifyRecentTasksChanged(anyInt());
    }

    @Test
    public void testOnTaskCornerRadiusChanged_notifiesChange() throws Exception {
        final ArgumentCaptor<OnTaskCornerRadiusChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(OnTaskCornerRadiusChangeListener.class);
        verify(mLayerPropertyTargetHelperFactory).createHelper(listenerCaptor.capture());

        final IRecentTasksListener mockListener = mock(IRecentTasksListener.class);
        mRecentTasksControllerReal.registerRecentTasksListener(mockListener);

        final OnTaskCornerRadiusChangeListener listener = listenerCaptor.getValue();
        listener.onTaskCornerRadiusChanged(/* taskId= */ 1);

        verify(mockListener, times(1)).onRecentTasksChanged(
                IRecentTasksListener.FLAG_ROUNDED_CORNERS);
    }

    @Test
    public void testNotifyRecentTasksChanged_notifiesTaskOrder() throws Exception {
        reset(mRecentTasksController);
        mRecentTasksController.registerRecentTasksListener(mRecentTasksListener);

        mRecentTasksController.notifyRecentTasksChanged();

        verify(mRecentTasksController, times(1)).notifyRecentTasksChanged(
                IRecentTasksListener.FLAG_TASK_ORDER);
        verify(mRecentTasksListener, times(1)).onRecentTasksChanged(
                IRecentTasksListener.FLAG_TASK_ORDER);
    }

    @Test
    public void testGetRecentTasks() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        setRawList(t1, t2, t3);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);
        assertGroupedTasksListEquals(recentTasks, List.of(
                List.of(t1.taskId),
                List.of(t2.taskId),
                List.of(t3.taskId)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME)
    public void testGetRecentTasks_populatesTaskExtrasCorrectly() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        setRawList(t1, t2, t3, t4, t5);

        // Setup a split pair (t1, t2)
        SplitBounds pair1Bounds = new SplitBounds(new Rect(), new Rect(), 1, 2, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, pair1Bounds);

        // Setup desktop tasks (t3, t5)
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(5)).thenReturn(true);

        // Stub the FocusTransitionObserver to return mock focus times
        when(mFocusTransitionObserver.getTaskFocusTime(1)).thenReturn(1000L);
        when(mFocusTransitionObserver.getTaskFocusTime(2)).thenReturn(2000L);
        when(mFocusTransitionObserver.getTaskFocusTime(3)).thenReturn(3000L);
        when(mFocusTransitionObserver.getTaskFocusTime(4)).thenReturn(4000L);
        when(mFocusTransitionObserver.getTaskFocusTime(5)).thenReturn(5000L);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // Verify that the generated GroupedTaskInfo has correct focus times populated in
        // mTaskExtras
        assertThat(recentTasks).hasSize(3);

        // Split group (t1, t2)
        GroupedTaskInfo splitGroup = recentTasks.getFirst();
        assertThat(splitGroup.isBaseType(TYPE_SPLIT)).isTrue();
        assertThat(splitGroup.getExtraInfoById(1).getLastFocusedTime()).isEqualTo(1000L);
        assertThat(splitGroup.getExtraInfoById(2).getLastFocusedTime()).isEqualTo(2000L);

        // Fullscreen task (t4)
        GroupedTaskInfo fullscreenGroup = recentTasks.get(1);
        assertThat(fullscreenGroup.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup.getExtraInfoById(4).getLastFocusedTime()).isEqualTo(4000L);

        // Desktop group (t3, t5)
        GroupedTaskInfo deskGroup = recentTasks.get(2);
        assertThat(deskGroup.isBaseType(TYPE_DESK)).isTrue();
        assertThat(deskGroup.getExtraInfoById(3).getLastFocusedTime()).isEqualTo(3000L);
        assertThat(deskGroup.getExtraInfoById(5).getLastFocusedTime()).isEqualTo(5000L);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    public void testGetRecentTasks_populatesCornerRadiiCorrectly() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        setRawList(t1, t2, t3, t4, t5);

        // Setup a split pair (t1, t2)
        SplitBounds pair1Bounds = new SplitBounds(new Rect(), new Rect(), 1, 2, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, pair1Bounds);

        // Setup desktop tasks (t3, t5)
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(5)).thenReturn(true);

        // Stub the LayerPropertyTargetHelper to return mock corner radii
        when(mLayerPropertyTargetHelper.getCornerRadius(1)).thenReturn(10f);
        when(mLayerPropertyTargetHelper.getCornerRadius(2)).thenReturn(20f);
        when(mLayerPropertyTargetHelper.getCornerRadius(3)).thenReturn(30f);
        when(mLayerPropertyTargetHelper.getCornerRadius(4)).thenReturn(40f);
        when(mLayerPropertyTargetHelper.getCornerRadius(5)).thenReturn(50f);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // Verify that the generated GroupedTaskInfo has correct corner radii populated in
        // mTaskExtras
        assertThat(recentTasks).hasSize(3);

        // Split group (t1, t2). It is expected that the corner radius is not set for non-desk
        // tasks.
        GroupedTaskInfo splitGroup = recentTasks.getFirst();
        assertThat(splitGroup.isBaseType(TYPE_SPLIT)).isTrue();
        assertThat(splitGroup.getExtraInfoById(1).getCornerRadius()).isEqualTo(0f);
        assertThat(splitGroup.getExtraInfoById(2).getCornerRadius()).isEqualTo(0f);

        // Fullscreen task (t4). It is expected that the corner radius is not set for non-desk
        // tasks.
        GroupedTaskInfo fullscreenGroup = recentTasks.get(1);
        assertThat(fullscreenGroup.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup.getExtraInfoById(4).getCornerRadius()).isEqualTo(0f);

        // Desktop group (t3, t5)
        GroupedTaskInfo deskGroup = recentTasks.get(2);
        assertThat(deskGroup.isBaseType(TYPE_DESK)).isTrue();
        assertThat(deskGroup.getExtraInfoById(3).getCornerRadius()).isEqualTo(30f);
        assertThat(deskGroup.getExtraInfoById(5).getCornerRadius()).isEqualTo(50f);
    }

    @Test
    public void testGetRecentTasks_removesDesktopWallpaperActivity() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo desktopWallpaperTaskInfo = makeDesktopWallpaperTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        setRawList(t1, desktopWallpaperTaskInfo, t3);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);
        assertGroupedTasksListEquals(recentTasks, List.of(
                List.of(t1.taskId),
                List.of(t3.taskId)));
    }

    @Test
    public void testGetRecentTasks_withPairs() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        RecentTaskInfo t6 = makeTaskInfo(6);
        setRawList(t1, t2, t3, t4, t5, t6);

        // Mark a couple pairs [t2, t4], [t3, t5]
        SplitBounds pair1Bounds =
                new SplitBounds(new Rect(), new Rect(), 2, 4, SNAP_TO_2_50_50);
        SplitBounds pair2Bounds =
                new SplitBounds(new Rect(), new Rect(), 3, 5, SNAP_TO_2_50_50);

        mRecentTasksController.addSplitPair(t2.taskId, t4.taskId, pair1Bounds);
        mRecentTasksController.addSplitPair(t3.taskId, t5.taskId, pair2Bounds);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);
        assertGroupedTasksListEquals(recentTasks, List.of(
                List.of(t1.taskId),
                List.of(t2.taskId, t4.taskId),
                List.of(t3.taskId, t5.taskId),
                List.of(t6.taskId)));
    }

    @Test
    public void testGetRecentTasks_ReturnsRecentTasksAsynchronously() {
        @SuppressWarnings("unchecked")
        final List<GroupedTaskInfo>[] recentTasks = new List[1];
        Consumer<List<GroupedTaskInfo>> consumer = argument -> recentTasks[0] = argument;
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        RecentTaskInfo t6 = makeTaskInfo(6);
        setRawList(t1, t2, t3, t4, t5, t6);

        // Mark a couple pairs [t2, t4], [t3, t5]
        SplitBounds pair1Bounds =
                new SplitBounds(new Rect(), new Rect(), 2, 4, SNAP_TO_2_50_50);
        SplitBounds pair2Bounds =
                new SplitBounds(new Rect(), new Rect(), 3, 5, SNAP_TO_2_50_50);

        mRecentTasksController.addSplitPair(t2.taskId, t4.taskId, pair1Bounds);
        mRecentTasksController.addSplitPair(t3.taskId, t5.taskId, pair2Bounds);

        mRecentTasksController.asRecentTasks()
                .getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0, Runnable::run,
                        consumer);
        mMainExecutor.flushAll();

        assertGroupedTasksListEquals(recentTasks[0], List.of(
                List.of(t1.taskId),
                List.of(t2.taskId, t4.taskId),
                List.of(t3.taskId, t5.taskId),
                List.of(t6.taskId)));
    }

    @Test
    public void testGetRecentTasks_hasActiveDesktopTasks_proto2Enabled_groupFreeformTasks() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        setRawList(t1, t2, t3, t4);

        when(mDesktopUserRepositories.getCurrent().isActiveTask(1)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // 2 freeform tasks should be grouped into one, 3 total recents entries
        assertEquals(3, recentTasks.size());
        GroupedTaskInfo singleGroup1 = recentTasks.get(0);
        GroupedTaskInfo singleGroup2 = recentTasks.get(1);
        GroupedTaskInfo freeformGroup = recentTasks.get(2);

        // Check that groups have expected types
        assertTrue(freeformGroup.isBaseType(TYPE_DESK));
        assertTrue(singleGroup1.isBaseType(TYPE_FULLSCREEN));
        assertTrue(singleGroup2.isBaseType(TYPE_FULLSCREEN));

        // Check freeform group entries
        assertEquals(t1, freeformGroup.getTaskInfoList().get(0));
        assertEquals(t3, freeformGroup.getTaskInfoList().get(1));

        // Check single entries
        assertEquals(t2, singleGroup1.getTaskInfo1());
        assertEquals(t4, singleGroup2.getTaskInfo1());
    }

    @Test
    public void testGetRecentTasks_hasActiveDesktopTasks_proto2Enabled_freeformTaskOrder() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        setRawList(t1, t2, t3, t4, t5);

        SplitBounds pair1Bounds =
                new SplitBounds(new Rect(), new Rect(), 1, 2, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t1.taskId, t2.taskId, pair1Bounds);

        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(5)).thenReturn(true);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // 2 split screen tasks grouped, 2 freeform tasks grouped, 3 total recents entries
        assertEquals(3, recentTasks.size());
        GroupedTaskInfo splitGroup = recentTasks.get(0);
        GroupedTaskInfo singleGroup = recentTasks.get(1);
        GroupedTaskInfo freeformGroup = recentTasks.get(2);

        // Check that groups have expected types
        assertTrue(splitGroup.isBaseType(TYPE_SPLIT));
        assertTrue(freeformGroup.isBaseType(TYPE_DESK));
        assertTrue(singleGroup.isBaseType(TYPE_FULLSCREEN));

        // Check freeform group entries
        assertEquals(t3, freeformGroup.getTaskInfoList().get(0));
        assertEquals(t5, freeformGroup.getTaskInfoList().get(1));

        // Check split group entries
        assertEquals(t1, splitGroup.getTaskInfoList().get(0));
        assertEquals(t2, splitGroup.getTaskInfoList().get(1));

        // Check single entry
        assertEquals(t4, singleGroup.getTaskInfo1());
    }

    @Test
    public void testGetRecentTasks_hasActiveDesktopTasks_proto2Disabled_doNotGroupFreeformTasks() {
        mDesktopState.setCanEnterDesktopMode(false);

        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        setRawList(t1, t2, t3, t4);

        when(mDesktopUserRepositories.getCurrent().isActiveTask(1)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // Expect no grouping of tasks
        assertEquals(4, recentTasks.size());
        assertTrue(recentTasks.get(0).isBaseType(TYPE_FULLSCREEN));
        assertTrue(recentTasks.get(1).isBaseType(TYPE_FULLSCREEN));
        assertTrue(recentTasks.get(2).isBaseType(TYPE_FULLSCREEN));
        assertTrue(recentTasks.get(3).isBaseType(TYPE_FULLSCREEN));

        assertEquals(t1, recentTasks.get(0).getTaskInfo1());
        assertEquals(t2, recentTasks.get(1).getTaskInfo1());
        assertEquals(t3, recentTasks.get(2).getTaskInfo1());
        assertEquals(t4, recentTasks.get(3).getTaskInfo1());
    }

    @Test
    public void testGetRecentTasks_proto2Enabled_includesMinimizedFreeformTasks() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        RecentTaskInfo t4 = makeTaskInfo(4);
        RecentTaskInfo t5 = makeTaskInfo(5);
        setRawList(t1, t2, t3, t4, t5);

        when(mDesktopRepository.isActiveTask(1)).thenReturn(true);
        when(mDesktopRepository.isActiveTask(2)).thenReturn(false);
        when(mDesktopRepository.isActiveTask(3)).thenReturn(true);
        when(mDesktopRepository.isActiveTask(4)).thenReturn(false);
        when(mDesktopRepository.isActiveTask(5)).thenReturn(true);
        when(mDesktopRepository.isMinimizedTask(3)).thenReturn(true);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        // 3 freeform tasks should be grouped into one, 2 single tasks, 3 total recents entries
        assertEquals(3, recentTasks.size());
        GroupedTaskInfo singleGroup1 = recentTasks.get(0);
        GroupedTaskInfo singleGroup2 = recentTasks.get(1);
        GroupedTaskInfo freeformGroup = recentTasks.get(2);

        // Check that groups have expected types
        assertTrue(freeformGroup.isBaseType(TYPE_DESK));
        assertTrue(singleGroup1.isBaseType(TYPE_FULLSCREEN));
        assertTrue(singleGroup2.isBaseType(TYPE_FULLSCREEN));

        // Check freeform group entries
        assertEquals(3, freeformGroup.getTaskInfoList().size());
        assertEquals(t1, freeformGroup.getTaskInfoList().get(0));
        assertEquals(t3, freeformGroup.getTaskInfoList().get(1));
        assertEquals(t5, freeformGroup.getTaskInfoList().get(2));

        // Check single entries
        assertEquals(t2, singleGroup1.getTaskInfo1());
        assertEquals(t4, singleGroup2.getTaskInfo1());
    }

    @Test
    public void testGetRecentTasks_hasDesktopTasks_persistenceEnabled_freeformTaskHaveBoundsSet() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);

        t1.lastNonFullscreenBounds = new Rect(100, 200, 300, 400);
        t2.lastNonFullscreenBounds = new Rect(150, 250, 350, 450);
        setRawList(t1, t2);

        when(mDesktopUserRepositories.getCurrent().isActiveTask(1)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(2)).thenReturn(true);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        assertEquals(1, recentTasks.size());
        GroupedTaskInfo freeformGroup = recentTasks.get(0);

        // Check bounds
        assertEquals(t1.lastNonFullscreenBounds, freeformGroup.getTaskInfoList().get(
                0).configuration.windowConfiguration.getAppBounds());
        assertEquals(t2.lastNonFullscreenBounds, freeformGroup.getTaskInfoList().get(
                1).configuration.windowConfiguration.getAppBounds());

        // Check position in parent
        assertEquals(new Point(t1.lastNonFullscreenBounds.left,
                        t1.lastNonFullscreenBounds.top),
                freeformGroup.getTaskInfoList().get(0).positionInParent);
        assertEquals(new Point(t2.lastNonFullscreenBounds.left,
                        t2.lastNonFullscreenBounds.top),
                freeformGroup.getTaskInfoList().get(1).positionInParent);
    }

    @Test
    public void testGetRecentTasks_lastNonFullscreenBoundsNull_doesNotThrow() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.lastNonFullscreenBounds = null;
        setRawList(t1);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(1)).thenReturn(true);

        mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);
    }
    @Test
    public void testRemovedTaskRemovesSplit() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        RecentTaskInfo t2 = makeTaskInfo(2);
        RecentTaskInfo t3 = makeTaskInfo(3);
        setRawList(t1, t2, t3);

        // Add a pair
        SplitBounds pair1Bounds =
                new SplitBounds(new Rect(), new Rect(), 2, 3, SNAP_TO_2_50_50);
        mRecentTasksController.addSplitPair(t2.taskId, t3.taskId, pair1Bounds);
        reset(mRecentTasksController);

        // Remove one of the tasks and ensure the pair is removed
        SurfaceControl mockLeash = mock(SurfaceControl.class);
        RunningTaskInfo rt2 = makeRunningTaskInfo(2);
        mShellTaskOrganizer.onTaskAppeared(rt2, mockLeash);
        mShellTaskOrganizer.onTaskVanished(rt2);

        verify(mRecentTasksController).removeSplitPair(t2.taskId);
    }

    @Test
    public void testTaskWindowingModeChangedNotifiesChange() {
        reset(mRecentTasksController);
        RecentTaskInfo t1 = makeTaskInfo(1);
        setRawList(t1);

        // Remove one of the tasks and ensure the pair is removed
        SurfaceControl mockLeash = mock(SurfaceControl.class);
        RunningTaskInfo rt2Fullscreen = makeRunningTaskInfo(2);
        rt2Fullscreen.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FULLSCREEN);
        mShellTaskOrganizer.onTaskAppeared(rt2Fullscreen, mockLeash);

        // Change the windowing mode and ensure the recent tasks change is notified
        RunningTaskInfo rt2MultiWIndow = makeRunningTaskInfo(2);
        rt2MultiWIndow.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_MULTI_WINDOW);
        mShellTaskOrganizer.onTaskInfoChanged(rt2MultiWIndow);

        // One for onTaskAppeared and one for onTaskInfoChanged
        verify(mRecentTasksController, times(2)).notifyRecentTasksChanged();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void onTaskAdded_desktopModeRunningAppsEnabled_triggersOnRunningTaskAppeared()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);

        mRecentTasksControllerReal.onTaskAdded(taskInfo);

        verify(mRecentTasksListener).onRunningTaskAppeared(taskInfo);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void onTaskAdded_orDesktopWallpaperActivity_doesNotTriggerOnRunningTaskAppeared()
            throws Exception {
        RunningTaskInfo taskInfo = makeDesktopWallpaperActivityTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);

        mRecentTasksControllerReal.onTaskAdded(taskInfo);

        verify(mRecentTasksListener, never()).onRunningTaskAppeared(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void taskWindowingModeChanged_desktopRunningAppsEnabled_triggersOnRunningTaskChanged()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);

        mRecentTasksControllerReal.onTaskRunningInfoChanged(taskInfo);

        verify(mRecentTasksListener).onRunningTaskChanged(taskInfo);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void taskInfoChanged_forDesktopWallpaperActivity_doesNotTriggerOnRunningTaskChanged()
            throws Exception {
        RunningTaskInfo taskInfo = makeDesktopWallpaperActivityTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);

        mRecentTasksControllerReal.onTaskRunningInfoChanged(taskInfo);

        verify(mRecentTasksListener, never()).onRunningTaskChanged(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void onTaskRemoved_desktopModeRunningAppsEnabled_triggersOnRunningTaskVanished()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);

        mRecentTasksControllerReal.onTaskRemoved(taskInfo);

        verify(mRecentTasksListener).onRunningTaskVanished(taskInfo);
    }


    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    public void onTaskRemoved_forDesktopWallpaperActivity_doesNotTriggerOnRunningTaskVanished()
            throws Exception {
        RunningTaskInfo taskInfo = makeDesktopWallpaperActivityTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);

        mRecentTasksControllerReal.onTaskRemoved(taskInfo);

        verify(mRecentTasksListener, never()).onRunningTaskVanished(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @DisableFlags({
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING,
            Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME
    })
    public void onTaskMovedToFront_TaskStackObserverEnabled_triggersOnTaskMovedToFront()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);

        mRecentTasksControllerReal.onTaskMovedToFrontThroughTransition(taskInfo);

        final SparseArray<ExtraTaskInfo> taskExtras = new SparseArray<>();
        taskExtras.put(taskInfo.taskId,
                new ExtraTaskInfo(/* lastFocusedTime= */0L, /* cornerRadius= */0f));
        GroupedTaskInfo runningTask = GroupedTaskInfo.forFullscreenTasks(
                taskInfo, taskExtras);
        verify(mRecentTasksListener).onTaskMovedToFront(eq(runningTask));
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL,
            FLAG_SKIP_NOTIFY_TASK_TO_FRONT_FROM_TRANSITION_FOR_SPLIT_TASKS
    })
    @DisableFlags({
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING,
            Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME
    })
    public void onTaskMovedToFrontThroughTransition_splitTask_doesNotTriggerOnTaskMovedToFront()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);
        SplitBounds pairBounds =
                new SplitBounds(new Rect(), new Rect(), taskInfo.taskId, 11, SNAP_TO_2_50_50);
        mRecentTasksControllerReal.addSplitPair(taskInfo.taskId, 11, pairBounds);

        mRecentTasksControllerReal.onTaskMovedToFrontThroughTransition(taskInfo);

        verify(mRecentTasksListener, never()).onTaskMovedToFront(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    public void onTaskMovedToFront_TaskStackObserverEnabled_doesNotTriggersOnTaskMovedToFront()
            throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);

        mRecentTasksControllerReal.onTaskMovedToFront(taskInfo);

        verify(mRecentTasksListener, never()).onTaskMovedToFront(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    public void onDesktopWallpaperActivityMovedToFront_doesNotTriggerOnTaskMovedToFront()
            throws Exception {
        RunningTaskInfo taskInfo = makeDesktopWallpaperActivityTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);

        mRecentTasksControllerReal.onTaskMovedToFrontThroughTransition(taskInfo);

        verify(mRecentTasksListener, never()).onTaskMovedToFront(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_NOTIFY_RECENTS_MINIMIZE)
    @DisableFlags({
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING,
            Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME
    })
    public void notifyTaskMinimized_flagEnabled_triggersOnTaskMinimized()
            throws Exception {
        mDesktopState.setShouldShowHomeBehindDesktop(true);

        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);
        taskInfo.displayId = Display.DEFAULT_DISPLAY;

        mRecentTasksControllerReal.notifyTaskMinimized(taskInfo);

        verify(mRecentTasksListener).onTaskMinimized(eq(taskInfo));
    }

    @Test
    @DisableFlags({
            Flags.FLAG_NOTIFY_RECENTS_MINIMIZE,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING,
            Flags.FLAG_ENABLE_DESKTOP_ALTTAB_LASTFOCUSEDTIME
    })
    public void notifyTaskMinimized_flagDisabled_doesNotTriggerOnTaskMinimized()
            throws Exception {
        mDesktopState.setShouldShowHomeBehindDesktop(true);

        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);
        taskInfo.displayId = Display.DEFAULT_DISPLAY;

        mRecentTasksControllerReal.notifyTaskMinimized(taskInfo);

        verify(mRecentTasksListener, never()).onTaskMinimized(any());
    }

    @Test
    public void getNullSplitBoundsNonSplitTask() {
        SplitBounds sb = mRecentTasksController.getSplitBoundsForTaskId(3);
        assertNull("splitBounds should be null for non-split task", sb);
    }

    @Test
    public void getNullSplitBoundsInvalidTask() {
        SplitBounds sb = mRecentTasksController.getSplitBoundsForTaskId(INVALID_TASK_ID);
        assertNull("splitBounds should be null for invalid taskID", sb);
    }

    @Test
    public void getSplitBoundsForSplitTask() {
        SplitBounds pair1Bounds = mock(SplitBounds.class);
        SplitBounds pair2Bounds = mock(SplitBounds.class);

        mRecentTasksController.addSplitPair(1, 2, pair1Bounds);
        mRecentTasksController.addSplitPair(4, 3, pair2Bounds);

        SplitBounds splitBounds2 = mRecentTasksController.getSplitBoundsForTaskId(2);
        SplitBounds splitBounds1 = mRecentTasksController.getSplitBoundsForTaskId(1);
        assertEquals("Different splitBounds for same pair", splitBounds1, splitBounds2);
        assertEquals(splitBounds1, pair1Bounds);

        SplitBounds splitBounds3 = mRecentTasksController.getSplitBoundsForTaskId(3);
        SplitBounds splitBounds4 = mRecentTasksController.getSplitBoundsForTaskId(4);
        assertEquals("Different splitBounds for same pair", splitBounds3, splitBounds4);
        assertEquals(splitBounds4, pair2Bounds);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void shellTopTaskTracker_onTaskStackChanged_expectNoRecentsChanged() throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        mRecentTasksControllerReal.onTaskStackChanged();
        verify(mRecentTasksListener, never()).onRecentTasksChanged(anyInt());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void shellTopTaskTracker_onTaskRemoved_expectNoRecentsChanged() throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.onTaskRemoved(taskInfo);
        verify(mRecentTasksListener, never()).onRecentTasksChanged(anyInt());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void shellTopTaskTracker_onVisibleTasksChanged() throws Exception {
        mRecentTasksControllerReal.registerRecentTasksListener(mRecentTasksListener);
        RunningTaskInfo taskInfo = makeRunningTaskInfo(/* taskId= */10);
        mRecentTasksControllerReal.onVisibleTasksChanged(List.of(taskInfo));
        verify(mRecentTasksListener, never()).onVisibleTasksChanged(any());
    }

    @Test
    public void generateList_emptyTaskList_expectNoGroupedTasks() throws Exception {
        assertTrue(mRecentTasksControllerReal.generateList(List.of(), "test").isEmpty());
    }

    @Test
    public void generateList_excludePipTask() throws Exception {
        RunningTaskInfo task1 = makeRunningTaskInfo(1);
        RunningTaskInfo pipTask = makeRunningTaskInfo(2);
        pipTask.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_PINNED);

        ArrayList<GroupedTaskInfo> groupedTasks = mRecentTasksControllerReal.generateList(
                List.of(task1, pipTask),
                "test");

        assertGroupedTasksListEquals(groupedTasks, List.of(List.of(task1.taskId)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void generateList_fullscreen_noVisibleTasks_expectNoGrouping() throws Exception {
        RunningTaskInfo task1 = makeRunningTaskInfo(1);
        RunningTaskInfo task2 = makeRunningTaskInfo(2);
        RunningTaskInfo task3 = makeRunningTaskInfo(3);
        // Reset visible tasks list
        mRecentTasksControllerReal.onVisibleTasksChanged(List.of());

        // Generate a list with a number of fullscreen tasks
        ArrayList<GroupedTaskInfo> groupedTasks = mRecentTasksControllerReal.generateList(
                List.of(task1, task2, task3),
                "test");

        assertGroupedTasksListEquals(groupedTasks, List.of(
                List.of(task1.taskId),
                List.of(task2.taskId),
                List.of(task3.taskId)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void generateList_fullscreen_singleVisibleTask_expectNoGrouping() throws Exception {
        RunningTaskInfo task1 = makeRunningTaskInfo(1);
        RunningTaskInfo task2 = makeRunningTaskInfo(2);
        RunningTaskInfo task3 = makeRunningTaskInfo(3);

        // Reset visible tasks list
        mRecentTasksControllerReal.onVisibleTasksChanged(List.of(task1));

        // Generate a list with a number of fullscreen tasks
        ArrayList<GroupedTaskInfo> groupedTasks = mRecentTasksControllerReal.generateList(
                List.of(task1, task2, task3),
                "test");

        assertGroupedTasksListEquals(groupedTasks, List.of(
                List.of(task1.taskId),
                List.of(task2.taskId),
                List.of(task3.taskId)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_TASK_STACK_OBSERVER_IN_SHELL)
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_TOP_TASK_TRACKING)
    public void generateList_fullscreen_multipleVisibleTasks_expectGrouping() throws Exception {
        RunningTaskInfo task1 = makeRunningTaskInfo(1);
        RunningTaskInfo task2 = makeRunningTaskInfo(2);
        RunningTaskInfo task3 = makeRunningTaskInfo(3);

        // Reset visible tasks list
        mRecentTasksControllerReal.onVisibleTasksChanged(List.of(task1, task2));

        // Generate a list with a number of fullscreen tasks
        ArrayList<GroupedTaskInfo> groupedTasks = mRecentTasksControllerReal.generateList(
                List.of(task1, task2, task3),
                "test");

        assertGroupedTasksListEquals(groupedTasks, List.of(
                List.of(task1.taskId),
                List.of(task2.taskId),
                List.of(task3.taskId)));
    }

    public void generateList_emptyTaskList_multipleDesktopsEnabled_shouldIncludeEmptyDesks() {
        Set<Integer> deskIds = Set.of(101, 102);
        when(mDesktopUserRepositories.getCurrent().getAllDeskIds()).thenReturn(deskIds);

        ArrayList<GroupedTaskInfo> groupedTasks =
                mRecentTasksControllerReal.generateList(List.of(),
                        "test_empty_desks");

        // Verification: Should return GroupedTaskInfo for each empty desk
        assertEquals("Expected number of desks not matching", deskIds.size(), groupedTasks.size());

        List<Integer> actualDeskIdsInGroupedTasks = new ArrayList<>();
        for (GroupedTaskInfo deskTaskInfo : groupedTasks) {
            assertTrue("Task info should be of type DESK", deskTaskInfo.isBaseType(TYPE_DESK));
            assertTrue("Desk should be empty", deskTaskInfo.getTaskInfoList().isEmpty());
            actualDeskIdsInGroupedTasks.add(deskTaskInfo.getDeskId());
        }
        // Verify that the set of expected desk IDs matches the collected list of actual desk IDs
        assertEquals("Desk ID list size does not match expected set size",
                deskIds.size(), actualDeskIdsInGroupedTasks.size());
        assertTrue("Actual desk IDs do not match expected desk IDs",
                deskIds.containsAll(actualDeskIdsInGroupedTasks));
    }

    public void generateList_emptyTaskList_multipleDesktopsEnabled_noDesks_returnsEmptyList() {
        when(mDesktopUserRepositories.getCurrent().getAllDeskIds()).thenReturn(Set.of());

        ArrayList<GroupedTaskInfo> groupedTasks =
                mRecentTasksControllerReal.generateList(List.of(),
                        "test_empty_desks_no_actual_desks");

        // Verification: Should return an empty list because there are no tasks and no desks
        assertTrue("Expected empty list when multiple desktops enabled and there is no desks",
                groupedTasks.isEmpty());
    }

    public void getRecentTask_transparentAppInDesktopTask_addedToSameDesktopTask() {
        RecentTaskInfo task1 = makeTaskInfo(1);
        task1.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        RecentTaskInfo task2 = makeTaskInfo(2);
        RecentTaskInfo task3 = makeTaskInfo(3);
        RecentTaskInfo task4 = makeTaskInfo(4);
        setRawList(task1, task2, task3, task4);

        int deskId = 1;
        when(mDesktopRepository.getActiveDeskId(anyInt())).thenReturn(deskId);
        when(mDesktopModeCompatPolicy.isTransparentOverlay(task1)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(2)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(2)).thenReturn(deskId);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        assertThat(recentTasks).hasSize(3);

        GroupedTaskInfo fullscreenGroup1 = recentTasks.get(0);
        assertThat(fullscreenGroup1.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup1.getTaskInfoList().get(0)).isEqualTo(task3);

        GroupedTaskInfo fullscreenGroup2 = recentTasks.get(1);
        assertThat(fullscreenGroup2.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup2.getTaskInfoList().get(0)).isEqualTo(task4);

        GroupedTaskInfo deskGroup = recentTasks.get(2);
        assertThat(deskGroup.getDeskId()).isEqualTo(deskId);
        assertThat(deskGroup.isBaseType(TYPE_DESK)).isTrue();
        List<TaskInfo> deskTasks = deskGroup.getTaskInfoList();
        assertThat(deskTasks).hasSize(2);
        assertThat(deskTasks).containsExactly(task1, task2);
    }

    public void getRecentTask_transparentAppNotInExistingDesktopTask_shownAsFullScreenTask() {
        RecentTaskInfo task1 = makeTaskInfo(1);
        task1.isTopActivityTransparent = true;
        RecentTaskInfo task2 = makeTaskInfo(2);
        RecentTaskInfo task3 = makeTaskInfo(3);
        RecentTaskInfo task4 = makeTaskInfo(4);
        setRawList(task1, task2, task3, task4);

        int deskId = 1;
        when(mDesktopRepository.getActiveDeskId(anyInt())).thenReturn(null);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(2)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(2)).thenReturn(deskId);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(3)).thenReturn(deskId);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        assertThat(recentTasks).hasSize(3);

        GroupedTaskInfo fullscreenGroup1 = recentTasks.get(0);
        assertThat(fullscreenGroup1.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup1.getTaskInfoList().get(0)).isEqualTo(task1);

        GroupedTaskInfo fullscreenGroup2 = recentTasks.get(1);
        assertThat(fullscreenGroup2.isBaseType(TYPE_FULLSCREEN)).isTrue();
        assertThat(fullscreenGroup2.getTaskInfoList().get(0)).isEqualTo(task4);

        GroupedTaskInfo deskGroup = recentTasks.get(2);
        assertThat(deskGroup.getDeskId()).isEqualTo(deskId);
        assertThat(deskGroup.isBaseType(TYPE_DESK)).isTrue();
        List<TaskInfo> deskTasks = deskGroup.getTaskInfoList();
        assertThat(deskTasks).hasSize(2);
        assertThat(deskTasks).containsExactly(task2, task3);
    }

    public void getRecentTask_transparentAppInDifferentDesktopTask_notAddedToActiveDesk() {
        RecentTaskInfo task1 = makeTaskInfo(1);
        task1.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        RecentTaskInfo task2 = makeTaskInfo(2);
        RecentTaskInfo task3 = makeTaskInfo(3);
        setRawList(task1, task2, task3);

        int activeDeskId = 1;
        int otherDeskId = 2;
        when(mDesktopRepository.getActiveDeskId(anyInt())).thenReturn(activeDeskId);
        // task1 is a transparent overlay
        when(mDesktopModeCompatPolicy.isTransparentOverlay(task1)).thenReturn(true);
        // task1 belongs to otherDeskId
        when(mDesktopUserRepositories.getCurrent().isActiveTask(1)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(1)).thenReturn(otherDeskId);
        // task2 is on the activeDeskId
        when(mDesktopUserRepositories.getCurrent().isActiveTask(2)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(2)).thenReturn(activeDeskId);
        // task3 is on otherDeskId
        when(mDesktopUserRepositories.getCurrent().isActiveTask(3)).thenReturn(true);
        when(mDesktopUserRepositories.getCurrent().getDeskIdForTask(3)).thenReturn(otherDeskId);

        ArrayList<GroupedTaskInfo> recentTasks =
                mRecentTasksController.getRecentTasks(MAX_VALUE, RECENT_IGNORE_UNAVAILABLE, 0);

        assertThat(recentTasks).hasSize(2);

        GroupedTaskInfo activeDeskGroup = recentTasks.get(0);
        assertThat(activeDeskGroup.getDeskId()).isEqualTo(activeDeskId);
        assertThat(activeDeskGroup.isBaseType(TYPE_DESK)).isTrue();
        assertThat(activeDeskGroup.getTaskInfoList()).containsExactly(task2);

        GroupedTaskInfo otherDeskGroup = recentTasks.get(1);
        assertThat(otherDeskGroup.getDeskId()).isEqualTo(otherDeskId);
        assertThat(otherDeskGroup.isBaseType(TYPE_DESK)).isTrue();
        // task1 should be grouped with task3 because they are on the same non-active desk
        assertThat(otherDeskGroup.getTaskInfoList()).containsExactly(task1, task3);
    }

    /**
     * Helper to create a task with a given task id.
     */
    private RecentTaskInfo makeTaskInfo(int taskId) {
        RecentTaskInfo info = new RecentTaskInfo();
        info.taskId = taskId;
        info.realActivity = new ComponentName("testPackage", "testClass");
        Intent intent = new Intent();
        intent.setComponent(new ComponentName("com." + taskId, "Activity" + taskId));
        info.baseIntent = intent;
        info.lastNonFullscreenBounds = new Rect();
        return info;
    }

    /**
     * Helper to create a desktop wallpaper activity with a given task id.
     */
    private RecentTaskInfo makeDesktopWallpaperTaskInfo(int taskId) {
        RecentTaskInfo info = makeTaskInfo(taskId);
        info.baseIntent.setComponent(DesktopWallpaperActivity.getWallpaperActivityComponent());
        return info;
    }

    /**
     * Helper to create a running task with a given task id.
     */
    private RunningTaskInfo makeRunningTaskInfo(int taskId) {
        return makeRunningTaskInfo(taskId, new ComponentName("com." + taskId, "Activity" + taskId));
    }

    private RunningTaskInfo makeRunningTaskInfo(int taskId, ComponentName intentComponent) {
        RunningTaskInfo info = new RunningTaskInfo();
        info.taskId = taskId;
        info.realActivity = new ComponentName("testPackage", "testClass");
        Intent intent = new Intent();
        intent.setComponent(intentComponent);
        info.baseIntent = intent;
        info.lastNonFullscreenBounds = new Rect();
        return info;
    }

    private RunningTaskInfo makeDesktopWallpaperActivityTaskInfo(int taskId) {
        return makeRunningTaskInfo(taskId, new ComponentName(SYSTEM_UI_PACKAGE_NAME,
                DesktopWallpaperActivity.class.getName()));
    }

    /**
     * Helper to set the raw task list on the controller.
     */
    private void setRawList(RecentTaskInfo... tasks) {
        doReturn(Arrays.asList(tasks)).when(mActivityTaskManager).getRecentTasks(anyInt(), anyInt(),
                anyInt());
    }

    /**
     * Asserts that the recent tasks matches the given task ids.
     * TODO(346588978): Separate out specific split verification during the iteration below
     *
     * @param expectedTaskIds a list of expected grouped task ids (itself a list of ints)
     */
    private void assertGroupedTasksListEquals(List<GroupedTaskInfo> groupedTasks,
            List<List<Integer>> expectedTaskIds) {
        List<List<Integer>> foundTaskIds = new ArrayList<>();
        for (int i = 0; i < groupedTasks.size(); i++) {
            GroupedTaskInfo groupedTask = groupedTasks.get(i);
            List<Integer> groupedTaskIds = groupedTask.getTaskInfoList().stream()
                    .map(taskInfo -> taskInfo.taskId)
                    .toList();
            foundTaskIds.add(groupedTaskIds);

            if (groupedTask.isBaseType(TYPE_SPLIT)) {
                assertNotNull(groupedTask.getSplitBounds());
                int leftTopTaskId = groupedTask.getSplitBounds().leftTopTaskId;
                int bottomRightTaskId = groupedTask.getSplitBounds().rightBottomTaskId;
                // Unclear if pairs are ordered by split position, most likely not.
                assertTrue(leftTopTaskId == groupedTaskIds.getFirst()
                        || leftTopTaskId == groupedTaskIds.getLast());
                assertTrue(bottomRightTaskId == groupedTaskIds.getFirst()
                        || bottomRightTaskId == groupedTaskIds.getLast());
            }
        }
        List<Integer> flattenedExpectedTaskIds = expectedTaskIds.stream()
                .flatMap(List::stream)
                .toList();
        List<Integer> flattenedFoundTaskIds = foundTaskIds.stream()
                .flatMap(List::stream)
                .toList();
        assertEquals("Expected: "
                        + flattenedExpectedTaskIds.stream().map(String::valueOf).collect(joining())
                        + " Received: "
                        + flattenedFoundTaskIds.stream().map(String::valueOf).collect(joining()),
                flattenedExpectedTaskIds,
                flattenedFoundTaskIds);
    }

    @Test
    public void onUserChanged_differentUserRepository_updatesListeners() {
        final DesktopRepository repoUser11 = mock(DesktopRepository.class);
        when(repoUser11.getUserId()).thenReturn(11);
        when(mDesktopUserRepositories.getProfile(11)).thenReturn(repoUser11);

        mRecentTasksControllerReal.onUserChanged(11, mContext);
        mMainExecutor.flushAll();

        verify(mDesktopRepository).removeActiveTasksListener(mRecentTasksControllerReal);
        verify(mDesktopRepository).removeDeskChangeListener(mRecentTasksControllerReal);
        verify(repoUser11).addActiveTaskListener(mRecentTasksControllerReal);
        verify(repoUser11).addDeskChangeListener(eq(mRecentTasksControllerReal), any());
    }

    @Test
    @DisableFlags(Flags.FLAG_TRAMPOLINE_LAUNCH_TASK_CLEANUP)
    public void onRecentTaskRemovedForAddTask_taskVisible_removesTask() {
        when(mDesktopRepository.isVisibleTask(/* taskId= */ 1)).thenReturn(true);
        mRecentTasksControllerReal.onRecentTaskRemovedForAddTask(/* taskId= */ 1);
        verify(mDesktopRepository).removeTask(/* taskId= */ 1);
    }

    @Test
    @DisableFlags(Flags.FLAG_TRAMPOLINE_LAUNCH_TASK_CLEANUP)
    public void onRecentTaskRemovedForAddTask_taskInvisible_removesTask() {
        when(mDesktopRepository.isVisibleTask(/* taskId= */ 1)).thenReturn(false);
        mRecentTasksControllerReal.onRecentTaskRemovedForAddTask(/* taskId= */ 1);
        verify(mDesktopRepository).removeTask(/* taskId= */ 1);
    }

    @Test
    @EnableFlags(Flags.FLAG_TRAMPOLINE_LAUNCH_TASK_CLEANUP)
    public void onRecentTaskRemovedForAddTask_cleanupFlagEnabled_taskVisible_doesNotRemoveTask() {
        when(mDesktopRepository.isVisibleTask(/* taskId= */ 1)).thenReturn(true);
        mRecentTasksControllerReal.onRecentTaskRemovedForAddTask(/* taskId= */ 1);
        verify(mDesktopRepository, never()).removeTask(/* taskId= */ 1);
    }

    @Test
    @EnableFlags(Flags.FLAG_TRAMPOLINE_LAUNCH_TASK_CLEANUP)
    public void onRecentTaskRemovedForAddTask_cleanupFlagEnabled_taskInvisible_removesTask() {
        when(mDesktopRepository.isVisibleTask(/* taskId= */ 1)).thenReturn(false);
        mRecentTasksControllerReal.onRecentTaskRemovedForAddTask(/* taskId= */ 1);
        verify(mDesktopRepository).removeTask(/* taskId= */ 1);
    }

    @Test
    public void testSetBinderDiedCallback_setsReusableCallback() {
        Runnable callback = mock(Runnable.class);

        mRecentTasksControllerReal.setBinderDiedCallback(callback);
        mRecentTasksControllerReal.onBinderDied();

        verify(callback, times(1)).run();

        mRecentTasksControllerReal.onBinderDied();

        verify(callback, times(2)).run();
    }

    @Test
    public void testSetBinderDiedCallback_onlySetsLatestCallback() {
        Runnable firstCallback = mock(Runnable.class);
        Runnable secondCallback = mock(Runnable.class);

        mRecentTasksControllerReal.setBinderDiedCallback(firstCallback);
        mRecentTasksControllerReal.onBinderDied();

        verify(firstCallback, times(1)).run();
        verifyNoInteractions(secondCallback);

        mRecentTasksControllerReal.setBinderDiedCallback(secondCallback);
        mRecentTasksControllerReal.onBinderDied();

        verifyNoMoreInteractions(firstCallback);
        verify(secondCallback, times(1)).run();
    }

    @Test
    public void testFindTask_taskId_taskVisible_returnsTask() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.isVisible = true;
        setRawList(t1);

        assertNotNull(mRecentTasksControllerReal.findTask(1));
        assertEquals(t1, mRecentTasksControllerReal.findTask(1));
    }

    @Test
    public void testFindTask_taskId_taskInvisible_returnsTask() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.isVisible = false;
        setRawList(t1);

        assertNotNull(mRecentTasksControllerReal.findTask(1));
        assertEquals(t1, mRecentTasksControllerReal.findTask(1));
    }

    @Test
    public void testFindTaskInBackground_taskId_taskVisible_returnsNull() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.isVisible = true;
        setRawList(t1);

        assertNull(mRecentTasksControllerReal.findTaskInBackground(1));
    }

    @Test
    public void testFindTaskInBackground_taskId_taskInvisible_returnsTask() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.isVisible = false;
        setRawList(t1);

        assertNotNull(mRecentTasksControllerReal.findTaskInBackground(1));
        assertEquals(t1, mRecentTasksControllerReal.findTaskInBackground(1));
    }

    @Test
    public void testFindTaskInBackground_componentName_taskVisible_returnsNull() {
        RecentTaskInfo t1 = makeTaskInfo(1);
        t1.isVisible = true;
        setRawList(t1);

        assertNull(mRecentTasksControllerReal.findTaskInBackground(
                t1.baseIntent.getComponent(), t1.userId, null));
    }
}