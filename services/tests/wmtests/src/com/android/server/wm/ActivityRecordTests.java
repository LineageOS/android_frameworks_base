/*
 * Copyright (C) 2018 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.wm;

import static android.app.AppOpsManager.MODE_ALLOWED;
import static android.app.AppOpsManager.OP_PICTURE_IN_PICTURE;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.content.pm.ActivityInfo.CONFIG_COLOR_MODE;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD;
import static android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN;
import static android.content.pm.ActivityInfo.CONFIG_NAVIGATION;
import static android.content.pm.ActivityInfo.CONFIG_ORIENTATION;
import static android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT;
import static android.content.pm.ActivityInfo.FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES;
import static android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE;
import static android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE;
import static android.content.pm.ActivityInfo.CONFIG_TOUCHSCREEN;
import static android.content.pm.ActivityInfo.FLAG_SUPPORTS_PICTURE_IN_PICTURE;
import static android.content.pm.ActivityInfo.LOCK_TASK_LAUNCH_MODE_ALWAYS;
import static android.content.pm.ActivityInfo.LOCK_TASK_LAUNCH_MODE_DEFAULT;
import static android.content.pm.ActivityInfo.LOCK_TASK_LAUNCH_MODE_IF_ALLOWLISTED;
import static android.content.pm.ActivityInfo.LOCK_TASK_LAUNCH_MODE_NEVER;
import static android.content.pm.ActivityInfo.PERSIST_ACROSS_REBOOTS;
import static android.content.pm.ActivityInfo.RESIZE_MODE_RESIZEABLE;
import static android.content.pm.ActivityInfo.RESIZE_MODE_UNRESIZEABLE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_BEHIND;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSET;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
import static android.content.pm.ActivityInfo.SIZE_CONFIG_MASK;
import static android.content.pm.ActivityInfo.SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE;
import static android.content.pm.ApplicationInfo.CATEGORY_GAME;
import static android.content.pm.ApplicationInfo.CATEGORY_SOCIAL;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.content.res.Configuration.UI_MODE_TYPE_DESK;
import static android.os.InputConstants.DEFAULT_DISPATCHING_TIMEOUT_MILLIS;
import static android.os.Process.NOBODY_UID;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW;
import static android.view.WindowManager.LayoutParams.FIRST_SUB_WINDOW;
import static android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD;
import static android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_STARTING;
import static android.view.WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
import static android.view.WindowManager.TRANSIT_PIP;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_LEGACY_SPLASH_SCREEN;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyBoolean;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.atLeast;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doCallRealMethod;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.eq;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.reset;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.times;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.server.wm.ActivityRecord.FINISH_RESULT_CANCELLED;
import static com.android.server.wm.ActivityRecord.FINISH_RESULT_REMOVED;
import static com.android.server.wm.ActivityRecord.FINISH_RESULT_REQUESTED;
import static com.android.server.wm.ActivityRecord.LAUNCH_SOURCE_TYPE_HOME;
import static com.android.server.wm.ActivityRecord.State.DESTROYED;
import static com.android.server.wm.ActivityRecord.State.DESTROYING;
import static com.android.server.wm.ActivityRecord.State.FINISHING;
import static com.android.server.wm.ActivityRecord.State.INITIALIZING;
import static com.android.server.wm.ActivityRecord.State.PAUSED;
import static com.android.server.wm.ActivityRecord.State.PAUSING;
import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.ActivityRecord.State.STARTED;
import static com.android.server.wm.ActivityRecord.State.STOPPED;
import static com.android.server.wm.ActivityRecord.State.STOPPING;
import static com.android.server.wm.ActivityTaskManagerService.INSTRUMENTATION_KEY_DISPATCHING_TIMEOUT_MILLIS;
import static com.android.server.wm.TaskFragment.TASK_FRAGMENT_VISIBILITY_INVISIBLE;
import static com.android.server.wm.TaskFragment.TASK_FRAGMENT_VISIBILITY_VISIBLE;
import static com.android.server.wm.TaskFragment.TASK_FRAGMENT_VISIBILITY_VISIBLE_BEHIND_TRANSLUCENT;
import static com.android.server.wm.WindowContainer.POSITION_TOP;
import static com.android.window.flags.Flags.FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AppOpsManager;
import android.app.HandoffActivityData;
import android.app.HandoffActivityParams;
import android.app.IRequestFinishCallback;
import android.app.PictureInPictureParams;
import android.app.servertransaction.ActivityConfigurationChangeItem;
import android.app.servertransaction.ClientTransaction;
import android.app.servertransaction.ClientTransactionItem;
import android.app.servertransaction.DestroyActivityItem;
import android.app.servertransaction.PauseActivityItem;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.provider.DeviceConfig;
import android.util.MutableBoolean;
import android.view.DisplayInfo;
import android.view.IRemoteAnimationFinishedCallback;
import android.view.IRemoteAnimationRunner.Stub;
import android.view.RemoteAnimationAdapter;
import android.view.RemoteAnimationTarget;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.window.SplashScreenView;
import android.window.TaskSnapshot;
import android.window.TransitionInfo;

import androidx.test.filters.MediumTest;

import com.android.internal.R;
import com.android.server.LocalServices;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.wm.ActivityRecord.State;
import com.android.server.wm.utils.StubOrganizer;
import com.android.window.flags.Flags;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Tests for the {@link ActivityRecord} class.
 *
 * Build/Install/Run:
 *  atest WmTests:ActivityRecordTests
 */
@MediumTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class ActivityRecordTests extends WindowTestsBase {

    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private final VirtualDeviceManagerInternal mVirtualDeviceManagerInternal =
            mock(VirtualDeviceManagerInternal.class);

    private final String mPackageName = getInstrumentation().getTargetContext().getPackageName();

    private static final int ORIENTATION_CONFIG_CHANGES =
            CONFIG_ORIENTATION | CONFIG_SCREEN_LAYOUT | CONFIG_SCREEN_SIZE
                    | CONFIG_SMALLEST_SCREEN_SIZE;

    @Before
    public void setUp() throws Exception {
        setBooted(mAtm);
        // Because the booted state is set, avoid starting real home if there is no task.
        doReturn(false).when(mRootWindowContainer).resumeHomeActivity(any(), anyString(), any());
        // Do not execute the transaction, because we can't verify the parameter after it recycles.
        doReturn(true).when(mClientLifecycleManager).scheduleTransaction(any());

        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
    }

    private TestStartingWindowOrganizer registerTestStartingWindowOrganizer() {
        return new TestStartingWindowOrganizer(mAtm, mDisplayContent);
    }

    @Test
    public void testTaskFragmentCleanupOnClearingTask() {
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task task = activity.getTask();
        final TaskFragment taskFragment = activity.getTaskFragment();
        activity.onParentChanged(null /*newParent*/, task);
        verify(taskFragment).cleanUpActivityReferences(any());
    }

    @Test
    public void testTaskFragmentCleanupOnActivityRemoval() {
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task task = activity.getTask();
        final TaskFragment taskFragment = activity.getTaskFragment();
        task.removeChild(activity);
        verify(taskFragment).cleanUpActivityReferences(any());
    }

    @Test
    public void testRootTaskCleanupOnTaskRemoval() {
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task task = activity.getTask();
        final Task rootTask = activity.getRootTask();
        rootTask.removeChild(task, null /*reason*/);
        // parentTask should be gone on task removal.
        assertNull(mAtm.mRootWindowContainer.getRootTask(rootTask.mTaskId));
    }

    @Test
    public void testRemoveChildWithOverlayActivity() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final ActivityRecord overlayActivity = new ActivityBuilder(mAtm).setTask(task).build();
        overlayActivity.setTaskOverlay(true);
        final ActivityRecord overlayActivity2 = new ActivityBuilder(mAtm).setTask(task).build();
        overlayActivity2.setTaskOverlay(true);

        task.removeChild(overlayActivity2, "test");
        verify(mSupervisor, never()).removeTask(any(), anyBoolean(), anyBoolean(), any());
    }

    @Test
    public void testNoCleanupMovingActivityInSameStack() {
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task rootTask = activity.getRootTask();
        final Task newTask = createTaskInRootTask(rootTask, 0 /* userId */);
        activity.reparent(newTask, 0, null /*reason*/);
        verify(rootTask, times(0)).cleanUpActivityReferences(any());
    }

    @Test
    public void testPausingWhenVisibleFromStopped() throws Exception {
        final ActivityRecord activity = createActivityWithTask();
        final MutableBoolean pauseFound = new MutableBoolean(false);
        doAnswer((InvocationOnMock invocationOnMock) -> {
            final ClientTransaction transaction = invocationOnMock.getArgument(0);
            final List<ClientTransactionItem> items = transaction.getTransactionItems();
            for (ClientTransactionItem item : items) {
                if (item instanceof PauseActivityItem) {
                    pauseFound.value = true;
                    break;
                }
            }
            return true;
        }).when(mClientLifecycleManager).scheduleTransaction(any());

        activity.setState(STOPPED, "testPausingWhenVisibleFromStopped");

        // The activity is in the focused stack so it should be resumed.
        activity.makeVisibleIfNeeded(null /* starting */, true /* reportToClient */);
        assertTrue(activity.isState(RESUMED));
        assertFalse(pauseFound.value);

        // Make the activity non focusable
        activity.setState(STOPPED, "testPausingWhenVisibleFromStopped");
        doReturn(false).when(activity).isFocusable();

        // If the activity is not focusable, it should move to paused.
        activity.makeVisibleIfNeeded(null /* starting */, true /* reportToClient */);
        mClientLifecycleManager.dispatchPendingTransactions();

        assertTrue(activity.isState(PAUSING));
        assertTrue(pauseFound.value);

        // Make sure that the state does not change for current non-stopping states.
        activity.setState(INITIALIZING, "testPausingWhenVisibleFromStopped");
        doReturn(true).when(activity).isFocusable();

        activity.makeVisibleIfNeeded(null /* starting */, true /* reportToClient */);

        assertTrue(activity.isState(INITIALIZING));

        // Make sure the state does not change if we are not the current top activity.
        activity.setState(STOPPED, "testPausingWhenVisibleFromStopped behind");

        final Task task = activity.getTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(task).build();
        task.mTranslucentActivityWaiting = topActivity;
        activity.makeVisibleIfNeeded(null /* starting */, true /* reportToClient */);
        assertTrue(activity.isState(STARTED));

        task.mTranslucentActivityWaiting = null;
        topActivity.setOccludesParent(false);
        activity.setState(STOPPED, "testPausingWhenVisibleFromStopped behind non-opaque");
        activity.makeVisibleIfNeeded(null /* starting */, true /* reportToClient */);
        assertTrue(activity.isState(STARTED));
    }

    private void ensureActivityConfiguration(ActivityRecord activity) {
        activity.ensureActivityConfiguration();
    }

    @Test
    public void testCanBeLaunchedOnDisplay() {
        mAtm.mSupportsMultiWindow = true;
        final ActivityRecord activity = new ActivityBuilder(mAtm).build();

        // An activity can be launched on default display.
        assertTrue(activity.canBeLaunchedOnDisplay(DEFAULT_DISPLAY));
        // An activity cannot be launched on a non-existent display.
        assertFalse(activity.canBeLaunchedOnDisplay(Integer.MAX_VALUE));
    }

    @Test
    public void testsApplyOptionsLocked() {
        final ActivityRecord activity = createActivityWithTask();
        ActivityOptions activityOptions = ActivityOptions.makeBasic();

        // Set and apply options for ActivityRecord. Pending options should be cleared
        activity.updateOptionsLocked(activityOptions);
        activity.applyOptionsAnimation();
        assertNull(activity.getOptions());

        // Set options for two ActivityRecords in same Task. Apply one ActivityRecord options.
        // Pending options should be cleared for both ActivityRecords
        ActivityRecord activity2 = new ActivityBuilder(mAtm).setTask(activity.getTask()).build();
        activity2.updateOptionsLocked(activityOptions);
        activity.updateOptionsLocked(activityOptions);
        activity.applyOptionsAnimation();
        assertNull(activity.getOptions());
        assertNull(activity2.getOptions());

        // Set options for two ActivityRecords in separate Tasks. Apply one ActivityRecord options.
        // Pending options should be cleared for only ActivityRecord that was applied
        activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.updateOptionsLocked(activityOptions);
        activity.updateOptionsLocked(activityOptions);
        activity.applyOptionsAnimation();
        assertNull(activity.getOptions());
        assertNotNull(activity2.getOptions());
    }

    @Test
    public void testNewOverrideConfigurationIncrementsSeq() {
        final ActivityRecord activity = createActivityWithTask();
        final Configuration newConfig = new Configuration();

        final int prevSeq = activity.getMergedOverrideConfiguration().seq;
        activity.onRequestedOverrideConfigurationChanged(newConfig);
        assertEquals(prevSeq + 1, activity.getMergedOverrideConfiguration().seq);
    }

    @Test
    public void testNewParentConfigurationIncrementsSeq() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final Configuration newConfig = new Configuration(
                task.getRequestedOverrideConfiguration());
        newConfig.orientation = newConfig.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;

        final int prevSeq = activity.getMergedOverrideConfiguration().seq;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        assertEquals(prevSeq + 1, activity.getMergedOverrideConfiguration().seq);
    }

    @Test
    public void testSetsRelaunchReason_NotDragResizing() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        task.onRequestedOverrideConfigurationChanged(task.getConfiguration());
        activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

        activity.info.configChanges &= ~CONFIG_ORIENTATION;
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.orientation = newConfig.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE
                : ORIENTATION_PORTRAIT;
        task.onRequestedOverrideConfigurationChanged(newConfig);

        activity.mRelaunchReason = ActivityTaskManagerService.RELAUNCH_REASON_NONE;

        ensureActivityConfiguration(activity);

        assertEquals(ActivityTaskManagerService.RELAUNCH_REASON_WINDOWING_MODE_RESIZE,
                activity.mRelaunchReason);
    }

    @Test
    public void testSetsRelaunchReason_DragResizing() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        task.onRequestedOverrideConfigurationChanged(task.getConfiguration());
        activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

        activity.info.configChanges &= ~CONFIG_ORIENTATION;
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.orientation = newConfig.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE
                : ORIENTATION_PORTRAIT;
        task.onRequestedOverrideConfigurationChanged(newConfig);

        doReturn(true).when(task).isDragResizing();

        activity.mRelaunchReason = ActivityTaskManagerService.RELAUNCH_REASON_NONE;

        ensureActivityConfiguration(activity);

        assertEquals(ActivityTaskManagerService.RELAUNCH_REASON_FREE_RESIZE,
                activity.mRelaunchReason);
    }

    @Test
    public void testRelaunchClearTopWaitingTranslucent() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        task.onRequestedOverrideConfigurationChanged(task.getConfiguration());
        activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

        activity.info.configChanges &= ~CONFIG_ORIENTATION;
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.orientation = newConfig.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE
                : ORIENTATION_PORTRAIT;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        task.mTranslucentActivityWaiting = activity;
        ensureActivityConfiguration(activity);
        assertNull(task.mTranslucentActivityWaiting);
    }

    @Test
    public void testSetsRelaunchReason_NonResizeConfigChanges() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        task.onRequestedOverrideConfigurationChanged(task.getConfiguration());
        activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

        activity.info.configChanges &= ~ActivityInfo.CONFIG_FONT_SCALE;
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.fontScale = 5;
        task.onRequestedOverrideConfigurationChanged(newConfig);

        activity.mRelaunchReason =
                ActivityTaskManagerService.RELAUNCH_REASON_WINDOWING_MODE_RESIZE;

        ensureActivityConfiguration(activity);

        assertEquals(ActivityTaskManagerService.RELAUNCH_REASON_NONE,
                activity.mRelaunchReason);
    }

    @Test
    public void testDestroyedActivityNotScheduleConfigChanged() throws RemoteException {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setConfigChanges(CONFIG_ORIENTATION)
                .build();
        final Task task = activity.getTask();
        activity.setState(DESTROYED, "Testing");
        clearInvocations(mClientLifecycleManager);

        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.orientation = newConfig.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE
                : ORIENTATION_PORTRAIT;
        task.onRequestedOverrideConfigurationChanged(newConfig);

        ensureActivityConfiguration(activity);

        verify(mClientLifecycleManager, never())
                .scheduleTransactionItem(any(), isA(ActivityConfigurationChangeItem.class));
    }

    @Test
    public void testDeskModeChange_resourceConfig_doesNotRelaunch() throws RemoteException {
        mWm.mSkipActivityRelaunchWhenDocking = true;

        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();
        // Clear out any calls to scheduleTransaction from launching the activity.
        reset(mClientLifecycleManager);

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        // Send a desk UI mode config update.
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.uiMode |= UI_MODE_TYPE_DESK;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        // The activity shouldn't start relaunching since it doesn't have any desk resources.
        assertFalse(activity.isRelaunching());
        // The activity configuration ui mode should match.
        final var activityConfig = activity.getConfiguration();
        assertEquals(newConfig.uiMode, activityConfig.uiMode);

        // The configuration change is still sent to the activity, even if it doesn't relaunch.
        final ActivityConfigurationChangeItem expected = new ActivityConfigurationChangeItem(
                activity.token, activityConfig, activity.getActivityWindowInfo(), DEFAULT_DISPLAY);
        verify(mClientLifecycleManager).scheduleTransactionItem(
                eq(activity.app.getThread()), eq(expected));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LESS_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    @EnableCompatChanges(SKIP_ACTIVITY_RECREATION_ON_CONFIG_CHANGE)
    public void testDeskModeChange_compatChange_doesNotRelaunch() throws RemoteException {
        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();
        // Clear out any calls to scheduleTransaction from launching the activity.
        reset(mClientLifecycleManager);

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        // Send a desk UI mode config update.
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.uiMode |= UI_MODE_TYPE_DESK;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        // The activity shouldn't start relaunching since it doesn't have any desk resources.
        assertFalse(activity.isRelaunching());
        // The activity configuration ui mode should match.
        final var activityConfig = activity.getConfiguration();
        assertEquals(newConfig.uiMode, activityConfig.uiMode);

        // The configuration change is still sent to the activity, even if it doesn't relaunch.
        final ActivityConfigurationChangeItem expected = new ActivityConfigurationChangeItem(
                activity.token, activityConfig, activity.getActivityWindowInfo(), DEFAULT_DISPLAY);
        verify(mClientLifecycleManager).scheduleTransactionItem(
                eq(activity.app.getThread()), eq(expected));
    }

    @Test
    public void testDeskModeChange_relaunchesWithDeskResources() {
        mWm.mSkipActivityRelaunchWhenDocking = true;

        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();

        // Activities with desk resources should get relaunched when a UI_MODE_TYPE_DESK change
        // comes in.
        doReturn(true).when(activity).hasDeskResources();

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        // Send a desk UI mode config update.
        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.uiMode |= UI_MODE_TYPE_DESK;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        // The activity will relaunch since it has desk resources.
        assertTrue(activity.isRelaunching());
    }

    @Test
    public void testSetRequestedOrientationUpdatesConfiguration() throws Exception {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setConfigChanges(ORIENTATION_CONFIG_CHANGES)
                .build();
        activity.setState(RESUMED, "Testing");

        activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

        clearInvocations(mClientLifecycleManager);

        // Mimic the behavior that display doesn't handle app's requested orientation.
        final DisplayContent dc = activity.getTask().getDisplayContent();
        doReturn(false).when(dc).onDescendantOrientationChanged(any());
        doReturn(false).when(dc).handlesOrientationChangeFromDescendant(anyInt());

        final int requestedOrientation;
        final int expectedOrientation;
        switch (activity.getConfiguration().orientation) {
            case ORIENTATION_PORTRAIT:
                requestedOrientation = SCREEN_ORIENTATION_LANDSCAPE;
                expectedOrientation = ORIENTATION_LANDSCAPE;
                break;
            case ORIENTATION_LANDSCAPE:
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                expectedOrientation = ORIENTATION_PORTRAIT;
                break;
            default:
                throw new IllegalStateException("Orientation in new config should be either"
                        + "landscape or portrait.");
        }

        final DisplayRotation displayRotation = activity.mDisplayContent.getDisplayRotation();
        spyOn(displayRotation);

        activity.setRequestedOrientation(requestedOrientation);

        final Configuration currentConfig = activity.getConfiguration();
        assertEquals(expectedOrientation, currentConfig.orientation);
        final ActivityConfigurationChangeItem expected = new ActivityConfigurationChangeItem(
                activity.token, currentConfig, activity.getActivityWindowInfo(), DEFAULT_DISPLAY);
        verify(mClientLifecycleManager).scheduleTransactionItem(activity.app.getThread(), expected);
        verify(displayRotation).onSetRequestedOrientation();
    }

    @Test
    public void ignoreRequestedOrientationInFreeformWindows() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_FREEFORM);
        final Rect stableRect = new Rect();
        task.mDisplayContent.getStableRect(stableRect);

        final boolean isScreenPortrait = stableRect.width() <= stableRect.height();
        final Rect bounds = new Rect(stableRect);
        if (isScreenPortrait) {
            // Landscape bounds
            final int newHeight = stableRect.width() - 10;
            bounds.top = stableRect.top + (stableRect.height() - newHeight) / 2;
            bounds.bottom = bounds.top + newHeight;
        } else {
            // Portrait bounds
            final int newWidth = stableRect.height() - 10;
            bounds.left = stableRect.left + (stableRect.width() - newWidth) / 2;
            bounds.right = bounds.left + newWidth;
        }
        task.setBounds(bounds);

        // Requests orientation that's different from its bounds.
        activity.setRequestedOrientation(
                isScreenPortrait ? SCREEN_ORIENTATION_PORTRAIT : SCREEN_ORIENTATION_LANDSCAPE);

        // Asserts it has orientation derived from bounds.
        assertEquals(isScreenPortrait ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT,
                activity.getConfiguration().orientation);
    }

    @Test
    public void ignoreRequestedOrientationForResizableInSplitWindows() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task task = activity.getTask();
        final Task rootTask = activity.getRootTask();
        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        final Rect stableRect = new Rect();
        rootTask.mDisplayContent.getStableRect(stableRect);

        final boolean isScreenPortrait = stableRect.width() <= stableRect.height();
        final Rect bounds = new Rect(stableRect);
        if (isScreenPortrait) {
            // Landscape bounds
            final int newHeight = stableRect.width() - 10;
            bounds.top = stableRect.top + (stableRect.height() - newHeight) / 2;
            bounds.bottom = bounds.top + newHeight;
        } else {
            // Portrait bounds
            final int newWidth = stableRect.height() - 10;
            bounds.left = stableRect.left + (stableRect.width() - newWidth) / 2;
            bounds.right = bounds.left + newWidth;
        }
        task.setBounds(bounds);

        final int activityCurOrientation = activity.getConfiguration().orientation;

        // Requests orientation that's different from its bounds.
        activity.setRequestedOrientation(activityCurOrientation == ORIENTATION_LANDSCAPE
                ? SCREEN_ORIENTATION_PORTRAIT : SCREEN_ORIENTATION_LANDSCAPE);

        // Asserts fixed orientation request is not ignored, and the orientation is changed.
        assertNotEquals(activityCurOrientation, activity.getConfiguration().orientation);
        assertTrue(activity.mAppCompatController.getAspectRatioPolicy()
                .isLetterboxedForFixedOrientationAndAspectRatio());
    }

    @Test
    public void respectRequestedOrientationForNonResizableInSplitWindows() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final TaskDisplayArea tda = mDisplayContent.getDefaultTaskDisplayArea();
        spyOn(tda);
        doReturn(true).when(tda).supportsNonResizableMultiWindow();
        final Task rootTask = mDisplayContent.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        rootTask.setBounds(0, 0, 1000, 500);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setParentTask(rootTask)
                .setCreateTask(true)
                .setOnTop(true)
                .setResizeMode(RESIZE_MODE_UNRESIZEABLE)
                .setScreenOrientation(SCREEN_ORIENTATION_PORTRAIT)
                .build();
        final Task task = activity.getTask();

        // Task in landscape.
        assertEquals(ORIENTATION_LANDSCAPE, task.getConfiguration().orientation);

        // Asserts fixed orientation request is respected, and the orientation is not changed.
        assertEquals(ORIENTATION_PORTRAIT, activity.getConfiguration().orientation);

        // Clear size compat.
        activity.mAppCompatController.getSizeCompatModePolicy().clearSizeCompatMode();
        activity.ensureActivityConfiguration();
        mDisplayContent.sendNewConfiguration();

        // Relaunching the app should still respect the orientation request.
        assertEquals(ORIENTATION_PORTRAIT, activity.getConfiguration().orientation);
        assertTrue(activity.mAppCompatController.getAspectRatioPolicy()
                .isLetterboxedForFixedOrientationAndAspectRatio());
    }

    @Test
    @EnableFlags(Flags.FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES)
    public void testOrientation_allowFixedOrientationForCameraCompatWhenEnabledForAll() {
        final ActivityRecord activity = setupDisplayAndActivityForCameraCompat(
                /* isCameraRunning= */ true, WINDOWING_MODE_FREEFORM);

        // Task in landscape.
        assertEquals(ORIENTATION_LANDSCAPE, activity.getTask().getConfiguration().orientation);
        // The app should be letterboxed.
        assertEquals(ORIENTATION_PORTRAIT, activity.getConfiguration().orientation);
        assertTrue(activity.mAppCompatController.getAspectRatioPolicy()
                .isLetterboxedForFixedOrientationAndAspectRatio());
    }

    @Test
    public void testOrientation_noFixedOrientationForCameraCompatFreeformIfCameraNotRunning() {
        final ActivityRecord activity = setupDisplayAndActivityForCameraCompat(
                /* isCameraRunning= */ false, WINDOWING_MODE_FREEFORM);

        // Task in landscape.
        assertEquals(ORIENTATION_LANDSCAPE, activity.getTask().getConfiguration().orientation);
        // Activity is not letterboxed.
        assertEquals(ORIENTATION_LANDSCAPE, activity.getConfiguration().orientation);
        assertFalse(activity.mAppCompatController.getAspectRatioPolicy()
                .isLetterboxedForFixedOrientationAndAspectRatio());
    }

    @Test
    public void testShouldMakeActive_deferredResume() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(STOPPED, "Testing");

        mSupervisor.beginDeferResume();
        assertEquals(false, activity.shouldMakeActive(null /* activeActivity */));

        mSupervisor.endDeferResume();
        assertEquals(true, activity.shouldMakeActive(null /* activeActivity */));
    }

    @Test
    public void testShouldMakeActive_nonTopVisible() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        ActivityRecord finishingActivity = new ActivityBuilder(mAtm).setTask(task).build();
        finishingActivity.finishing = true;
        ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(task).build();
        activity.setState(STOPPED, "Testing");

        assertEquals(false, activity.shouldMakeActive(null /* activeActivity */));
    }

    @Test
    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    public void testShouldMakeActive_lockedByAppLock_returnsFalse() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(STOPPED, "test");

        final AppLockController appLockController = mWm.mAppLockController;
        spyOn(appLockController);
        doReturn(true).when(appLockController).isActivityLockedByAppLockLocked(activity);

        assertFalse(activity.shouldMakeActive(null /* activeActivity */));
    }

    @Test
    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    public void testShouldMakeActive_notLockedByAppLock_returnsTrue() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(STOPPED, "test");

        final AppLockController appLockController = mWm.mAppLockController;
        spyOn(appLockController);
        doReturn(false).when(appLockController).isActivityLockedByAppLockLocked(activity);

        assertTrue(activity.shouldMakeActive(null /* activeActivity */));
    }

    @Test
    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    public void testMakeActiveIfNeeded_lockedByAppLock_doesNotStart() {
        // Create a task with a translucent top activity and a bottom activity.
        // The bottom activity is not top, so shouldMakeActive returns false.
        // This forces execution into shouldStartActivity().
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord bottomActivity = task.getTopMostActivity();
        new ActivityBuilder(mAtm).setTask(task).setActivityTheme(android.R.style.Theme_Translucent)
                .build();

        bottomActivity.setState(STOPPED, "test");
        bottomActivity.setVisibleRequested(true);

        final AppLockController appLockController = mWm.mAppLockController;
        spyOn(appLockController);
        doReturn(true).when(appLockController).isActivityLockedByAppLockLocked(bottomActivity);

        bottomActivity.makeActiveIfNeeded(null /* activeActivity */);

        assertEquals(STOPPED, bottomActivity.getState());
    }

    @Test
    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    public void testMakeActiveIfNeeded_notLockedByAppLock_starts() {
        // Create a task with a translucent top activity and a bottom activity.
        // The bottom activity is not top, so shouldMakeActive returns false.
        // This forces execution into shouldStartActivity().
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord bottomActivity = task.getTopMostActivity();
        new ActivityBuilder(mAtm).setTask(task).setActivityTheme(android.R.style.Theme_Translucent)
                .build();

        bottomActivity.setState(STOPPED, "test");
        bottomActivity.setVisibleRequested(true);

        final AppLockController appLockController = mWm.mAppLockController;
        spyOn(appLockController);
        doReturn(false).when(appLockController).isActivityLockedByAppLockLocked(bottomActivity);

        bottomActivity.makeActiveIfNeeded(null /* activeActivity */);

        assertEquals(STARTED, bottomActivity.getState());
    }

    @Test
    public void testMakeActiveIfNeeded_Pause_UpdatesProcessInfo() {
        final ActivityRecord activity = createActivityWithTask();
        // Set state to STOPPED so it is eligible to be made active.
        activity.setState(STOPPED, "test");
        // Make the activity non-focusable so that shouldResumeActivity returns false
        // and the execution flows into the shouldPauseActivity block.
        doReturn(false).when(activity).isFocusable();

        spyOn(activity.app);

        activity.makeActiveIfNeeded(null /* activeActivity */);

        // Verify that updateProcessInfo is called with the specific parameters
        // defined in the new makeActiveIfNeeded logic.
        verify(activity.app).updateProcessInfo(
                false /* updateServiceConnectionActivities */,
                true /* activityChange */,
                true /* updateOomAdj */,
                true /* addPendingTopUid */);
    }

    @Test
    public void testShouldResume_stackVisibility() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(STOPPED, "Testing");

        doReturn(TASK_FRAGMENT_VISIBILITY_VISIBLE).when(task).getVisibility(null);
        assertEquals(true, activity.shouldResumeActivity(null /* activeActivity */));

        doReturn(TASK_FRAGMENT_VISIBILITY_VISIBLE_BEHIND_TRANSLUCENT)
                .when(task).getVisibility(null);
        assertEquals(false, activity.shouldResumeActivity(null /* activeActivity */));

        doReturn(TASK_FRAGMENT_VISIBILITY_INVISIBLE).when(task).getVisibility(null);
        assertEquals(false, activity.shouldResumeActivity(null /* activeActivity */));
    }

    @Test
    public void testShouldResumeOrPauseWithResults() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(STOPPED, "Testing");

        ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(task).build();
        activity.addResultLocked(topActivity, "resultWho", 0, 0, new Intent(),
                /* callerToken */ null);
        topActivity.finishing = true;

        doReturn(TASK_FRAGMENT_VISIBILITY_VISIBLE).when(task).getVisibility(null);
        assertEquals(true, activity.shouldResumeActivity(null /* activeActivity */));
        assertEquals(false, activity.shouldPauseActivity(null /*activeActivity */));
    }

    @Test
    public void testPushConfigurationWhenLaunchTaskBehind() throws Exception {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setLaunchTaskBehind(true)
                .setConfigChanges(ORIENTATION_CONFIG_CHANGES)
                .build();
        final Task task = activity.getTask();
        activity.setState(STOPPED, "Testing");

        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        try {
            clearInvocations(mClientLifecycleManager);
            doReturn(false).when(stack).isTranslucent(any());
            assertTrue(task.shouldBeVisible(null /* starting */));

            activity.setLastReportedConfiguration(new Configuration(), activity.getConfiguration());

            final Configuration newConfig = new Configuration(activity.getConfiguration());
            final int shortSide = newConfig.screenWidthDp == newConfig.screenHeightDp
                    // To avoid the case where it is always portrait because of width == height.
                    ? newConfig.screenWidthDp - 1
                    : Math.min(newConfig.screenWidthDp, newConfig.screenHeightDp);
            final int longSide = Math.max(newConfig.screenWidthDp, newConfig.screenHeightDp);
            if (newConfig.orientation == ORIENTATION_PORTRAIT) {
                newConfig.orientation = ORIENTATION_LANDSCAPE;
                newConfig.screenWidthDp = longSide;
                newConfig.screenHeightDp = shortSide;
            } else {
                newConfig.orientation = ORIENTATION_PORTRAIT;
                newConfig.screenWidthDp = shortSide;
                newConfig.screenHeightDp = longSide;
            }

            task.onConfigurationChanged(newConfig);

            activity.ensureActivityConfiguration(true /* ignoreVisibility */);

            final ActivityConfigurationChangeItem expected = new ActivityConfigurationChangeItem(
                    activity.token, activity.getConfiguration(), activity.getActivityWindowInfo(),
                    DEFAULT_DISPLAY);
            verify(mClientLifecycleManager).scheduleTransactionItem(
                    activity.app.getThread(), expected);
        } finally {
            stack.getDisplayArea().removeChild(stack);
        }
    }

    @Test
    public void testShouldStartWhenMakeClientActive() {
        final ActivityRecord activity = createActivityWithTask();
        ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(activity.getTask()).build();
        topActivity.setOccludesParent(false);
        // The requested occluding state doesn't affect whether it can decide orientation.
        assertTrue(topActivity.providesOrientation());
        activity.setState(STOPPED, "Testing");
        activity.setVisibility(true);
        activity.makeActiveIfNeeded(null /* activeActivity */);
        assertEquals(STARTED, activity.getState());
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testSetHandoffEnabled() {
        ActivityTaskManagerInternal.HandoffEnablementListener handoffEnablementListener =
                mock(ActivityTaskManagerInternal.HandoffEnablementListener.class);

        // Verify that Handoff is disabled by default on the ActivityRecord.
        mAtm.getAtmInternal().registerHandoffEnablementListener(handoffEnablementListener);
        final ActivityRecord activity = createActivityWithTask();
        assertFalse(activity.isHandoffEnabled());
        assertNull(activity.getHandoffActivityParams());

        // Set params for Handoff, verify this is recorded on the ActivityRecord.
        HandoffActivityParams handoffEnabledParams =
                new HandoffActivityParams.Builder()
                        .setAllowHandoffWithoutPackageInstalled(true)
                        .build();
        activity.setHandoffEnabled(true, handoffEnabledParams);
        verify(handoffEnablementListener).onHandoffEnabledChanged(activity.getRootTaskId(), true);
        assertTrue(activity.isHandoffEnabled());
        assertEquals(handoffEnabledParams, activity.getHandoffActivityParams());

        // Disable Handoff, verify params are null.
        activity.setHandoffEnabled(false, handoffEnabledParams);
        verify(handoffEnablementListener).onHandoffEnabledChanged(activity.getRootTaskId(), false);
        assertFalse(activity.isHandoffEnabled());
        assertNull(activity.getHandoffActivityParams());
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testClientControllerCanModifyHandoffStatus() {
        // Create a new task, verify Handoff is disabled by default.
        final ActivityRecord activity = createActivityWithTask();
        assertFalse(activity.isHandoffEnabled());
        HandoffActivityParams params =
                mAtm.mActivityClientController.getHandoffActivityParams(activity.token);
        assertNull(params);

        // Enable Handoff, verify the params are set.
        HandoffActivityParams handoffEnabledParams = new HandoffActivityParams.Builder()
                .setAllowHandoffWithoutPackageInstalled(true)
                .build();
        mAtm
            .mActivityClientController
            .setHandoffEnabled(activity.token, true, handoffEnabledParams);
        assertTrue(activity.isHandoffEnabled());
        assertEquals(
                handoffEnabledParams,
                mAtm.mActivityClientController.getHandoffActivityParams(
                        activity.token));
    }

    @Test
    public void testTakeSceneTransitionInfo() {
        final ActivityRecord activity = createActivityWithTask();
        ActivityOptions opts = ActivityOptions.makeRemoteAnimation(
                new RemoteAnimationAdapter(new Stub() {

                    @Override
                    public void onAnimationStart(@WindowManager.TransitionOldType int transit,
                            RemoteAnimationTarget[] apps,
                            RemoteAnimationTarget[] wallpapers,
                            RemoteAnimationTarget[] nonApps,
                            IRemoteAnimationFinishedCallback finishedCallback) {
                    }

                    @Override
                    public void onAnimationCancelled() {
                    }
                }, 0, 0));
        activity.updateOptionsLocked(opts);
        // Ensure the SceneTransitionInfo is null (since the ActivityOptions is for remote
        // animation and AR#takeSceneTransitionInfo also clear the AR#mPendingOptions
        assertNull(activity.takeSceneTransitionInfo());
        assertNull(activity.getOptions());
    }

    @Test
    public void testCanLaunchHomeActivityFromChooser() {
        ComponentName chooserComponent = ComponentName.unflattenFromString(
                Resources.getSystem().getString(R.string.config_chooserActivity));
        ActivityRecord chooserActivity = new ActivityBuilder(mAtm).setComponent(
                chooserComponent).build();
        assertThat(chooserActivity.canLaunchHomeActivity(NOBODY_UID, chooserActivity)).isTrue();
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_DEFAULT_HOME_ACTIVITY_TYPE_CLASSIFICATION)
    @Test
    public void testIsDefaultHome() {
        final ComponentName homeComponent = new ComponentName("com.test.home",
                "com.test.home.HomeActivity");
        doReturn(true).when(mRootWindowContainer).isDefaultHome(eq(homeComponent), anyInt());

        final ActivityRecord activity = new ActivityBuilder(mAtm).setComponent(
                homeComponent).build();
        assertTrue(activity.isDefaultHome());
        assertEquals(ACTIVITY_TYPE_HOME, activity.getActivityType());
    }

    @Test
    public void testCanLaunchHomeActivityFromIntentForwarder() {
        final ComponentName forwarderComponent = new ComponentName("android",
                com.android.internal.app.IntentForwarderActivity.FORWARD_INTENT_TO_PARENT);
        final ActivityRecord forwarderActivity = new ActivityBuilder(mAtm).setComponent(
                forwarderComponent).build();
        assertThat(forwarderActivity.canLaunchHomeActivity(NOBODY_UID, forwarderActivity)).isTrue();
    }

    @Test
    public void testIntentForwarderNotClassifiedAsHome() {
        final ComponentName forwarderComponent = new ComponentName("android",
                com.android.internal.app.IntentForwarderActivity.FORWARD_INTENT_TO_PARENT);
        final Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        // Set the component in order to prevent NPE while building the ActivityRecord. This
        // won't result in mComponentSpecified=true.
        intent.setComponent(forwarderComponent);
        final ActivityRecord forwarderActivity = new ActivityBuilder(mAtm)
                .setIntent(intent)
                .setComponent(forwarderComponent)
                .build();
        // Verifies that the Activity type is still undefined.
        assertThat(forwarderActivity.getActivityType()).isEqualTo(ACTIVITY_TYPE_UNDEFINED);
    }

    /**
     * Verify that an {@link ActivityRecord} reports that it has saved state after creation, and
     * that it is cleared after activity is resumed.
     */
    @Test
    public void testHasSavedState() {
        final ActivityRecord activity = createActivityWithTask();
        assertTrue(activity.hasSavedState());

        ActivityRecord.activityResumedLocked(activity.token, false /* handleSplashScreenExit */);
        assertFalse(activity.hasSavedState());
        assertNull(activity.getSavedState());
    }

    /** Verify the behavior of {@link ActivityRecord#setSavedState(Bundle)}. */
    @Test
    public void testUpdateSavedState() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setSavedState(null /* savedState */);
        assertFalse(activity.hasSavedState());
        assertNull(activity.getSavedState());

        final Bundle savedState = new Bundle();
        savedState.putString("test", "string");
        activity.setSavedState(savedState);
        assertTrue(activity.hasSavedState());
        assertEquals(savedState, activity.getSavedState());
    }

    @Test
    public void testSetHandoffEnabled_clearsHandoffActivityData() {
        final ActivityRecord activity = createActivityWithTask();
        final HandoffActivityData handoffActivityData = new HandoffActivityData.Builder(
                new ComponentName("pkg", "cls")).build();
        activity.setHandoffEnabled(true, null);
        activity.setHandoffActivityData(handoffActivityData);
        assertEquals(handoffActivityData, activity.getHandoffActivityData());
        activity.setHandoffEnabled(false, null);
        assertNull(activity.getHandoffActivityData());
    }

    @Test
    public void testSetHandoffActivityData_doesNotSetIfHandoffDisabled() {
        final ActivityRecord activity = createActivityWithTask();
        final HandoffActivityData handoffActivityData = new HandoffActivityData.Builder(
                new ComponentName("pkg", "cls")).build();
        activity.setHandoffActivityData(handoffActivityData);
        activity.setHandoffEnabled(false, null);
        assertNull(activity.getHandoffActivityData());
    }

    /** Verify the correct updates of saved state when activity client reports stop. */
    @Test
    public void testUpdateSavedState_activityStopped() {
        final ActivityRecord activity = createActivityWithTask();
        final Bundle savedState = new Bundle();
        savedState.putString("test", "string");
        final HandoffActivityData handoffActivityData = new HandoffActivityData.Builder(
                new ComponentName("pkg", "cls")).build();
        final PersistableBundle persistentSavedState = new PersistableBundle();
        persistentSavedState.putString("persist", "string");
        activity.setHandoffEnabled(true, null);

        // Set state to STOPPING, or ActivityRecord#activityStoppedLocked() call will be ignored.
        activity.setState(STOPPING, "test");
        activity.activityStopped(savedState, persistentSavedState, handoffActivityData, "desc");
        assertTrue(activity.hasSavedState());
        assertEquals(savedState, activity.getSavedState());
        assertEquals(persistentSavedState, activity.getPersistentSavedState());
        assertEquals(handoffActivityData, activity.getHandoffActivityData());

        // Sending 'null' for saved state can only happen due to timeout, so previously stored saved
        // states should not be overridden.
        activity.setState(STOPPING, "test");
        activity.activityStopped(null /* savedState */, null /* persistentSavedState */,
            null /* handoffActivityData */, "desc");
        assertTrue(activity.hasSavedState());
        assertEquals(savedState, activity.getSavedState());
        assertEquals(persistentSavedState, activity.getPersistentSavedState());
        assertEquals(handoffActivityData, activity.getHandoffActivityData());
    }

    /**
     * Verify that when the root activity of a task is stopped, persistent state provided is saved
     * to its' task.
     */
    @Test
    public void onRootActivityStopped_stateSavedToPackageUpdateManager() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        final Bundle savedState = new Bundle();
        savedState.putString("test", "string");
        final PersistableBundle persistentSavedState = new PersistableBundle();
        persistentSavedState.putString("persist", "string");

        // Set state to STOPPING, or ActivityRecord#activityStoppedLocked() call will be ignored.
        activity.setState(STOPPING, "test");
        activity.activityStopped(savedState, persistentSavedState, null, "desc");
        assertTrue(activity.hasSavedState());
        assertEquals(persistentSavedState,
                mAtm.mPackageUpdateManager.getPersistentStateForTask(activity.getTask(), activity));
    }

    @Test
    public void onActivityStopped_shouldKillPackageAfterUpdateIsTrue_callsProcessToNotify() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = mock(WindowProcessController.class);
        activity.app = wpc;

        // Set state to STOPPING, or ActivityRecord#activityStoppedLocked() call will be ignored.
        activity.setState(STOPPING, "test");
        activity.activityStopped(null, null, null, "desc");

        verify(wpc).onActivityStopped(activity);
    }

    @Test
    public void testReadWindowStyle() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setActivityTheme(
                com.android.frameworks.wmtests.R.style.ActivityWindowStyleTest).build();
        assertTrue(activity.isNoDisplay());
        assertTrue("Fill parent because showWallpaper", activity.mStyleFillsParent);

        final ActivityRecord.WindowStyle style = mAtm.getWindowStyle(
                activity.packageName, activity.info.theme, activity.mUserId);
        assertNotNull(style);
        assertTrue(style.isTranslucent());
        assertTrue(style.isFloating());
        assertTrue(style.showWallpaper());
        assertTrue(style.noDisplay());
        assertTrue(style.disablePreview());
        assertTrue(style.optOutEdgeToEdge());
        assertEquals(1 /* icon_preferred */, style.mSplashScreenBehavior);
        assertEquals(style.noDisplay(), mAtm.mInternal.isNoDisplay(activity.packageName,
                activity.info.theme, activity.mUserId));
    }

    /**
     * Verify that activity finish request is not performed if activity is finishing or is in
     * incorrect state.
     */
    @Test
    public void testFinishActivityIfPossible_cancelled() {
        final ActivityRecord activity = createActivityWithTask();
        // Mark activity as finishing
        activity.finishing = true;
        assertEquals("Duplicate finish request must be ignored", FINISH_RESULT_CANCELLED,
                activity.finishIfPossible("test", false /* oomAdj */));
        assertTrue(activity.finishing);
        assertTrue(activity.isInRootTaskLocked());

        // Remove activity from task
        activity.finishing = false;
        activity.onParentChanged(null /*newParent*/, activity.getTask());
        assertEquals("Activity outside of task/stack cannot be finished", FINISH_RESULT_CANCELLED,
                activity.finishIfPossible("test", false /* oomAdj */));
        assertFalse(activity.finishing);
    }

    /**
     * Verify that activity finish request is placed, but not executed immediately if activity is
     * not ready yet.
     */
    @Test
    public void testFinishActivityIfPossible_requested() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = false;
        assertEquals("Currently resumed activity must be prepared removal", FINISH_RESULT_REQUESTED,
                activity.finishIfPossible("test", false /* oomAdj */));
        assertTrue(activity.finishing);
        assertTrue(activity.isInRootTaskLocked());

        // First request to finish activity must schedule a "destroy" request to the client.
        // Activity must be removed from history after the client reports back or after timeout.
        activity.finishing = false;
        activity.setState(STOPPED, "test");
        assertEquals("Activity outside of task/stack cannot be finished", FINISH_RESULT_REQUESTED,
                activity.finishIfPossible("test", false /* oomAdj */));
        assertTrue(activity.finishing);
        assertTrue(activity.isInRootTaskLocked());
    }

    /**
     * Verify that activity finish request removes activity immediately if it's ready.
     */
    @Test
    public void testFinishActivityIfPossible_removed() {
        final ActivityRecord activity = createActivityWithTask();
        // Prepare the activity record to be ready for immediate removal. It should be invisible and
        // have no process. Otherwise, request to finish it will send a message to client first.
        activity.setState(STOPPED, "test");
        activity.setVisibleRequested(false);
        activity.nowVisible = false;
        // Set process to 'null' to allow immediate removal, but don't call mActivity.setProcess() -
        // this will cause NPE when updating task's process.
        activity.app = null;

        // Put a visible activity on top, so the finishing activity doesn't have to wait until the
        // next activity reports idle to destroy it.
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(true);
        topActivity.nowVisible = true;
        topActivity.setState(RESUMED, "test");

        assertEquals("Activity outside of task/rootTask cannot be finished", FINISH_RESULT_REMOVED,
                activity.finishIfPossible("test", false /* oomAdj */));
        assertTrue(activity.finishing);
        assertFalse(activity.isInRootTaskLocked());
    }

    /**
     * Verify that when finishing the top focused activity on top display, the focus is not
     * adjusted immediately.
     */
    @Test
    public void testFinishActivityIfPossible_topFocusedActivityDoesNotAdjustFocus() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        activity.setState(RESUMED, "test");
        doReturn(true).when(mRootWindowContainer).isTopDisplayFocusedRootTask(any());

        activity.finishIfPossible("test", false /* oomAdj */);

        verify(task, never()).adjustFocusToNextFocusableTask(anyString(), anyBoolean(),
                anyBoolean());
    }

    /**
     * Verify that resumed activity is paused due to finish request.
     */
    @Test
    public void testFinishActivityIfPossible_resumedStartsPausing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = false;
        activity.setState(RESUMED, "test");
        assertEquals("Currently resumed activity must be paused before removal",
                FINISH_RESULT_REQUESTED, activity.finishIfPossible("test", false /* oomAdj */));
        assertEquals(PAUSING, activity.getState());
        verify(activity).setVisibility(eq(false));
    }

    /**
     * Verify that finish request will be completed immediately for non-resumed activity.
     */
    @Test
    public void testFinishActivityIfPossible_nonResumedFinishCompletesImmediately() {
        final ActivityRecord activity = createActivityWithTask();
        final State[] states = {INITIALIZING, STARTED, PAUSED, STOPPING, STOPPED};
        for (State state : states) {
            activity.finishing = false;
            activity.setState(state, "test");
            reset(activity);
            assertEquals("Finish must be requested", FINISH_RESULT_REQUESTED,
                    activity.finishIfPossible("test", false /* oomAdj */));
            verify(activity).completeFinishing(anyString());
        }
    }

    /**
     * Verify that finishing will not be completed in PAUSING state.
     */
    @Test
    public void testFinishActivityIfPossible_pausing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = false;
        activity.setState(PAUSING, "test");
        assertEquals("Finish must be requested", FINISH_RESULT_REQUESTED,
                activity.finishIfPossible("test", false /* oomAdj */));
        verify(activity, never()).completeFinishing(anyString());
    }

    /**
     * Verify that finish request for resumed activity will prepare an app transition but not
     * execute it immediately.
     */
    @Test
    public void testFinishActivityIfPossible_visibleResumedPreparesAppTransition() {
        final ActivityRecord activity = createActivityWithTask();
        clearInvocations(activity.mDisplayContent);
        activity.finishing = false;
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");
        activity.finishIfPossible("test", false /* oomAdj */);

        verify(activity).setVisibility(eq(false));
        assertFalse(mAtm.getTransitionController().getCollectingTransition().allReady());
    }

    /**
     * Verify that finish request for paused activity will prepare and execute an app transition.
     */
    @Test
    public void testFinishActivityIfPossible_visibleNotResumedTransitionReady() {
        final ActivityRecord activity = createActivityWithTask();
        clearInvocations(activity.mDisplayContent);
        activity.finishing = false;
        activity.setVisibleRequested(true);
        activity.setState(PAUSED, "test");
        activity.finishIfPossible("test", false /* oomAdj */);

        verify(activity, atLeast(1)).setVisibility(eq(false));
        assertTrue(mAtm.getTransitionController().getCollectingTransition().allReady());
    }

    /**
     * Verify that finish request for non-visible activity will not prepare any transitions.
     */
    @Test
    @RequiresFlagsDisabled(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testFinishActivityIfPossible_nonVisibleNoAppTransition() {
        registerTestTransitionPlayer();
        spyOn(mRootWindowContainer.mTransitionController);
        mWm.mAnimator.ready();
        final ActivityRecord bottomActivity = createActivityWithTask();
        bottomActivity.setVisibility(false);
        bottomActivity.setState(STOPPED, "test");
        final ActivityRecord activity = createActivityWithTask();
        activity.setVisibleRequested(false);
        activity.setState(STOPPED, "test");

        activity.finishIfPossible("test", false /* oomAdj */);

        assertFalse(activity.inTransition());

        // finishIfPossible -> completeFinishing -> addToFinishingAndWaitForIdle
        // -> resumeFocusedTasksTopActivities
        assertTrue(bottomActivity.isState(RESUMED));
        assertTrue(bottomActivity.isVisible());
        verify(mRootWindowContainer.mTransitionController).onVisibleWithoutCollectingTransition(
                eq(bottomActivity), any());
        clearInvocations(mTransaction);
        waitUntilWindowAnimatorIdle();
        verify(mTransaction).setVisibility(bottomActivity.mSurfaceControl, true);
    }

    @Test
    @RequiresFlagsEnabled(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testFinishActivityIfPossible_nonVisibleAppTransition() {
        final TestTransitionPlayer transitionPlayer = registerTestTransitionPlayer();
        spyOn(mRootWindowContainer.mTransitionController);
        mWm.mAnimator.ready();
        final ActivityRecord bottomActivity = createActivityWithTask();
        bottomActivity.setVisibility(false);
        bottomActivity.setState(STOPPED, "test");
        final ActivityRecord activity = createActivityWithTask();
        activity.setVisibleRequested(false);
        activity.setState(STOPPED, "test");

        activity.finishIfPossible("test", false /* oomAdj */);

        assertTrue(activity.inTransition());
        assertTrue(activity.isRemovalRequested());

        final Transition transition = mAtm.getTransitionController().getCollectingTransition();
        assertNotNull(transition);
        assertTrue(transition.allReady());
        transitionPlayer.flush();

        assertTrue(bottomActivity.isState(RESUMED));
        assertTrue(bottomActivity.isVisible());

        verify(mRootWindowContainer.mTransitionController, never())
                .onVisibleWithoutCollectingTransition(eq(bottomActivity), any());
    }

    /**
     * Verifies that when an application dies and all the activities in a task are slated for
     * removal, the task's existence change is correctly assessed. This happens because activities
     * pending removal are ignored when determining if the dying activity is the last in the task.
     */
    @Test
    @EnableFlags(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testHandleAppDied_collectsTaskWhenLastActivity_ignoresRemovalRequested() {
        testHandleAppDied_collectsTaskWhenLastActivity(WindowManager.TRANSIT_CLOSE);
    }

    /**
     * Verifies the original behavior of previous test, when the flag is disabled:
     * children pending removal are NOT ignored, so the task's change is marked as just a TO_BACK
     * if there are multiple activities in the task being removed concurrently.
     */
    @Test
    @DisableFlags(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testHandleAppDied_collectsTaskWhenLastActivity_doesNotIgnoreRemovalRequested() {
        testHandleAppDied_collectsTaskWhenLastActivity(WindowManager.TRANSIT_TO_BACK);
    }

    private void testHandleAppDied_collectsTaskWhenLastActivity(
            @TransitionInfo.TransitionMode int taskMode) {
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Task task = new TaskBuilder(mSupervisor).build();
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setTask(task).build();
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        activity1.addWindow(createWindowState(attrs, activity1));
        activity1.setSavedState(null /* savedState */);
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setTask(task).build();
        activity2.addWindow(createWindowState(attrs, activity2));
        activity2.setSavedState(null /* savedState */);
        // additional task for preventing test task from promoting to TDA
        new ActivityBuilder(mAtm).setTask(createTask(mDisplayContent)).setVisible(true).build();

        // activities die
        activity1.handleAppDied();
        activity2.handleAppDied();

        player.start();
        final TransitionInfo.Change taskChange = player.mLastReady.getChange(
                task.mRemoteToken.toWindowContainerToken());
        assertNotNull(taskChange);
        assertEquals(taskMode, taskChange.getMode());
    }

    /**
     * Verify that finish request for the last activity in a task will request a shell transition
     * with that task as a trigger.
     */
    @Test
    public void testFinishActivityIfPossible_lastInTaskRequestsTransitionWithTrigger() {
        final TestTransitionPlayer testPlayer = registerTestTransitionPlayer();
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = false;
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");
        activity.finishIfPossible("test", false /* oomAdj */);

        verify(activity).setVisibility(eq(false));
        assertEquals(activity.getTask().mTaskId, testPlayer.mLastRequest.getTriggerTask().taskId);
    }

    /**
     * Verify that when collecting activity to the existing close transition, it should not affect
     * ready state.
     */
    @Test
    public void testFinishActivityIfPossible_collectToExistingTransition() {
        final TestTransitionPlayer testPlayer = registerTestTransitionPlayer();
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(PAUSED, "test");
        activity.finishIfPossible("test", false /* oomAdj */);
        final Transition lastTransition = testPlayer.mLastTransit;
        assertTrue(lastTransition.allReady());
        assertTrue(activity.inTransition());

        // Collect another activity to the existing transition without changing ready state.
        final ActivityRecord activity2 = createActivityRecord(activity.getTask());
        activity2.setState(PAUSING, "test");
        activity2.finishIfPossible("test", false /* oomAdj */);
        assertTrue(activity2.inTransition());
        assertEquals(lastTransition, testPlayer.mLastTransit);
        assertTrue(lastTransition.allReady());
    }

    @Test
    public void testFinishActivityIfPossible_sendResultImmediately() throws RemoteException {
        // Create activity representing the source of the activity result.
        final ComponentName sourceComponent = ComponentName.createRelative(
                DEFAULT_COMPONENT_PACKAGE_NAME, ".SourceActivity");
        final ComponentName targetComponent = ComponentName.createRelative(
                sourceComponent.getPackageName(), ".TargetActivity");

        final ActivityRecord sourceActivity = new ActivityBuilder(mWm.mAtmService)
                .setComponent(sourceComponent)
                .setLaunchMode(ActivityInfo.LAUNCH_SINGLE_INSTANCE)
                .setCreateTask(true)
                .build();
        sourceActivity.finishing = false;
        sourceActivity.setState(STOPPED, "test");

        final ActivityRecord targetActivity = new ActivityBuilder(mWm.mAtmService)
                .setComponent(targetComponent)
                .setTargetActivity(sourceComponent.getClassName())
                .setLaunchMode(ActivityInfo.LAUNCH_SINGLE_INSTANCE)
                .setCreateTask(true)
                .setOnTop(true)
                .build();
        targetActivity.finishing = false;
        targetActivity.setState(RESUMED, "test");
        targetActivity.resultTo = sourceActivity;
        targetActivity.setForceSendResultForMediaProjection();

        clearInvocations(mClientLifecycleManager);

        targetActivity.finishIfPossible(0, new Intent(), null, "test", false /* oomAdj */,
                null /* resultCallerInfo */);

        verify(mClientLifecycleManager, atLeastOnce()).scheduleTransactionItem(
                any(), any(ClientTransactionItem.class));
        assertNull(targetActivity.results);
    }

    @Test
    public void testFinishActivityIfPossible_sendResultImmediatelyIfResumed() {
        final Task task = new TaskBuilder(mSupervisor).build();
        final TaskFragment taskFragment1 = createTaskFragmentWithActivity(task);
        final TaskFragment taskFragment2 = createTaskFragmentWithActivity(task);
        final ActivityRecord resultToActivity = taskFragment1.getTopMostActivity();
        final ActivityRecord targetActivity = taskFragment2.getTopMostActivity();
        resultToActivity.setState(RESUMED, "test");
        targetActivity.setState(RESUMED, "test");
        targetActivity.resultTo = resultToActivity;

        clearInvocations(mClientLifecycleManager);
        targetActivity.finishIfPossible(0, new Intent(), null, "test", false /* oomAdj */,
                null /* resultCallerInfo */);
        waitUntilHandlersIdle();

        verify(resultToActivity).sendResult(anyInt(), eq(null), anyInt(), anyInt(), any(), any(),
                eq(null), anyBoolean(), any());
    }

    /**
     * Verify that an activity is not finished if it is blocked by LockTask mode.
     */
    @Test
    public void testFinishIfSameAffinity_blockedByLockTask() {
        final ActivityRecord rootActivity = createActivityWithTask();
        final ActivityRecord topActivity =
                new ActivityBuilder(mAtm).setTask(rootActivity.getTask()).build();
        assertEquals(rootActivity.taskAffinity, topActivity.taskAffinity);

        final LockTaskController lockTaskController = mAtm.getLockTaskController();
        spyOn(lockTaskController);
        doReturn(true).when(lockTaskController).activityBlockedFromFinish(rootActivity);
        spyOn(topActivity);
        doReturn(false).when(lockTaskController).activityBlockedFromFinish(topActivity);

        assertFalse(rootActivity.finishIfSameAffinity(topActivity));
        verify(topActivity).finishIfPossible(anyString(), anyBoolean());
        verify(rootActivity, never()).finishIfPossible(anyString(), anyBoolean());
    }

    /**
     * Verify that complete finish request for non-finishing activity is invalid.
     */
    @Test(expected = IllegalArgumentException.class)
    public void testCompleteFinishing_failNotFinishing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = false;
        activity.completeFinishing("test");
    }

    /**
     * Verify that complete finish request for resumed activity is invalid.
     */
    @Test(expected = IllegalArgumentException.class)
    public void testCompleteFinishing_failResumed() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(RESUMED, "test");
        activity.completeFinishing("test");
    }

    /**
     * Verify that finish request for pausing activity must be a no-op - activity will finish
     * once it completes pausing.
     */
    @Test
    public void testCompleteFinishing_pausing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(PAUSING, "test");
        activity.finishing = true;

        assertEquals("Activity must not be removed immediately - waiting for paused",
                activity, activity.completeFinishing("test"));
        assertEquals(PAUSING, activity.getState());
        verify(activity, never()).destroyIfPossible(anyString());
    }

    /**
     * Verify that finish request won't change the state of next top activity if the current
     * finishing activity doesn't need to be destroyed immediately. The case is usually like
     * from {@link Task#completePause(boolean, ActivityRecord)} to
     * {@link ActivityRecord#completeFinishing(String)}, so the complete-pause should take the
     * responsibility to resume the next activity with updating the state.
     */
    @Test
    public void testCompleteFinishing_keepStateOfNextInvisible() {
        final ActivityRecord currentTop = createActivityWithTask();
        final Task task = currentTop.getTask();

        currentTop.setVisibleRequested(currentTop.nowVisible = true);

        // Simulates that {@code currentTop} starts an existing activity from background (so its
        // state is stopped) and the starting flow just goes to place it at top.
        final Task nextStack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord nextTop = nextStack.getTopNonFinishingActivity();
        nextTop.setState(STOPPED, "test");

        task.setPausingActivity(currentTop);
        currentTop.finishing = true;
        currentTop.setState(PAUSED, "test");
        currentTop.completeFinishing(false /* updateVisibility */, "completePause");

        // Current top becomes stopping because it is visible and the next is invisible.
        assertEquals(STOPPING, currentTop.getState());
        // The state of next activity shouldn't be changed.
        assertEquals(STOPPED, nextTop.getState());
    }

    /**
     * Verify that complete finish request for visible activity must be delayed before the next one
     * becomes visible.
     */
    @Test
    public void testCompleteFinishing_waitForNextVisible() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(true);
        topActivity.nowVisible = true;
        topActivity.finishing = true;
        topActivity.setState(PAUSED, "true");
        // Mark the bottom activity as not visible, so that we will wait for it before removing
        // the top one.
        activity.setVisibleRequested(false);
        activity.nowVisible = false;
        activity.setState(STOPPED, "test");

        assertEquals("Activity must not be removed immediately - waiting for next visible",
                topActivity, topActivity.completeFinishing("test"));
        assertEquals("Activity must be stopped to make next one visible", STOPPING,
                topActivity.getState());
        assertTrue("Activity must be stopped to make next one visible",
                topActivity.mTaskSupervisor.mStoppingActivities.contains(topActivity));
        verify(topActivity, never()).destroyIfPossible(anyString());
    }

    /**
     * Verify that complete finish request for top invisible activity must not be delayed while
     * sleeping, but next invisible activity must be resumed (and paused/stopped)
     */
    @Test
    public void testCompleteFinishing_noWaitForNextVisible_sleeping() {
        final ActivityRecord activity = createActivityWithTask();
        // Create a top activity on a new task
        final ActivityRecord topActivity = createActivityWithTask();
        mDisplayContent.setIsSleeping(true);
        doReturn(true).when(activity).shouldBeVisible();
        topActivity.setVisibleRequested(false);
        topActivity.nowVisible = false;
        topActivity.finishing = true;
        topActivity.setState(STOPPED, "true");

        // Mark the activity behind (on a separate task) as not visible
        activity.setVisibleRequested(false);
        activity.nowVisible = false;
        activity.setState(STOPPED, "test");

        clearInvocations(activity);
        topActivity.completeFinishing("test");
        verify(activity).setState(eq(RESUMED), any());
        verify(topActivity).destroyIfPossible(anyString());
    }

    /**
     * Verify that complete finish request for invisible activity must not be delayed.
     */
    @Test
    public void testCompleteFinishing_noWaitForNextVisible_alreadyInvisible() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(false);
        topActivity.nowVisible = false;
        topActivity.finishing = true;
        topActivity.setState(STOPPED, "true");
        // Mark the bottom activity as not visible, so that we would wait for it before removing
        // the top one.
        activity.setVisibleRequested(false);
        activity.nowVisible = false;
        activity.setState(STOPPED, "test");

        topActivity.completeFinishing("test");

        verify(topActivity).destroyIfPossible(anyString());
    }

    /**
     * Verify that paused finishing activity will be added to finishing list and wait for next one
     * to idle.
     */
    @Test
    public void testCompleteFinishing_waitForIdle() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(true);
        topActivity.nowVisible = true;
        topActivity.finishing = true;
        topActivity.setState(PAUSED, "true");
        // Mark the bottom activity as already visible, so that there is no need to wait for it.
        activity.setVisibleRequested(true);
        activity.nowVisible = true;
        activity.setState(RESUMED, "test");

        topActivity.completeFinishing("test");

        verify(topActivity).addToFinishingAndWaitForIdle();
    }

    /**
     * Verify that complete finish request for visible activity must not be delayed if the next one
     * is already visible and it's not the focused stack.
     */
    @Test
    public void testCompleteFinishing_noWaitForNextVisible_stopped() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(false);
        topActivity.nowVisible = false;
        topActivity.finishing = true;
        topActivity.setState(STOPPED, "true");
        // Mark the bottom activity as already visible, so that there is no need to wait for it.
        activity.setVisibleRequested(true);
        activity.nowVisible = true;
        activity.setState(RESUMED, "test");

        topActivity.completeFinishing("test");

        verify(topActivity).destroyIfPossible(anyString());
    }

    /**
     * Verify that complete finish request for visible activity must not be delayed if the next one
     * is already visible and it's not the focused stack.
     */
    @Test
    public void testCompleteFinishing_noWaitForNextVisible_nonFocusedStack() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask()).build();
        topActivity.setVisibleRequested(true);
        topActivity.nowVisible = true;
        topActivity.finishing = true;
        topActivity.setState(PAUSED, "true");
        // Mark the bottom activity as already visible, so that there is no need to wait for it.
        activity.setVisibleRequested(true);
        activity.nowVisible = true;
        activity.setState(RESUMED, "test");

        // Add another stack to become focused and make the activity there visible. This way it
        // simulates finishing in non-focused stack in split-screen.
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord focusedActivity = stack.getTopMostActivity();
        focusedActivity.nowVisible = true;
        focusedActivity.setVisibleRequested(true);
        focusedActivity.setState(RESUMED, "test");
        stack.setResumedActivity(focusedActivity, "test");

        topActivity.completeFinishing("test");

        verify(topActivity).destroyIfPossible(anyString());
    }

    /**
     * Verify that complete finish request for a show-when-locked activity must ensure the
     * keyguard occluded state being updated.
     */
    @Test
    public void testCompleteFinishing_showWhenLocked() {
        final StubOrganizer stubOrganizer = new StubOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(stubOrganizer);
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        // Make keyguard locked and set the top activity show-when-locked.
        KeyguardController keyguardController = activity.mTaskSupervisor.getKeyguardController();
        int displayId = activity.getDisplayId();
        keyguardController.setKeyguardShown(displayId, true /* keyguardShowing */,
                false /* aodShowing */);
        final ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(task).build();
        topActivity.setVisibleRequested(true);
        topActivity.nowVisible = true;
        topActivity.setState(RESUMED, "true");
        doCallRealMethod().when(mRootWindowContainer).ensureActivitiesVisible(
                any() /* starting */, anyBoolean() /* notifyClients */);
        topActivity.setShowWhenLocked(true);

        // Verify the stack-top activity is occluded keyguard.
        assertEquals(topActivity, task.topRunningActivity());
        assertTrue(keyguardController.isKeyguardOccluded(displayId));
        assertThat(stubOrganizer.mLastOccludingTaskInfo).isNotNull();
        assertThat(stubOrganizer.mLastOccludingTaskInfo.taskId).isEqualTo(task.mTaskId);

        // Finish the top activity
        topActivity.setState(PAUSED, "true");
        topActivity.finishing = true;
        topActivity.completeFinishing("test");

        // Verify new top activity does not occlude keyguard.
        assertEquals(activity, task.topRunningActivity());
        assertFalse(keyguardController.isKeyguardOccluded(displayId));
        assertThat(stubOrganizer.mLastOccludingTaskInfo).isNull();
    }

    /**
     * Verify that complete finish request for an activity which the resume activity is translucent
     * must ensure the visibilities of activities being updated.
     */
    @Test
    public void testCompleteFinishing_ensureActivitiesVisible_withConditions() {
        testCompleteFinishing_ensureActivitiesVisible(false, PAUSED);
        testCompleteFinishing_ensureActivitiesVisible(false, STARTED);
        testCompleteFinishing_ensureActivitiesVisible(true, PAUSED);
        testCompleteFinishing_ensureActivitiesVisible(true, STARTED);
    }

    private void testCompleteFinishing_ensureActivitiesVisible(boolean diffTask,
            State secondActivityState) {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final ActivityRecord firstActivity = new ActivityBuilder(mAtm).setTask(task).build();
        firstActivity.setVisibleRequested(false);
        firstActivity.nowVisible = false;
        firstActivity.setState(STOPPED, "test");

        final ActivityRecord secondActivity = new ActivityBuilder(mAtm).setTask(task).build();
        secondActivity.setVisibleRequested(true);
        secondActivity.nowVisible = true;
        secondActivity.setState(secondActivityState, "test");

        ActivityRecord translucentActivity;
        if (diffTask) {
            translucentActivity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        } else {
            translucentActivity = new ActivityBuilder(mAtm).setTask(task).build();
        }
        translucentActivity.setVisibleRequested(true);
        translucentActivity.nowVisible = true;
        translucentActivity.setState(RESUMED, "test");

        doReturn(true).when(firstActivity).occludesParent(true);
        doReturn(true).when(secondActivity).occludesParent(true);

        // Finish the second activity
        secondActivity.finishing = true;
        secondActivity.completeFinishing("test");
        verify(secondActivity.mDisplayContent).ensureActivitiesVisible(null /* starting */,
                true /* notifyClients */);

        // Finish the first activity
        firstActivity.finishing = true;
        firstActivity.setVisibleRequested(true);
        firstActivity.completeFinishing("test");
        verify(firstActivity.mDisplayContent, times(2)).ensureActivitiesVisible(null /* starting */,
                true /* notifyClients */);

        // Remove the translucent activity and clear invocations for next test
        translucentActivity.getTask().removeImmediately("test");
        clearInvocations(mDefaultDisplay);
    }

    @Test
    public void testCompleteResume_updateCompatDisplayInsets() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        doReturn(true).when(activity).shouldCreateAppCompatDisplayInsets();
        activity.setState(RESUMED, "test");
        activity.completeResumeLocked();
        assertNotNull(activity.getAppCompatDisplayInsets());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESET_FIRST_WINDOW_DRAWN_ON_STOPPING)
    public void testResetFirstWindowDrawnOnStopping() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.firstWindowDrawn = true;
        activity.setState(RESUMED, "test");

        activity.stopIfPossible();

        assertEquals(STOPPING, activity.getState());
        assertFalse("firstWindowDrawn should be reset when moving to STOPPING",
                activity.firstWindowDrawn);
    }

    /**
     * Verify destroy activity request completes successfully.
     */
    @Test
    public void testDestroyIfPossible() {
        final ActivityRecord activity = createActivityWithTask();
        doReturn(false).when(mRootWindowContainer)
                .resumeFocusedTasksTopActivities();
        activity.destroyIfPossible("test");

        assertEquals(DESTROYING, activity.getState());
        assertTrue(activity.finishing);
        verify(activity).destroyImmediately(anyString());
    }

    /**
     * Verify that complete finish request for visible activity must not destroy it immediately if
     * it is the last running activity on a display with a home stack. We must wait for home
     * activity to come up to avoid a black flash in this case.
     */
    @Test
    public void testDestroyIfPossible_lastActivityAboveEmptyHomeStack() {
        final ActivityRecord activity = createActivityWithTask();
        // Empty the home stack.
        final Task homeStack = activity.getDisplayArea().getRootHomeTask();
        homeStack.forAllLeafTasks((t) -> {
            homeStack.removeChild(t, "test");
        }, true /* traverseTopToBottom */);
        activity.finishing = true;
        doReturn(false).when(mRootWindowContainer)
                .resumeFocusedTasksTopActivities();

        // Try to destroy the last activity above the home stack.
        activity.destroyIfPossible("test");

        // Verify that the activity was not actually destroyed, but waits for next one to come up
        // instead.
        verify(activity, never()).destroyImmediately(anyString());
        assertEquals(FINISHING, activity.getState());
        assertTrue(activity.mTaskSupervisor.mFinishingActivities.contains(activity));
    }

    @Test
    @RequiresFlagsEnabled(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testShouldDeferRemoval_waitsForAppToProcessOnDestroy() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();

        activity.setState(DESTROYING, "test");
        assertTrue(activity.shouldDeferRemoval());
        activity.removeIfPossible();
        // Since removal is deferred, the activity should not be removed from its parent.
        assertNotNull(activity.getParent());

        activity.setState(DESTROYED, "test");
        assertFalse(activity.shouldDeferRemoval());
        activity.removeIfPossible();
        // Now it should be removed from its parent
        assertNull(activity.getParent());
    }

    /**
     * Verify that complete finish request for visible activity must resume next home stack before
     * destroying it immediately if it is the last running activity on a display with a home stack.
     * We must wait for home activity to come up to avoid a black flash in this case.
     */
    @Test
    public void testCompleteFinishing_lastActivityAboveEmptyHomeStack() {
        final ActivityRecord activity = createActivityWithTask();
        // Empty the home root task.
        final Task homeRootTask = activity.getDisplayArea().getRootHomeTask();
        homeRootTask.forAllLeafTasks((t) -> {
            homeRootTask.removeChild(t, "test");
        }, true /* traverseTopToBottom */);
        activity.setState(STARTED, "test");
        activity.finishing = true;
        activity.setVisibleRequested(true);

        // Try to finish the last activity above the home stack.
        activity.completeFinishing("test");

        // Verify that the activity is not destroyed immediately, but waits for next one to come up.
        verify(activity, never()).destroyImmediately(anyString());
        assertEquals(FINISHING, activity.getState());
        assertTrue(activity.mTaskSupervisor.mFinishingActivities.contains(activity));
    }

    /**
     * Test that the activity will be moved to destroying state and the message to destroy will be
     * sent to the client.
     */
    @Test
    public void testDestroyImmediately_hadApp_finishing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = true;
        activity.destroyImmediately("test");

        assertEquals(DESTROYING, activity.getState());
    }

    /**
     * Test that the activity will be moved to destroyed state immediately if it was not marked as
     * finishing before {@link ActivityRecord#destroyImmediately(String)}.
     */
    @Test
    public void testDestroyImmediately_hadApp_notFinishing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.idle = true;
        activity.finishing = false;
        activity.destroyImmediately("test");

        assertEquals(DESTROYED, activity.getState());
        assertFalse(activity.idle);
    }

    /**
     * Test that an activity with no process attached and that is marked as finishing will be
     * removed from task when {@link ActivityRecord#destroyImmediately(String)} is called.
     */
    @Test
    public void testDestroyImmediately_noApp_finishing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.app = null;
        activity.finishing = true;
        final Task task = activity.getTask();

        activity.destroyImmediately("test");

        assertEquals(DESTROYED, activity.getState());
        assertNull(activity.getTask());
        assertEquals(0, task.getChildCount());
    }

    /**
     * Test that an activity with no process attached and that is not marked as finishing will be
     * marked as DESTROYED but not removed from task.
     */
    @Test
    public void testDestroyImmediately_noApp_notFinishing() {
        final ActivityRecord activity = createActivityWithTask();
        activity.app = null;
        activity.finishing = false;
        final Task task = activity.getTask();

        activity.destroyImmediately("test");

        assertEquals(DESTROYED, activity.getState());
        assertEquals(task, activity.getTask());
        assertEquals(1, task.getChildCount());
    }

    /**
     * Test that the finishing activity will be slated for removal.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testDestroyImmediately_finishing_isRemovalRequested() {
        final ActivityRecord activity = createActivityWithTask();
        activity.finishing = true;
        activity.destroyImmediately("test");

        assertTrue(activity.isRemovalRequested());
    }

    @Test
    public void testRemoveImmediately() {
        final Consumer<Consumer<ActivityRecord>> test = setup -> {
            final ActivityRecord activity = createActivityWithTask();
            final WindowProcessController wpc = activity.app;
            setup.accept(activity);
            clearInvocations(mClientLifecycleManager);
            activity.getTask().removeImmediately("test");
            verify(mClientLifecycleManager).scheduleTransactionItem(any(),
                    isA(DestroyActivityItem.class));
            assertNull(activity.app);
            assertEquals(DESTROYED, activity.getState());
            assertFalse(wpc.hasActivities());
        };
        test.accept(activity -> activity.setState(RESUMED, "test"));
        test.accept(activity -> activity.finishing = true);
    }

    @Test
    public void testRemoveFromHistory() {
        final ActivityRecord activity = createActivityWithTask();
        final Task rootTask = activity.getRootTask();
        final Task task = activity.getTask();
        final WindowProcessController wpc = activity.app;
        assertTrue(wpc.hasActivities());

        activity.removeFromHistory("test");

        assertEquals(DESTROYED, activity.getState());
        assertNull(activity.app);
        assertNull(activity.getTask());
        assertFalse(wpc.hasActivities());
        assertEquals(0, task.getChildCount());
        assertEquals(task.getRootTask(), task);
        assertEquals(0, rootTask.getChildCount());
    }

    /**
     * Test that it's not allowed to call {@link ActivityRecord#destroyed(String)} if activity is
     * not in destroying or destroyed state.
     */
    @Test(expected = IllegalStateException.class)
    public void testDestroyed_notDestroying() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(STOPPED, "test");
        activity.destroyed("test");
    }

    /**
     * Test that {@link ActivityRecord#destroyed(String)} can be called if an activity is destroying
     */
    @Test
    public void testDestroyed_destroying() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(DESTROYING, "test");
        activity.destroyed("test");

        verify(activity).removeFromHistory(anyString());
    }

    /**
     * Test that {@link ActivityRecord#destroyed(String)} can be called if an activity is destroyed.
     */
    @Test
    public void testDestroyed_destroyed() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(DESTROYED, "test");
        activity.destroyed("test");

        verify(activity).removeFromHistory(anyString());
    }

    @Test
    public void testActivityOverridesProcessConfig() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());
        assertFalse(wpc.registeredForDisplayAreaConfigChanges());

        final ActivityRecord secondaryDisplayActivity =
                createActivityOnDisplay(false /* defaultDisplay */, null /* process */);

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, activity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
        assertNotEquals(activity.getConfiguration(),
                secondaryDisplayActivity.getConfiguration());
    }

    @Test
    public void testActivityOverridesProcessConfig_TwoActivities() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());

        final Task firstTaskRecord = activity.getTask();
        final ActivityRecord secondActivityRecord =
                new ActivityBuilder(mAtm).setTask(firstTaskRecord).setUseProcess(wpc).build();

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivityRecord.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
    }

    @Test
    public void testActivityOverridesProcessConfig_TwoActivities_SecondaryDisplay() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());

        final ActivityRecord secondActivityRecord =
                new ActivityBuilder(mAtm).setTask(activity.getTask()).setUseProcess(wpc).build();

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivityRecord.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
    }

    @Test
    public void testActivityOverridesProcessConfig_TwoActivities_DifferentTasks() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());

        final ActivityRecord secondActivityRecord =
                createActivityOnDisplay(true /* defaultDisplay */, wpc);

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivityRecord.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
    }

    @Test
    public void testActivityOnCancelFixedRotationTransform() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final ActivityRecord activity = createActivityWithTask();
        final DisplayRotation displayRotation = activity.mDisplayContent.getDisplayRotation();
        final RemoteDisplayChangeController remoteDisplayChangeController = activity
                .mDisplayContent.mRemoteDisplayChangeController;
        spyOn(displayRotation);
        spyOn(remoteDisplayChangeController);

        final DisplayContent display = activity.mDisplayContent;
        final int originalRotation = display.getRotation();

        // Make {@link DisplayContent#sendNewConfiguration} not apply rotation immediately.
        doReturn(true).when(remoteDisplayChangeController).isWaitingForRemoteDisplayChange();
        doReturn((originalRotation + 1) % 4).when(displayRotation).rotationForOrientation(
                anyInt() /* orientation */, anyInt() /* lastRotation */);
        // Set to visible so the activity can freeze the screen.
        activity.setVisibility(true);

        display.rotateInDifferentOrientationIfNeeded(activity);
        display.setFixedRotationLaunchingAppUnchecked(activity);
        displayRotation.updateRotationUnchecked(true /* forceUpdate */);

        // The launching rotated app should not be cleared when waiting for remote rotation.
        display.continueUpdateOrientationForDiffOrienLaunchingApp();
        assertTrue(display.isFixedRotationLaunchingApp(activity));

        // Simulate the rotation has been updated to previous one, e.g. sensor updates before the
        // remote rotation is completed.
        doReturn(originalRotation).when(displayRotation).rotationForOrientation(
                anyInt() /* orientation */, anyInt() /* lastRotation */);
        display.updateOrientation();

        final DisplayInfo rotatedInfo = activity.getFixedRotationTransformDisplayInfo();
        activity.finishFixedRotationTransform();

        // Because the display doesn't rotate, the rotated activity needs to cancel the fixed
        // rotation. There should be a rotation animation to cover the change of activity.
        verify(activity).onCancelFixedRotationTransform(rotatedInfo.rotation);

        // Simulate the remote rotation has completed and the configuration doesn't change, then
        // the rotated activity should also be restored by clearing the transform.
        displayRotation.updateRotationUnchecked(true /* forceUpdate */);
        doReturn(false).when(remoteDisplayChangeController).isWaitingForRemoteDisplayChange();
        clearInvocations(activity);
        display.setFixedRotationLaunchingAppUnchecked(activity);
        display.sendNewConfiguration();

        assertFalse(display.hasTopFixedRotationLaunchingApp());
        assertFalse(activity.hasFixedRotationTransform());

        // Simulate that the activity requests the same orientation as display.
        activity.setOrientation(display.getConfiguration().orientation);
        // Skip the real freezing.
        activity.setVisibleRequested(false);
        clearInvocations(activity);
        activity.onCancelFixedRotationTransform(originalRotation);
    }

    @Test
    public void testIsSnapshotCompatible() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final Rect taskBounds = task.getBounds();
        final TaskSnapshot snapshot = new TaskSnapshotPersisterTestBase.TaskSnapshotBuilder()
                .setTopActivityComponent(activity.mActivityComponent)
                .setRotation(activity.getWindowConfiguration().getRotation())
                .setTaskSize(taskBounds.width(), taskBounds.height())
                .build();

        assertTrue(activity.isSnapshotCompatible(snapshot));

        doReturn(task.getWindowConfiguration().getRotation() + 1).when(mDisplayContent)
                .rotationForActivityInDifferentOrientation(activity);

        assertFalse(activity.isSnapshotCompatible(snapshot));
    }

    /**
     * Test that the snapshot should be obsoleted if the top activity changed.
     */
    @Test
    public void testIsSnapshotCompatibleTopActivityChanged() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityRecord secondActivity = new ActivityBuilder(mAtm)
                .setTask(activity.getTask())
                .setOnTop(true)
                .build();
        final Task task = secondActivity.getTask();
        final Rect taskBounds = task.getBounds();
        final TaskSnapshot snapshot = new TaskSnapshotPersisterTestBase.TaskSnapshotBuilder()
                .setTopActivityComponent(secondActivity.mActivityComponent)
                .setTaskSize(taskBounds.width(), taskBounds.height())
                .build();

        assertTrue(secondActivity.isSnapshotCompatible(snapshot));

        // Emulate the top activity changed.
        assertFalse(activity.isSnapshotCompatible(snapshot));
    }

    /**
     * Test that the snapshot should be obsoleted if the task size changed.
     */
    @Test
    public void testIsSnapshotCompatibleTaskSizeChanged() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final Rect taskBounds = task.getBounds();
        final int currentRotation = mDisplayContent.getRotation();
        final int w = taskBounds.width();
        final int h = taskBounds.height();
        final TaskSnapshot snapshot = new TaskSnapshotPersisterTestBase.TaskSnapshotBuilder()
                .setTopActivityComponent(activity.mActivityComponent)
                .setRotation(currentRotation)
                .setTaskSize(w, h)
                .build();

        assertTrue(activity.isSnapshotCompatible(snapshot));

        taskBounds.right = taskBounds.width() * 2;
        task.getWindowConfiguration().setBounds(taskBounds);
        activity.getWindowConfiguration().setBounds(taskBounds);

        assertFalse(activity.isSnapshotCompatible(snapshot));

        // Flipped size should be accepted if the activity will show with 90 degree rotation.
        final int targetRotation = currentRotation + 1;
        doReturn(targetRotation).when(mDisplayContent)
                .rotationForActivityInDifferentOrientation(any());
        final TaskSnapshot rotatedSnapshot = new TaskSnapshotPersisterTestBase.TaskSnapshotBuilder()
                .setTopActivityComponent(activity.mActivityComponent)
                .setRotation(targetRotation)
                .setTaskSize(h, w)
                .build();
        task.getWindowConfiguration().getBounds().set(0, 0, w, h);
        assertTrue(activity.isSnapshotCompatible(rotatedSnapshot));
    }

    @Test
    public void testFixedRotationSnapshotStartingWindow() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final ActivityRecord activity = createActivityWithTask();
        // TaskSnapshotSurface requires a fullscreen opaque window.
        final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        params.width = params.height = WindowManager.LayoutParams.MATCH_PARENT;
        final TestWindowState w = new TestWindowState(
                mAtm.mWindowManager, getTestSession(), new TestIWindow(), params, activity);
        activity.addWindow(w);

        // Assume the activity is launching in different rotation, and there was an available
        // snapshot accepted by {@link Activity#isSnapshotCompatible}.
        final TaskSnapshot snapshot = new TaskSnapshotPersisterTestBase.TaskSnapshotBuilder()
                .setRotation((activity.getWindowConfiguration().getRotation() + 1) % 4)
                .build();
        setRotatedScreenOrientationSilently(activity);
        activity.setVisible(false);
        mAtm.mWindowManager.mStartingSurfaceController
                .createTaskSnapshotSurface(activity, snapshot);

        // Because the rotation of snapshot and the corresponding top activity are different, fixed
        // rotation should be applied when creating snapshot surface if the display rotation may be
        // changed according to the activity orientation.
        assertTrue(activity.hasFixedRotationTransform());
        assertTrue(activity.mDisplayContent.isFixedRotationLaunchingApp(activity));
    }

    /**
     * Sets orientation without notifying the parent to simulate that the display has not applied
     * the requested orientation yet.
     */
    static void setRotatedScreenOrientationSilently(ActivityRecord r) {
        final int rotatedOrentation = r.getConfiguration().orientation == ORIENTATION_PORTRAIT
                ? SCREEN_ORIENTATION_LANDSCAPE
                : SCREEN_ORIENTATION_PORTRAIT;
        doReturn(false).when(r).onDescendantOrientationChanged(any());
        r.setOrientation(rotatedOrentation);
    }

    @Test
    public void testActivityOnDifferentDisplayUpdatesProcessOverride() {
        final ActivityRecord secondaryDisplayActivity =
                createActivityOnDisplay(false /* defaultDisplay */, null /* process */);
        final WindowProcessController wpc = secondaryDisplayActivity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());

        final ActivityRecord secondActivityRecord =
                createActivityOnDisplay(true /* defaultDisplay */, wpc);

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivityRecord.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
        assertFalse(wpc.registeredForDisplayAreaConfigChanges());
    }

    @Test
    public void testActivityReparentChangesProcessOverride() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        final Task initialTask = activity.getTask();
        final Configuration initialConf =
                new Configuration(activity.getMergedOverrideConfiguration());
        assertEquals(0, activity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
        assertTrue(wpc.registeredForActivityConfigChanges());

        // Create a new task with custom config to reparent the activity to.
        final Task newTask = new TaskBuilder(mSupervisor).build();
        final Configuration newConfig = newTask.getConfiguration();
        newConfig.densityDpi += 100;
        newTask.onRequestedOverrideConfigurationChanged(newConfig);
        assertEquals(newTask.getConfiguration().densityDpi, newConfig.densityDpi);

        // Reparent the activity and verify that config override changed.
        activity.reparent(newTask, 0 /* top */, "test");
        assertEquals(activity.getConfiguration().densityDpi, newConfig.densityDpi);
        assertEquals(activity.getMergedOverrideConfiguration().densityDpi, newConfig.densityDpi);

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertNotEquals(initialConf, wpc.getRequestedOverrideConfiguration());
        assertEquals(0, activity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
    }

    @Test
    public void testActivityReparentDoesntClearProcessOverride_TwoActivities() {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        final Configuration initialConf =
                new Configuration(activity.getMergedOverrideConfiguration());
        final Task initialTask = activity.getTask();
        final ActivityRecord secondActivity = new ActivityBuilder(mAtm).setTask(initialTask)
                .setUseProcess(wpc).build();

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));

        // Create a new task with custom config to reparent the second activity to.
        final Task newTask = new TaskBuilder(mSupervisor).build();
        final Configuration newConfig = newTask.getConfiguration();
        newConfig.densityDpi += 100;
        newTask.onRequestedOverrideConfigurationChanged(newConfig);

        // Reparent the activity and verify that config override changed.
        secondActivity.reparent(newTask, 0 /* top */, "test");

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
        assertNotEquals(initialConf, wpc.getRequestedOverrideConfiguration());

        // Reparent the first activity and verify that config override didn't change.
        activity.reparent(newTask, 1 /* top */, "test");
        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
        assertNotEquals(initialConf, wpc.getRequestedOverrideConfiguration());
    }

    @Test
    public void testActivityDestroyDoesntChangeProcessOverride() {
        final ActivityRecord firstActivity =
                createActivityOnDisplay(true /* defaultDisplay */, null /* process */);
        final WindowProcessController wpc = firstActivity.app;
        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, firstActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));

        final ActivityRecord secondActivity =
                createActivityOnDisplay(false /* defaultDisplay */, wpc);
        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, secondActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));

        final ActivityRecord thirdActivity =
                createActivityOnDisplay(false /* defaultDisplay */, wpc);
        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, thirdActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));

        secondActivity.destroyImmediately("");

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, thirdActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));

        firstActivity.destroyImmediately("");

        assertTrue(wpc.registeredForActivityConfigChanges());
        assertEquals(0, thirdActivity.getMergedOverrideConfiguration()
                .diff(wpc.getRequestedOverrideConfiguration()));
    }

    @Test
    public void testFullscreenWindowCanTurnScreenOn() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        doReturn(true).when(activity).getTurnScreenOnFlag();

        assertTrue(activity.canTurnScreenOn());
    }

    @Test
    public void testFreeformWindowCanTurnScreenOn() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_FREEFORM);
        doReturn(true).when(activity).getTurnScreenOnFlag();

        assertTrue(activity.canTurnScreenOn());
    }

    @Test
    public void testGetLockTaskLaunchMode() {
        final ActivityRecord activity = createActivityWithTask();
        final ActivityOptions options = ActivityOptions.makeBasic().setLockTaskEnabled(true);
        activity.info.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_DEFAULT;
        assertEquals(LOCK_TASK_LAUNCH_MODE_IF_ALLOWLISTED,
                ActivityRecord.getLockTaskLaunchMode(activity.info, options));

        activity.info.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_ALWAYS;
        assertEquals(LOCK_TASK_LAUNCH_MODE_DEFAULT,
                ActivityRecord.getLockTaskLaunchMode(activity.info, null /*options*/));

        activity.info.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_NEVER;
        assertEquals(LOCK_TASK_LAUNCH_MODE_DEFAULT,
                ActivityRecord.getLockTaskLaunchMode(activity.info, null /*options*/));

        activity.info.applicationInfo.privateFlags |= ApplicationInfo.PRIVATE_FLAG_PRIVILEGED;
        activity.info.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_ALWAYS;
        assertEquals(LOCK_TASK_LAUNCH_MODE_ALWAYS,
                ActivityRecord.getLockTaskLaunchMode(activity.info, null /*options*/));

        activity.info.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_NEVER;
        assertEquals(LOCK_TASK_LAUNCH_MODE_NEVER,
                ActivityRecord.getLockTaskLaunchMode(activity.info, null /*options*/));

    }

    @Test
    public void testProcessInfoUpdateWhenSetState() {
        final ActivityRecord activity = createActivityWithTask();
        activity.setState(INITIALIZING, "test");
        spyOn(activity.app);
        verifyProcessInfoUpdate(activity, RESUMED,
                true /* shouldUpdate */, true /* activityChange */);
        verifyProcessInfoUpdate(activity, PAUSED,
                false /* shouldUpdate */, false /* activityChange */);
        verifyProcessInfoUpdate(activity, STOPPED,
                false /* shouldUpdate */, false /* activityChange */);
        verifyProcessInfoUpdate(activity, STARTED,
                true /* shouldUpdate */, true /* activityChange */);

        activity.app.removeActivity(activity, true /* keepAssociation */);
        verifyProcessInfoUpdate(activity, DESTROYING,
                true /* shouldUpdate */, false /* activityChange */);
        verifyProcessInfoUpdate(activity, DESTROYED,
                true /* shouldUpdate */, false /* activityChange */);
    }

    @Test
    public void testSupportsFreeform() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(getUniqueComponentName(mContext.getPackageName()))
                .setCreateTask(true)
                .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE)
                .setScreenOrientation(SCREEN_ORIENTATION_LANDSCAPE)
                .build();

        // Not allow non-resizable
        mAtm.mForceResizableActivities = false;
        mAtm.mSupportsNonResizableMultiWindow = -1;
        mAtm.mDevEnableNonResizableMultiWindow = false;
        assertFalse(activity.supportsFreeform());

        // Force resizable
        mAtm.mForceResizableActivities = true;
        mAtm.mSupportsNonResizableMultiWindow = -1;
        mAtm.mDevEnableNonResizableMultiWindow = false;
        assertTrue(activity.supportsFreeform());

        // Use development option to allow non-resizable
        mAtm.mForceResizableActivities = false;
        mAtm.mSupportsNonResizableMultiWindow = -1;
        mAtm.mDevEnableNonResizableMultiWindow = true;
        assertTrue(activity.supportsFreeform());

        // Always allow non-resizable
        mAtm.mForceResizableActivities = false;
        mAtm.mSupportsNonResizableMultiWindow = 1;
        mAtm.mDevEnableNonResizableMultiWindow = false;
        assertTrue(activity.supportsFreeform());
    }

    @Test
    public void testSupportsPictureInPicture() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE)
                .setActivityFlags(FLAG_SUPPORTS_PICTURE_IN_PICTURE)
                .build();

        // Device not supports PIP
        mAtm.mSupportsPictureInPicture = false;
        assertFalse(activity.supportsPictureInPicture());

        // Device and app support PIP
        mAtm.mSupportsPictureInPicture = true;
        assertTrue(activity.supportsPictureInPicture());

        // Activity not supports PIP
        activity.info.flags &= ~FLAG_SUPPORTS_PICTURE_IN_PICTURE;
        assertFalse(activity.supportsPictureInPicture());
    }

    @Test
    public void testCheckEnterPictureInPictureState_displayNotSupportedPip() {
        final Task task = new TaskBuilder(mSupervisor)
                .setDisplay(mDisplayContent).build();
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE)
                .setActivityFlags(FLAG_SUPPORTS_PICTURE_IN_PICTURE)
                .build();
        mAtm.mSupportsPictureInPicture = true;
        AppOpsManager appOpsManager = mAtm.getAppOpsManager();
        doReturn(MODE_ALLOWED).when(appOpsManager).checkOpNoThrow(eq(OP_PICTURE_IN_PICTURE),
                anyInt(), any());
        doReturn(false).when(mAtm).shouldDisableNonVrUiLocked();

        spyOn(mDisplayContent.mDwpcHelper);
        doReturn(false).when(mDisplayContent.mDwpcHelper).isEnteringPipAllowed(anyInt());

        assertFalse(activity.checkEnterPictureInPictureState("TEST", false /* beforeStopping */));
    }

    @Test
    public void testLaunchIntoPip() {
        final PictureInPictureParams params = new PictureInPictureParams.Builder()
                .build();
        final ActivityOptions opts = ActivityOptions.makeLaunchIntoPip(params);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setActivityOptions(opts)
                .build();

        // Verify the pictureInPictureArgs is set on the new Activity
        assertNotNull(activity.pictureInPictureArgs);
        assertTrue(activity.pictureInPictureArgs.isLaunchIntoPip());
    }

    @Test
    public void testSetPictureInPictureParams() {
        final ActivityRecord activity = createActivityWith2LevelTask();
        final Task task = activity.getTask();
        final Task rootTask = task.getRootTask();
        final PictureInPictureParams params = new PictureInPictureParams
                .Builder()
                .setAutoEnterEnabled(true)
                .build();

        activity.setPictureInPictureParams(params);
        verify(rootTask, times(0)).onPictureInPictureParamsChanged();
        verify(task, times(1)).onPictureInPictureParamsChanged();
    }

    @Test
    public void testActivityServiceConnectionsHolder() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityServiceConnectionsHolder<Object> holder =
                mAtm.mInternal.getServiceConnectionsHolder(activity.token);
        assertNotNull(holder);
        final Object connection = new Object();
        holder.addConnection(connection);
        assertTrue(holder.isActivityVisible());
        final int[] count = new int[1];
        final Consumer<Object> c = conn -> {
            count[0]++;
            assertFalse(Thread.holdsLock(activity));
        };
        holder.forEachConnection(c);
        assertEquals(1, count[0]);

        holder.removeConnection(connection);
        holder.forEachConnection(c);
        assertEquals(1, count[0]);

        activity.setVisibleRequested(false);
        activity.setState(STOPPED, "test");
        assertFalse(holder.isActivityVisible());

        activity.removeImmediately();
        assertNull(mAtm.mInternal.getServiceConnectionsHolder(activity.token));
    }

    @Test
    public void testTransferLaunchCookieWhenFinishing() {
        final ActivityRecord activity1 = createActivityWithTask();
        final Binder launchCookie = new Binder();
        activity1.mLaunchCookie = launchCookie;
        final ActivityRecord activity2 = createActivityRecord(activity1.getTask());
        activity1.setState(PAUSED, "test");
        activity1.makeFinishingLocked();

        assertEquals(launchCookie, activity2.mLaunchCookie);
        assertNull(activity1.mLaunchCookie);
        activity2.makeFinishingLocked();
        assertTrue(activity1.getTask().getTaskInfo().launchCookies.contains(launchCookie));
    }

    @Test
    public void testTransferOverrideTaskTransitionFlagWhenFinishing() {
        final ActivityRecord activity1 = createActivityWithTask();
        activity1.mOverrideTaskTransition = true;
        final ActivityRecord activity2 = createActivityRecord(activity1.getTask());
        activity2.mOverrideTaskTransition = false;
        activity1.setState(PAUSED, "test");
        activity1.makeFinishingLocked();

        assertTrue(activity2.mOverrideTaskTransition);
    }

    @Test
    public void testMakeFinishingLocked_clearsLockTask() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        final LockTaskController lockTaskController = mAtm.getLockTaskController();
        spyOn(lockTaskController);

        activity.makeFinishingLocked();

        verify(lockTaskController).clearLockedTask(task);
    }

    @Test
    public void testOrientationForScreenOrientationBehind() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final Task task = createTask(mDisplayContent);
        // Activity below
        new ActivityBuilder(mAtm)
                .setTask(task)
                .setScreenOrientation(SCREEN_ORIENTATION_PORTRAIT)
                .build();
        final ActivityRecord activityTop = new ActivityBuilder(mAtm)
                .setTask(task)
                .setScreenOrientation(SCREEN_ORIENTATION_BEHIND)
                .build();
        final int topOrientation = activityTop.getRequestedConfigurationOrientation();
        assertEquals(ORIENTATION_PORTRAIT, topOrientation);
    }

    private void verifyProcessInfoUpdate(ActivityRecord activity, State state,
            boolean shouldUpdate, boolean activityChange) {
        reset(activity.app);
        activity.setState(state, "test");
        verify(activity.app, times(shouldUpdate ? 1 : 0)).updateProcessInfo(anyBoolean(),
                eq(activityChange), anyBoolean(), anyBoolean());
    }

    private ActivityRecord createActivityWithTask() {
        return new ActivityBuilder(mAtm).setCreateTask(true).setOnTop(true).build();
    }

    private ActivityRecord createActivityWith2LevelTask() {
        final Task task = new TaskBuilder(mSupervisor)
                .setCreateParentTask(true).setCreateActivity(true).build();
        return task.getTopNonFinishingActivity();
    }

    /**
     * Creates an activity on display. For non-default display request it will also create a new
     * display with custom DisplayInfo.
     */
    private ActivityRecord createActivityOnDisplay(boolean defaultDisplay,
            WindowProcessController process) {
        final DisplayContent display;
        if (defaultDisplay) {
            display = mRootWindowContainer.getDefaultDisplay();
        } else {
            display = new TestDisplayContent.Builder(mAtm, 2000, 1000).setDensityDpi(300)
                    .setPosition(DisplayContent.POSITION_TOP).build();
        }
        final Task task = new TaskBuilder(mSupervisor).setDisplay(display).build();
        return new ActivityBuilder(mAtm).setTask(task).setUseProcess(process).build();
    }

    @Test
    @Presubmit
    public void testAddWindow_Order() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        assertEquals(0, activity.getChildCount());

        final WindowState win1 = newWindowBuilder("app1", TYPE_APPLICATION).setWindowToken(
                activity).build();
        final WindowState startingWin = newWindowBuilder("startingWin",
                TYPE_APPLICATION_STARTING).setWindowToken(activity).build();
        final WindowState baseWin = newWindowBuilder("baseWin",
                TYPE_BASE_APPLICATION).setWindowToken(activity).build();
        final WindowState win4 = newWindowBuilder("win4", TYPE_APPLICATION).setWindowToken(
                activity).build();

        // Should not contain the windows that were added above.
        assertEquals(4, activity.getChildCount());
        assertTrue(activity.mChildren.contains(win1));
        assertTrue(activity.mChildren.contains(startingWin));
        assertTrue(activity.mChildren.contains(baseWin));
        assertTrue(activity.mChildren.contains(win4));

        // The starting window should be on-top of all other windows.
        assertEquals(startingWin, activity.getTopChild());

        // The base application window should be below all other windows.
        assertEquals(baseWin, activity.getBottomChild());
        activity.removeImmediately();
    }

    @Test
    @Presubmit
    public void testFindMainWindow() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        assertNull(activity.findMainWindow());

        final WindowState window1 = newWindowBuilder("window1",
                TYPE_BASE_APPLICATION).setWindowToken(activity).build();
        final WindowState window11 = newWindowBuilder("window11", FIRST_SUB_WINDOW).setParent(
                window1).setWindowToken(activity).build();
        final WindowState window12 = newWindowBuilder("window12", FIRST_SUB_WINDOW).setParent(
                window1).setWindowToken(activity).build();
        assertEquals(window1, activity.findMainWindow());
        window1.mAnimatingExit = true;
        assertEquals(window1, activity.findMainWindow());
        final WindowState window2 = newWindowBuilder("window2",
                TYPE_APPLICATION_STARTING).setWindowToken(activity).build();
        assertEquals(window2, activity.findMainWindow());
        activity.removeImmediately();
    }

    @SetupWindows(addWindows = W_ACTIVITY)
    @Test
    public void testLandscapeSeascapeRotationByApp() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        mDisplayContent.getDisplayRotation().setFixedToUserRotation(
                android.view.IWindowManager.FIXED_TO_USER_ROTATION_DISABLED);
        final Task task = new TaskBuilder(mSupervisor)
                .setDisplay(mDisplayContent).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.setTitle("AppWindow");
        final TestWindowState appWindow = createWindowState(attrs, activity);
        activity.addWindow(appWindow);
        spyOn(appWindow);

        // Set initial orientation and update.
        activity.setOrientation(SCREEN_ORIENTATION_LANDSCAPE);
        mDisplayContent.updateOrientationAndComputeConfig(false /* forceUpdate */);
        assertEquals(SCREEN_ORIENTATION_LANDSCAPE, mDisplayContent.getLastOrientation());
        appWindow.mResizeReported = false;

        // Update the orientation to perform 180 degree rotation and check that resize was reported.
        activity.setOrientation(SCREEN_ORIENTATION_REVERSE_LANDSCAPE);
        mDisplayContent.updateOrientationAndComputeConfig(false /* forceUpdate */);
        // In this test, DC will not get config update. Set the waiting flag to false.
        mDisplayContent.mWaitingForConfig = false;
        mWm.mRoot.performSurfacePlacement();
        assertEquals(SCREEN_ORIENTATION_REVERSE_LANDSCAPE, mDisplayContent.getLastOrientation());
        assertTrue(appWindow.mResizeReported);
        appWindow.removeImmediately();
    }

    @SetupWindows(addWindows = W_ACTIVITY)
    @Test
    public void testLandscapeSeascapeRotationByPolicy() {
        final Task task = new TaskBuilder(mSupervisor)
                .setDisplay(mDisplayContent).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        final DisplayRotation displayRotation = mDisplayContent.getDisplayRotation();
        spyOn(displayRotation);

        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.setTitle("RotationByPolicy");
        final TestWindowState appWindow = createWindowState(attrs, activity);
        activity.addWindow(appWindow);
        spyOn(appWindow);

        // Set initial orientation and update.
        performRotation(displayRotation, Surface.ROTATION_0);
        appWindow.mResizeReported = false;

        // Update the rotation to perform 180 degree rotation and check that resize was reported.
        performRotation(displayRotation, Surface.ROTATION_270);
        assertTrue(appWindow.mResizeReported);
    }

    @SetupWindows(addWindows = W_ACTIVITY)
    @Test
    @EnableFlags({Flags.FLAG_CAMERA_COMPAT_UPDATE_TREATMENT_ON_ROTATION})
    public void testDeviceRotated_notifiesCameraCompat() {
        final ActivityRecord activity = setupDisplayAndActivityForCameraCompat(
                /* isCameraRunning */ true, WINDOWING_MODE_FULLSCREEN);
        final DisplayRotation displayRotation = mDisplayContent.getDisplayRotation();
        spyOn(displayRotation);
        // Set initial rotation.
        performRotation(displayRotation, Surface.ROTATION_0);
        final AppCompatCameraPolicy cameraPolicy = activity.mWmService.mAppCompatCameraPolicy;
        spyOn(cameraPolicy.mSimReqOrientationPolicy);

        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.setTitle("RotationByPolicy");
        final TestWindowState appWindow = createWindowState(attrs, activity);
        activity.addWindow(appWindow);
        spyOn(appWindow);

        // Rotate the display.
        performRotation(displayRotation, Surface.ROTATION_90);
        verify(cameraPolicy.mSimReqOrientationPolicy).onDisplayRotationChanged(activity,
                Surface.ROTATION_90);
    }

    @SetupWindows(addWindows = W_ACTIVITY)
    @Test
    @EnableFlags({Flags.FLAG_CAMERA_COMPAT_UPDATE_TREATMENT_ON_ROTATION})
    public void testWindowingModeChanged_notifiesCameraCompat() {
        final ActivityRecord activity = setupDisplayAndActivityForCameraCompat(
                /* isCameraRunning */ true, WINDOWING_MODE_FULLSCREEN);
        final AppCompatCameraPolicy cameraPolicy = activity.mWmService.mAppCompatCameraPolicy;
        spyOn(cameraPolicy.mSimReqOrientationPolicy);

        activity.getTask().setWindowingMode(WINDOWING_MODE_FREEFORM);
        ensureActivityConfiguration(activity);

        verify(cameraPolicy.mSimReqOrientationPolicy).onWindowingModeChanged(activity,
                WINDOWING_MODE_FREEFORM);
    }

    private void performRotation(DisplayRotation spiedRotation, int rotationToReport) {
        doReturn(rotationToReport).when(spiedRotation).rotationForOrientation(anyInt(), anyInt());
        mWm.updateRotation(false, false);
    }

    @Test
    @Presubmit
    public void testGetOrientation() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.setVisible(true);

        activity.setOrientation(SCREEN_ORIENTATION_LANDSCAPE);

        activity.setOccludesParent(false);
        // Can specify orientation if app doesn't occludes parent.
        assertEquals(SCREEN_ORIENTATION_LANDSCAPE, activity.getOrientation());

        doReturn(true).when(activity).shouldIgnoreOrientationRequests();
        assertEquals(SCREEN_ORIENTATION_UNSET, activity.getOrientation());

        doReturn(false).when(activity).shouldIgnoreOrientationRequests();
        activity.setOccludesParent(true);
        activity.setVisible(false);
        activity.setVisibleRequested(false);
        // Can not specify orientation if app isn't visible even though it occludes parent.
        assertEquals(SCREEN_ORIENTATION_UNSET, activity.getOrientation());
        // Can specify orientation if the current orientation candidate is orientation behind.
        assertEquals(SCREEN_ORIENTATION_LANDSCAPE,
                activity.getOrientation(SCREEN_ORIENTATION_BEHIND));
        activity.makeFinishingLocked();
        assertEquals("Finishing activity must not report orientation",
                SCREEN_ORIENTATION_UNSET, activity.getOrientation(SCREEN_ORIENTATION_BEHIND));

        final ActivityRecord translucentActivity = new ActivityBuilder(mAtm)
                .setActivityTheme(android.R.style.Theme_Translucent)
                .setCreateTask(true).build();
        assertFalse(translucentActivity.providesOrientation());
        translucentActivity.setOccludesParent(true);
        assertTrue(translucentActivity.providesOrientation());
    }

    @Test
    @Presubmit
    public void testKeyguardFlagsDuringRelaunch() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.flags |= FLAG_SHOW_WHEN_LOCKED | FLAG_DISMISS_KEYGUARD;
        attrs.setTitle("AppWindow");
        final TestWindowState appWindow = createWindowState(attrs, activity);

        // Add window with show when locked flag
        activity.addWindow(appWindow);
        assertTrue(activity.containsShowWhenLockedWindow()
                && activity.containsDismissKeyguardWindow());

        // Start relaunching
        activity.startRelaunching();
        assertTrue(activity.containsShowWhenLockedWindow()
                && activity.containsDismissKeyguardWindow());

        // Remove window and make sure that we still report back flag
        activity.removeChild(appWindow);
        assertTrue(activity.containsShowWhenLockedWindow()
                && activity.containsDismissKeyguardWindow());

        // Finish relaunching and ensure flag is now not reported
        activity.finishRelaunching();
        assertFalse(activity.containsShowWhenLockedWindow()
                || activity.containsDismissKeyguardWindow());
    }

    @Test
    public void testStuckExitingWindow() {
        final WindowState closingWindow = newWindowBuilder("closingWindow",
                FIRST_APPLICATION_WINDOW).build();
        closingWindow.mAnimatingExit = true;
        closingWindow.setRemovalRequested(true);
        closingWindow.mActivityRecord.commitVisibility(
                false /* visible */, true /* performLayout */);

        // We pretended that we were running an exit animation, but that should have been cleared up
        // by changing visibility of ActivityRecord
        closingWindow.removeIfPossible();
        assertTrue(closingWindow.mRemoved);
    }

    @Test
    public void testSetOrientation() {
        assertSetOrientation(Build.VERSION_CODES.VANILLA_ICE_CREAM, CATEGORY_SOCIAL, true);
    }

    @Test
    public void testSetOrientation_restrictedByTargetSdk() {
        makeDisplayLargeScreen(mDisplayContent);
        assertTrue(mDisplayContent.getIgnoreOrientationRequest());

        assertSetOrientation(Build.VERSION_CODES.CUR_DEVELOPMENT, CATEGORY_SOCIAL, false);
        assertSetOrientation(Build.VERSION_CODES.CUR_DEVELOPMENT, CATEGORY_GAME, true);

        // Blanket application, also ignoring Target SDK
        mWm.mConstants.mIgnoreActivityOrientationRequestLargeScreen = true;
        assertSetOrientation(Build.VERSION_CODES.VANILLA_ICE_CREAM, CATEGORY_SOCIAL, false);
    }

    private void assertSetOrientation(int targetSdk, int category, boolean expectRotate) {
        final String packageName = targetSdk <= Build.VERSION_CODES.VANILLA_ICE_CREAM
                ? mContext.getPackageName() // WmTests uses legacy sdk.
                : null; // Simulate CUR_DEVELOPMENT by invalid package (see PlatformCompat).
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true)
                .setComponent(getUniqueComponentName(packageName)).build();
        activity.info.applicationInfo.category = category;

        // Assert orientation is unspecified to start.
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, activity.getOrientation());

        // Request orientation and see if it can be applied.
        activity.setOrientation(SCREEN_ORIENTATION_LANDSCAPE);
        if (expectRotate) {
            assertEquals("targetSdk=" + targetSdk + " should be able to enter landscape",
                    SCREEN_ORIENTATION_LANDSCAPE, activity.getOrientation());
        } else {
            assertEquals("targetSdk=" + targetSdk + " should not be able to enter landscape",
                    SCREEN_ORIENTATION_UNSPECIFIED, activity.getOrientation());
        }

        mDisplayContent.removeAppToken(activity.token);
        // Assert orientation is unset to after container is removed.
        assertEquals(SCREEN_ORIENTATION_UNSET, activity.getOrientation());
    }

    @Test
    @EnableCompatChanges({
            ActivityInfo.UNIVERSAL_RESIZABLE_BY_DEFAULT,
            AppCompatOrientationOverrides.OVERRIDE_OPT_OUT_UNIVERSAL_RESIZABLE_ORIENTATION
    })
    public void testRespectOrientation_overrideOptOutUniversalResizable() {
        makeDisplayLargeScreen(mDisplayContent);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true)
                .setScreenOrientation(SCREEN_ORIENTATION_LANDSCAPE)
                .setComponent(getUniqueComponentName(mContext.getPackageName())).build();

        assertEquals("OVERRIDE_OPT_OUT_UNIVERSAL_RESIZABLE_ORIENTATION should respect requested "
                        + "fixed orientation even when UNIVERSAL_RESIZABLE_BY_DEFAULT is enabled",
                SCREEN_ORIENTATION_LANDSCAPE, activity.getOrientation());
    }

    @Test
    public void testRespectTopFullscreenOrientation() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        mDisplayContent.getDisplayRotation().setFixedToUserRotation(
                android.view.IWindowManager.FIXED_TO_USER_ROTATION_DISABLED);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Configuration displayConfig = activity.mDisplayContent.getConfiguration();
        final Configuration activityConfig = activity.getConfiguration();
        activity.setOrientation(SCREEN_ORIENTATION_PORTRAIT);

        assertEquals(Configuration.ORIENTATION_PORTRAIT, displayConfig.orientation);
        assertEquals(Configuration.ORIENTATION_PORTRAIT, activityConfig.orientation);

        final ActivityRecord topActivity = createActivityRecord(activity.getTask());
        topActivity.setOrientation(SCREEN_ORIENTATION_LANDSCAPE);

        assertEquals(Configuration.ORIENTATION_LANDSCAPE, displayConfig.orientation);
        // Although the activity requested portrait, it is not the top activity that determines
        // the display orientation. So it should be able to inherit the orientation from parent.
        // Otherwise its configuration will be inconsistent that its orientation is portrait but
        // other screen configurations are in landscape, e.g. screenWidthDp, screenHeightDp, and
        // window configuration.
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, activityConfig.orientation);
    }

    @Test
    public void testCreateRemoveStartingWindow() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);
        activity.removeStartingWindow();
        waitUntilHandlersIdle();
        assertNoStartingWindow(activity);
    }

    @Test
    public void testAdjustStartingWindowFlagAffectKeyguardFlag() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);
        activity.mStartingWindow.mAttrs.flags |= FLAG_SHOW_WHEN_LOCKED;
        assertTrue(activity.containsShowWhenLockedWindow());

        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.setTitle("AppWindow");
        final WindowState win = createWindowState(attrs, activity);
        win.mAttrs.flags &= ~FLAG_SHOW_WHEN_LOCKED;
        // Simulate WindowManagerService.relayoutWindow
        win.adjustStartingWindowFlags();
        assertFalse(activity.containsShowWhenLockedWindow());
    }

    @Test
    public void testPostCleanupStartingWindow() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);
        // Simulate Shell remove starting window actively.
        activity.mStartingWindow.removeImmediately();
        assertNoStartingWindow(activity);
    }

    private void testLegacySplashScreen(int targetSdk, int verifyType) {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.mTargetSdk = targetSdk;
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);
        assertEquals(activity.mStartingData.mTypeParams & TYPE_PARAMETER_LEGACY_SPLASH_SCREEN,
                verifyType);
        activity.removeStartingWindow();
        waitUntilHandlersIdle();
        assertNoStartingWindow(activity);
    }

    @Test
    public void testCreateRemoveLegacySplashScreenWindow() {
        registerTestStartingWindowOrganizer();
        final String exceptionListKey = "splash_screen_exception_list";
        final String oldExceptionList = DeviceConfig.getProperty(
                DeviceConfig.NAMESPACE_WINDOW_MANAGER, exceptionListKey);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_WINDOW_MANAGER, exceptionListKey,
                DEFAULT_COMPONENT_PACKAGE_NAME, false);
        try {
            testLegacySplashScreen(Build.VERSION_CODES.R, TYPE_PARAMETER_LEGACY_SPLASH_SCREEN);
            testLegacySplashScreen(Build.VERSION_CODES.S, TYPE_PARAMETER_LEGACY_SPLASH_SCREEN);
            testLegacySplashScreen(Build.VERSION_CODES.TIRAMISU,
                    TYPE_PARAMETER_LEGACY_SPLASH_SCREEN);
            testLegacySplashScreen(Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                    TYPE_PARAMETER_LEGACY_SPLASH_SCREEN);
            testLegacySplashScreen(Build.VERSION_CODES.UPSIDE_DOWN_CAKE + 1,
                    TYPE_PARAMETER_LEGACY_SPLASH_SCREEN);
            // Above V
            testLegacySplashScreen(Build.VERSION_CODES.UPSIDE_DOWN_CAKE + 2, 0);
        } finally {
            DeviceConfig.setProperty(DeviceConfig.NAMESPACE_WINDOW_MANAGER, exceptionListKey,
                    oldExceptionList, false);
        }
    }

    @Test
    public void testTransferStartingWindow() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        activity1.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        activity2.addStartingWindow(mPackageName, android.R.style.Theme, activity1, true, true,
                false, true, false, false, false);
        waitUntilHandlersIdle();
        assertNoStartingWindow(activity1);
        assertHasStartingWindow(activity2);
    }

    @Test
    public void testTransferStartingWindowCanAnimate() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity1.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        activity2.addStartingWindow(mPackageName, android.R.style.Theme, activity1, true, true,
                false, true, false, false, false);
        waitUntilHandlersIdle();
        assertNoStartingWindow(activity1);
        assertHasStartingWindow(activity2);

        // Assert that bottom activity is allowed to do animation.
        ArrayList<WindowContainer> sources = new ArrayList<>();
        sources.add(activity2);
        doReturn(true).when(activity2).okToAnimate();
        doReturn(true).when(activity2).isAnimating();
    }
    @Test
    public void testTrackingStartingWindowThroughTrampoline() {
        final ActivityRecord sourceRecord = new ActivityBuilder(mAtm)
                .setCreateTask(true).setLaunchedFromUid(Process.SYSTEM_UID).build();
        sourceRecord.showStartingWindow(null /* prev */, true /* newTask */, false,
                true /* startActivity */, null);

        final ActivityRecord secondRecord = new ActivityBuilder(mAtm)
                .setTask(sourceRecord.getTask()).build();
        secondRecord.showStartingWindow(null /* prev */, true /* newTask */, false,
                true /* startActivity */, sourceRecord);
        assertFalse(secondRecord.mSplashScreenStyleSolidColor);
        secondRecord.onStartingWindowDrawn();

        final ActivityRecord finalRecord = new ActivityBuilder(mAtm)
                .setTask(sourceRecord.getTask()).build();
        finalRecord.showStartingWindow(null /* prev */, true /* newTask */, false,
                true /* startActivity */, secondRecord);
        assertTrue(finalRecord.mSplashScreenStyleSolidColor);
    }

    @Test
    public void testTransferStartingWindowFromFinishingActivity() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null /* transferFrom */,
                true /* newTask */, true /* taskSwitch */, false /* processRunning */,
                false /* allowTaskSnapshot */, false /* activityCreate */, false /* suggestEmpty
                */, false /* activityAllDrawn */);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);

        doCallRealMethod().when(task).startActivityLocked(
                any(), any(), anyBoolean(), anyBoolean(), any(), any());
        // In normal case, resumeFocusedTasksTopActivities() should be called after
        // startActivityLocked(). So skip resumeFocusedTasksTopActivities() in ActivityBuilder.
        doReturn(false).when(mRootWindowContainer)
                .resumeFocusedTasksTopActivities();
        // Make mVisibleSetFromTransferredStartingWindow true.
        final ActivityRecord middle = new ActivityBuilder(mAtm).setTask(task).build();
        task.startActivityLocked(middle, null /* topTask */,
                false /* newTask */, false /* isTaskSwitch */, null /* options */,
                null /* sourceRecord */);
        middle.makeFinishingLocked();

        assertNull(activity.mStartingWindow);
        assertHasStartingWindow(middle);

        final ActivityRecord top = new ActivityBuilder(mAtm).setTask(task).build();
        // Expect the visibility should be updated to true when transferring starting window from
        // a visible activity.
        top.setVisible(false);
        // The finishing middle should be able to transfer starting window to top.
        task.startActivityLocked(top, null /* topTask */,
                false /* newTask */, false /* isTaskSwitch */, null /* options */,
                null /* sourceRecord */);

        assertNull(middle.mStartingWindow);
        assertHasStartingWindow(top);
        assertTrue(top.isVisible());
        // The activity was visible by mVisibleSetFromTransferredStartingWindow, so after its
        // starting window is transferred, it should restore to invisible.
        assertFalse(middle.isVisible());
    }

    @Test
    public void testTransferStartingWindowSetFixedRotation() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm).setTask(task).build();
        topActivity.setVisible(false);
        task.positionChildAt(POSITION_TOP, topActivity, false /* includeParents */);
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();

        // Make activities to have different rotation from it display and set fixed rotation
        // transform to activity1.
        int rotation = (mDisplayContent.getRotation() + 1) % 4;
        mDisplayContent.setFixedRotationLaunchingApp(activity, rotation);
        // The configuration with rotation change should not trigger task-association.
        assertNotNull(activity.mStartingData);
        assertNull(activity.mStartingData.mAssociatedTask);
        doReturn(rotation).when(mDisplayContent)
                .rotationForActivityInDifferentOrientation(topActivity);

        // The transform will be finished because there is no running animation. Keep activity in
        // animating state to avoid the transform being finished.
        doReturn(true).when(activity).isAnimating(anyInt(), anyInt());
        // Make sure the fixed rotation transform linked to activity2 when adding starting window
        // on activity2.
        topActivity.addStartingWindow(mPackageName, android.R.style.Theme, activity, false, false,
                false, true, false, false, false);
        waitUntilHandlersIdle();
        assertTrue(topActivity.hasFixedRotationTransform());
    }

    @Test
    public void testTryTransferStartingWindowToNextRunningIfNeeded() {
        registerTestStartingWindowOrganizer();
        // Add two tasks on top of each other.
        final ActivityRecord activityTop = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord activityBottom = new ActivityBuilder(mAtm).build();
        activityTop.getTask().addChild(activityBottom, 0);

        // Add a starting window.
        activityTop.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();

        final WindowState startingWindow = activityTop.mStartingWindow;
        assertNotNull(startingWindow);

        // Make the top one invisible, and try transferring the starting window from the top to the
        // bottom one.
        activityTop.finishIfPossible(0, new Intent(), null, "test", false /* oomAdj */,
                null /* resultCallerInfo */);
        waitUntilHandlersIdle();

        // Expect getFrozenInsetsState will be null when transferring the starting window.
        assertNull(startingWindow.getFrozenInsetsState());

        // Assert that the bottom window now has the starting window.
        assertNoStartingWindow(activityTop);
        assertHasStartingWindow(activityBottom);
    }

    @Test
    public void testCleanUpSplashScreenWhenTransferFail() {
        registerTestStartingWindowOrganizer();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.addStartingWindow(mPackageName, android.R.style.Theme, null, true, true, false,
                true, false, false, false);
        waitUntilHandlersIdle();
        assertHasStartingWindow(activity);
        activity.setCustomizeSplashScreenExitAnimation(true /* enable */);
        activity.finishing = true;
        activity.onCopySplashScreenFinish(mock(SplashScreenView.SplashScreenViewParcelable.class));
        verify(activity).cleanUpSplashScreen();
    }

    @Test
    public void testStartingWindowInTaskFragment_RemoveAfterTrampolineInvisible() {
        testStartingWindowInTaskFragment_RemoveFrom(false, true);
    }

    @Test
    public void testStartingWindowInTaskFragment_RemoveAfterWindowDrawn() {
        testStartingWindowInTaskFragment_RemoveFrom(true, false);
    }

    private void testStartingWindowInTaskFragment_RemoveFrom(boolean firstWindowDrawn,
            boolean requestedInvisible) {
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final WindowState startingWindow = createWindowState(
                new WindowManager.LayoutParams(TYPE_APPLICATION_STARTING), activity1);
        activity1.addWindow(startingWindow);
        activity1.mStartingData = mock(StartingData.class);
        activity1.attachStartingWindow(startingWindow);
        final Task task = activity1.getTask();
        final Rect taskBounds = task.getBounds();
        final int width = taskBounds.width();
        final int height = taskBounds.height();
        final BiConsumer<TaskFragment, Rect> fragmentSetup = (fragment, bounds) -> {
            final Configuration config = fragment.getRequestedOverrideConfiguration();
            config.windowConfiguration.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
            config.windowConfiguration.setBounds(bounds);
            fragment.onRequestedOverrideConfigurationChanged(config);
        };

        final TaskFragment taskFragment1 = new TaskFragment(
                mAtm, null /* fragmentToken */, false /* createdByOrganizer */);
        fragmentSetup.accept(taskFragment1, new Rect(0, 0, width / 2, height));
        task.addChild(taskFragment1, POSITION_TOP);
        assertEquals(task, activity1.mStartingData.mAssociatedTask);
        assertEquals(activity1.mStartingData, task.mSharedStartingData);

        final TaskFragment taskFragment2 = new TaskFragment(
                mAtm, null /* fragmentToken */, false /* createdByOrganizer */);
        fragmentSetup.accept(taskFragment2, new Rect(width / 2, 0, width, height));
        task.addChild(taskFragment2, POSITION_TOP);
        final ActivityRecord activity2 = new ActivityBuilder(mAtm)
                .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE).build();
        activity2.setVisibleRequested(true);
        taskFragment2.addChild(activity2);
        assertTrue(activity2.isResizeable());
        activity1.reparent(taskFragment1, POSITION_TOP);

        // Adds an Activity which doesn't have shared starting data, and verify if it blocks
        // starting window removal.
        final ActivityRecord activity3 = new ActivityBuilder(mAtm).build();
        taskFragment2.addChild(activity3, POSITION_TOP);

        verify(activity1.getSyncTransaction()).reparent(eq(startingWindow.mSurfaceControl),
                eq(task.mSurfaceControl));
        assertEquals(task.mSurfaceControl, startingWindow.getAnimationLeashParent());
        assertEquals(taskFragment1.getBounds(), activity1.getBounds());
        // The activity was resized by task fragment, but starting window must still cover the task.
        assertEquals(taskBounds, activity1.mStartingWindow.getBounds());

        // The starting window is only removed when all embedded activities are drawn.
        final WindowState activityWindow = mock(WindowState.class);
        activity1.onFirstWindowDrawn(activityWindow);
        if (firstWindowDrawn) {
            activity2.onFirstWindowDrawn(activityWindow);
        }
        if (requestedInvisible) {
            activity2.setVisibleRequested(false);
        }
        assertNull(activity1.mStartingWindow);
        assertNull(task.mSharedStartingData);
    }

    @Test
    public void testStartingWindowInTaskFragmentWithVisibleTask() {
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity1.getTask();
        final Rect taskBounds = task.getBounds();
        final Rect tfBounds = new Rect(taskBounds.left, taskBounds.top,
                taskBounds.left + taskBounds.width() / 2, taskBounds.bottom);
        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm).setParentTask(task)
                .setBounds(tfBounds).build();

        final ActivityRecord activity2 = new ActivityBuilder(mAtm).build();
        final WindowState startingWindow = createWindowState(
                new WindowManager.LayoutParams(TYPE_APPLICATION_STARTING), activity1);
        taskFragment.addChild(activity2);
        activity2.addWindow(startingWindow);
        activity2.mStartingData = mock(StartingData.class);
        activity2.attachStartingWindow(startingWindow);

        assertNull(activity2.mStartingData.mAssociatedTask);
        assertNull(task.mSharedStartingData);
    }

    @Test
    public void testHasStartingWindow() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final WindowManager.LayoutParams attrs =
                new WindowManager.LayoutParams(TYPE_APPLICATION_STARTING);
        final TestWindowState startingWindow = createWindowState(attrs, activity);
        activity.mStartingData = mock(StartingData.class);
        activity.addWindow(startingWindow);
        assertTrue("Starting window should be present", activity.hasStartingWindow());
        activity.mStartingData = null;
        assertTrue("Starting window should be present", activity.hasStartingWindow());

        activity.removeChild(startingWindow);
        assertFalse("Starting window should not be present", activity.hasStartingWindow());
    }

    @Test
    public void testOnStartingWindowDrawn() {
        // Skip unnecessary resume top.
        mSupervisor.beginDeferResume();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        // The task-has-been-visible should not affect the decision of making transition ready.
        activity.getTask().setHasBeenVisible(true);
        activity.detachFromProcess();
        activity.mStartingData = new SplashScreenStartingData(mWm, 0, 0);
        registerTestTransitionPlayer();
        final Transition transition = activity.mTransitionController.requestTransitionIfNeeded(
                WindowManager.TRANSIT_OPEN, 0 /* flags */, null /* trigger */, mDisplayContent,
                ActionChain.test());
        activity.onStartingWindowDrawn();
        assertTrue(activity.mStartingData.mIsDisplayed);
        // The transition can be ready by the starting window of a visible-requested activity
        // without a running process.
        if (!transition.allReady()) {
            // Print unsatisfied conditions.
            transition.onSyncGroupTimeout(true /* isReadinessTimeout */);
            Assert.fail(transition + " must be ready by onStartingWindowDrawn");
        }

        // If other event makes the transition unready, the reentrant of onStartingWindowDrawn
        // should not replace the readiness again.
        transition.setReady(mDisplayContent, false);
        activity.onStartingWindowDrawn();
        assertFalse(transition.allReady());
    }

    @SetupWindows(addWindows = W_ACTIVITY)
    @Test
    @EnableFlags(Flags.FLAG_SYNC_INVISIBLE_TO_CLIENT_IF_NO_WINDOW)
    public void testSetVisibility_visibleToInvisible() {
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final ActivityRecord activity = mAppWindow.mActivityRecord;
        makeWindowVisibleAndDrawn(mAppWindow);
        // By default, activity is visible.
        assertTrue(activity.isVisible());
        assertTrue(activity.isVisibleRequested());
        assertTrue(mAppWindow.isDrawn());
        assertFalse(mAppWindow.setReportResizeHints());

        // Request the activity to be invisible. Since the visibility changes, app transition
        // animation should be applied on this activity.
        activity.mTransitionController.requestCloseTransitionIfNeeded(activity);
        activity.setVisibility(false);
        assertTrue(activity.isVisible());
        assertFalse(activity.isVisibleRequested());

        player.start();
        // ActivityRecord#commitVisibility(false) -> WindowState#sendAppVisibilityToClients().
        player.finish();
        assertFalse(activity.isVisible());
        assertFalse("Reset draw state after committing invisible", mAppWindow.isDrawn());
        assertTrue("Set pending redraw hint", mAppWindow.setReportResizeHints());

        // If the client updated to invisible, the redraw hint should be cleared to avoid extra
        // resize when it becomes visible again.
        mAppWindow.getWindowFrames().clearReportResizeHints();
        mAppWindow.setViewVisibility(View.GONE);
        assertFalse(mAppWindow.setReportResizeHints());

        // Verify that an activity without windows becomes client-invisible immediately.
        final ActivityRecord noWindowApp = new ActivityBuilder(mAtm).setCreateTask(true).build();
        assertTrue(noWindowApp.isClientVisible());
        requestTransition(noWindowApp, WindowManager.TRANSIT_CLOSE);
        noWindowApp.setVisibility(false);
        assertFalse(noWindowApp.isClientVisible());
    }

    @Test
    public void testSetVisibility_invisibleToVisible() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true).setVisible(false).build();
        assertFalse(activity.isVisible());
        assertFalse(activity.isVisibleRequested());

        // Request the activity to be visible. Since the visibility changes, app transition
        // animation should be applied on this activity.
        requestTransition(activity, WindowManager.TRANSIT_OPEN);
        mWm.mRoot.resumeFocusedTasksTopActivities();
        assertFalse(activity.isVisible());
        assertTrue(activity.isVisibleRequested());
        assertTrue(activity.inTransition());

        final Transition transition = activity.mTransitionController.getCollectingTransition();
        assertNotNull(transition);
        mWm.mAnimator.ready();
        transition.start();
        mWm.mSyncEngine.abort(transition.getSyncId());
        transition.finishTransition(ActionChain.testFinish(transition));
        waitUntilWindowAnimatorIdle();
        verify(mTransaction).show(activity.mSurfaceControl);
    }

    @Test
    public void testSetVisibility_invisibleToInvisible() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true).setVisible(false).build();
        requestTransition(activity, WindowManager.TRANSIT_CLOSE);

        // Request the activity to be invisible. Since the activity is already invisible, no app
        // transition should be applied on this activity.
        activity.setVisibility(false);
        assertFalse(activity.isVisible());
        assertFalse(activity.isVisibleRequested());
        assertFalse(activity.inTransition());
    }

    @Test
    public void testInClosingAnimation_visibilityNotCommitted_doNotHideSurface() {
        final WindowState app = newWindowBuilder("app", TYPE_APPLICATION).build();
        makeWindowVisibleAndDrawn(app);

        // Put the activity in close transition.
        requestTransition(app.mActivityRecord, WindowManager.TRANSIT_CLOSE);

        // Remove window during transition, so it is requested to hide, but won't be committed until
        // the transition is finished.
        app.mActivityRecord.onRemovedFromDisplay();
        app.mActivityRecord.prepareSurfaces();

        assertFalse(app.mActivityRecord.isVisibleRequested());
        assertTrue(app.mActivityRecord.isVisible());
        verify(mTransaction, never()).hide(app.mActivityRecord.mSurfaceControl);
    }

    @Test
    public void testInClosingAnimation_visibilityCommitted_hideSurface() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        mWm.mAnimator.ready();

        // Commit visibility without a transition.
        activity.commitVisibility(false /* visible */, false /* performLayout */);

        assertFalse(activity.isVisibleRequested());
        assertFalse(activity.isVisible());

        waitUntilWindowAnimatorIdle();
        verify(mTransaction).setVisibility(activity.mSurfaceControl, false);
    }

    @Test // b/162542125
    public void testInputDispatchTimeout() throws RemoteException {
        final ActivityRecord activity = createActivityWithTask();
        final WindowProcessController wpc = activity.app;
        spyOn(wpc);
        doReturn(true).when(wpc).isInstrumenting();
        final ActivityRecord instrumentingActivity = createActivityOnDisplay(
                true /* defaultDisplay */, wpc);
        assertEquals(INSTRUMENTATION_KEY_DISPATCHING_TIMEOUT_MILLIS,
                instrumentingActivity.mInputDispatchingTimeoutMillis);

        doReturn(false).when(wpc).isInstrumenting();
        final ActivityRecord nonInstrumentingActivity = createActivityOnDisplay(
                true /* defaultDisplay */, wpc);
        assertEquals(DEFAULT_DISPATCHING_TIMEOUT_MILLIS,
                nonInstrumentingActivity.mInputDispatchingTimeoutMillis);

        final ActivityRecord noProcActivity = createActivityOnDisplay(true /* defaultDisplay */,
                null);
        assertEquals(DEFAULT_DISPATCHING_TIMEOUT_MILLIS,
                noProcActivity.mInputDispatchingTimeoutMillis);
    }

    @Test
    public void testEnsureActivitiesVisibleAnotherUserTasks() {
        // Create an activity with hierarchy:
        //    RootTask
        //       - TaskFragment
        //          - Activity
        DisplayContent display = createNewDisplay();
        Task rootTask = createTask(display);
        ActivityRecord activity = createActivityRecord(rootTask);
        final TaskFragment taskFragment = new TaskFragment(mAtm, new Binder(),
                true /* createdByOrganizer */, true /* isEmbedded */);
        activity.getTask().addChild(taskFragment, POSITION_TOP);
        activity.reparent(taskFragment, POSITION_TOP);

        // Ensure the activity visibility is updated even it is not shown to current user.
        activity.setVisibleRequested(true);
        doReturn(false).when(activity).showToCurrentUser();
        spyOn(taskFragment);
        doReturn(false).when(taskFragment).shouldBeVisible(any());
        display.ensureActivitiesVisible(null /* starting */, false /* notifyClients */);
        assertFalse(activity.isVisibleRequested());
    }

    @Test
    public void testShellTransitionTaskWindowingModeChange() {
        final ActivityRecord activity = createActivityWithTask();
        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_FULLSCREEN);

        assertTrue(activity.isVisible());
        assertTrue(activity.isVisibleRequested());
        assertEquals(WINDOWING_MODE_FULLSCREEN, activity.getWindowingMode());

        registerTestTransitionPlayer();
        Transition tr = task.mTransitionController.requestStartTransition(
                task.mTransitionController.createTransition(TRANSIT_PIP), task, null, null);
        tr.collect(task);
        task.setWindowingMode(WINDOWING_MODE_PINNED);

        // Collect activity in the transition if the Task windowing mode is going to change.
        assertTrue(activity.inTransition());
    }

    /**
     * Verifies the task is moved to back when back pressed if the root activity was originally
     * started from Launcher.
     */
    @Test
    public void testMoveTaskToBackWhenStartedFromLauncher() {
        final Task task = createTask(mDisplayContent);
        final ActivityRecord ar = createActivityRecord(task);
        task.realActivity = ar.mActivityComponent;
        ar.intent.setAction(Intent.ACTION_MAIN);
        ar.intent.addCategory(Intent.CATEGORY_LAUNCHER);
        doReturn(true).when(ar).isLaunchSourceType(eq(LAUNCH_SOURCE_TYPE_HOME));

        mAtm.mActivityClientController.onBackPressed(ar.token, null /* callback */);
        verify(task).moveTaskToBack(any());
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    public void testBackOnTaskRoot_onComputerControlDisplay_movesToBack() throws Throwable {
        final var callback = mock(IRequestFinishCallback.class);
        final Task task = createTask(mDisplayContent);
        final ActivityRecord ar = createActivityRecord(task);
        task.realActivity = ar.mActivityComponent;
        ar.mAtmService.mHasCompanionDeviceSetupFeature = true;
        when(mVirtualDeviceManagerInternal.isComputerControlDisplay(ar.getDisplayId()))
            .thenReturn(true);

        mAtm.mActivityClientController.onBackPressed(ar.token, callback);

        verify(task).moveTaskToBack(any());
        verify(callback, never()).requestFinish();
    }

    /**
     * Verifies the {@link ActivityRecord#moveFocusableActivityToTop} returns {@code false} if
     * there's a PIP task on top.
     */
    @Test
    public void testMoveFocusableActivityToTop() {
        // Create a Task
        final Task task = createTask(mDisplayContent);
        final ActivityRecord ar = createActivityRecord(task);

        // Create a PIP Task on top
        final Task pipTask = createTask(mDisplayContent);
        doReturn(true).when(pipTask).inPinnedWindowingMode();

        // Verifies that the Task is not moving-to-top.
        assertFalse(ar.moveFocusableActivityToTop("test"));
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_HOME_FOCUS_WHILE_PEEKING)
    public void testWindowsAreFocusable() {
        final Task task = createTask(mDisplayContent);
        final ActivityRecord ar = createActivityRecord(task);

        // Standard state: focusable & attached -> windows are focusable
        spyOn(ar);
        doReturn(true).when(ar).isFocusable();
        doReturn(true).when(ar).isAttached();
        assertTrue(ar.windowsAreFocusable());

        // Non-focusable -> windows are not focusable
        doReturn(false).when(ar).isFocusable();
        assertFalse(ar.windowsAreFocusable());

        // Focusable but not attached -> windows are not focusable
        doReturn(true).when(ar).isFocusable();
        doReturn(false).when(ar).isAttached();
        assertFalse(ar.windowsAreFocusable());
    }

    @Test
    public void testPauseConfigDispatch() throws RemoteException {
        final Task task = new TaskBuilder(mSupervisor)
                .setDisplay(mDisplayContent).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(
                TYPE_BASE_APPLICATION);
        attrs.setTitle("AppWindow");
        final TestWindowState appWindow = createWindowState(attrs, activity);
        activity.addWindow(appWindow);

        clearInvocations(mClientLifecycleManager);
        clearInvocations(activity);

        Configuration ro = activity.getRequestedOverrideConfiguration();
        ro.windowConfiguration.setBounds(new Rect(20, 0, 120, 200));
        activity.onRequestedOverrideConfigurationChanged(ro);
        activity.ensureActivityConfiguration();
        mWm.mRoot.performSurfacePlacement();

        // policy will center the bounds, so just check for matching size here.
        assertEquals(100, activity.getWindowConfiguration().getBounds().width());
        assertEquals(100, appWindow.getWindowConfiguration().getBounds().width());
        // No scheduled transactions since it asked for a restart.
        verify(mClientLifecycleManager, times(1)).scheduleTransaction(any());
        verify(activity, times(1)).setLastReportedConfiguration(any(), any());
        assertTrue(appWindow.mResizeReported);

        // act like everything drew and went idle
        appWindow.mResizeReported = false;
        makeLastConfigReportedToClient(appWindow, true);

        // Now pause dispatch and try to resize
        activity.pauseConfigurationDispatch();

        ro.windowConfiguration.setBounds(new Rect(20, 0, 150, 200));
        activity.onRequestedOverrideConfigurationChanged(ro);
        activity.ensureActivityConfiguration();
        mWm.mRoot.performSurfacePlacement();

        // Activity should get new config (core-side)
        assertEquals(130, activity.getWindowConfiguration().getBounds().width());
        // But windows should not get new config.
        assertEquals(100, appWindow.getWindowConfiguration().getBounds().width());
        // The client shouldn't receive any changes
        verify(mClientLifecycleManager, times(1)).scheduleTransaction(any());
        // and lastReported shouldn't be set.
        verify(activity, times(1)).setLastReportedConfiguration(any(), any());
        // There should be no resize reported to client.
        assertFalse(appWindow.mResizeReported);

        // Now resume dispatch
        activity.resumeConfigurationDispatch();
        mWm.mRoot.performSurfacePlacement();

        // Windows and client should now receive updates
        verify(activity, times(2)).setLastReportedConfiguration(any(), any());
        verify(mClientLifecycleManager, times(2)).scheduleTransaction(any());
        assertEquals(130, appWindow.getWindowConfiguration().getBounds().width());
        assertTrue(appWindow.mResizeReported);
    }

    @Test
    public void testCapturedLink() {
        final ActivityRecord activity1 = createActivityWithTask();
        final ActivityRecord activity2 = createActivityRecord(activity1.getTask());
        activity2.intent.setAction(Intent.ACTION_VIEW);
        activity2.intent.setData(Uri.parse("https://source.android.com/"));
        activity2.setState(RESUMED, "test");
        assertNotNull(activity1.getTask().getTaskInfo().capturedLink);

        activity2.makeFinishingLocked();
        assertNull(activity1.getTask().getTaskInfo().capturedLink);
    }

    @Test
    public void testConfigChange_doesNotRelaunch() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.configChanges = CONFIG_KEYBOARD | CONFIG_KEYBOARD_HIDDEN | CONFIG_NAVIGATION
                | CONFIG_TOUCHSCREEN | CONFIG_COLOR_MODE;
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        final Configuration newConfig = new Configuration();
        newConfig.keyboard |= Configuration.KEYBOARD_QWERTY;
        newConfig.keyboardHidden |= Configuration.KEYBOARDHIDDEN_NO;
        newConfig.navigation |= Configuration.NAVIGATION_DPAD;
        newConfig.touchscreen |= Configuration.TOUCHSCREEN_FINGER;
        newConfig.colorMode |= Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_YES;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        assertFalse(activity.isRelaunching());
    }

    /**
     * Verifies that {@link ActivityInfo#SIZE_CONFIG_MASK} incorporates all expected size-related
     * configuration flags: orientation, screen layout, screen size, and smallest screen size.
     */
    @Test
    public void testSizeConfigMask_includesExpectedConfigs() {
        final int expectedMask =
                CONFIG_ORIENTATION
                        | CONFIG_SCREEN_LAYOUT
                        | CONFIG_SCREEN_SIZE
                        | CONFIG_SMALLEST_SCREEN_SIZE;
        assertEquals(expectedMask, SIZE_CONFIG_MASK);
    }

    /**
     * Verifies that when {@link Flags#FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES} is disabled, {@link
     * ActivityRecord#getHandledConfigChanges()} returns the raw configuration changes declared in
     * the manifest without synthesizing size flags.
     */
    @Test
    @DisableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    public void testHandledConfigChanges_consolidationDisabled_returnsRaw() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.configChanges = CONFIG_ORIENTATION;
        assertEquals(CONFIG_ORIENTATION, activity.getHandledConfigChanges());
    }

    /**
     * Verifies that when size consolidation is enabled, declaring a single size-related flag (e.g.,
     * {@link ActivityInfo#CONFIG_ORIENTATION}) causes {@link
     * ActivityRecord#getHandledConfigChanges()} to synthesize handling for all flags in {@link
     * ActivityInfo#SIZE_CONFIG_MASK}.
     */
    @Test
    @EnableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testHandledConfigChanges_singleSizeFlag_synthesizesFullMask() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.configChanges = CONFIG_ORIENTATION;
        assertEquals(SIZE_CONFIG_MASK, activity.getHandledConfigChanges() & SIZE_CONFIG_MASK);
    }

    /**
     * Verifies that when an activity explicitly opts out of size consolidation via manifest
     * property {@link ActivityInfo#PROPERTY_COMPAT_CONSOLIDATE_SIZE_CONFIG_CHANGES}, {@link
     * ActivityRecord#getHandledConfigChanges()} returns raw configuration changes.
     */
    @Test
    @EnableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testHandledConfigChanges_manifestOptOut_returnsRaw() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.configChanges = CONFIG_ORIENTATION;

        AppCompatRecreateOnConfigChangePolicy policy =
                activity.mAppCompatController.getRecreateOnConfigChangePolicy();
        spyOn(policy);
        doReturn(true).when(policy).isConsolidateSizeConfigChangesOptOut();

        assertEquals(CONFIG_ORIENTATION, activity.getHandledConfigChanges());
    }

    /**
     * Verifies the Safety Gate logic: when an activity declares zero size-related flags (e.g., only
     * {@link ActivityInfo#CONFIG_LOCALE}), {@link ActivityRecord#getHandledConfigChanges()} skips
     * consolidation and returns raw configuration changes.
     */
    @Test
    @EnableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testHandledConfigChanges_noSizeFlags_returnsRaw() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.configChanges = ActivityInfo.CONFIG_LOCALE;
        assertEquals(ActivityInfo.CONFIG_LOCALE, activity.getHandledConfigChanges());
    }

    /**
     * Verifies that when {@link Flags#FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES} and {@link
     * ActivityInfo#FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES} are enabled, an activity that only
     * declared {@link ActivityInfo#CONFIG_ORIENTATION} will have its handled mask expanded to cover
     * {@link ActivityInfo#SIZE_CONFIG_MASK}. Consequently, changes to {@code smallestScreenWidthDp}
     * (such as unfolding a foldable device) will suppress activity relaunching and dispatch {@code
     * onConfigurationChanged} instead.
     */
    @Test
    @EnableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testShouldRelaunch_sizeConsolidated_suppressesRelaunch() {
        final ComponentName component = ComponentName.createRelative(mContext,
                ActivityRecordTests.class.getName());
        final ActivityRecord activity = new ActivityBuilder(mAtm).setComponent(component)
                .setCreateTask(true).build();
        activity.info.configChanges = CONFIG_ORIENTATION;
        activity.finishRelaunching();

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.smallestScreenWidthDp += 100;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        assertFalse(activity.isRelaunching());
    }

    /**
     * Verifies that when {@link Flags#FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES} is disabled, {@link
     * ActivityRecord#getHandledConfigChanges()} skips consolidation and returns raw.
     */
    @Test
    @DisableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @EnableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testHandledConfigChanges_flagDisabled_returnsRaw() {
        final ComponentName component = ComponentName.createRelative(mContext,
                ActivityRecordTests.class.getName());
        final ActivityRecord activity = new ActivityBuilder(mAtm).setComponent(component)
                .setCreateTask(true).build();
        activity.info.configChanges = CONFIG_ORIENTATION;
        assertEquals(CONFIG_ORIENTATION, activity.getHandledConfigChanges());
    }

    /**
     * Verifies that when {@link ActivityInfo#FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES} is disabled,
     * {@link ActivityRecord#getHandledConfigChanges()} skips consolidation and returns raw.
     */
    @Test
    @EnableFlags(Flags.FLAG_CONSOLIDATE_SIZE_CONFIG_CHANGES)
    @DisableCompatChanges({FORCE_CONSOLIDATE_SIZE_CONFIG_CHANGES})
    public void testHandledConfigChanges_compatChangeDisabled_returnsRaw() {
        final ActivityRecord activity = createActivityWithTask();
        activity.info.applicationInfo.packageName = mContext.getPackageName();
        activity.info.configChanges = CONFIG_ORIENTATION;
        assertEquals(CONFIG_ORIENTATION, activity.getHandledConfigChanges());
    }

    @Test
    public void testKeyboardConfigChange_relaunchWithKeyboardResources() {
        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();

        AppCompatRecreateOnConfigChangePolicy policy = activity.mAppCompatController
                .getRecreateOnConfigChangePolicy();
        spyOn(policy);
        doReturn(ActivityInfo.CONFIG_KEYBOARD).when(policy).getRecreateConfigMask();

        final Task task = activity.getTask();
        activity.setState(RESUMED, "Testing");

        final Configuration newConfig = new Configuration();
        newConfig.keyboard |= Configuration.KEYBOARD_QWERTY;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        assertTrue(activity.isRelaunching());
    }

    @Test
    public void testDensityConfigChange_inPip_doesNotRelaunch() {
        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();

        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_PINNED);
        activity.setState(RESUMED, "Testing");

        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.densityDpi += 100;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        assertFalse(activity.isRelaunching());
    }

    @Test
    public void testDensityConfigChange_notInPip_relaunches() {
        final ActivityRecord activity = createActivityWithTask();
        // The activity will already be relaunching out of the gate, finish the relaunch so we can
        // test properly.
        activity.finishRelaunching();

        final Task task = activity.getTask();
        task.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        activity.setState(RESUMED, "Testing");

        final Configuration newConfig = new Configuration(task.getConfiguration());
        newConfig.densityDpi += 100;
        task.onRequestedOverrideConfigurationChanged(newConfig);
        ensureActivityConfiguration(activity);

        assertTrue(activity.isRelaunching());
    }

    private ActivityRecord setupDisplayAndActivityForCameraCompat(boolean isCameraRunning,
            int windowingMode) {
        doReturn(true).when(() -> DesktopModeHelper.canEnterDesktopMode(any()));
        mWm.mAppCompatCameraPolicy.reInit();
        mDisplayContent.setIgnoreOrientationRequest(true);
        setupCameraRunning(isCameraRunning);
        final TaskDisplayArea tda = mDisplayContent.getDefaultTaskDisplayArea();
        spyOn(tda);
        doReturn(true).when(tda).supportsNonResizableMultiWindow();
        final Task rootTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setWindowingMode(windowingMode).build();
        doReturn(mDisplayContent.getDisplayInfo())
                .when(mDisplayContent.mWmService.mDisplayManagerInternal).getDisplayInfo(anyInt());
        rootTask.setBounds(0, 0, 1000, 500);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(ComponentName.createRelative(mContext,
                        com.android.server.wm.ActivityRecordTests.class.getName()))
                .setTask(rootTask)
                .setParentTask(rootTask)
                .setCreateTask(true)
                .setOnTop(true)
                .setResizeMode(RESIZE_MODE_RESIZEABLE)
                .setScreenOrientation(SCREEN_ORIENTATION_PORTRAIT)
                .build();
        activity.mAppCompatController.getSizeCompatModePolicy().clearSizeCompatMode();
        return activity;
    }

    private void setupCameraRunning(boolean isCameraRunning) {
        final CameraStateMonitor cameraStateMonitor = mWm.mAppCompatCameraPolicy
                .mCameraStateMonitor;
        spyOn(cameraStateMonitor);
        doReturn(isCameraRunning).when(cameraStateMonitor).isCameraRunningForActivity(any());
        final AppCompatCameraSimReqOrientationPolicy cameraPolicy = mWm.mAppCompatCameraPolicy
                .mSimReqOrientationPolicy;
        if (cameraPolicy == null) {
            return;
        }
        spyOn(cameraPolicy);
        doReturn(isCameraRunning).when(cameraPolicy).isFreeformLetterboxingForCameraAllowed(any());
    }

    private void assertHasStartingWindow(ActivityRecord atoken) {
        assertNotNull(atoken.mStartingSurface);
        assertNotNull(atoken.mStartingData);
        assertNotNull(atoken.mStartingWindow);
    }

    private void assertNoStartingWindow(ActivityRecord atoken) {
        assertNull(atoken.mStartingSurface);
        assertNull(atoken.mStartingWindow);
        assertNull(atoken.mStartingData);
        atoken.forAllWindows(windowState -> {
            assertFalse(windowState.getBaseType() == TYPE_APPLICATION_STARTING);
        }, true);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_FIX_WM_DEADLOCK_IN_CONTENT_URI_PERMISSION_APIS)
    public void testValidateAndAddPrecomputedInitialCallerInfo_addsCallerInfoToState() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setLaunchedFromUid(1000).build();
        final ActivityCallerState.CallerInfo callerInfo =
                new ActivityCallerState.CallerInfo(1000, "com.example.caller", false);

        activity.validateAndAddPrecomputedInitialCallerInfo(callerInfo);

        assertThat(activity.mCallerState.hasCaller(
                activity.initialCallerInfoAccessToken)).isTrue();
        assertThat(activity.mCallerState.getUid(
                activity.initialCallerInfoAccessToken)).isEqualTo(1000);
        assertThat(activity.mCallerState.getPackage(activity.initialCallerInfoAccessToken))
                .isEqualTo("com.example.caller");
        assertThat(activity.mCallerState.isShareIdentityEnabled(
                activity.initialCallerInfoAccessToken)).isFalse();
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_FIX_WM_DEADLOCK_IN_CONTENT_URI_PERMISSION_APIS)
    public void testValidateAndAddPrecomputedInitialCallerInfo_uidMismatch_rejectsCaller() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setLaunchedFromUid(2000).build();
        final ActivityCallerState.CallerInfo callerInfo =
                new ActivityCallerState.CallerInfo(1000, "com.example.caller", false);

        activity.validateAndAddPrecomputedInitialCallerInfo(callerInfo);

        assertThat(activity.mCallerState.hasCaller(
                activity.initialCallerInfoAccessToken)).isFalse();
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_FIX_WM_DEADLOCK_IN_CONTENT_URI_PERMISSION_APIS)
    public void testValidateAndAddPrecomputedCallerInfo_addsCallerInfoToState() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).build();
        final IBinder callerToken = new Binder();
        final ActivityCallerState.CallerInfo callerInfo =
                new ActivityCallerState.CallerInfo(1000, "com.example.caller",
                        true /* isShareIdentityEnabled */);

        activity.validateAndAddPrecomputedCallerInfo(callerToken, callerInfo, new Intent(),
                1000 /* callerUid */, true /* isShareIdentityEnabled */);

        assertThat(activity.mCallerState.hasCaller(callerToken)).isTrue();
        assertThat(activity.mCallerState.getUid(callerToken)).isEqualTo(1000);
        assertThat(activity.mCallerState.getPackage(callerToken)).isEqualTo("com.example.caller");
        assertThat(activity.mCallerState.isShareIdentityEnabled(callerToken)).isTrue();
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_FIX_WM_DEADLOCK_IN_CONTENT_URI_PERMISSION_APIS)
    public void testValidateAndAddPrecomputedCallerInfo_uidMismatch_rejectsCaller() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).build();
        final IBinder callerToken = new Binder();
        final ActivityCallerState.CallerInfo callerInfo =
                new ActivityCallerState.CallerInfo(1000, "com.example.caller", false);

        activity.validateAndAddPrecomputedCallerInfo(callerToken, callerInfo, new Intent(),
                2000 /* callerUid */, false /* isShareIdentityEnabled */);

        assertThat(activity.mCallerState.hasCaller(callerToken)).isFalse();
    }

    @Test
    public void testSetTaskDescription_withoutBitmap_stripsWireIconFilename() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityManager.TaskDescription td = new ActivityManager.TaskDescription();
        td.setIconFilename("/data/system_ce/0/recent_images/0_activity_icon_victim.png");

        activity.setTaskDescription(td);

        assertNull(activity.taskDescription.getIconFilename());
    }

    @Test
    public void
            testSetTaskDescription_withBitmap_overwritesWireIconFilenameWithServerAssignedPath() {
        final RecentTasks recentTasks = mAtm.getRecentTasks();
        spyOn(recentTasks);
        doNothing().when(recentTasks).saveImage(any(), any());

        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final String victimFilePath = "/data/system_ce/0/recent_images/0_activity_icon_victim.png";
        final Bitmap iconBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        final Icon icon = Icon.createWithBitmap(iconBitmap);
        final ActivityManager.TaskDescription td = new ActivityManager.TaskDescription();
        td.setIconFilename(victimFilePath);
        td.setIcon(icon);

        activity.setTaskDescription(td);

        final String serverAssignedPath = activity.taskDescription.getIconFilename();
        assertNotNull(serverAssignedPath);
        assertFalse(serverAssignedPath.equals(victimFilePath));
        assertTrue(serverAssignedPath.contains(String.valueOf(activity.getTask().mTaskId)));
        assertTrue(serverAssignedPath.contains(ActivityRecord.ACTIVITY_ICON_SUFFIX));
    }

    @Test
    public void testStartInBgCompleteCallback_triggeredOnActivityStopped() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        final RemoteCallback callback = mock(RemoteCallback.class);
        activity.mStartInBgCompleteCallback = callback;
        activity.mPrewarming = true;
        activity.setState(STOPPING, "test");

        activity.activityStopped(null, null, null, null);

        verify(callback).sendResult(eq(Bundle.EMPTY));
        assertNull(activity.mStartInBgCompleteCallback);
        assertFalse(activity.mPrewarming);
    }

    @Test
    public void testStartInBgCompleteCallback_triggeredOnCleanUp() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        final RemoteCallback callback = mock(RemoteCallback.class);
        activity.mStartInBgCompleteCallback = callback;
        activity.mPrewarming = true;

        activity.cleanUp(true /* cleanServices */, false /* setState */);

        verify(callback).sendResult(null);
        assertNull(activity.mStartInBgCompleteCallback);
        assertFalse(activity.mPrewarming);
    }

    @Test
    public void testStartInBgCompleteCallback_triggeredOnSetVisibleRequested() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        activity.setVisibleRequested(false);
        final RemoteCallback callback = mock(RemoteCallback.class);
        activity.mStartInBgCompleteCallback = callback;
        activity.mPrewarming = true;

        activity.setVisibleRequested(true);

        verify(callback).sendResult(eq(Bundle.EMPTY));
        assertNull(activity.mStartInBgCompleteCallback);
        assertFalse(activity.mPrewarming);
    }
}
