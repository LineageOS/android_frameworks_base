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

import static android.app.ActivityManager.START_DELIVERED_TO_TOP;
import static android.app.ActivityManager.START_TASK_TO_FRONT;
import static android.app.ITaskStackListener.FORCED_RESIZEABLE_REASON_SECONDARY_DISPLAY;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doCallRealMethod;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.never;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.reset;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.ApplicationExitInfo;
import android.app.TaskInfo;
import android.app.WaitResult;
import android.app.role.OnRoleHoldersChangedListener;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.Build;
import android.os.ConditionVariable;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.MediumTest;

import com.android.server.LocalServices;
import com.android.server.SystemServiceManager;
import com.android.server.am.UserState;
import com.android.window.flags.Flags;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Tests for the {@link ActivityTaskSupervisor} class.
 *
 * Build/Install/Run:
 * atest WmTests:ActivityTaskSupervisorTests
 */
@MediumTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class ActivityTaskSupervisorTests extends WindowTestsBase {
    private static final long TIMEOUT_MS = TimeUnit.SECONDS.toMillis(10);
    private static final int DEFAULT_CALLING_PID = -1;
    private static final int DEFAULT_CALLING_UID = -1;

    /**
     * Ensures that an activity is removed from the stopping activities list once it is resumed.
     */
    @Test
    public void testStoppingActivityRemovedWhenResumed() {
        final ActivityRecord firstActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        mSupervisor.mStoppingActivities.add(firstActivity);

        firstActivity.completeResumeLocked();

        assertFalse(mSupervisor.mStoppingActivities.contains(firstActivity));
    }

    /**
     * Assume an activity has been started with result code START_SUCCESS. And before it is drawn,
     * it launches another existing activity. This test ensures that waiting results are notified
     * or updated while the result code of next launch is TASK_TO_FRONT or DELIVERED_TO_TOP.
     */
    @Test
    public void testReportWaitingActivityLaunched() {
        final ActivityRecord firstActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        final ActivityRecord secondActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true).build();
        final ConditionVariable condition = new ConditionVariable();
        final WaitResult taskToFrontWait = new WaitResult();
        final ComponentName[] launchedComponent = {null};
        // Create a new thread so the waiting method in test can be notified.
        new Thread(() -> {
            synchronized (mAtm.mGlobalLock) {
                // Note that TASK_TO_FRONT doesn't unblock the waiting thread.
                mSupervisor.reportWaitingActivityLaunchedIfNeeded(firstActivity,
                        START_TASK_TO_FRONT);
                launchedComponent[0] = taskToFrontWait.who;
                // Assume that another task is brought to front because first activity launches it.
                mSupervisor.reportActivityLaunched(false /* timeout */, secondActivity,
                        100 /* totalTime */, WaitResult.LAUNCH_STATE_HOT);
            }
            condition.open();
        }).start();
        final ActivityMetricsLogger.LaunchingState launchingState =
                new ActivityMetricsLogger.LaunchingState();
        spyOn(launchingState);
        doReturn(true).when(launchingState).hasActiveTransitionInfo();
        doReturn(true).when(launchingState).contains(
                ArgumentMatchers.argThat(r -> r == firstActivity || r == secondActivity));
        // The test case already runs inside global lock, so above thread can only execute after
        // this waiting method that releases the lock.
        mSupervisor.waitActivityVisibleOrLaunched(taskToFrontWait, firstActivity, launchingState);

        // Assert that the thread is finished.
        assertTrue(condition.block(TIMEOUT_MS));
        assertEquals(START_TASK_TO_FRONT, taskToFrontWait.result);
        assertEquals(secondActivity.mActivityComponent, taskToFrontWait.who);
        assertEquals(WaitResult.LAUNCH_STATE_HOT, taskToFrontWait.launchState);
        // START_TASK_TO_FRONT means that another component will be visible, so the component
        // should not be assigned as the first activity.
        assertNull(launchedComponent[0]);

        condition.close();
        final WaitResult deliverToTopWait = new WaitResult();
        new Thread(() -> {
            synchronized (mAtm.mGlobalLock) {
                // Put a noise which isn't tracked by the current wait result. The waiting procedure
                // should ignore it and keep waiting for the target activity.
                mSupervisor.reportActivityLaunched(false /* timeout */, mock(ActivityRecord.class),
                        1000 /* totalTime */, WaitResult.LAUNCH_STATE_COLD);
                // Assume that the first activity launches an existing top activity, so the waiting
                // thread should be unblocked.
                mSupervisor.reportWaitingActivityLaunchedIfNeeded(secondActivity,
                        START_DELIVERED_TO_TOP);
            }
            condition.open();
        }).start();
        mSupervisor.waitActivityVisibleOrLaunched(deliverToTopWait, firstActivity, launchingState);

        assertTrue(condition.block(TIMEOUT_MS));
        assertEquals(deliverToTopWait.result, START_DELIVERED_TO_TOP);
        assertEquals(deliverToTopWait.who, secondActivity.mActivityComponent);
        // The result state must be unknown because DELIVERED_TO_TOP means that the target activity
        // is already visible so there is no valid launch time.
        assertEquals(deliverToTopWait.launchState, WaitResult.LAUNCH_STATE_UNKNOWN);
    }

    /**
     * Ensures that {@link TaskChangeNotificationController} notifies only when an activity is
     * forced to resize on secondary display.
     */
    @Test
    public void testHandleNonResizableTaskOnSecondaryDisplay() {
        // Create an unresizable task on secondary display.
        final DisplayContent newDisplay = addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final Task stack = new TaskBuilder(mSupervisor)
                .setDisplay(newDisplay).setCreateActivity(true).build();
        final ActivityRecord unresizableActivity = stack.getTopNonFinishingActivity();
        final Task task = unresizableActivity.getTask();
        unresizableActivity.info.resizeMode = ActivityInfo.RESIZE_MODE_UNRESIZEABLE;
        task.setResizeMode(unresizableActivity.info.resizeMode);

        final TaskChangeNotificationController taskChangeNotifier =
                mAtm.getTaskChangeNotificationController();
        spyOn(taskChangeNotifier);

        mSupervisor.handleNonResizableTaskIfNeeded(task, newDisplay.getDefaultTaskDisplayArea());
        // The top activity is unresizable, so it should notify the activity is forced resizing.
        verify(taskChangeNotifier).notifyActivityForcedResizable(eq(task.mTaskId),
                eq(FORCED_RESIZEABLE_REASON_SECONDARY_DISPLAY),
                eq(unresizableActivity.packageName));
        reset(taskChangeNotifier);

        // Put a resizable activity on top of the unresizable task.
        final ActivityRecord resizableActivity = new ActivityBuilder(mAtm)
                .setTask(task).build();
        resizableActivity.info.resizeMode = ActivityInfo.RESIZE_MODE_RESIZEABLE;

        mSupervisor.handleNonResizableTaskIfNeeded(task, newDisplay.getDefaultTaskDisplayArea());
        // For the resizable activity, it is no need to force resizing or dismiss the docked stack.
        verify(taskChangeNotifier, never()).notifyActivityForcedResizable(anyInt() /* taskId */,
                anyInt() /* reason */, anyString() /* packageName */);
        verify(taskChangeNotifier, never()).notifyActivityDismissingDockedRootTask();
    }

    /** Verifies that the activity can be destroying after removing task. */
    @Test
    public void testRemoveTask() {
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity1.setVisibleRequested(false);
        activity1.setVisible(false);
        activity1.finishing = true;
        activity1.setState(ActivityRecord.State.STOPPING, "test");
        activity1.addToStopping(false /* scheduleIdle */, "test");
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.setState(ActivityRecord.State.RESUMED, "test");
        // The state can happen from ActivityRecord#makeInvisible.
        activity2.addToStopping(false /* scheduleIdle */, "test");
        mSupervisor.removeTask(activity1.getTask(), true /* killProcess */,
                true /* removeFromRecents */, "testRemoveTask");
        mSupervisor.removeTask(activity2.getTask(), true /* killProcess */,
                true /* removeFromRecents */, "testRemoveTask");

        assertEquals(ActivityRecord.State.DESTROYING, activity2.getState());
        assertEquals(ActivityRecord.State.STOPPING, activity1.getState());
        assertTrue(mSupervisor.mStoppingActivities.contains(activity1));

        // Wait for transition idle.
        waitUntilHandlersIdle();
        // Wait for FallbackPlayer idle.
        waitHandlerIdle(mAtm.mH);
        // Assume that it is called by scheduleIdle from addToStopping. And because
        // mStoppingActivities remembers the finishing activity, it can continue to destroy.
        mSupervisor.processStoppingAndFinishingActivities(null /* launchedActivity */,
                false /* processPausingActivities */, "test");
        assertEquals(ActivityRecord.State.DESTROYING, activity1.getState());
    }

    /** Ensures that the calling package name passed to client complies with package visibility. */
    @Test
    public void testFilteredReferred() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setLaunchedFromPackage("other.package").setCreateTask(true).build();
        assertNotNull(activity.launchedFromPackage);
        try {
            mSupervisor.realStartActivityLocked(activity, activity.app, false /* andResume */,
                    false /* checkConfig */);
        } catch (RemoteException ignored) {
        }
        verify(activity).getFilteredReferrer(eq(activity.launchedFromPackage));

        activity.deliverNewIntentLocked(ActivityBuilder.DEFAULT_FAKE_UID,
                new Intent(), null /* intentGrants */, "other.package2",
                /* isShareIdentityEnabled */ false, /* userId */ -1, /* recipientAppId */ -1,
                /* callerInfo */ null);
        verify(activity).getFilteredReferrer(eq("other.package2"));
    }

    /**
     * Ensures that {@link ActivityRecord#makeActiveIfNeeded(ActivityRecord)} is called for non-top
     * visible activities when launching an activity into an existing task which won't make other
     * activities pause (i.e. no subsequent ensureActivitiesVisible with notifyClients=true).
     */
    @Test
    public void testNonTopVisibleActivitiesActiveWhenLaunchingTranslucent() {
        final Task freeformTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(freeformTask)
                .setVisible(false).build();
        activity.setState(ActivityRecord.State.STOPPED, "test");
        final ActivityRecord translucentTop = new ActivityBuilder(mAtm).setTask(freeformTask)
                .setActivityTheme(android.R.style.Theme_Translucent)
                .setVisible(false).build();
        doCallRealMethod().when(mRootWindowContainer).ensureActivitiesVisible(
                any() /* starting */, anyBoolean() /* notifyClients */);
        try {
            mSupervisor.realStartActivityLocked(translucentTop, translucentTop.app,
                    true /* andResume */, true /* checkConfig */);
        } catch (RemoteException ignored) {
        }

        assertTrue(activity.isVisibleRequested());
        assertTrue(translucentTop.isVisibleRequested());
        assertEquals(ActivityRecord.State.RESUMED, translucentTop.getState());
        assertEquals(ActivityRecord.State.STARTED, activity.getState());
    }

    /**
     * Ensures that notify focus task changes.
     */
    @Test
    public void testNotifyTaskFocusChanged() {
        final ActivityRecord fullScreenActivityA = new ActivityBuilder(mAtm).setCreateTask(true)
                .build();
        final Task taskA = fullScreenActivityA.getTask();

        final TaskChangeNotificationController taskChangeNotifier =
                mAtm.getTaskChangeNotificationController();
        spyOn(taskChangeNotifier);

        mAtm.setLastResumedActivityUncheckLocked(fullScreenActivityA, "resumeA");
        verify(taskChangeNotifier).notifyTaskFocusChanged(eq(taskA.mTaskId) /* taskId */,
                eq(true) /* focused */);
        reset(taskChangeNotifier);

        final ActivityRecord fullScreenActivityB = new ActivityBuilder(mAtm).setCreateTask(true)
                .build();
        final Task taskB = fullScreenActivityB.getTask();

        mAtm.setLastResumedActivityUncheckLocked(fullScreenActivityB, "resumeB");
        verify(taskChangeNotifier).notifyTaskFocusChanged(eq(taskA.mTaskId) /* taskId */,
                eq(false) /* focused */);
        verify(taskChangeNotifier).notifyTaskFocusChanged(eq(taskB.mTaskId) /* taskId */,
                eq(true) /* focused */);
    }

    /**
     * Ensures it updates recent tasks order when the last resumed activity changed.
     */
    @Test
    public void testUpdateRecentTasksForTopResumed() {
        spyOn(mSupervisor.mRecentTasks);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();

        mAtm.setLastResumedActivityUncheckLocked(activity, "test");
        verify(mSupervisor.mRecentTasks).add(eq(task));
    }



    /**
     * Verifies that process state will be updated with pending top without activity state change.
     * E.g. switch focus between resumed activities in multi-window mode.
     */
    @Test
    public void testUpdatePendingTopForTopResumed() {
        final Task task1 = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW).build();
        final ActivityRecord activity1 = new ActivityBuilder(mAtm)
                .setTask(task1).setUid(ActivityBuilder.DEFAULT_FAKE_UID + 1).build();
        activity1.setState(ActivityRecord.State.RESUMED, "test");

        final ActivityRecord activity2 = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                .setCreateActivity(true).build().getTopMostActivity();
        activity2.getTask().setResumedActivity(activity2, "test");

        final int[] pendingTopUid = new int[1];
        doAnswer(invocation -> {
            pendingTopUid[0] = invocation.getArgument(0);
            return null;
        }).when(mAtm.mAmInternal).addPendingTopUid(anyInt(), anyInt(), any());
        clearInvocations(mAtm);
        spyOn(activity1.app);
        activity1.moveFocusableActivityToTop("test");
        assertEquals(activity1.getUid(), pendingTopUid[0]);
        verify(activity1.app).updateProcessInfo(false /* updateServiceConnectionActivities */,
                true /* activityChange */, false /* updateOomAdj */, true /* addPendingTopUid */);
        verify(mAtm).updateOomAdj();
        verify(mAtm).setLastResumedActivityUncheckLocked(any(), eq("test"));
    }

    @Test
    public void testUpdateTopResumed_moveToFront() {
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.setState(ActivityRecord.State.RESUMED, "test");
        assertEquals(activity2.app, mAtm.mTopApp);
        activity1.getTask().moveToFront("test");
        // If the device is not sleeping, the app should be only set with resumed state.
        assertEquals(activity2.app, mAtm.mTopApp);
        activity2.setState(ActivityRecord.State.PAUSED, "test");
        activity1.setState(ActivityRecord.State.RESUMED, "test");
        assertEquals(activity1.app, mAtm.mTopApp);
    }

    @Test
    public void testTopResumedActivity_deferResume() {
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.setState(ActivityRecord.State.RESUMED, "test");
        assertEquals(activity2.app, mAtm.mTopApp);
        reset(activity2);

        // Verify that no top-resumed activity changes to the client while defer-resume enabled.
        mSupervisor.beginDeferResume();
        activity1.getTask().moveToFront("test");
        activity1.setState(ActivityRecord.State.RESUMED, "test");
        verify(activity2, never()).scheduleTopResumedActivityChanged(eq(false));

        // Verify that the change is scheduled to the client after defer-resumed disabled
        mSupervisor.endDeferResume();
        verify(activity2).scheduleTopResumedActivityChanged(eq(false));
    }

    /**
     * Verifies that a top-resumed state gain is scheduled after resume is no longer deferred.
     */
    @Test
    public void testTopResumedActivity_deferResume_gainState() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        doReturn(true).when(activity).scheduleTopResumedActivityChanged(anyBoolean());

        // Defer resume, then resume an activity.
        mSupervisor.beginDeferResume();
        activity.setState(ActivityRecord.State.RESUMED, "test");

        // Verify that no top-resumed state change is sent while resume is deferred.
        verify(activity, never()).scheduleTopResumedActivityChanged(anyBoolean());

        // End deferring resume.
        mSupervisor.endDeferResume();

        // Verify that the top-resumed state gain is sent.
        verify(activity).scheduleTopResumedActivityChanged(eq(true));
    }

    /**
     * Verifies that top-resumed state loss is scheduled for a transiently visible activity.
     */
    @Test
    public void testTopResumedStateLoss_transientlyVisible() {
        final TransitionController transitionController =
                mAtm.mWindowOrganizerController.getTransitionController();
        spyOn(transitionController);
        doReturn(true).when(transitionController).isTransientVisible(any());

        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        doReturn(true).when(activity1).scheduleTopResumedActivityChanged(anyBoolean());
        activity1.setState(ActivityRecord.State.RESUMED, "test");

        // Resume another activity, which should trigger top resumed state loss for activity1.
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.setState(ActivityRecord.State.RESUMED, "test");
    }

    /**
     * Verifies that onActivityRemovedFromDisplay cleans up the activity correctly.
     */
    @Test
    public void testOnActivityRemovedFromDisplay_cleansUpActivityAndNotifiesMetrics() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        spyOn(mSupervisor.getActivityMetricsLogger());

        // Set the activity as the last reported top resumed activity
        activity.setState(ActivityRecord.State.RESUMED, "test");
        mSupervisor.mStoppingActivities.add(activity);

        mSupervisor.onActivityRemovedFromDisplay(activity);

        verify(mSupervisor.getActivityMetricsLogger()).notifyActivityRemoved(activity);
        assertFalse(mSupervisor.mStoppingActivities.contains(activity));

        // Verify mLastReportedTopResumedActivity is cleared.
        // Resuming another activity should not trigger state loss for the removed activity.
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity2.setState(ActivityRecord.State.RESUMED, "test");

        verify(activity, never()).scheduleTopResumedActivityChanged(eq(false));
    }

    /**
     * We need to launch home again after user unlocked for those displays that do not have
     * encryption aware home app.
     */
    @Test
    public void testStartHomeAfterUserUnlocked() {
        mSupervisor.onUserUnlocked(0);
        waitHandlerIdle(mAtm.mH);
        verify(mRootWindowContainer, timeout(TIMEOUT_MS))
                .startHomeOnDisplaysIfNeeded("userUnlocked");
    }

    /** Verifies that launch from recents sets the launch cookie on the activity. */
    @Test
    public void testStartActivityFromRecents_withLaunchCookie() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();

        IBinder launchCookie = new Binder("test_launch_cookie");
        ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchCookie(launchCookie);
        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(options.toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        assertThat(activity.mLaunchCookie).isEqualTo(launchCookie);
        verify(mAtm).moveTaskToFrontLocked(any(), eq(null), anyInt(), anyInt(), eq(safeOptions));
    }

    /** Verifies that launch from recents doesn't set the launch cookie on the activity. */
    @Test
    public void testStartActivityFromRecents_withoutLaunchCookie() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic().toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        assertThat(activity.mLaunchCookie).isNull();
        verify(mAtm).moveTaskToFrontLocked(any(), eq(null), anyInt(), anyInt(), eq(safeOptions));
    }

    /** Verifies that launch from recents doesn't set the launch cookie on the activity. */
    @Test
    public void testStartActivityFromRecents_inMultiWindowRootTask_homeNotMoved() {
        final Task multiWindowRootTask = new TaskBuilder(mSupervisor).setWindowingMode(
                WINDOWING_MODE_MULTI_WINDOW).setOnTop(true).build();

        final ActivityRecord activity = new ActivityBuilder(mAtm).setParentTask(
                multiWindowRootTask).setCreateTask(true).build();

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic().toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        verify(mAtm).moveTaskToFrontLocked(any(), eq(null), anyInt(), anyInt(), eq(safeOptions));
        verify(mRootWindowContainer.getDefaultTaskDisplayArea(), never()).moveHomeRootTaskToFront(
                any());
        verify(multiWindowRootTask.getDisplayArea(), never()).moveHomeRootTaskToFront(any());
    }

    /** Verifies that launch from recents doesn't set the launch cookie on the activity. */
    @Test
    public void testStartActivityFromRecents_inFullScreenRootTask_homeMovedToFront() {
        final Task fullscreenRootTask = new TaskBuilder(mSupervisor).setWindowingMode(
                WINDOWING_MODE_FULLSCREEN).setOnTop(true).build();

        final ActivityRecord activity = new ActivityBuilder(mAtm).setParentTask(
                fullscreenRootTask).setCreateTask(true).build();

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic().toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        verify(mAtm).moveTaskToFrontLocked(any(), eq(null), anyInt(), anyInt(), eq(safeOptions));
        verify(mRootWindowContainer.getDefaultTaskDisplayArea()).moveHomeRootTaskToFront(any());
        verify(fullscreenRootTask.getDisplayArea()).moveHomeRootTaskToFront(any());
    }

    /**
     * Verifies that launch from recents doesn't reparent an automated task to the default display
     * and instead falls back to startActivity (where the ActivityStartInterceptor can intercept).
     */
    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    public void testStartActivityFromRecents_automatedTask_launchesWarning() {
        final DisplayContent newDisplay = addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final Task stack = new TaskBuilder(mSupervisor)
                .setDisplay(newDisplay).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getTopNonFinishingActivity();
        final Task task = activity.getTask();
        final ActivityStartController startController = mAtm.getActivityStartController();
        spyOn(startController);
        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());
        doReturn(0).when(startController).startActivityInPackage(anyInt(),
                    anyInt(), anyInt(), any(), any(), any(), any(), any(),
                    any(), anyInt(), anyInt(), any(), anyInt(), any(), any(),
                    anyBoolean(), any(), anyBoolean());

        doReturn(new Intent()).when(mSupervisor)
                .createAutomatedAppLaunchWarningIntent(any(), anyInt(), any(), anyInt());

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic()
                        .setLaunchDisplayId(mDisplayContent.getDisplayId()).toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        assertThat(task.getDisplayContent()).isEqualTo(newDisplay);
        verify(startController).startActivityInPackage(anyInt(),
                    anyInt(), anyInt(), any(), any(), eq(task.intent), any(), any(),
                    any(), anyInt(), anyInt(), any(), anyInt(), any(),
                    eq("startActivityFromRecents"), anyBoolean(), any(), anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_ACTIVITY_START_FROM_RECENTS_INTERCEPTOR_SPEEDBUMPS)
    public void testStartActivityFromRecents_speedbumpRestricted_interceptsLaunch() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getTopNonFinishingActivity();
        final Task task = activity.getTask();
        final ActivityStartController startController = mAtm.getActivityStartController();
        spyOn(startController);
        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());
        doReturn(0).when(startController).startActivityInPackage(anyInt(),
                anyInt(), anyInt(), any(), any(), any(), any(), any(),
                any(), anyInt(), anyInt(), any(), anyInt(), any(), any(),
                anyBoolean(), any(), anyBoolean());

        final PackageManagerInternal pmi = mock(PackageManagerInternal.class);
        setFieldValue(mAtm, "mPmInternal", pmi);
        doReturn(android.content.pm.PackageManager.RESTRICTION_CONFIRM_WITH_SPEEDBUMP)
                .when(pmi).getDistractingPackageRestrictions(eq(activity.packageName), anyInt());
        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        doReturn(mockPm).when(mAtm.mContext).getPackageManager();
        doReturn("com.android.wellbeing").when(mockPm).getWellbeingPackageName();
        doReturn(10123).when(pmi).getPackageUid(eq(activity.packageName), anyLong(), anyInt());

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic().toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        verify(startController).startActivityInPackage(anyInt(),
                anyInt(), anyInt(), any(), any(), eq(task.intent), any(), any(),
                any(), anyInt(), anyInt(), any(), anyInt(), any(),
                eq("startActivityFromRecents"), anyBoolean(), any(), anyBoolean());
        verify(mSupervisor.mService, never()).moveTaskToFrontLocked(any(), any(), anyInt(),
                anyInt(), any());
    }

    @Test
    @DisableFlags(Flags.FLAG_ACTIVITY_START_FROM_RECENTS_INTERCEPTOR_SPEEDBUMPS)
    public void testStartActivityFromRecents_speedbump_flagDisabled_noIntercept() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getTopNonFinishingActivity();
        final ActivityStartController startController = mAtm.getActivityStartController();
        spyOn(startController);
        doNothing().when(mSupervisor.mService).moveTaskToFrontLocked(eq(null), eq(null), anyInt(),
                anyInt(), any());

        final PackageManagerInternal pmi = mock(PackageManagerInternal.class);
        setFieldValue(mAtm, "mPmInternal", pmi);
        doReturn(android.content.pm.PackageManager.RESTRICTION_CONFIRM_WITH_SPEEDBUMP)
                .when(pmi).getDistractingPackageRestrictions(eq(activity.packageName), anyInt());

        SafeActivityOptions safeOptions = SafeActivityOptions.fromBundle(
                ActivityOptions.makeBasic().toBundle(),
                Binder.getCallingPid(), Binder.getCallingUid());

        mSupervisor.startActivityFromRecents(DEFAULT_CALLING_PID, DEFAULT_CALLING_UID,
                activity.getRootTaskId(), safeOptions);

        verify(mSupervisor.mService).moveTaskToFrontLocked(any(), any(), anyInt(),
                anyInt(), any());
        verify(startController, never()).startActivityInPackage(anyInt(),
                anyInt(), anyInt(), any(), any(), any(), any(), any(),
                any(), anyInt(), anyInt(), any(), anyInt(), any(),
                any(), anyBoolean(), any(), anyBoolean());
    }

    @Test
    public void testTaskInfoHelper_fillAndReturnTop_flagEnabled_notByOrganizer_cookieAdded() {
        // Setup a task NOT created by an organizer with an activity that has a launch cookie.
        final Task rootTask = new TaskBuilder(mSupervisor).setCreatedByOrganizer(false).build();
        final Task childTask = createLeafTaskWithActivity(rootTask,
                WINDOWING_MODE_UNDEFINED, /* opaque */ true, /* filling */ true);
        final ActivityRecord activity = childTask.getTopMostActivity();
        final IBinder launchCookie = new Binder();
        activity.mLaunchCookie = launchCookie;

        final ActivityTaskSupervisor.TaskInfoHelper helper =
                new ActivityTaskSupervisor.TaskInfoHelper();
        final TaskInfo taskInfo = new TaskBuilder(mSupervisor).build().getTaskInfo();
        taskInfo.launchCookies.clear();

        // Execute the method to be tested.
        helper.fillAndReturnTop(rootTask, taskInfo);

        // When the flag is enabled, the cookie should be added if the task is not created by an
        // organizer.
        assertThat(taskInfo.launchCookies).containsExactly(launchCookie);
    }

    @Test
    public void testTaskInfoHelper_fillAndReturnTop_flagEnabled_byOrganizer_cookieNotAdded() {
        // Setup a task created by an organizer with an activity that has a launch cookie.
        final Task rootTask = new TaskBuilder(mSupervisor).setCreatedByOrganizer(true).build();
        final Task childTask = createLeafTaskWithActivity(rootTask,
                WINDOWING_MODE_UNDEFINED, /* opaque */ true, /* filling */ true);
        final ActivityRecord activity = childTask.getTopMostActivity();
        final IBinder launchCookie = new Binder();
        activity.mLaunchCookie = launchCookie;

        final ActivityTaskSupervisor.TaskInfoHelper helper =
                new ActivityTaskSupervisor.TaskInfoHelper();
        final TaskInfo taskInfo = new TaskBuilder(mSupervisor).build().getTaskInfo();
        taskInfo.launchCookies.clear();

        // Execute the method to be tested.
        helper.fillAndReturnTop(rootTask, taskInfo);

        // When the flag is enabled, the cookie should NOT be added if the task is created by an
        // organizer.
        assertThat(taskInfo.launchCookies).isEmpty();
    }

    @Test
    public void testTaskInfoHelper_fillAndReturnTop_noCookie_isEmpty() {
        // Setup a task with an activity that does not have a launch cookie.
        final Task rootTask = new TaskBuilder(mSupervisor).setCreatedByOrganizer(true).build();
        createLeafTaskWithActivity(rootTask,
                WINDOWING_MODE_UNDEFINED, /* opaque */ true, /* filling */ true);

        final ActivityTaskSupervisor.TaskInfoHelper helper =
                new ActivityTaskSupervisor.TaskInfoHelper();
        final TaskInfo taskInfo = new TaskBuilder(mSupervisor).build().getTaskInfo();
        taskInfo.launchCookies.clear();

        // Execute the method to be tested.
        helper.fillAndReturnTop(rootTask, taskInfo);

        // If there's no cookie, the list should be empty.
        assertThat(taskInfo.launchCookies).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PER_CONTAINER_VISIBILITY_BARRIER)
    public void testTaskInfoHelper_barrierOnTop_skipsTopRunning() {
        final Task rootTask = new TaskBuilder(mSupervisor).build();
        final Task childTask = createLeafTaskWithActivity(rootTask,
                WINDOWING_MODE_UNDEFINED, /* opaque */ true, /* filling */ true);


        // Add Visibility Barrier on top
        new TaskBuilder(mSupervisor).setParentTask(rootTask)
                .setIsVisibilityBarrier(true).setOnTop(true).build();

        final ActivityTaskSupervisor.TaskInfoHelper helper =
                new ActivityTaskSupervisor.TaskInfoHelper();
        final TaskInfo taskInfo = new TaskBuilder(mSupervisor).build().getTaskInfo();

        ActivityRecord top = helper.fillAndReturnTop(rootTask, taskInfo);

        // Should NOT return the activity because it is below the barrier
        assertThat(top).isNull();
        // But should STILL count the activity
        assertThat(taskInfo.numActivities).isEqualTo(1);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PER_CONTAINER_VISIBILITY_BARRIER)
    public void testTaskInfoHelper_barrierOnTop_flagDisabled_returnsTopRunning() {
        final Task rootTask = new TaskBuilder(mSupervisor).build();
        final Task childTask = createLeafTaskWithActivity(rootTask,
                WINDOWING_MODE_UNDEFINED, /* opaque */ true, /* filling */ true);
        final ActivityRecord activity = childTask.getTopMostActivity();

        // Add Visibility Barrier on top
        new TaskBuilder(mSupervisor).setParentTask(rootTask)
                .setIsVisibilityBarrier(true).setOnTop(true).build();

        final ActivityTaskSupervisor.TaskInfoHelper helper =
                new ActivityTaskSupervisor.TaskInfoHelper();
        final TaskInfo taskInfo = new TaskBuilder(mSupervisor).build().getTaskInfo();

        ActivityRecord top = helper.fillAndReturnTop(rootTask, taskInfo);

        // Should return the activity because flag is disabled
        assertThat(top).isEqualTo(activity);
        assertThat(taskInfo.numActivities).isEqualTo(1);
    }

    @Test
    public void testRealStartActivity_notesActivityLaunchFailure() throws RemoteException {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final WindowProcessController proc = activity.app;
        spyOn(proc);
        activity.launchFailed = true;

        doReturn(false).when(mClientLifecycleManager).scheduleTransactionItems(
                any(), anyBoolean(), any(), any());

        mSupervisor.realStartActivityLocked(activity, proc,
                true /* andResume */, true /* checkConfig */);

        verify(proc).appDied(anyString(), eq(ApplicationExitInfo.REASON_OTHER),
                eq(ApplicationExitInfo.SUBREASON_ACTIVITY_LAUNCH_FAILURE));
    }

    /**
     * Verifies that {@link ActivityTaskSupervisor#realStartActivityLocked} passes the target
     * {@link ActivityRecord} to {@link PackageUpdateManager#getPersistentStateForTask} when
     * fetching the persistent state for a task.
     */
    @Test
    public void testRealStartActivity_passesActivityRecordToGetPersistentStateForTask()
            throws RemoteException {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final WindowProcessController proc = activity.app;

        final PackageUpdateManager packageUpdateManager = mock(PackageUpdateManager.class);
        mAtm.mPackageUpdateManager = packageUpdateManager;

        mSupervisor.realStartActivityLocked(activity, proc,
                false /* andResume */, false /* checkConfig */);

        verify(packageUpdateManager).getPersistentStateForTask(
                eq(activity.getTask()), eq(activity));
    }

    @Test
    @EnableFlags(Flags.FLAG_START_HOME_ON_ROLE_CHANGE)
    public void testHomeRoleChangeLaunchesHome() {
        final RoleManager roleManager = mock(RoleManager.class);
        doReturn(roleManager).when(mContext).getSystemService(RoleManager.class);

        mSupervisor.onSystemReady();

        final ArgumentCaptor<OnRoleHoldersChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(OnRoleHoldersChangedListener.class);
        verify(roleManager).addOnRoleHoldersChangedListenerAsUser(
                any(), listenerCaptor.capture(), eq(UserHandle.ALL));
        final OnRoleHoldersChangedListener listener = listenerCaptor.getValue();

        listener.onRoleHoldersChanged(RoleManager.ROLE_HOME, UserHandle.SYSTEM);

        waitHandlerIdle(mAtm.mH);
        verify(mRootWindowContainer, timeout(TIMEOUT_MS)).startHomeOnDisplaysIfNeeded(
                eq("roleHomeChanged-u" + UserHandle.USER_SYSTEM));
    }

    @Test
    @EnableFlags(Flags.FLAG_START_HOME_ON_ROLE_CHANGE)
    public void testNonHomeRoleChangeDoesNotLaunchHome() {
        final RoleManager roleManager = mock(RoleManager.class);
        doReturn(roleManager).when(mContext).getSystemService(RoleManager.class);

        mSupervisor.onSystemReady();

        final ArgumentCaptor<OnRoleHoldersChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(OnRoleHoldersChangedListener.class);
        verify(roleManager).addOnRoleHoldersChangedListenerAsUser(
                any(), listenerCaptor.capture(), eq(UserHandle.ALL));
        final OnRoleHoldersChangedListener listener = listenerCaptor.getValue();

        listener.onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, UserHandle.SYSTEM);

        waitHandlerIdle(mAtm.mH);
        verify(mRootWindowContainer, never()).startHomeOnDisplaysIfNeeded(anyString());
    }

    @Test
    public void testLockTaskModeTransitionAbortedIfTaskDetached() {
        final TransitionController controller = new TestTransitionController(mAtm);
        spyOn(controller);

        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();

        task.mLockTaskAuth = LockTaskController.LOCK_TASK_AUTH_LAUNCHABLE;

        final ArgumentCaptor<Transition> transitionCaptor =
                ArgumentCaptor.forClass(Transition.class);
        final ArgumentCaptor<TransitionController.OnStartCollect> callbackCaptor =
                ArgumentCaptor.forClass(TransitionController.OnStartCollect.class);

        doReturn(false).when(controller).startCollectOrQueue(any(), any());

        try {
            mSupervisor.realStartActivityLocked(activity, activity.app, false /* andResume */,
                    false /* checkConfig */);
        } catch (RemoteException e) {
            // ignore
        }

        verify(controller).startCollectOrQueue(
                transitionCaptor.capture(), callbackCaptor.capture());

        Transition transition = transitionCaptor.getValue();
        TransitionController.OnStartCollect callback = callbackCaptor.getValue();

        assertThat(transition).isNotNull();
        assertThat(callback).isNotNull();

        spyOn(transition);

        task.removeImmediately();
        assertThat(task.isAttached()).isFalse();

        callback.onCollectStarted(true /* deferred */);

        verify(transition).abort();
    }

    @Test
    @EnableFlags(Flags.FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testRestoreRecentTaskLocked_clearsRemovalRequested() {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task.setRemovalRequested(true);

        mSupervisor.restoreRecentTaskLocked(task, null /* aOptions */, false /* onTop */);

        assertFalse(task.isRemovalRequested());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUSED_APP_DESYNC)
    public void testStartSpecificActivity_coldStart_setsFocusedApp() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        spyOn(activity);
        doReturn(true).when(activity).isTopRunningActivity();
        doReturn(null).when(mAtm).getProcessController(anyString(), anyInt());

        mSupervisor.startSpecificActivity(activity, true /* andResume */, true /* checkConfig */);

        assertThat(activity.mDisplayContent.mFocusedApp).isEqualTo(activity);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUSED_APP_DESYNC)
    public void testStartSpecificActivity_coldStart_transientCollect_noFocusedApp() {
        final TransitionController transitionController = new TestTransitionController(mAtm);
        spyOn(transitionController);
        doReturn(true).when(transitionController).isTransientCollect(any());
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        spyOn(activity);
        doReturn(true).when(activity).isTopRunningActivity();
        doReturn(null).when(mAtm).getProcessController(anyString(), anyInt());

        mSupervisor.startSpecificActivity(activity, true /* andResume */, true /* checkConfig */);

        assertThat(activity.mDisplayContent.mFocusedApp).isNull();
    }

    @Test
    public void testResolveActivity_appNonDebuggable_ignoresDebug() {
        final ResolveInfo rInfo = setupResolveActivityTest(/*isAppDebuggable=*/ false);

        mSupervisor.resolveActivity(new Intent(), rInfo,
                ActivityManager.START_FLAG_DEBUG, /* profilerInfo= */ null);

        if (!Build.IS_DEBUGGABLE) {
            verify(mAtm.mAmInternal, never()).setDebugFlagsForStartingActivity(any(), anyInt(),
                    any(), any());
        } else {
            verify(mAtm.mAmInternal).setDebugFlagsForStartingActivity(eq(rInfo.activityInfo),
                    eq(ActivityManager.START_FLAG_DEBUG), any(), any());
        }
    }

    @Test
    public void testResolveActivity_appDebuggable_allowsDebug() {
        final ResolveInfo rInfo = setupResolveActivityTest(/*isAppDebuggable=*/ true);

        mSupervisor.resolveActivity(new Intent(), rInfo,
                ActivityManager.START_FLAG_DEBUG, /* profilerInfo= */ null);

        verify(mAtm.mAmInternal).setDebugFlagsForStartingActivity(eq(rInfo.activityInfo),
                eq(ActivityManager.START_FLAG_DEBUG), any(), any());
    }

    /**
     * Helper to set up resolveActivity test environment and return ResolveInfo.
     * Sets up mock ActivityManagerInternal, resolveInfo, and target
     * ApplicationInfo.
     *
     * @param isAppDebuggable whether launching application flags should include FLAG_DEBUGGABLE
     * @return the ResolveInfo representing the launching activity
     */
    private ResolveInfo setupResolveActivityTest(boolean isAppDebuggable) {
        final ActivityManagerInternal amInternal = mock(ActivityManagerInternal.class);
        final PackageManagerInternal pmInternal = mock(PackageManagerInternal.class);
        mAtm.mAmInternal = amInternal;
        setFieldValue(mAtm, "mPmInternal", pmInternal);
        doAnswer(invocation -> {
            Object lock = invocation.getArgument(3);
            synchronized (lock) {
                lock.notifyAll();
            }
            return null;
        }).when(amInternal).setDebugFlagsForStartingActivity(any(), anyInt(), any(), any());

        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.name = "com.attacker.AttackerActivity";
        aInfo.packageName = "com.attacker";
        aInfo.processName = "com.target";
        aInfo.applicationInfo = new ApplicationInfo();
        aInfo.applicationInfo.packageName = "com.attacker";
        aInfo.applicationInfo.flags = isAppDebuggable ? ApplicationInfo.FLAG_DEBUGGABLE : 0;
        aInfo.applicationInfo.uid = UserHandle.getUid(0, 10123);

        final ResolveInfo rInfo = new ResolveInfo();
        rInfo.activityInfo = aInfo;

        return rInfo;
    }

    @Test
    public void testFinishUserSwitchIfActivityIdleDuringBoot_activityActiveAndIdle() {
        final int userId = 10;
        final UserState uss = new UserState(UserHandle.of(userId));

        doReturn(true).when(mWm.mUmInternal).isUserVisible(userId);
        final List<UserState> finishedUserSwitches = observeFinishedUserSwitches();

        final ActivityRecord activity =
                new ActivityBuilder(mAtm)
                        .setUid(UserHandle.getUid(userId, 10000))
                        .setCreateTask(true)
                        .build();
        activity.setState(ActivityRecord.State.RESUMED, "test");
        activity.idle = true;

        final SystemServiceManager ssm = LocalServices.getService(SystemServiceManager.class);
        doReturn(false).when(ssm).isBootCompleted();

        mSupervisor.markUserSwitchToFinishWhenActivityIdle(uss);
        mSupervisor.finishUserSwitchIfActivityIdleDuringBoot();

        // The user already had an active and idle activity when
        // finishUserSwitchIfActivityIdleDuringBoot was called -> should proceed to
        // finishUserSwitch instead of leaving the user in mStartingUsers.
        assertThat(finishedUserSwitches).containsExactly(uss);
        assertThat(mSupervisor.mStartingUsers).isEmpty();
    }

    @Test
    public void testFinishUserSwitchIfActivityIdleDuringBoot_activityActiveButNotIdle() {
        final int userId = 10;
        final UserState uss = new UserState(UserHandle.of(userId));

        doReturn(true).when(mWm.mUmInternal).isUserVisible(userId);
        final List<UserState> finishedUserSwitches = observeFinishedUserSwitches();

        final ActivityRecord activity =
                new ActivityBuilder(mAtm)
                        .setUid(UserHandle.getUid(userId, 10000))
                        .setCreateTask(true)
                        .build();
        activity.setState(ActivityRecord.State.RESUMED, "test");
        activity.idle = false;

        final SystemServiceManager ssm = LocalServices.getService(SystemServiceManager.class);
        doReturn(false).when(ssm).isBootCompleted();

        mSupervisor.markUserSwitchToFinishWhenActivityIdle(uss);
        mSupervisor.finishUserSwitchIfActivityIdleDuringBoot();

        // When finishUserSwitchIfActivityIdleDuringBoot was called, the user did not have an active
        // and idle top activity yet -> the user should remain marked as starting.
        assertThat(finishedUserSwitches).isEmpty();
        assertThat(mSupervisor.mStartingUsers).contains(uss);

        mSupervisor.activityIdleInternal(activity, false /* fromTimeout */, false, null);

        // After becoming idle, the system proceeded to finishUserSwitch.
        assertThat(finishedUserSwitches).containsExactly(uss);
        assertThat(mSupervisor.mStartingUsers).isEmpty();
    }

    @Test
    public void testFinishUserSwitchIfActivityIdleDuringBoot_activityInactiveState() {
        final int userId = 10;
        final UserState uss = new UserState(UserHandle.of(userId));

        doReturn(true).when(mWm.mUmInternal).isUserVisible(userId);
        final List<UserState> finishedUserSwitches = observeFinishedUserSwitches();

        final ActivityRecord activity =
                new ActivityBuilder(mAtm)
                        .setUid(UserHandle.getUid(userId, 10000))
                        .setCreateTask(true)
                        .build();
        activity.setState(ActivityRecord.State.STOPPED, "test");
        activity.idle = true;

        final SystemServiceManager ssm = LocalServices.getService(SystemServiceManager.class);
        doReturn(false).when(ssm).isBootCompleted();

        mSupervisor.markUserSwitchToFinishWhenActivityIdle(uss);
        mSupervisor.finishUserSwitchIfActivityIdleDuringBoot();

        // The user had an idle activity when finishUserSwitchIfActivityIdleDuringBoot was called
        // but it was not active -> the user should remain marked as starting.
        assertThat(finishedUserSwitches).isEmpty();
        assertThat(mSupervisor.mStartingUsers).contains(uss);
    }

    @Test
    public void testFinishUserSwitchIfActivityIdleDuringBoot_bootCompleted_doesNothing() {
        final int userId = 10;
        final UserState uss = new UserState(UserHandle.of(userId));

        doReturn(true).when(mWm.mUmInternal).isUserVisible(userId);
        final List<UserState> finishedUserSwitches = observeFinishedUserSwitches();

        final ActivityRecord activity =
                new ActivityBuilder(mAtm)
                        .setUid(UserHandle.getUid(userId, 10000))
                        .setCreateTask(true)
                        .build();
        activity.setState(ActivityRecord.State.RESUMED, "test");
        activity.idle = true;

        final SystemServiceManager ssm = LocalServices.getService(SystemServiceManager.class);
        doReturn(true).when(ssm).isBootCompleted();

        mSupervisor.markUserSwitchToFinishWhenActivityIdle(uss);
        mSupervisor.finishUserSwitchIfActivityIdleDuringBoot();

        // The system has already finished booting -> finishUserSwitchIfActivityIdleDuringBoot
        // should do nothing even if the top activity is idle.
        assertThat(finishedUserSwitches).isEmpty();
        assertThat(mSupervisor.mStartingUsers).contains(uss);
    }

    /**
     * Configures the [ActivityManagerInternal] mock to record `finishUserSitch` calls.
     *
     * @return A [List] of [UserState] objects passed to `finishUserSwitch` invocations.
     */
    private List<UserState> observeFinishedUserSwitches() {
        final List<UserState> finishedUserSwitches = new ArrayList<>();
        doAnswer(
                        invocation -> {
                            finishedUserSwitches.add(invocation.getArgument(0));
                            return null;
                        })
                .when(mAtm.mAmInternal)
                .finishUserSwitch(any());

        return finishedUserSwitches;
    }

    @Test
    public void testRemoveTask_ExitReason() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();

        // Case 1: System initiated (callingUid = SYSTEM_UID)
        mSupervisor.removeTask(task, true /* killProcess */,
                true /* removeFromRecents */, "testRemoveTask", Process.SYSTEM_UID,
                Process.INVALID_PID, null);
        assertEquals(ApplicationExitInfo.REASON_OTHER, task.mRemovingReasonCode);
        assertEquals(ApplicationExitInfo.SUBREASON_REMOVE_TASK, task.mRemovingSubReasonCode);

        // Case 2: User initiated (callingUid = non-system)
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task2 = activity2.getTask();
        mSupervisor.removeTask(task2, true /* killProcess */,
                true /* removeFromRecents */, "testRemoveTask", 10123,
                Process.INVALID_PID, null);
        assertEquals(ApplicationExitInfo.REASON_USER_REQUESTED, task2.mRemovingReasonCode);
        assertEquals(ApplicationExitInfo.SUBREASON_REMOVE_TASK, task2.mRemovingSubReasonCode);

        // Case 3: Recent task trimmed (reason = "recent-task-trimmed", callingUid = non-system)
        final ActivityRecord activity3 = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task3 = activity3.getTask();
        mSupervisor.removeTask(task3, true /* killProcess */,
                true /* removeFromRecents */,
                ActivityTaskSupervisor.REMOVE_REASON_RECENT_TASK_TRIMMED, 10123,
                Process.INVALID_PID, null);
        assertEquals(ApplicationExitInfo.REASON_OTHER, task3.mRemovingReasonCode);
        assertEquals(ApplicationExitInfo.SUBREASON_REMOVE_TASK, task3.mRemovingSubReasonCode);
    }
}
