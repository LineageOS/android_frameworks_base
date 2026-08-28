/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.wm;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.wm.WindowContainer.POSITION_BOTTOM;
import static com.android.server.wm.WindowContainer.POSITION_TOP;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AppLockInternal;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.provider.MediaStore;
import android.security.Flags;
import android.util.ArraySet;
import android.view.Display;
import android.view.WindowInsetsController;
import android.window.TaskSnapshot;

import androidx.test.filters.MediumTest;

import com.android.internal.app.LockedAppActivity;
import com.android.server.LocalServices;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Build/Install/Run:
 * atest WmTests:AppLockOverlayControllerTests
 */
@SuppressWarnings("GuardedBy")
@EnableFlags({Flags.FLAG_APP_LOCK_APIS, Flags.FLAG_APP_LOCK_CORE})
@MediumTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class AppLockOverlayControllerTests extends WindowTestsBase {

    private static final String SYSTEM_PACKAGE_NAME = "android";

    private AppLockOverlayController mAppLockOverlayController;

    @Before
    public void setUp() throws Exception {
        mAppLockOverlayController = mWm.mAppLockController.mAppLockOverlayController;
        spyOn(mAppLockOverlayController);
        spyOn(mRootWindowContainer);
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        ArraySet<String> defaultAppLockEnabledPackages = new ArraySet<>();
        defaultAppLockEnabledPackages.add(TEST_PACKAGE_1);
        when(appLockInternal.getAppLockEnabledPackagesForUser(anyInt())).thenReturn(
                defaultAppLockEnabledPackages);
        PackageManagerInternal packageManagerInternal = LocalServices.getService(
                PackageManagerInternal.class);
        when(packageManagerInternal.queryIntentActivities(any(), any(), anyLong(), anyInt(),
                anyInt())).thenAnswer(this::mockQueryIntentActivities);
        doReturn(true).when(mAtm.mKeyguardController).isKeyguardLocked(anyInt());
    }

    @Test
    public void lockActivitiesTasksForAppLock_emptyTask_doesNothing() {
        // GIVEN an empty task
        final Task task = createLockedTask(/* isVisible= */ false);
        task.mChildren.clear();

        // WHEN we try to lock tasks for that package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN no overlay is added because the task doesn't have any children
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
    }

    @Test
    public void lockActivitiesTasksForAppLock_withNullRealActivity_doesNothing() {
        // GIVEN a task with a null realActivity
        final Task task = createLockedTask(/* isVisible= */ false);
        task.realActivity = null;

        // WHEN we try to lock tasks for that package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN no overlay is added because the task has no realActivity to check
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
    }

    @Test
    public void lockActivitiesTasksForAppLock_withInvisibleTask_locksTask() {
        // GIVEN an invisible task that belongs to a locked package
        final Task task = createLockedTask(/* isVisible= */ false);
        doNothing().when(mAppLockOverlayController).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());

        // WHEN we try to lock tasks for that package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN a task-level overlay is added
        verify(mAppLockOverlayController).addLockedByAppLockTaskOverlay(eq(task),
                eq(TEST_PACKAGE_1), eq(TEST_USER_ID_1));
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
    }

    @Test
    public void lockActivitiesTasksForAppLock_withInvisibleMixedTask_addsOneOverlayAndRegisters() {
        // GIVEN an invisible task with multiple locked activities from the same package
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible=*/ false);
        final ActivityRecord topLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(mixedStateTask.mTask)
                .build();
        mixedStateTask.mTask.positionChildAt(POSITION_TOP, topLockedActivity,
                /* includingParents= */ false);
        // Ensure the task is not visible since adding a new activity may make it visible.
        mixedStateTask.mTask.setVisibleRequested(false);
        spyOn(mWm.mTaskSnapshotController);
        clearInvocations(mAppLockOverlayController);

        // WHEN we try to lock tasks for the locked package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN overlay is added for the topmost exposed locked activity
        verify(mAppLockOverlayController).addLockedByAppLockActivityOverlay(eq(topLockedActivity));
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(
                eq(mixedStateTask.mLockedActivity));
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        verify(mWm.mTaskSnapshotController).removeAndDeleteSnapshot(
                eq(mixedStateTask.mTask.mTaskId), eq(TEST_USER_ID_1));
        // AND registers all activities belonging to the locked package
        verify(mAppLockOverlayController).registerActivity(eq(topLockedActivity));
        verify(mAppLockOverlayController).registerActivity(eq(mixedStateTask.mLockedActivity));
        verify(mAppLockOverlayController, never()).registerActivity(
                eq(mixedStateTask.mUnlockedActivity));
    }

    @Test
    public void lockActivitiesTasksForAppLock_withInvisibleTask_registersLockedActivities() {
        // GIVEN an invisible task where the top activity can show when locked
        final Task lockedTask = createLockedTask(/* isVisible= */ false);
        final int zOrderActivityTwoTop = 3;
        final int zOrderActivityOneMiddle = 2;
        final int zOrderActivityTwoBottom = 1;
        // 5 activities in the same task. Top one can showWhenLocked. 1, 3, 5 all belong to a locked
        // package and 2, 4 belong to an unlocked package
        final ActivityRecord topLockedActivityCanShowWhenLocked = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(lockedTask)
                .build();
        topLockedActivityCanShowWhenLocked.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        final ActivityRecord middleLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(lockedTask)
                .build();
        final ActivityRecord bottomLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(lockedTask)
                .build();
        final ActivityRecord topLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is unlocked
                .setTask(lockedTask)
                .build();
        final ActivityRecord topUnlockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is unlocked
                .setTask(lockedTask)
                .build();

        // Position activities from top to bottom
        lockedTask.positionChildAt(POSITION_TOP, topLockedActivityCanShowWhenLocked, false);
        lockedTask.positionChildAt(zOrderActivityTwoTop, topUnlockedActivity, false);
        lockedTask.positionChildAt(zOrderActivityOneMiddle, middleLockedActivity, false);
        lockedTask.positionChildAt(zOrderActivityTwoBottom, topLockedActivity, false);
        lockedTask.positionChildAt(POSITION_BOTTOM, bottomLockedActivity, false);

        // Ensure the task is NOT visible so the controller proceeds to check activities
        lockedTask.setVisibleRequested(false);
        clearInvocations(mAppLockOverlayController);

        // WHEN we try to lock tasks for the locked package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN no overlay is added (because top activity is showWhenLocked)
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        // AND registers all activities belonging to the locked package
        verify(mAppLockOverlayController).registerActivity(eq(topLockedActivityCanShowWhenLocked));
        verify(mAppLockOverlayController).registerActivity(eq(bottomLockedActivity));
        verify(mAppLockOverlayController).registerActivity(eq(middleLockedActivity));
        verify(mAppLockOverlayController, never()).registerActivity(eq(topLockedActivity));
        verify(mAppLockOverlayController, never()).registerActivity(eq(topUnlockedActivity));
    }

    @Test
    public void lockActivitiesTasksForAppLock_withVisibleMixedTask_registersActivities() {
        // GIVEN a visible task with multiple locked activities from the same package
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ true);
        final ActivityRecord topLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(mixedStateTask.mTask)
                .build();
        mixedStateTask.mTask.positionChildAt(POSITION_TOP, topLockedActivity,
                /* includingParents= */ false);
        final ActivityRecord topUnlockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is not locked
                .setTask(mixedStateTask.mTask)
                .build();
        final ActivityRecord middleCanShowWhenLockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(mixedStateTask.mTask)
                .build();
        middleCanShowWhenLockedActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        mixedStateTask.mTask.positionChildAt(POSITION_TOP, middleCanShowWhenLockedActivity,
                /* includingParents= */ false);
        mixedStateTask.mTask.positionChildAt(POSITION_TOP, topUnlockedActivity,
                /* includingParents= */ false);

        // Ensure the task is visible.
        mixedStateTask.mTask.setVisibleRequested(true);
        clearInvocations(mAppLockOverlayController);

        // WHEN we try to lock tasks for the locked package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN no overlay is added
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        // AND registers all activities belonging to the locked package
        verify(mAppLockOverlayController).registerActivity(eq(topLockedActivity));
        verify(mAppLockOverlayController).registerActivity(eq(mixedStateTask.mLockedActivity));
        verify(mAppLockOverlayController).registerActivity(middleCanShowWhenLockedActivity);
        verify(mAppLockOverlayController, never()).registerActivity(
                eq(mixedStateTask.mUnlockedActivity));
    }

    @Test
    public void lockActivitiesTasksForAppLock_withMixedTask_activityFinishing_doesNothing() {
        // GIVEN an invisible task with a mix of locked and unlocked activities
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord lockedActivity = mixedStateTask.mLockedActivity;
        lockedActivity.finishing = true;

        // WHEN we try to lock tasks for the locked package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN no overlay is added and no activity is registered
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mAppLockOverlayController, never()).registerActivity(any());
    }

    @Test
    public void lockActivitiesTasksForAppLock_withMixedTask_canShowWhenLocked_registersActivity() {
        // GIVEN an invisible task with a mix of locked and unlocked activities
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord lockedActivity = mixedStateTask.mLockedActivity;
        lockedActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        // WHEN we try to lock tasks for the locked package
        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN no overlay is added and registers an activity because we may want to add an
        // overlay, just not for the showWhenLocked=true activity
        verify(mAppLockOverlayController, never()).addLockedByAppLockTaskOverlay(any(), any(),
                anyInt());
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mAppLockOverlayController).registerActivity(eq(mixedStateTask.mLockedActivity));
        verify(mAppLockOverlayController, never()).registerActivity(
                eq(mixedStateTask.mUnlockedActivity));
    }

    @Test
    public void lockActivitiesTasksForAppLock_differentUser_doesNotRemoveSnapshot() {
        final Task task = createLockedTask(/* isVisible= */ false);
        task.mUserId = TEST_USER_ID_2; // different user
        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mWm.mTaskSnapshotController, never()).removeAndDeleteSnapshot(anyInt(), anyInt());
    }

    @Test
    public void lockActivitiesTasksForAppLock_invisibleTask_removesSnapshot() {
        final Task task = createLockedTask(/* isVisible= */ false);
        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mWm.mTaskSnapshotController).removeAndDeleteSnapshot(eq(task.mTaskId),
                eq(TEST_USER_ID_1));
    }

    @Test
    public void lockActivitiesTasksForAppLock_targetTaskLocked_removesSnapshot() {
        final Task task = createLockedTask(/* isVisible= */ false);
        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mWm.mTaskSnapshotController).removeAndDeleteSnapshot(eq(task.mTaskId),
                eq(TEST_USER_ID_1));
    }

    @Test
    public void lockActivitiesTasksForAppLock_targetTaskPermitted_doesNotRemoveSnapshot() {
        doReturn(true).when(mWm).isKeyguardLocked();
        final Task task = createLockedTask(/* isVisible= */ false);
        final ActivityRecord topActivity = task.getTopNonFinishingActivity();
        if (topActivity != null) {
            topActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        }
        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mWm.mTaskSnapshotController, never()).removeAndDeleteSnapshot(anyInt(), anyInt());
    }

    @Test
    public void lockActivitiesTasksForAppLock_mixedTaskTopOpaqueUnlocked_doesNothing() {
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord topUnlockedOpaqueActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is not locked
                .setTask(mixedStateTask.mTask).build();
        // occludesParent() returns true for opaque normal activities.
        spyOn(topUnlockedOpaqueActivity);
        doReturn(true).when(topUnlockedOpaqueActivity).occludesParent();

        mixedStateTask.mTask.positionChildAt(POSITION_TOP, topUnlockedOpaqueActivity, false);
        mixedStateTask.mTask.realActivity = TEST_COMPONENT_2; // Make task not target package

        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mWm.mTaskSnapshotController, never()).removeAndDeleteSnapshot(anyInt(), anyInt());
    }

    @Test
    public void lockActivitiesTasksForAppLock_mixedHasTranslucent_addsOverlayAndRemovesSnapshot() {
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord topUnlockedTranslucentActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is not locked
                .setTask(mixedStateTask.mTask).build();
        // Set it as translucent (so it does not occlude parent)
        spyOn(topUnlockedTranslucentActivity);
        doReturn(false).when(topUnlockedTranslucentActivity).occludesParent();

        mixedStateTask.mTask.positionChildAt(POSITION_TOP, topUnlockedTranslucentActivity, false);
        mixedStateTask.mTask.realActivity = TEST_COMPONENT_2; // Make task not target package

        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController).addLockedByAppLockActivityOverlay(
                eq(mixedStateTask.mLockedActivity));
        verify(mWm.mTaskSnapshotController).removeAndDeleteSnapshot(
                eq(mixedStateTask.mTask.mTaskId), eq(TEST_USER_ID_1));
    }

    @Test
    public void lockActivitiesTasksForAppLock_mixedTaskFinishingLockedActivity_doesNothing() {
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        mixedStateTask.mLockedActivity.finishing = true;
        mixedStateTask.mTask.realActivity = TEST_COMPONENT_2;

        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mWm.mTaskSnapshotController, never()).removeAndDeleteSnapshot(anyInt(), anyInt());
    }

    @Test
    public void lockActivitiesTasksForAppLock_mixedTaskPermittedWhenLocked_doesNotRemoveSnapshot() {
        doReturn(true).when(mWm).isKeyguardLocked();
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        mixedStateTask.mLockedActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        mixedStateTask.mTask.realActivity = TEST_COMPONENT_2;

        spyOn(mWm.mTaskSnapshotController);

        mAppLockOverlayController.lockActivitiesTasksForAppLock(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
        verify(mWm.mTaskSnapshotController, never()).removeAndDeleteSnapshot(anyInt(), anyInt());
    }

    @Test
    public void getAppLockTaskVisibilityState_noVisibleTasks_returnsNoVisibleTasks() {
        // GIVEN a task that is invisible
        final Task task = createLockedTask(/* isVisible= */ false);
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setVisible(false)
                .setTask(task)
                .build();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);
        // THEN it returns NO_VISIBLE_TASKS
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
    }

    @Test
    public void getAppLockTaskVisibilityState_differentUserId_returnsNoVisibleTasks() {
        // GIVEN a visible task for a specific user
        final Task task = createLockedTask(/* isVisible= */ true);
        new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();
        task.mUserId = TEST_USER_ID_1;

        // WHEN querying state for a DIFFERENT user ID
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(
                TEST_PACKAGE_1,
                TEST_USER_ID_2);

        // THEN it returns NO_VISIBLE_TASKS because the user ID doesn't match
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
    }

    @Test
    public void getAppLockTaskVisibilityState_visibleTaskUnlocked_returnsUnlocked() {
        // GIVEN a visible task with no overlay
        final Task task = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the content is visible and unsecured
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_translucentActivityOnTop_returnsUnlocked() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);
        // The locked activity is at the bottom
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // A translucent activity from a different package is on top
        final ActivityRecord translucentActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2)
                .setTask(task)
                .build();
        doReturn(false).when(translucentActivity).occludesParent();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the locked activity underneath is visually exposed
        assertThat(state).isEqualTo(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_translucentTopOverlayMiddle_returnsAllHaveOverlay() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // 1. Sensitive/locked activity at the bottom
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2)
                .setTask(task)
                .build();

        // 2. An App Lock overlay for TEST_PACKAGE_2 in the middle
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_2, TEST_USER_ID_1);

        // 3. A translucent activity from a different package (TEST_PACKAGE_1) on top
        final ActivityRecord translucentActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        doReturn(false).when(translucentActivity).occludesParent();

        // Ensure proper bottom-to-top stacking: locked -> overlay -> translucent
        task.positionChildAt(POSITION_BOTTOM, lockedActivity, false);
        task.positionChildAt(POSITION_TOP, overlay, false);
        task.positionChildAt(POSITION_TOP, translucentActivity, false);

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_2,
                TEST_USER_ID_1);

        // THEN it should return ALL_HAVE_APP_LOCK_OVERLAY because the sensitive content is
        // guarded by its overlay
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);
    }

    @Test
    public void getAppLockTaskVisibilityState_taskFragments_returnsCorrectVisibility() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // Create a TaskFragment (e.g. Activity Embedding split) holding the locked package
        final TaskFragment lockedFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment.setVisibleRequested(true);

        // Link to Outer task first to capture side effects
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // Move into TaskFragment
        lockedActivity.reparent(lockedFragment, POSITION_TOP);
        lockedFragment.positionChildAt(POSITION_TOP, lockedActivity, false);

        // Create another TaskFragment holding an unrelated package
        final TaskFragment unrelatedFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        unrelatedFragment.setVisibleRequested(true);

        // Link to Outer task first
        final ActivityRecord unrelatedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2)
                .setTask(task)
                .build();

        // Move into TaskFragment
        unrelatedActivity.reparent(unrelatedFragment, POSITION_TOP);
        unrelatedFragment.positionChildAt(POSITION_TOP, unrelatedActivity, false);

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the locked activity is visually exposed in its
        // TaskFragment
        assertThat(state).isEqualTo(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_translucentExemptActivityOnTop_returnsUnlocked() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // The locked/sensitive activity is at the bottom
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // A translucent activity that is permitted to bypass (exempt) is on top
        final ActivityRecord translucentExemptActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        translucentExemptActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        doReturn(false).when(translucentExemptActivity).occludesParent();

        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the sensitive activity underneath is visually exposed
        assertThat(state).isEqualTo(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_multiFragmentPartialOverlay_returnsUnlocked() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // Create TaskFragment 1 holding the locked package
        final TaskFragment lockedFragment1 = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment1.setVisibleRequested(true);

        final ActivityRecord lockedActivity1 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        lockedActivity1.reparent(lockedFragment1, POSITION_TOP);
        lockedFragment1.positionChildAt(POSITION_TOP, lockedActivity1, false);

        // AND an App Lock overlay is on top of TaskFragment 1
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        overlay.reparent(lockedFragment1, POSITION_TOP);
        lockedFragment1.positionChildAt(POSITION_TOP, overlay, false);

        // Create TaskFragment 2 also holding the locked package
        final TaskFragment lockedFragment2 = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment2.setVisibleRequested(true);

        final ActivityRecord lockedActivity2 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        lockedActivity2.reparent(lockedFragment2, POSITION_TOP);
        lockedFragment2.positionChildAt(POSITION_TOP, lockedActivity2, false);

        // Ensure lockedFragment2 is positioned on top of lockedFragment1 at task level
        // so that the task-wide top activity evaluation is not misled by fragment 1's overlay.
        task.positionChildAt(POSITION_TOP, lockedFragment2, false);
        task.positionChildAt(POSITION_BOTTOM, lockedFragment1, false);

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the second fragment is still visually exposed
        assertThat(state).isEqualTo(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_taskLevelOverlayFragments_returnsAllHaveOverlay() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // Create TaskFragment 1 holding the locked package
        final TaskFragment lockedFragment1 = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment1.setVisibleRequested(true);

        final ActivityRecord lockedActivity1 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        lockedActivity1.reparent(lockedFragment1, POSITION_TOP);
        lockedFragment1.positionChildAt(POSITION_TOP, lockedActivity1, false);

        // Create TaskFragment 2 holding the locked package
        final TaskFragment lockedFragment2 = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment2.setVisibleRequested(true);

        final ActivityRecord lockedActivity2 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        lockedActivity2.reparent(lockedFragment2, POSITION_TOP);
        lockedFragment2.positionChildAt(POSITION_TOP, lockedActivity2, false);

        // AND an App Lock overlay is on top of the whole Task (not inside a TaskFragment)
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        task.positionChildAt(POSITION_TOP, overlay, false);

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns ALL_HAVE_APP_LOCK_OVERLAY because the task overlay covers everything
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);
    }

    @Test
    public void getAppLockTaskVisibilityState_opaqueActivityOnTop_returnsIntermediateActivities() {
        // GIVEN a visible task owned by an unlocked package (TEST_PACKAGE_2)
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_2; // <--- Target is not the task owner
        task.setVisibleRequested(true);
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_2, TEST_USER_ID_1);
        doReturn(true).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_1, TEST_USER_ID_1);

        // The locked activity is at the bottom (TEST_PACKAGE_1)
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // An opaque activity from a different package is on top (TEST_PACKAGE_2)
        final ActivityRecord opaqueActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2)
                .setTask(task)
                .build();
        doReturn(true).when(opaqueActivity).occludesParent();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns INTERMEDIATE_ACTIVITIES because the locked activity is completely
        // occluded
        assertThat(state).isEqualTo(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES);
    }

    @Test
    public void getAppLockTaskVisibilityState_visibleTaskWithOverlay_returnsAllHaveOverlay() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // AND an App Lock overlay is on top
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        task.positionChildAt(POSITION_TOP, overlay, false);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns ALL_HAVE_APP_LOCK_OVERLAY
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);
    }

    @Test
    public void testGetAppLockTaskVisibilityState_pendingTaskOverlayTarget() {
        final Task task = createLockedTask(/* isVisible= */ true);

        ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setComponent(TEST_COMPONENT_1)
                .build();

        activity.setVisibleRequested(true);
        task.setVisibleRequested(true);

        mAppLockOverlayController.mPendingActivityOverlayTargets.add(activity);

        assertThat(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY)
                .isEqualTo(mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                        TEST_USER_ID_1));
    }

    @Test
    public void testGetAppLockTaskVisibilityState_pendingTaskFragmentOverlayTarget() {
        final Task task = createLockedTask(/* isVisible= */ true);

        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        taskFragment.setVisibleRequested(true);
        final ActivityRecord activityInFragment = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // Move into TaskFragment
        activityInFragment.reparent(taskFragment, POSITION_TOP);
        taskFragment.positionChildAt(POSITION_TOP, activityInFragment, false);

        activityInFragment.setVisibleRequested(true);
        taskFragment.setVisibleRequested(true);
        task.setVisibleRequested(true);

        mAppLockOverlayController.mPendingActivityOverlayTargets.add(activityInFragment);

        assertThat(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY)
                .isEqualTo(mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                        TEST_USER_ID_1));
    }

    @Test
    public void getAppLockTaskVisibilityState_taskFragmentWithOverlay_returnsAllHaveOverlay() {
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);

        // Create a TaskFragment holding the locked package
        final TaskFragment lockedFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .build();
        lockedFragment.setVisibleRequested(true);
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();

        // Move into TaskFragment
        lockedActivity.reparent(lockedFragment, POSITION_TOP);
        lockedFragment.positionChildAt(POSITION_TOP, lockedActivity, false);

        // AND an App Lock overlay is on top of that TaskFragment
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        overlay.reparent(lockedFragment, POSITION_TOP);
        lockedFragment.positionChildAt(POSITION_TOP, overlay, false);

        // WHEN querying the visibility state
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // THEN it returns ALL_HAVE_APP_LOCK_OVERLAY because the overlay shields the fragment
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);
    }

    @Test
    public void getAppLockTaskVisibilityState_visibleTaskPermitted_returnsAllCanBeShown() {
        doReturn(true).when(mWm).isKeyguardLocked();
        // GIVEN a visible task
        final Task task = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // AND the top activity is permitted to show when locked
        final ActivityRecord top = task.getTopMostActivity();
        top.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns ALL_CAN_BE_SHOWN_WHEN_LOCKED
        assertThat(state).isEqualTo(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_mixedOverlayAndUnlocked_returnsUnlocked() {
        // GIVEN Task 1 is locked (has overlay)
        final Task task1 = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity1 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task1)
                .build();
        task1.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        final ActivityRecord overlay = createOverlayActivity(task1, TEST_PACKAGE_1, TEST_USER_ID_1);
        task1.positionChildAt(POSITION_TOP, overlay, false);

        // AND Task 2 is unlocked (visible, no overlay)
        final Task task2 = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity2 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task2)
                .build();
        task2.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns UNLOCKED because at least one task is exposing content
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_mixedOverlayAndPermitted_returnsAllCanBeShown() {
        doReturn(true).when(mWm).isKeyguardLocked();
        // GIVEN Task 1 is locked (has overlay)
        final Task task1 = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity1 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task1)
                .build();
        task1.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        final ActivityRecord overlay = createOverlayActivity(task1, TEST_PACKAGE_1, TEST_USER_ID_1);
        task1.positionChildAt(POSITION_TOP, overlay, false);

        // AND Task 2 is visible but allowed to show when locked
        final Task task2 = createLockedTask(/* isVisible= */ true);
        final ActivityRecord lockedActivity2 = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task2)
                .build();
        task2.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        final ActivityRecord top = task2.getTopMostActivity();
        top.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns ALL_CAN_BE_SHOWN_WHEN_LOCKED
        // (The locked task is safe because of the overlay, the other task is safe because of
        // permitted intent action)
        assertThat(state).isEqualTo(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_lockedTaskWithTopUnlockedActivity_returnsUnlocked() {
        // GIVEN a visible task owned by the locked package (TEST_PACKAGE_1)
        final Task task = createLockedTask(/* isVisible= */ true);
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        // AND the top activity is from a different, unlocked package (TEST_PACKAGE_2)
        final ActivityRecord unlockedTopActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2) // This activity's package is not locked
                .setTask(task)
                .build();
        task.positionChildAt(POSITION_TOP, unlockedTopActivity, false);

        // WHEN querying the visibility state for the locked package
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(
                TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the visible content is from an unlocked app
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_unlockedTaskWithTopLockedActivity_returnsUnlocked() {
        // GIVEN a visible task owned by an unlocked package (TEST_PACKAGE_2)
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_2; // Belongs to unlocked TEST_PACKAGE_2
        task.setVisibleRequested(true);
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_2, TEST_USER_ID_1);
        doReturn(true).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_1, TEST_USER_ID_1);

        // AND the top activity is from the locked package (TEST_PACKAGE_1)
        final ActivityRecord lockedTopActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();
        task.positionChildAt(POSITION_TOP, lockedTopActivity, false);

        // WHEN querying the visibility state for the locked package
        final int state = mAppLockOverlayController.getAppLockTaskVisibilityState(
                TEST_PACKAGE_1, TEST_USER_ID_1);

        // THEN it returns UNLOCKED because the top visible activity is from the locked package
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_allPermittedWhenLocked_returnsAllCanShowWhenLocked() {
        doReturn(true).when(mWm).isKeyguardLocked();
        // GIVEN a visible task with many activities, all belonging to the locked package
        // and top allowed to show when locked.
        final int numActivities = 5;
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        for (int i = 0; i < numActivities; i++) {
            ActivityRecord activity = new ActivityBuilder(mAtm)
                    .setComponent(new ComponentName(TEST_PACKAGE_1, "Activity" + i))
                    .setTask(task)
                    .build();
            activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
            task.positionChildAt(POSITION_TOP, activity, false);
        }
        task.setVisibleRequested(true);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED
        assertThat(state).isEqualTo(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);
    }

    @Test
    public void getAppLockTaskVisibilityState_onlyMiddleActivity_returnsIntermediateActivities() {
        // GIVEN a visible task with many activities.
        // The top activities are NOT from the locked package.
        // One activity in the middle IS from the locked package and is sensitive.
        final int numActivities = 5;
        final int targetActivityIndex = 3;
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        for (int i = 0; i < numActivities; i++) {
            String pkg = (i == targetActivityIndex) ? TEST_PACKAGE_1 : "other.package." + i;
            ActivityRecord activity = new ActivityBuilder(mAtm)
                    .setComponent(new ComponentName(pkg, "Activity" + i))
                    .setTask(task)
                    .build();
            activity.setShowWhenLocked(false);
            task.positionChildAt(POSITION_TOP, activity, false);
        }
        task.setVisibleRequested(true);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        assertThat(state).isEqualTo(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES);
    }

    @Test
    public void getAppLockTaskVisibilityState_noMatchingPackage_returnsNoVisibleTasks() {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        task.realActivity = TEST_COMPONENT_2; // Task belongs to package 2

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_3) // Top activity belongs to package 3
                .setTask(task)
                .build();
        task.positionChildAt(POSITION_TOP, activity, false);
        task.setVisibleRequested(true);

        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
    }

    @Test
    public void getAppLockTaskVisibilityState_nullRealActivity_returnsNoVisibleTasks() {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        task.realActivity = null; // Null realActivity

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(task)
                .build();
        task.positionChildAt(POSITION_TOP, activity, false);
        task.setVisibleRequested(true);

        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
    }

    @Test
    public void getAppLockTaskVisibilityState_topActivityIsOverlay_returnsAllHaveOverlay() {
        // GIVEN a visible task with many activities from the locked package.
        // The top activity is an App Lock overlay.
        final int numActivities = 5;
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.mUserId = TEST_USER_ID_1;
        task.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;

        for (int i = 0; i < numActivities; i++) {
            ActivityRecord activity = new ActivityBuilder(mAtm)
                    .setComponent(new ComponentName(TEST_PACKAGE_1, "Activity" + i))
                    .setTask(task)
                    .build();
            activity.setShowWhenLocked(false);
            task.positionChildAt(POSITION_TOP, activity, false);
        }

        // Add overlay on top
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        task.positionChildAt(POSITION_TOP, overlay, false);
        task.setVisibleRequested(true);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        // THEN it returns ALL_HAVE_APP_LOCK_OVERLAY because the overlay covers the whole task
        assertThat(state).isEqualTo(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);
    }

    @Test
    public void getAppLockTaskVisibilityState_multipleTasksWithActivities_returnsCorrectState() {
        final Task task1 = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task1.mUserId = TEST_USER_ID_1;
        task1.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        for (int i = 0; i < 5; i++) {
            ActivityRecord activity = new ActivityBuilder(mAtm)
                    .setComponent(new ComponentName(TEST_PACKAGE_1, "T1A" + i))
                    .setTask(task1).build();
            task1.positionChildAt(POSITION_TOP, activity, false);
        }
        task1.setVisibleRequested(true);

        // AND Task 2 has many activities, one is sensitive (unlocked)
        final Task task2 = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task2.mUserId = TEST_USER_ID_1;
        task2.effectiveUid = ActivityBuilder.DEFAULT_FAKE_UID;
        for (int i = 0; i < 5; i++) {
            ActivityRecord activity = new ActivityBuilder(mAtm)
                    .setComponent(new ComponentName(TEST_PACKAGE_1, "T2A" + i))
                    .setTask(task2).build();
            if (i != 2) {
                activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
            }
            task2.positionChildAt(POSITION_TOP, activity, false);
        }
        task2.setVisibleRequested(true);

        // WHEN querying the visibility state
        final int state;
        state = mAppLockOverlayController.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                    TEST_USER_ID_1);

        assertThat(state).isEqualTo(ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);
    }

    @Test
    public void onTaskVisibilityChanged_trampolineLaunch_notifiesRealActivityPackage() {
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        // GIVEN a registered task with realActivity set to the trampoline
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.realActivity = TEST_COMPONENT_1;

        // Add a target activity of a different package to the task
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_2).setTask(task).build();

        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task becomes invisible
        task.setVisibleRequested(false);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is notified with both packages
        ArgumentCaptor<ArrayList<String>> packagesCaptor = ArgumentCaptor.forClass(ArrayList.class);
        verify(appLockInternal).handleTaskVisibilityChanged(
                packagesCaptor.capture(), eq(task.mUserId), eq(false));
        assertThat(packagesCaptor.getValue()).containsExactly(
                TEST_COMPONENT_1.getPackageName(), TEST_COMPONENT_2.getPackageName());
    }

    @Test
    public void clearAppLockOverlaySnapshots_nullSnapshot_removesSnapshot() {
        final TaskSnapshotController snapshotController = mWm.mTaskSnapshotController;
        spyOn(snapshotController);

        final Task task = getTestTask();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_1;
        spyOn(task);

        doReturn(null).when(snapshotController).getSnapshot(eq(task.mTaskId), anyInt(), anyInt());

        mAppLockOverlayController.clearAppLockOverlaySnapshots(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(snapshotController).removeAndDeleteSnapshot(task.mTaskId, TEST_USER_ID_1);
        verify(task).onSnapshotReleased();
    }

    @Test
    public void clearAppLockOverlaySnapshots_nullSnapshotComponent_removesSnapshot() {
        final TaskSnapshotController snapshotController = mWm.mTaskSnapshotController;
        spyOn(snapshotController);

        // Create a task that matches the package and user ID
        final Task task = getTestTask();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_1;
        spyOn(task);

        // Create a task that matches the package but for a different user ID
        final Task otherUserTask = getTestTask();
        otherUserTask.mUserId = TEST_USER_ID_2;
        otherUserTask.realActivity = TEST_COMPONENT_1;
        spyOn(otherUserTask);

        final TaskSnapshot snapshot = mock(TaskSnapshot.class);
        when(snapshot.getTopActivityComponent()).thenReturn(null);
        doReturn(snapshot).when(snapshotController).getSnapshot(eq(task.mTaskId), anyInt(),
                anyInt());
        doReturn(null).when(snapshotController).getSnapshot(eq(otherUserTask.mTaskId), anyInt(),
                anyInt());

        mAppLockOverlayController.clearAppLockOverlaySnapshots(TEST_PACKAGE_1, TEST_USER_ID_1);

        // Verify snapshot removed and released for the correct task
        verify(snapshotController).removeAndDeleteSnapshot(task.mTaskId, TEST_USER_ID_1);
        verify(task).onSnapshotReleased();

        // Verify snapshot NOT removed and NOT released for the wrong user's task
        verify(snapshotController, never()).removeAndDeleteSnapshot(otherUserTask.mTaskId,
                TEST_USER_ID_2);
        verify(otherUserTask, never()).onSnapshotReleased();
    }

    @Test
    public void clearAppLockOverlaySnapshots_overlaySnapshotComponent_removesSnapshot() {
        final TaskSnapshotController snapshotController = mWm.mTaskSnapshotController;
        spyOn(snapshotController);

        final Task task = getTestTask();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_1;
        spyOn(task);

        final TaskSnapshot snapshot = mock(TaskSnapshot.class);
        when(snapshot.getTopActivityComponent()).thenReturn(
                LockedAppActivity.createLockedAppActivityIntent(TEST_PACKAGE_1, TEST_USER_ID_1,
                        /* target= */ null).getComponent());
        doReturn(snapshot).when(snapshotController)
                .getSnapshot(eq(task.mTaskId), anyInt(), anyInt());

        mAppLockOverlayController.clearAppLockOverlaySnapshots(TEST_PACKAGE_1, TEST_USER_ID_1);

        verify(snapshotController).removeAndDeleteSnapshot(task.mTaskId, TEST_USER_ID_1);
        verify(task).onSnapshotReleased();
    }

    @Test
    public void clearAppLockOverlaySnapshots_realAppSnapshotComponent_keepsSnapshot() {
        final TaskSnapshotController snapshotController = mWm.mTaskSnapshotController;
        spyOn(snapshotController);

        final Task task = getTestTask();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_1;
        spyOn(task);

        final TaskSnapshot snapshot = mock(TaskSnapshot.class);
        when(snapshot.getTopActivityComponent()).thenReturn(
                TEST_COMPONENT_1);
        doReturn(snapshot).when(snapshotController)
                .getSnapshot(eq(task.mTaskId), anyInt(), anyInt());

        mAppLockOverlayController.clearAppLockOverlaySnapshots(TEST_PACKAGE_1, TEST_USER_ID_1);

        // Verify snapshot is NOT removed because it's a valid app snapshot
        verify(snapshotController, never()).removeAndDeleteSnapshot(task.mTaskId,
                TEST_USER_ID_1);
        verify(task, never()).onSnapshotReleased();
    }

    @Test
    public void registerTask_registersListenerOnTask() {
        // GIVEN a mock task
        // Note: We use a mock Task here instead of getTestTask() because getTestTask() creates a
        // real Task, which (when the flag is enabled) automatically registers itself with the
        // controller in its constructor. This causes the controller's registerTask method to return
        // early (already registered), preventing the listener registration we want to verify.
        final Task task = mock(Task.class);

        // WHEN the task is registered with the controller
        mAppLockOverlayController.registerTask(task);

        // THEN a window container listener is registered on the task
        verify(task).registerWindowContainerListener(any(WindowContainerListener.class));
    }

    @Test
    public void registerTask_duplicateRegistration_ignored() {
        // GIVEN a mock task
        final Task task = mock(Task.class);

        // WHEN the task is registered twice
        mAppLockOverlayController.registerTask(task);
        mAppLockOverlayController.registerTask(task);

        // THEN the listener is only registered once
        verify(task).registerWindowContainerListener(any(WindowContainerListener.class));
    }

    @Test
    public void registerTask_listenerSelfUnregistersOnTaskRemoved() {
        // GIVEN a task that was previously registered
        final Task task = getTestTask();
        spyOn(task);

        // WHEN the task is removed
        task.removeIfPossible();

        // THEN the window container listener is unregistered from the task
        verify(task).unregisterWindowContainerListener(any(WindowContainerListener.class));
    }

    @Test
    public void onTaskVisibilityChanged_notifiesAppLockInternal() {
        // GIVEN a registered task with multiple activities
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        final Task task = getTestTask();
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_2).setTask(task).build();
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_3).setTask(task).build();
        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task becomes invisible
        clearInvocations(mAppLockOverlayController);
        assertThat(task.getNonFinishingActivityCount()).isEqualTo(3);
        task.setVisibleRequested(false);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is notified with the aggregated package names
        ArgumentCaptor<ArrayList<String>> packagesCaptor = ArgumentCaptor.forClass(ArrayList.class);
        verify(appLockInternal).handleTaskVisibilityChanged(
                packagesCaptor.capture(), eq(task.mUserId), eq(false));
        assertThat(packagesCaptor.getValue()).containsExactlyElementsIn(
                List.of(
                        DEFAULT_COMPONENT_PACKAGE_NAME,
                        TEST_COMPONENT_2.getPackageName(),
                        TEST_COMPONENT_3.getPackageName()));
    }

    @Test
    public void onTaskVisibilityChanged_noAppLockEnabledPackages_ignored() {
        // GIVEN a registered task with multiple activities
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        when(appLockInternal.getAppLockEnabledPackagesForUser(anyInt())).thenReturn(
                new ArraySet<>());
        final Task task = getTestTask();
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_2).setTask(task).build();
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_3).setTask(task).build();
        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task becomes visible
        task.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is not notified
        verify(appLockInternal, never()).handleTaskVisibilityChanged(any(), anyInt(),
                anyBoolean());
    }

    @Test
    public void onTaskVisibilityChanged_noRealActivity_ignored() {
        // GIVEN a registered task with no real activity
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        final Task task = getTestTask();
        task.realActivity = null;
        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task becomes visible
        task.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is not notified
        verify(appLockInternal, never()).handleTaskVisibilityChanged(any(), anyInt(),
                anyBoolean());
    }

    @Test
    public void onTaskVisibilityChanged_topActivityIsAppLockOverlay_ignored() {
        // GIVEN a registered task where the top activity is an App Lock overlay
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        final Task task = getTestTask();
        // Add a normal activity
        new ActivityBuilder(mAtm).setComponent(TEST_COMPONENT_2).setTask(task).build();
        // Add an App Lock overlay activity on top
        createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);

        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task visibility changes
        task.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is not notified
        verify(appLockInternal, never()).handleTaskVisibilityChanged(any(), anyInt(), anyBoolean());
    }

    @Test
    public void onTaskVisibilityChanged_allActivitiesFinishing_ignored() {
        // GIVEN a registered task with only finishing activities
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        final Task task = getTestTask();
        task.forAllActivities((Predicate<ActivityRecord>) r -> r.finishing = true);

        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task visibility changes
        task.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is not notified
        verify(appLockInternal, never()).handleTaskVisibilityChanged(any(), anyInt(), anyBoolean());
    }

    @Test
    public void onTaskVisibilityChanged_nullAppLockInternal_doesNotCrash() {
        // GIVEN a registered task
        final Task task = getTestTask();
        spyOn(task);
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);

        // WHEN AppLockInternal is not available and the task becomes visible
        final AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        try {
            LocalServices.removeServiceForTest(AppLockInternal.class);
            task.setVisibleRequested(true);
            waitHandlerIdle(mAtm.mH);

            // THEN no crash occurs (the null check in onTaskVisibleRequestedChanged prevents a
            // NullPointerException)
        } finally {
            LocalServices.addService(AppLockInternal.class, appLockInternal);
        }
    }

    @Test
    public void onTaskVisibilityChanged_noTopNonFinishingActivity_ignored() {
        // GIVEN a registered task with no top non-finishing activity
        AppLockInternal appLockInternal = LocalServices.getService(AppLockInternal.class);
        final Task task = getTestTask();
        spyOn(task);
        doReturn(null).when(task).getTopNonFinishingActivity();
        mAppLockOverlayController.registerTask(task);
        waitHandlerIdle(mAtm.mH);
        clearInvocations(appLockInternal);

        // WHEN the task becomes visible
        task.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN AppLockInternal is not notified
        verify(appLockInternal, never()).handleTaskVisibilityChanged(any(), anyInt(), anyBoolean());
    }

    @Test
    public void addLockedByAppLockTaskOverlay_emptyTask_doesNothing() {
        // GIVEN an empty task
        final Task task = getTestTask();
        task.mChildren.clear();
        spyOn(mSupervisor);

        // WHEN a task overlay is added
        mAppLockOverlayController.addLockedByAppLockTaskOverlay(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        waitHandlerIdle(mAtm.mH);

        // THEN nothing happens
        verify(mAtm, never()).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), eq(TEST_USER_ID_1));
        verify(mSupervisor, never()).removeTask(eq(task), anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    public void addLockedByAppLockTaskOverlay_startsLockedAppActivity() {
        // GIVEN a task and a successful activity start result
        final Task task = getTestTask();
        doReturn(ActivityManager.START_SUCCESS).when(mAtm).startActivityAsUser(any(), any(), any(),
                any(), any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());

        // WHEN a task overlay is added
        mAppLockOverlayController.addLockedByAppLockTaskOverlay(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        waitHandlerIdle(mAtm.mH);

        // THEN the LockedAppActivity is started with the correct options
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        ArgumentCaptor<Bundle> optionsCaptor =
                ArgumentCaptor.forClass(Bundle.class);
        verify(mAtm).startActivityAsUser(any(), any(), any(), intentCaptor.capture(), any(), any(),
                any(), anyInt(), anyInt(), any(), optionsCaptor.capture(), eq(TEST_USER_ID_1));

        final Intent intent = intentCaptor.getValue();
        final Intent expectedIntent = LockedAppActivity.createLockedAppActivityIntent(
                TEST_PACKAGE_1, TEST_USER_ID_1, /* target= */ null);
        assertThat(intent.getComponent()).isEqualTo(expectedIntent.getComponent());
        assertThat(intent.getIntExtra(
                LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE, /* defaultValue= */ 0))
                .isEqualTo(task.getTaskDescription() != null
                        ? task.getTaskDescription().getSystemBarsAppearance() : 0);
        // Verify that task overlay intent has the required flags
        final int expectedFlags =
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_CLEAR_TOP;
        assertThat(intent.getFlags() & expectedFlags).isEqualTo(expectedFlags);

        final ActivityOptions options = new ActivityOptions(optionsCaptor.getValue());
        assertThat(options.getLaunchTaskId()).isEqualTo(task.mTaskId);
        assertThat(options.getTaskOverlay()).isTrue();
    }

    @Test
    public void addLockedByAppLockTaskOverlay_withCustomTaskDescription_populatesAppearance() {
        // GIVEN a task with a custom TaskDescription background color
        final Task task = getTestTask();
        final ActivityManager.TaskDescription td = new ActivityManager.TaskDescription.Builder()
                .setBackgroundColor(Color.RED)
                .build();
        task.setTaskDescription(td);

        // WHEN a task overlay is added
        mAppLockOverlayController.addLockedByAppLockTaskOverlay(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        waitHandlerIdle(mAtm.mH);

        // THEN LockedAppActivity intent receives the custom appearance
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mAtm).startActivityAsUser(any(), any(), any(), intentCaptor.capture(), any(), any(),
                any(), anyInt(), anyInt(), any(), any(), eq(TEST_USER_ID_1));

        final Intent intent = intentCaptor.getValue();
        assertThat(intent.getIntExtra(
                LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE, /* defaultValue= */ 0))
                .isEqualTo(task.getTaskDescription() != null
                        ? task.getTaskDescription().getSystemBarsAppearance() : 0);
    }

    @Test
    public void addLockedByAppLockTaskOverlay_removesTaskOnOverlayLaunchFailure() {
        // GIVEN a task and a failed activity start result
        final Task task = getTestTask();
        doReturn(ActivityManager.START_CANCELED).when(mAtm).startActivityAsUser(any(), any(), any(),
                any(), any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());
        spyOn(mSupervisor);

        // WHEN a task overlay is added
        mAppLockOverlayController.addLockedByAppLockTaskOverlay(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        waitHandlerIdle(mAtm.mH);

        // THEN the task is removed as a fallback
        verify(mSupervisor).removeTask(eq(task), anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    public void addLockedByAppLockTaskOverlay_withExistingOverlay_doesNothing() {
        // GIVEN a task with an existing overlay for the same package
        final Task task = getTestTask();
        createOverlayActivity(task, TEST_PACKAGE_1, TEST_USER_ID_1);
        spyOn(mSupervisor);

        // WHEN a task overlay is added
        mAppLockOverlayController.addLockedByAppLockTaskOverlay(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        waitHandlerIdle(mAtm.mH);

        // THEN nothing happens because an overlay already exists
        verify(mAtm, never()).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), eq(TEST_USER_ID_1));
        verify(mSupervisor, never()).removeTask(eq(task), anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_activityCanShowWhenLocked_addsOverlay() {
        // GIVEN a task with a target activity that can show when locked
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        doReturn(true).when(targetActivity).canShowWhenLocked();

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN overlay IS started because generic showWhenLocked is no longer exempt from App Lock
        verify(mAtm).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), anyInt());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_actionReviewSecure_skipsOverlay() {
        // GIVEN a task with a target activity launched with ACTION_REVIEW_SECURE
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        targetActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN no overlay is started because ACTION_REVIEW_SECURE is permitted to bypass App Lock
        // authentication.
        verify(mAtm, never()).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), anyInt());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withTargetOnTop_addsOverlayOnTop() {
        // GIVEN a task with a target activity
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();

        // Mock startActivityAsUser to actually add the overlay activity to the task
        final ActivityRecord[] overlayHolder = mockStartActivityToAddTask(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the overlay is positioned on top
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mAtm).startActivityAsUser(any(), any(), any(), intentCaptor.capture(), any(), any(),
                any(), anyInt(), anyInt(), any(), any(), anyInt());
        final Intent intent = intentCaptor.getValue();
        assertThat(intent.getIntExtra(
                LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE, /* defaultValue= */ 0))
                .isEqualTo(targetActivity.taskDescription != null
                        ? targetActivity.taskDescription.getSystemBarsAppearance() : 0);
        final TaskFragment parent = targetActivity.getParent().asTaskFragment();
        assertThat(parent.mChildren.size()).isEqualTo(2);
        assertThat(parent.mChildren.get(0)).isEqualTo(targetActivity);
        assertThat(overlayHolder.length).isEqualTo(1);
        final ActivityRecord overlayActivity = overlayHolder[0];
        assertThat(overlayActivity).isNotNull();
        assertThat(parent.mChildren.get(1)).isEqualTo(overlayActivity);
        assertThat(overlayActivity.mActivityComponent).isNotNull();
        assertThat(overlayActivity.mActivityComponent.getPackageName()).isEqualTo(
                SYSTEM_PACKAGE_NAME);
        assertThat(overlayActivity.mActivityComponent.getClassName()).isEqualTo(
                LockedAppActivity.class.getName());

        // And both the overlay and target activities are registered
        verify(mAppLockOverlayController).registerActivity(eq(targetActivity));
        verify(mAppLockOverlayController).registerActivity(eq(overlayActivity));
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withCustomTaskDescription_populatesAppearance() {
        // GIVEN a task with a target activity having a custom TaskDescription
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        final ActivityManager.TaskDescription td = new ActivityManager.TaskDescription(
                /* label= */ null, /* icon= */ null, /* badge= */ null,
                /* colorPrimary= */ 0, /* colorBackground= */ Color.BLUE,
                /* topOpaqueColorBackground= */ 0,
                /* statusBarColor= */ 0, /* navigationBarColor= */ 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                /* topOpaqueSystemBarsAppearance= */ 0,
                /* ensureStatusBarContrastWhenTransparent= */ false,
                /* ensureNavigationBarContrastWhenTransparent= */ false,
                ActivityInfo.RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        targetActivity.taskDescription = td;

        mockStartActivityToAddTask(task, TEST_PACKAGE_1, TEST_USER_ID_1);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN LockedAppActivity intent receives the custom appearance
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mAtm).startActivityAsUser(any(), any(), any(), intentCaptor.capture(), any(), any(),
                any(), anyInt(), anyInt(), any(), any(), anyInt());

        final Intent intent = intentCaptor.getValue();
        assertThat(intent.getIntExtra(LockedAppActivity.EXTRA_TARGET_APP_BACKGROUND_COLOR,
                /* defaultValue= */ 0)).isEqualTo(Color.BLUE);
        assertThat(intent.getIntExtra(LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                /* defaultValue= */ 0))
                .isEqualTo(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
    }

    @Test
    public void
            addLockedByAppLockActivityOverlay_withNullActivityTaskDescription_fallsBackToTask() {
        // GIVEN a task with a custom TaskDescription, but targetActivity has null taskDescription
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        targetActivity.taskDescription = null;
        final ActivityManager.TaskDescription taskTd = new ActivityManager.TaskDescription(
                /* label= */ null, /* icon= */ null, /* badge= */ null,
                /* colorPrimary= */ 0, /* colorBackground= */ Color.RED,
                /* topOpaqueColorBackground= */ 0,
                /* statusBarColor= */ 0, /* navigationBarColor= */ 0,
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                /* topOpaqueSystemBarsAppearance= */ 0,
                /* ensureStatusBarContrastWhenTransparent= */ false,
                /* ensureNavigationBarContrastWhenTransparent= */ false,
                ActivityInfo.RESIZE_MODE_RESIZEABLE, -1, -1, 0);
        task.setTaskDescription(taskTd);

        mockStartActivityToAddTask(task, TEST_PACKAGE_1, TEST_USER_ID_1);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN LockedAppActivity intent receives appearance from parent task
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mAtm).startActivityAsUser(any(), any(), any(), intentCaptor.capture(), any(), any(),
                any(), anyInt(), anyInt(), any(), any(), anyInt());

        final Intent intent = intentCaptor.getValue();
        assertThat(intent.getIntExtra(LockedAppActivity.EXTRA_TARGET_APP_BACKGROUND_COLOR,
                /* defaultValue= */ 0)).isEqualTo(Color.RED);
        assertThat(intent.getIntExtra(LockedAppActivity.EXTRA_TARGET_APP_SYSTEM_BARS_APPEARANCE,
                /* defaultValue= */ 0))
                .isEqualTo(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withTargetNotOnTop_addsOverlayOnTop() {
        // GIVEN a task with a middle TaskFragment, and the target activity in the TaskFragment.
        final Task task = getTestTask();
        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm).setParentTask(task).build();
        new ActivityBuilder(mAtm).setTask(task).build();
        final ActivityRecord targetActivity = new ActivityBuilder(mAtm).setTask(task).build();
        targetActivity.reparent(taskFragment, POSITION_TOP);

        // Mock startActivityAsUser to add overlay to the Task.
        final ActivityRecord[] overlayHolder = mockStartActivityToAddTask(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);

        // WHEN an activity overlay is added.
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the overlay stays at the top of the task.
        verify(mAtm).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(), anyInt(),
                anyInt(), any(), any(), anyInt());
        assertThat(overlayHolder.length).isEqualTo(1);
        final ActivityRecord overlayActivity = overlayHolder[0];
        assertThat(overlayActivity).isNotNull();
        assertThat(task.getTopMostActivity()).isEqualTo(overlayActivity);

        // And both the overlay and target activities are registered
        verify(mAppLockOverlayController).registerActivity(eq(targetActivity));
        verify(mAppLockOverlayController).registerActivity(eq(overlayActivity));
    }

    @Test
    public void addLockedByAppLockActivityOverlay_activityFinishing_doesNothing() {
        // GIVEN a target activity that is already finishing
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        targetActivity.finishing = true;
        spyOn(targetActivity);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the method returns early and does not attempt to finish the activity
        verify(targetActivity, never()).finishIfPossible(anyString(), anyBoolean());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withNoTask_finishesActivity() {
        // GIVEN an activity that is not attached to any task
        final ActivityRecord targetActivity = new ActivityBuilder(mAtm).setTask(null).build();
        spyOn(targetActivity);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the method returns early and does not attempt to finish the activity
        verify(targetActivity).finishIfPossible(eq("could-not-find-task"), anyBoolean());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withExistingOverlay_doesNothing() {
        // GIVEN a task with a target activity and an existing valid overlay on top of it
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord targetActivity = pair.mTarget;

        spyOn(targetActivity);
        spyOn(mSupervisor);

        // WHEN an activity overlay is added for the target activity (which already has a valid
        // overlay)
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the method returns early and does not attempt to start a new activity or remove the
        // task
        verify(mAtm, never()).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), anyInt());
        verify(mSupervisor, never()).removeTask(eq(pair.mTask), anyBoolean(), anyBoolean(),
                anyString());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_withExistingFinishingOverlay_doesNothing() {
        // GIVEN a task with a target activity and an existing overlay that is finishing
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord targetActivity = pair.mTarget;
        final ActivityRecord existingOverlay = pair.mOverlay;
        existingOverlay.finishing = true; // Mark as finishing

        spyOn(mSupervisor);

        // WHEN an activity overlay is added for the target activity
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the method returns early and does not attempt to start a new activity
        verify(mAtm, never()).startActivityAsUser(any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), any(), any(), anyInt());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_finishesTargetIfOverlayNotFound() {
        // GIVEN a task where the overlay activity cannot be found after launch
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();

        // Mock startActivityAsUser to success but DO NOT add activity
        doReturn(ActivityManager.START_SUCCESS).when(mAtm).startActivityAsUser(any(), any(), any(),
                any(), any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());

        spyOn(targetActivity);

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the target activity is finished as a fallback
        verify(targetActivity).finishIfPossible(eq("could-not-find-overlay"), anyBoolean());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_finishesActivityOnOverlayLaunchFailure() {
        // GIVEN a task with a target activity
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        spyOn(targetActivity);

        // Mock startActivityAsUser to fail
        doReturn(ActivityManager.START_CANCELED).when(mAtm).startActivityAsUser(any(), any(), any(),
                any(), any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());
        spyOn(mSupervisor);

        // WHEN an activity overlay is added but fails to start
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the target activity is finished as a security fallback
        verify(targetActivity).finishIfPossible(eq("app-lock-overlay-failed"), anyBoolean());
        // AND the task is NOT removed
        verify(mSupervisor, never()).removeTask(eq(task), anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    public void addLockedByAppLockActivityOverlay_finishesOverlayIfTargetFinishing() {
        // GIVEN a task with a target activity
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();

        // Capture the overlay reference to verify it's finished later
        final ActivityRecord[] overlayRef = new ActivityRecord[1];

        // Mock startActivityAsUser
        doAnswer(invocation -> {
            Intent intent = invocation.getArgument(3);

            // Mark target as finishing *before* the overlay is created/processed
            targetActivity.finishing = true;

            synchronized (mAtm.mGlobalLock) {
                ActivityRecord overlay = new ActivityBuilder(mAtm)
                        .setComponent(new ComponentName("android",
                                LockedAppActivity.class.getName()))
                        .setTask(task).build();
                overlay.intent.setIdentifier(intent.getIdentifier());
                spyOn(overlay);
                overlayRef[0] = overlay;
            }
            return ActivityManager.START_SUCCESS;
        }).when(mAtm).startActivityAsUser(any(), any(), any(), any(),
                any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());

        // WHEN an activity overlay is added
        mAppLockOverlayController.addLockedByAppLockActivityOverlay(targetActivity);
        waitHandlerIdle(mAtm.mH);

        // THEN the overlay activity is finished
        verify(overlayRef[0]).finishIfPossible(eq("target-finishing"), anyBoolean());
    }

    @Test
    public void getPackagesWithVisibleAppLockOverlay() {
        final Task task = getTestTask();
        // Create mock activities
        ActivityRecord overlayActivity1 = createOverlayActivity(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        ActivityRecord overlayActivity2 = createOverlayActivity(task, TEST_PACKAGE_2,
                TEST_USER_ID_1);
        ActivityRecord regularActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_3)
                .build();
        ActivityRecord overlayActivityUser2 = createOverlayActivity(task, "some.other.package.1",
                TEST_USER_ID_2);
        ActivityRecord overlayActivityNotFromSystem = new ActivityBuilder(mAtm)
                .setComponent(new ComponentName("some.other.package.2",
                        LockedAppActivity.class.getName()))
                .build();

        final List<ActivityRecord> visibleActivities = new ArrayList<>();
        visibleActivities.add(overlayActivity1);
        visibleActivities.add(overlayActivity2);
        visibleActivities.add(regularActivity);
        visibleActivities.add(overlayActivityUser2);
        visibleActivities.add(overlayActivityNotFromSystem);

        doReturn(visibleActivities).when(mRootWindowContainer).getTopVisibleActivities(
                Display.INVALID_DISPLAY);

        final Set<String> result = mAppLockOverlayController
                .getPackagesWithVisibleAppLockOverlay(TEST_USER_ID_1);

        assertThat(result).isNotNull();
        assertThat(result).containsExactly(TEST_PACKAGE_1, TEST_PACKAGE_2);
        assertThat(result).doesNotContain(TEST_PACKAGE_3);
        assertThat(result).doesNotContain("some.other.package.1");
        assertThat(result).doesNotContain("some.other.package.2");
        verify(mRootWindowContainer).getTopVisibleActivities(Display.INVALID_DISPLAY);
    }

    @Test
    public void registerActivity_listenerSelfUnregistersOnActivityRemoved() {
        // GIVEN a registered activity
        final ActivityRecord activity = getTestTask().getTopMostActivity();
        spyOn(activity);
        mAppLockOverlayController.registerActivity(activity);

        // WHEN the activity is removed
        activity.removeIfPossible();

        // THEN the listener is unregistered from the activity
        verify(activity).unregisterWindowContainerListener(any(WindowContainerListener.class));
    }

    @Test
    public void registerActivity_alreadyRegistered_doesNothing() {
        // GIVEN an activity that is already registered
        final ActivityRecord activity = getTestTask().getTopMostActivity();
        spyOn(activity);
        mAppLockOverlayController.registerActivity(activity);
        clearInvocations(activity);

        // WHEN we try to register it again
        mAppLockOverlayController.registerActivity(activity);

        // THEN no new listener is registered
        verify(activity, never()).registerWindowContainerListener(any());
    }

    @Test
    public void onOverlayActivityBecomesVisible_notAnOrphan_doesNothing() {
        // GIVEN a registered overlay that is NOT an orphan (it has a valid target)
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord overlay = pair.mOverlay;
        overlay.setVisibleRequested(false);
        clearInvocations(overlay);

        // WHEN the overlay becomes visible
        overlay.setVisibleRequested(true);

        // THEN the overlay is NOT finished synchronously (to avoid re-entrancy)
        verify(overlay, never()).finishIfPossible(any(), anyBoolean());

        // AND it remains not finished even after the handler runs
        waitHandlerIdle(mAtm.mH);
        verify(overlay, never()).finishIfPossible(any(), anyBoolean());
    }

    @Test
    public void onOverlayActivityBecomesVisible_orphan_finishesOverlay() {
        // GIVEN a registered overlay whose target has been removed (is null)
        final Task task = getTestTask();
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        mAppLockOverlayController.registerActivity(overlay);
        // Simulate the target being removed by not adding it to the overlay -> target map
        overlay.setVisibleRequested(false);
        clearInvocations(overlay);

        // WHEN the overlay becomes visible
        overlay.setVisibleRequested(true);

        // THEN the overlay is NOT finished synchronously (to avoid re-entrancy)
        verify(overlay, never()).finishIfPossible(any(), anyBoolean());

        // BUT it is finished asynchronously once the handler processes the message
        waitHandlerIdle(mAtm.mH);
        verify(overlay).finishIfPossible(eq("orphaned-app-lock-overlay"), anyBoolean());
    }

    @Test
    public void onOverlayActivityBecomesVisible_targetNotLocked_finishesOverlay() {
        // GIVEN a registered overlay with a valid target, but the package is no longer locked
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord overlay = pair.mOverlay;
        overlay.setVisibleRequested(false);
        clearInvocations(overlay);

        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(pair.mTarget.packageName,
                pair.mTarget.mUserId);

        // WHEN the overlay becomes visible
        overlay.setVisibleRequested(true);

        // THEN the overlay is NOT finished synchronously (to avoid re-entrancy)
        verify(overlay, never()).finishIfPossible(any(), anyBoolean());

        // BUT it is finished asynchronously once the handler processes the message
        waitHandlerIdle(mAtm.mH);
        verify(overlay).finishIfPossible(eq("orphaned-app-lock-overlay"), anyBoolean());
    }

    @Test
    public void onOverlayActivityBecomesVisible_detachedBeforeRunnable_doesNothing() {
        // GIVEN a registered overlay that is an orphan
        final Task task = getTestTask();
        final ActivityRecord overlay = createOverlayActivity(task, TEST_PACKAGE_1,
                TEST_USER_ID_1);
        mAppLockOverlayController.registerActivity(overlay);
        overlay.setVisibleRequested(false);
        clearInvocations(overlay);

        // WHEN the overlay becomes visible (posts the runnable)
        overlay.setVisibleRequested(true);

        // AND the overlay is removed/detached BEFORE the handler runs
        overlay.removeIfPossible();
        clearInvocations(overlay);

        // AND we idle the handler
        waitHandlerIdle(mAtm.mH);

        // THEN the overlay is not finished because it was already detached
        verify(overlay, never()).finishIfPossible(any(), anyBoolean());
    }

    @Test
    public void onTargetActivityBecomesVisible_addsOverlay() {
        // GIVEN a registered locked activity that is not visible
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord targetActivity = mixedStateTask.mLockedActivity;
        targetActivity.setVisibleRequested(false);

        mAppLockOverlayController.registerActivity(targetActivity);
        doNothing().when(mAppLockOverlayController).addLockedByAppLockActivityOverlay(any());
        clearInvocations(mAppLockOverlayController);

        // WHEN the target activity becomes visible
        targetActivity.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN an overlay is added for it
        verify(mAppLockOverlayController).addLockedByAppLockActivityOverlay(eq(targetActivity));
    }

    @Test
    public void onTargetActivityBecomesVisible_permittedWhenLocked_doesNotAddOverlay() {
        doReturn(true).when(mWm).isKeyguardLocked();
        // GIVEN a registered locked activity that is not visible and permitted to show when locked
        final TestMixedStateTask mixedStateTask = createMixedStateTask(/* isVisible= */ false);
        final ActivityRecord targetActivity = mixedStateTask.mLockedActivity;
        targetActivity.setVisibleRequested(false);
        targetActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        mAppLockOverlayController.registerActivity(targetActivity);
        clearInvocations(mAppLockOverlayController);

        // WHEN the target activity becomes visible
        targetActivity.setVisibleRequested(true);
        waitHandlerIdle(mAtm.mH);

        // THEN an overlay is NOT added
        verify(mAppLockOverlayController, never()).addLockedByAppLockActivityOverlay(any());
    }

    @Test
    public void onActivityRemoved_finishesPartnerAndCleansUp() {
        // GIVEN a registered target activity and its overlay
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord targetActivity = pair.mTarget;
        final ActivityRecord overlay = pair.mOverlay;

        // WHEN the target activity is removed
        targetActivity.removeIfPossible();

        // THEN the overlay is finished
        verify(overlay).finishIfPossible(eq("cleaning-up-app-lock-pair"), anyBoolean());
        // AND both listeners are unregistered
        verify(targetActivity).unregisterWindowContainerListener(
                any(WindowContainerListener.class));
        verify(overlay).unregisterWindowContainerListener(any(WindowContainerListener.class));
    }

    @Test
    public void isActivityLockedByAppLock_activityFinishing_returnsFalse() {
        final ActivityRecord targetActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setVisible(false)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        targetActivity.finishing = true;

        assertThat(mAppLockOverlayController.isActivityLockedByAppLock(targetActivity)).isFalse();
    }

    @Test
    public void isActivityLockedByAppLock_packageNotLocked_returnsFalse() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setVisible(false)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();

        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(activity.packageName,
                activity.mUserId);

        assertThat(mAppLockOverlayController.isActivityLockedByAppLock(activity)).isFalse();
    }

    @Test
    public void isActivityLockedByAppLock_packageLocked_permittedWhenLocked_returnsFalse() {
        doReturn(true).when(mWm).isKeyguardLocked();
        final ActivityRecord targetActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setVisible(false)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        targetActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        assertThat(mAppLockOverlayController.isActivityLockedByAppLock(targetActivity)).isFalse();
    }

    @Test
    public void isActivityLockedByAppLock_packageLocked_returnsTrue() {
        final ActivityRecord targetActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setVisible(false)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();

        assertThat(mAppLockOverlayController.isActivityLockedByAppLock(targetActivity)).isTrue();
    }

    @Test
    public void isIntentActionPermittedToBypassAppLock_permittedActions_returnsTrue() {
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                MediaStore.ACTION_REVIEW_SECURE)).isTrue();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)).isTrue();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                MediaStore.ACTION_IMAGE_CAPTURE_SECURE)).isTrue();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                MediaStore.ACTION_MOTION_PHOTO_CAPTURE_SECURE)).isTrue();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                Intent.ACTION_CALL_EMERGENCY)).isTrue();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                Intent.ACTION_DIAL_EMERGENCY)).isTrue();
    }

    @Test
    public void isIntentActionPermittedToBypassAppLock_nonPermittedActions_returnsFalse() {
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                /* action= */ null)).isFalse();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                "")).isFalse();
        assertThat(AppLockOverlayController.isIntentActionPermittedToBypassAppLock(
                Intent.ACTION_MAIN)).isFalse();
    }

    @Test
    public void isActivityPermittedToBypassAppLock_permittedIntentWithMatchingFilter_returnsTrue() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isTrue();
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(
                /* activity= */ null)).isFalse();
    }

    @Test
    public void isActivityPermittedToBypassAppLock_keyguardNotLocked_returnsFalse() {
        // GIVEN a target activity with a permitted secure intent and matching filter,
        // but the device Keyguard is NOT locked (e.g. device is currently unlocked).
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        doReturn(false).when(mAtm.mKeyguardController).isKeyguardLocked(anyInt());

        // THEN bypass is denied because the device is not locked.
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isFalse();
    }

    @Test
    public void
            isActivityPermittedToBypassAppLock_permittedIntentWithoutMatchingFilter_returnsFalse() {
        // GIVEN an activity targeted with a secure action, but the activity does NOT declare
        // an intent filter for it (e.g. spoofing attempt targeting an arbitrary activity).
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        // Mock PackageManagerInternal to return empty list (no matching filter declared).
        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        doReturn(new ArrayList<>()).when(pmi).queryIntentActivities(any(), any(), anyLong(),
                anyInt(), anyInt());

        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isFalse();
    }

    @Test
    public void isActivityPermittedToBypassAppLock_nonPermittedIntent_returnsFalse() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(Intent.ACTION_MAIN);

        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isFalse();
    }

    @Test
    public void
            isActivityPermittedToBypassAppLock_differentActivityInPackageMatches_returnsFalse() {
        // GIVEN the package has a matching filter for a different activity (SecureReviewActivity),
        // but the intent explicitly targets MainActivity which does NOT declare the filter.
        final ActivityRecord mainActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        mainActivity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        // Mock PackageManagerInternal returning a different activity in the same package.
        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        final ResolveInfo secureReviewActivity = new ResolveInfo();
        secureReviewActivity.activityInfo = new ActivityInfo();
        secureReviewActivity.activityInfo.packageName = TEST_PACKAGE_1;
        secureReviewActivity.activityInfo.name = "com.test.SecureReviewActivity";
        final ArrayList<ResolveInfo> resolvedList = new ArrayList<>();
        resolvedList.add(secureReviewActivity);
        doReturn(resolvedList).when(pmi).queryIntentActivities(any(), any(), anyLong(), anyInt(),
                anyInt());

        // THEN bypass is denied because the targeted activity does not match the resolved handler.
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(mainActivity))
                .isFalse();
    }

    @Test
    public void isActivityPermittedToBypassAppLock_activityIsAliasWithFilter_returnsTrue() {
        // GIVEN the activity being launched is the activity-alias that declares the filter.
        final ComponentName aliasComponent = new ComponentName(TEST_PACKAGE_1,
                "com.test.SecureReviewAliasActivity");
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(aliasComponent)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);
        activity.info.targetActivity = TEST_COMPONENT_1.getClassName();

        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        final ResolveInfo aliasResolveInfo = new ResolveInfo();
        aliasResolveInfo.activityInfo = new ActivityInfo();
        aliasResolveInfo.activityInfo.packageName = TEST_PACKAGE_1;
        aliasResolveInfo.activityInfo.name = "com.test.SecureReviewAliasActivity";
        aliasResolveInfo.activityInfo.targetActivity = TEST_COMPONENT_1.getClassName();
        final ArrayList<ResolveInfo> resolvedList = new ArrayList<>();
        resolvedList.add(aliasResolveInfo);
        doReturn(resolvedList).when(pmi).queryIntentActivities(any(), any(), anyLong(), anyInt(),
                anyInt());

        // THEN bypass is permitted because the alias name itself matches the resolved handler.
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isTrue();
    }

    @Test
    public void
            isActivityPermittedToBypassAppLock_underlyingActivity_aliasHasFilter_returnsFalse() {
        // GIVEN the package has an alias with the secure filter, but the intent explicitly targets
        // the underlying activity directly (which does not declare the filter itself).
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1)
                .setTask(createLockedTask(/* isVisible= */ false))
                .build();
        activity.intent.setAction(MediaStore.ACTION_REVIEW_SECURE);

        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        final ResolveInfo aliasResolveInfo = new ResolveInfo();
        aliasResolveInfo.activityInfo = new ActivityInfo();
        aliasResolveInfo.activityInfo.packageName = TEST_PACKAGE_1;
        aliasResolveInfo.activityInfo.name = "com.test.SecureReviewAliasActivity";
        aliasResolveInfo.activityInfo.targetActivity = TEST_COMPONENT_1.getClassName();
        final ArrayList<ResolveInfo> resolvedList = new ArrayList<>();
        resolvedList.add(aliasResolveInfo);
        doReturn(resolvedList).when(pmi).queryIntentActivities(any(), any(), anyLong(), anyInt(),
                anyInt());

        // THEN bypass is denied because the explicit target activity is not the alias declaring
        // the filter.
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(activity))
                .isFalse();
    }

    @Test
    public void isActivityPermittedToBypassAppLock_nullOrIncompleteParameters_returnsFalse() {
        final Intent intent = new Intent(MediaStore.ACTION_REVIEW_SECURE);
        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.packageName = TEST_PACKAGE_1;
        aInfo.name = "com.test.TestActivity";

        // null Intent
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(
                /* intent= */ null, aInfo, /* resolvedType= */ null, /* userId= */ 0,
                /* displayId= */ 0)).isFalse();

        // null ActivityInfo
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(
                intent, /* aInfo= */ null, /* resolvedType= */ null, /* userId= */ 0,
                /* displayId= */ 0)).isFalse();

        // null ActivityInfo packageName
        final ActivityInfo noPackageInfo = new ActivityInfo();
        noPackageInfo.name = "com.test.TestActivity";
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(
                intent, noPackageInfo, /* resolvedType= */ null, /* userId= */ 0,
                /* displayId= */ 0)).isFalse();

        // null ActivityInfo name
        final ActivityInfo noNameInfo = new ActivityInfo();
        noNameInfo.packageName = TEST_PACKAGE_1;
        assertThat(mAppLockOverlayController.isActivityPermittedToBypassAppLock(
                intent, noNameInfo, /* resolvedType= */ null, /* userId= */ 0,
                /* displayId= */ 0)).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_targetPackageNot_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the target package is no longer locked
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(pair.mTarget.packageName,
                pair.mTarget.mUserId);

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_overlayForDifferentPackage_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the overlay's package is different
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        pair.mOverlay.intent.putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE_2);

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_tasksMismatch_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the overlay's task is different
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final Task otherTask = getTestTask();
        spyOn(pair.mTarget);
        doReturn(otherTask).when(pair.mTarget).getTask();

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_targetTaskNull_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the target activity's task is null
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        spyOn(pair.mTarget);
        doReturn(null).when(pair.mTarget).getTask();

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_mapReferenceMismatch_returnsFalse() {
        // GIVEN a valid overlay-target pair, but one of the map references is incorrect
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        final ActivityRecord otherActivity = new ActivityBuilder(mAtm).build();
        mAppLockOverlayController.mOverlayToTargetMap.put(pair.mOverlay,
                new WeakReference<>(otherActivity));

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_targetNotInMap_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the target is removed from the map
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        mAppLockOverlayController.mTargetToOverlayMap.remove(pair.mTarget);

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_overlayNotInMap_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the overlay is removed from the map
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        mAppLockOverlayController.mOverlayToTargetMap.remove(pair.mOverlay);

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_targetFinishing_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the target is finishing
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        pair.mTarget.finishing = true;

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    @Test
    public void isAppLockOverlayValidForTarget_overlayFinishing_returnsFalse() {
        // GIVEN a valid overlay-target pair, but the overlay is finishing
        final OverlayTargetPair pair = createValidOverlayTargetPair();
        pair.mOverlay.finishing = true;

        // WHEN checking if the overlay is valid for the target
        final boolean isValid = mAppLockOverlayController.isAppLockOverlayValidForTarget(
                pair.mOverlay, pair.mTarget);

        // THEN it is not considered valid
        assertThat(isValid).isFalse();
    }

    /** Helper to create a basic task for testing. */
    private Task getTestTask() {
        return new TaskBuilder(mSupervisor).setCreateActivity(true).build();
    }

    /** Helper to create a task associated with a locked package. */
    private Task createLockedTask(boolean isVisible) {
        final Task task = getTestTask();
        task.mUserId = TEST_USER_ID_1;
        task.realActivity = TEST_COMPONENT_1;
        if (!isVisible) {
            task.setVisibleRequested(false);
        }
        doReturn(true).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_1, TEST_USER_ID_1);
        clearInvocations(mAppLockOverlayController);
        return task;
    }

    /**
     * Helper to create a task whose owner package is not locked, but contains both a locked and an
     * unlocked activity.
     */
    private TestMixedStateTask createMixedStateTask(boolean isVisible) {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(false).build();
        task.realActivity = TEST_COMPONENT_2; // Main package is not locked
        task.mUserId = TEST_USER_ID_1;

        final ActivityRecord unlockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_2)
                .setTask(task)
                .build();
        final ActivityRecord lockedActivity = new ActivityBuilder(mAtm)
                .setComponent(TEST_COMPONENT_1) // This activity's package is locked
                .setTask(task)
                .build();

        doReturn(false).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_2, TEST_USER_ID_1);
        doReturn(true).when(mWm).isPackageLockedByAppLockLocked(TEST_PACKAGE_1, TEST_USER_ID_1);

        if (!isVisible) {
            task.setVisibleRequested(false);
        }
        clearInvocations(mAppLockOverlayController);

        return new TestMixedStateTask(task, lockedActivity, unlockedActivity);
    }

    /** Helper to create a mock overlay activity and add it to a task. */
    private ActivityRecord createOverlayActivity(Task task, String packageName, int userId) {
        final Intent intent = LockedAppActivity.createLockedAppActivityIntent(packageName, userId,
                /* target= */ null);
        final ActivityRecord overlay = new ActivityBuilder(mAtm)
                .setComponent(intent.getComponent())
                .setTask(task)
                .setIntentExtras(intent.getExtras())
                .build();
        spyOn(overlay);
        doReturn(true).when(overlay).isTaskOverlay();
        return overlay;
    }

    /**
     * Mocks a call to
     * {@link ActivityTaskManagerService#startActivityAsUser(IApplicationThread, String, String,
     * Intent, String, IBinder, String, int, int, ProfilerInfo, Bundle, int)} to add a new
     * {@link LockedAppActivity} to the specified task and position within the task.
     *
     * @return a one element array containing the overlay activity
     */
    private ActivityRecord[] mockStartActivityToAddTask(Task task, String packageName, int userId) {
        // Capture the overlay to verify its interactions
        final ActivityRecord[] overlayHolder = new ActivityRecord[1];
        doAnswer(invocation -> {
            Intent intent = invocation.getArgument(3);
            String identifier = intent.getIdentifier();
            // Create overlay and ensure it has the correct identifier and component
            synchronized (mAtm.mGlobalLock) {
                final ActivityRecord overlay = createOverlayActivity(task, packageName, userId);
                overlay.intent.setIdentifier(identifier);
                spyOn(overlay);
                overlayHolder[0] = overlay;
            }
            return ActivityManager.START_SUCCESS;
        }).when(mAtm).startActivityAsUser(any(), any(), any(), any(),
                any(), any(), any(), anyInt(), anyInt(), any(), any(), anyInt());
        return overlayHolder;
    }

    /** Helper to create a valid overlay and target activity pair. */
    private OverlayTargetPair createValidOverlayTargetPair() {
        final Task task = getTestTask();
        final ActivityRecord targetActivity = task.getTopMostActivity();
        // Add a dummy activity to keep the task alive when the target is removed.
        new ActivityBuilder(mAtm).setTask(task).build();
        final ActivityRecord overlay = createOverlayActivity(task, targetActivity.packageName,
                targetActivity.mUserId);
        task.positionChildAt(task.mChildren.indexOf(targetActivity) + 1, overlay, false);

        // Manually add to maps and register listeners for isAppLockOverlayValidForTargetLocked
        // tests, since addLockedByAppLockActivityOverlayLocked is not called here.
        mAppLockOverlayController.mOverlayToTargetMap.put(overlay,
                new WeakReference<>(targetActivity));
        mAppLockOverlayController.mTargetToOverlayMap.put(targetActivity,
                new WeakReference<>(overlay));
        mAppLockOverlayController.registerActivity(overlay);
        mAppLockOverlayController.registerActivity(targetActivity);

        doReturn(true).when(mWm).isPackageLockedByAppLockLocked(targetActivity.packageName,
                targetActivity.mUserId);
        clearInvocations(mAppLockOverlayController);
        return new OverlayTargetPair(overlay, targetActivity, task);
    }

    /** Mock queryIntentActivities to return matching activities in the test environment. */
    private List<ResolveInfo> mockQueryIntentActivities(
            org.mockito.invocation.InvocationOnMock invocation) {
        final Intent intent = invocation.getArgument(0);
        final List<ResolveInfo> list = new ArrayList<>();
        if (intent != null && intent.getPackage() != null && intent.getAction() != null) {
            mRootWindowContainer.forAllActivities(r -> {
                if (intent.getPackage().equals(r.packageName) && r.info != null
                        && r.intent != null && intent.getAction().equals(r.intent.getAction())) {
                    final ResolveInfo ri = new ResolveInfo();
                    ri.activityInfo = new ActivityInfo(r.info);
                    list.add(ri);
                }
            });
        }
        return list;
    }

    /** Data class to hold the result of creating an overlay-target pair. */
    private static class OverlayTargetPair {
        final ActivityRecord mOverlay;
        final ActivityRecord mTarget;
        final Task mTask;

        OverlayTargetPair(ActivityRecord overlay, ActivityRecord target, Task task) {
            this.mOverlay = overlay;
            this.mTarget = target;
            this.mTask = task;
        }
    }

    /** Data class to hold the result of creating a mixed-lock-state task. */
    private static class TestMixedStateTask {
        final Task mTask;
        final ActivityRecord mLockedActivity;
        final ActivityRecord mUnlockedActivity;

        TestMixedStateTask(Task task, ActivityRecord lockedActivity,
                ActivityRecord unlockedActivity) {
            this.mTask = task;
            this.mLockedActivity = lockedActivity;
            this.mUnlockedActivity = unlockedActivity;
        }
    }
}
