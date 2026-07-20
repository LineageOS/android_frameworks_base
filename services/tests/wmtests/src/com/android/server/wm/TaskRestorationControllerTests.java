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

package com.android.server.wm;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.window.DisplayAreaOrganizer.FEATURE_VENDOR_FIRST;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.wm.WindowContainer.POSITION_TOP;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.refEq;

import android.app.ActivityManagerInternal;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.UserProperties;
import android.content.res.Resources;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.util.IntArray;
import android.util.Pair;
import android.util.SparseArray;

import androidx.test.filters.MediumTest;

import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;
import com.android.window.flags.Flags;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link TaskRestorationController}.
 * Build/Install/Run:
 *  atest WmTests:TaskRestorationControllerTests
 */
@MediumTest
@RunWith(WindowTestRunner.class)
public class TaskRestorationControllerTests extends WindowTestsBase {

    private TaskRestorationController mController;

    @Before
    public void setUp() throws Exception {
        doNothing().when(mAtm).sleepIfNeededLocked();
        doNothing().when(mAtm).wakeIfNeededLocked();
        mController = mRootWindowContainer.mTaskRestorationController;
        mController.mUserVisibleRootTasks.clear();
        mController.mUserVisibleRootTasksPerDisplay.clear();
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testTaskIdentityResolution_reSyncsTracking() {
        // 1. Setup a background user session, a pollution target (User 20), and a neutral
        // current user
        final int backgroundUserId = 10;
        final int initialUserId = 20;
        mRootWindowContainer.mCurrentUser = 99; // Neutral current user

        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        final ActivityManagerInternal ami =
                LocalServices.getService(ActivityManagerInternal.class);

        // Both users are their own parents to ensure deterministic indexing
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);
        doReturn(initialUserId).when(umi).getProfileParentId(initialUserId);

        // Background user is visible on secondary display and is NOT a current profile
        doReturn(false).when(umi).isVisibleBackgroundFullUser(backgroundUserId);
        doReturn(false).when(ami).isCurrentProfile(backgroundUserId);

        // Initial user (20) is visible and NOT a current profile
        doReturn(false).when(umi).isVisibleBackgroundFullUser(initialUserId);
        doReturn(false).when(ami).isCurrentProfile(initialUserId);

        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        doReturn(true).when(umi).isUserVisible(
                backgroundUserId, secondaryDisplay.mDisplayId);
        doReturn(true).when(umi).isUserVisible(
                initialUserId, secondaryDisplay.mDisplayId);

        // 2. Create a task initially attributed to User 20 on the secondary display.
        // We use createRootTask directly on the secondary display's TDA to ensure consistency.
        final Task task = secondaryDisplay.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        spyOn(task);
        task.mUserId = initialUserId;
        doReturn(true).when(task).isVisible();
        doReturn(true).when(task).hasActivity();

        // 3. Verify it was automatically tracked for User 20
        // (simulating initial hierarchy attachment)
        secondaryDisplay.getDefaultTaskDisplayArea().onChildPositionChanged(task);
        assertNotNull(mController.mUserVisibleRootTasksPerDisplay.get(initialUserId));

        // 4. Resolve identity to background user by adding a background user activity.
        // This triggers the re-sync logic in Task.setIntent() which captures the transition
        // from User 20 to User 10.
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setUid(backgroundUserId * UserHandle.PER_USER_RANGE)
                .build();
        task.setIntent(activity);
        mController.updateUserRootTask(backgroundUserId, task);

        // 5. Verify correction: removed from User 20, added to Background User
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(initialUserId));
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(userTasks);
        assertNotNull(userTasks.get(secondaryDisplay.mDisplayId));
        assertEquals(task.mTaskId, userTasks.get(secondaryDisplay.mDisplayId).get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testBackgroundUser_reactiveTracking_includesHomeAndRecents() {
        // 1. Setup a background user and a secondary display
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        doReturn(true).when(umi).isUserVisible(backgroundUserId, secondaryDisplay.mDisplayId);

        // 2. Create an app task and a home task for background user on secondary display
        final Task appTask = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setUserId(backgroundUserId).build();
        final Task homeTask = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setActivityType(ACTIVITY_TYPE_HOME).setUserId(backgroundUserId).build();
        spyOn(appTask);
        spyOn(homeTask);
        doReturn(false).when(appTask).showToCurrentUser();
        doReturn(false).when(homeTask).showToCurrentUser();

        // 3. Clear the tracking state and ensure homeTask has correct type in full configuration
        mController.mUserVisibleRootTasksPerDisplay.remove(backgroundUserId);
        homeTask.setActivityType(ACTIVITY_TYPE_HOME);
        spyOn(homeTask);
        doReturn(false).when(homeTask).isVisible();
        doReturn(true).when(homeTask).hasActivity();

        // 4. Manually track the app task initially
        mController.addBgUserVisibleRootTask(backgroundUserId, secondaryDisplay.mDisplayId,
                appTask.mTaskId);

        // 5. Simulate move home task to front (triggering onChildPositionChanged)
        secondaryDisplay.getDefaultTaskDisplayArea().onChildPositionChanged(homeTask);

        // 6. Verify the tracked task for the background user has been updated to include home.
        // We ensure the restoration collection is ordered (top task at the end).
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(userTasks);
        final IntArray tasks = userTasks.get(secondaryDisplay.mDisplayId);
        assertEquals(2, tasks.size());
        assertEquals(homeTask.mTaskId, tasks.get(1));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testBackgroundUser_reactiveTracking_ignoresAlwaysOnTopTasks() {
        // 1. Setup a background user and a secondary display
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        doReturn(true).when(umi).isUserVisible(backgroundUserId, secondaryDisplay.mDisplayId);

        // 2. Create a standard task and an always-on-top task for background user
        final Task alwaysOnTopTask = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setUserId(backgroundUserId).build();
        final Task standardTask = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setUserId(backgroundUserId).build();

        spyOn(alwaysOnTopTask);
        spyOn(standardTask);
        doReturn(true).when(alwaysOnTopTask).isAlwaysOnTop();
        doReturn(false).when(alwaysOnTopTask).showToCurrentUser();
        doReturn(true).when(alwaysOnTopTask).hasActivity();

        doReturn(false).when(standardTask).isAlwaysOnTop();
        doReturn(false).when(standardTask).showToCurrentUser();
        doReturn(true).when(standardTask).hasActivity();

        // Ensure alwaysOnTopTask is on top of standardTask in z-order
        alwaysOnTopTask.getParent().positionChildAt(WindowContainer.POSITION_TOP,
                alwaysOnTopTask, false /* includingParents */);
        standardTask.getParent().positionChildAt(WindowContainer.POSITION_BOTTOM,
                standardTask, false /* includingParents */);

        // Clear initial tracking
        mController.mUserVisibleRootTasksPerDisplay.remove(backgroundUserId);

        // 3. Trigger tracking check
        secondaryDisplay.getDefaultTaskDisplayArea().onChildPositionChanged(alwaysOnTopTask);

        // 4. Verify that standardTask was tracked because alwaysOnTopTask was ignored
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(userTasks);
        final IntArray tasks = userTasks.get(secondaryDisplay.mDisplayId);
        assertNotNull(tasks);
        assertEquals(1, tasks.size());
        assertEquals(standardTask.mTaskId, tasks.get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testBackgroundUser_taskRemoved_removesFromRestoration() {
        // 1. Setup a background user and secondary display
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();

        // 2. Create a standard app task and manually add it to tracking
        // (simulating initial switch save)
        final Task standardTask = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setActivityType(ACTIVITY_TYPE_STANDARD).setUserId(backgroundUserId).build();
        mController.addBgUserVisibleRootTask(backgroundUserId, secondaryDisplay.mDisplayId,
                standardTask.mTaskId);

        // 3. Remove the task container (simulating system destruction/detach)
        standardTask.removeImmediately();

        // 4. Verify it is REMOVED from the collection (cleaned up when destroyed)
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNull(userTasks);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testReparentRootTaskToOtherDisplayArea_updatesVisibilityTracking() {
        // 1. Create a background user and a task on default display
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        // Stub to prevent the background user from being treated as a profile of the current user,
        // as the default mock return value 0 matches mCurrentUser.
        final UserManagerInternal umi =
                LocalServices.getService(com.android.server.pm.UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        task.mUserId = backgroundUserId;
        spyOn(task);
        doReturn(false).when(task).isVisible();
        doReturn(true).when(task).hasActivity();

        // 2. Manually add to tracked visible tasks for background user
        mController.addBgUserVisibleRootTask(backgroundUserId, mDisplayContent.mDisplayId,
                task.mTaskId);

        // 3. Create a secondary display
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000).build();

        // 4. Reparent the root task to secondary display's TDA
        task.reparent(secondaryDisplay.getDefaultTaskDisplayArea(), true /* onTop */);

        // 5. Verify it's moved in the tracking collection
        final SparseArray<IntArray> updatedUserTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(updatedUserTasks);
        // Removed from old display
        assertNull(updatedUserTasks.get(mDisplayContent.mDisplayId));
        // Added to new display
        final IntArray secondaryTasks = updatedUserTasks.get(secondaryDisplay.mDisplayId);
        assertNotNull(secondaryTasks);
        assertEquals(1, secondaryTasks.size());
        assertEquals(task.getRootTaskId(), secondaryTasks.get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testReparentRootTaskToOtherTask_removesFromVisibilityTracking() {
        // 1. Create a background user and a root task
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        // Stub to prevent the background user from being treated as a profile of the current user,
        // as the default mock return value 0 matches mCurrentUser.
        final UserManagerInternal umi =
                LocalServices.getService(com.android.server.pm.UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        task.mUserId = backgroundUserId;
        doReturn(true).when(task).isVisible();

        // 2. Add to tracking
        mController.addBgUserVisibleRootTask(backgroundUserId, mDisplayContent.mDisplayId,
                task.mTaskId);

        // 3. Create another root task (parent)
        final Task parentTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        parentTask.mUserId = backgroundUserId;

        // 4. Reparent first task into second task (becomes leaf)
        task.reparent(parentTask, POSITION_TOP, false /* moveParents */, "test");

        // 5. Verify removed from tracking because it's no longer a root task
        final SparseArray<IntArray> updatedUserTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        if (updatedUserTasks != null) {
            final IntArray displayTasks = updatedUserTasks.get(mDisplayContent.mDisplayId);
            if (displayTasks != null) {
                assertEquals(-1, displayTasks.indexOf(task.mTaskId));
            }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testReparentLeafTaskToDisplayArea_addsToVisibilityTracking() {
        // 1. Create a unique background user and a root task with a leaf task
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 101;
        final UserManagerInternal umi =
                LocalServices.getService(com.android.server.pm.UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);

        final Task rootTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(backgroundUserId).build();
        final Task leafTask = new TaskBuilder(mSupervisor).setParentTask(rootTask)
                .setUserId(backgroundUserId).setCreateActivity(true).build();
        spyOn(rootTask);
        spyOn(leafTask);
        doReturn(false).when(rootTask).isVisible();
        doReturn(true).when(rootTask).hasActivity();
        doReturn(false).when(leafTask).isVisible();
        doReturn(true).when(leafTask).hasActivity();

        // 2. Initial tracking: manually trigger for rootTask to set up initial state
        mDisplayContent.getDefaultTaskDisplayArea().onChildPositionChanged(rootTask);

        final SparseArray<IntArray> initialUserTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(initialUserTasks);
        final IntArray initialDisplayTasks = initialUserTasks.get(mDisplayContent.mDisplayId);
        assertNotNull(initialDisplayTasks);
        // rootTask should be the top-most task
        assertEquals(rootTask.mTaskId, initialDisplayTasks.get(initialDisplayTasks.size() - 1));

        // 3. Reparent leaf task to TDA (becomes root task)
        leafTask.reparent(mDisplayContent.getDefaultTaskDisplayArea(), true /* onTop */);

        // 4. Trigger tracking manually (simulating the system event)
        mDisplayContent.getDefaultTaskDisplayArea().onChildPositionChanged(leafTask);

        // 5. Verify added to tracking and at the top (last item in list)
        final IntArray displayTasks = mController.mUserVisibleRootTasksPerDisplay
                .get(backgroundUserId).get(mDisplayContent.mDisplayId);
        assertNotNull(displayTasks);
        assertEquals(leafTask.getRootTaskId(), displayTasks.get(displayTasks.size() - 1));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testTaskCreation_taskInvisibleToCurrentUser_trackedAutomatically() {
        final int backgroundUserId = mRootWindowContainer.mCurrentUser + 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);
        doReturn(false).when(umi).isUserVisible(backgroundUserId);

        // 1. Create a task for a background user. Initially it might not be tracked if not visible.
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(backgroundUserId).setCreateActivity(true).build();

        // 2. Mock it as hidden and trigger tracking
        spyOn(task);
        doReturn(false).when(task).isVisible();
        doReturn(true).when(task).hasActivity();
        mDisplayContent.getDefaultTaskDisplayArea().onChildPositionChanged(task);

        // 3. Verify it's automatically tracked
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(userTasks);
        final IntArray tasks = userTasks.get(mDisplayContent.mDisplayId);
        assertNotNull(tasks);
        assertEquals(task.getRootTaskId(), tasks.get(tasks.size() - 1));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testReparentRootTask_withinSameDisplay_updatesOrder() {
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        final int backgroundUserId = 500;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);
        // Ensure the user is NOT treated as a visible background full user (Passenger)
        doReturn(false).when(umi).isUserVisible(backgroundUserId);

        // 1. Create two tasks in the default TDA
        final Task task1 = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setUserId(backgroundUserId).build();
        final Task task2 = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setUserId(backgroundUserId).build();
        doReturn(false).when(task1).isVisible();
        doReturn(true).when(task1).hasActivity();
        doReturn(false).when(task2).isVisible();
        doReturn(true).when(task2).hasActivity();
        // Manually add to tracking as they were created before visibility was mocked
        mController.addBgUserVisibleRootTask(backgroundUserId, secondaryDisplay.mDisplayId,
                task1.mTaskId);
        mController.addBgUserVisibleRootTask(backgroundUserId, secondaryDisplay.mDisplayId,
                task2.mTaskId);

        // 2. Initial tracking: task2 should be above task1
        final IntArray initialDisplayTasks =
                mController.mUserVisibleRootTasksPerDisplay
                        .get(backgroundUserId).get(secondaryDisplay.mDisplayId);
        assertNotNull(initialDisplayTasks);
        assertEquals(task2.mTaskId, initialDisplayTasks.get(initialDisplayTasks.size() - 1));

        // 3. Create another TDA on the same display
        final TaskDisplayArea secondaryTda = createTaskDisplayArea(secondaryDisplay, mWm,
                "secondaryTda", FEATURE_VENDOR_FIRST);

        // 4. Move task1 to the new TDA. Since it's the only task there, it's the top root task.
        task1.reparent(secondaryTda, true /* onTop */);

        // 5. Verify task1 is tracked and at the top of the list
        final IntArray displayTasks = mController.mUserVisibleRootTasksPerDisplay
                .get(backgroundUserId).get(secondaryDisplay.mDisplayId);
        assertNotNull(displayTasks);
        assertEquals(task1.getRootTaskId(), displayTasks.get(displayTasks.size() - 1));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testReparentRootTask_childProfile_updatesParentTracking() {
        // 1. Create a parent user and a child profile
        final int parentUserId = mRootWindowContainer.mCurrentUser + 10;
        final int childUserId = parentUserId + 1;
        final UserManagerInternal umi =
                LocalServices.getService(com.android.server.pm.UserManagerInternal.class);
        // Stub to make childUserId a profile of parentUserId
        doReturn(parentUserId).when(umi).getProfileParentId(childUserId);
        doReturn(parentUserId).when(umi).getProfileParentId(parentUserId);

        // 2. Create a task for the child profile
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        task.mUserId = childUserId;
        spyOn(task);
        doReturn(false).when(task).isVisible();
        doReturn(true).when(task).hasActivity();

        // 3. Manually add to tracked visible tasks (should be saved under parentId)
        mController.addBgUserVisibleRootTask(childUserId, mDisplayContent.mDisplayId,
                task.mTaskId);

        // 4. Verify it's saved under parentUserId
        assertNotNull(mController.mUserVisibleRootTasksPerDisplay.get(parentUserId));
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(childUserId));

        // 5. Create a secondary display and reparent
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000).build();
        task.reparent(secondaryDisplay.getDefaultTaskDisplayArea(), true /* onTop */);

        // 6. Verify tracking moved to secondary display under parentUserId
        final SparseArray<IntArray> updatedUserTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(parentUserId);
        assertNotNull(updatedUserTasks);
        assertNull(updatedUserTasks.get(mDisplayContent.mDisplayId));
        final IntArray secondaryTasks = updatedUserTasks.get(secondaryDisplay.mDisplayId);
        assertNotNull(secondaryTasks);
        assertEquals(task.getRootTaskId(), secondaryTasks.get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testTaskCreation_childProfile_updatesParentTracking() {
        // 1. Create a parent user and a child profile
        final int parentUserId = mRootWindowContainer.mCurrentUser + 10;
        final int childUserId = parentUserId + 1;
        final UserManagerInternal umi =
                LocalServices.getService(com.android.server.pm.UserManagerInternal.class);
        doReturn(parentUserId).when(umi).getProfileParentId(childUserId);
        doReturn(parentUserId).when(umi).getProfileParentId(parentUserId);

        // 2. Create a task for the child profile. This triggers reactive tracking.
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(childUserId).build();
        doReturn(true).when(task).isVisible();
        // Manually trigger tracking since it was created before visibility was mocked
        mController.addBgUserVisibleRootTask(childUserId, mDisplayContent.mDisplayId,
                task.mTaskId);

        // 3. Verify it's saved under parentUserId
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(parentUserId);
        assertNotNull(userTasks);
        final IntArray tasks = userTasks.get(mDisplayContent.mDisplayId);
        assertNotNull(tasks);
        assertEquals(task.getRootTaskId(), tasks.get(0));
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(childUserId));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testTaskCreation_childProfile_backgroundUser_trackedUnderParent() {
        final int currentUserId = 0;
        final int backgroundUserId = 11;
        final int bgChildUserId = 12;
        final int currentChildUserId = 10;

        mRootWindowContainer.mCurrentUser = currentUserId;

        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        // Stub profile parent mappings
        doReturn(backgroundUserId).when(umi).getProfileParentId(backgroundUserId);
        doReturn(backgroundUserId).when(umi).getProfileParentId(bgChildUserId);
        doReturn(currentUserId).when(umi).getProfileParentId(currentUserId);
        doReturn(currentUserId).when(umi).getProfileParentId(currentChildUserId);

        // Mock visible background full user (both false so backgroundUserId is tracked)
        doReturn(false).when(umi).isVisibleBackgroundFullUser(backgroundUserId);
        doReturn(false).when(umi).isVisibleBackgroundFullUser(currentUserId);

        // --- CASE A: Background User Child Profile Launch ---
        final Task bgChildTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(bgChildUserId).setCreateActivity(true).build();
        spyOn(bgChildTask);
        doReturn(false).when(bgChildTask).isVisible();
        doReturn(true).when(bgChildTask).hasActivity();
        doReturn(false).when(bgChildTask).showToCurrentUser();

        mController.updateUserRootTask(bgChildUserId, bgChildTask);

        // Verify it is tracked under parent backgroundUserId (11), not bgChildUserId (12)
        final SparseArray<IntArray> bgStoredTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(backgroundUserId);
        assertNotNull(bgStoredTasks);
        final IntArray bgTasks = bgStoredTasks.get(mDisplayContent.mDisplayId);
        assertNotNull(bgTasks);
        assertEquals(bgChildTask.mTaskId, bgTasks.get(bgTasks.size() - 1));

        // --- CASE B: Current User Child Profile Launch ---
        final Task currentChildTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(currentChildUserId).setCreateActivity(true).build();
        spyOn(currentChildTask);
        doReturn(false).when(currentChildTask).isVisible();
        doReturn(true).when(currentChildTask).hasActivity();
        doReturn(true).when(currentChildTask).showToCurrentUser();

        mController.updateUserRootTask(currentChildUserId, currentChildTask);

        // Verify it is NOT tracked because parent is currentUserId (0)
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(currentUserId));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testTaskCreation_visibleBackgroundFullUser_notTracked() {
        final int visibleBgUserId = 100;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(visibleBgUserId).when(umi).getProfileParentId(visibleBgUserId);
        doReturn(true).when(umi).isVisibleBackgroundFullUser(visibleBgUserId);

        // Stub display assignment
        doReturn(visibleBgUserId).when(umi).getUserAssignedToDisplay(mDisplayContent.mDisplayId);

        // 1. Create a task for a visible background full user
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent)
                .setUserId(visibleBgUserId).build();
        spyOn(task);
        doReturn(true).when(task).isVisible();
        doReturn(true).when(task).hasActivity();
        doReturn(true).when(task).showToCurrentUser();
        task.moveToFront("test");

        // 2. Verify it is NOT automatically tracked reactively because it belongs
        // to an active visual session (showToCurrentUser = true).
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(visibleBgUserId));
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_missingHomeRootTask() {
        final Task fullscreenTask = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        doReturn(fullscreenTask).when(mRootWindowContainer).getTopDisplayFocusedRootTask();

        final TaskDisplayArea taskDisplayArea = mRootWindowContainer.getDefaultTaskDisplayArea();
        Task rootHomeTask = taskDisplayArea.getRootHomeTask();
        if (rootHomeTask != null) {
            rootHomeTask.removeImmediately();
        }
        assertNull(taskDisplayArea.getRootHomeTask());

        int currentUser = mRootWindowContainer.mCurrentUser;
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(otherUser, DEFAULT_DISPLAY);

        mRootWindowContainer.switchUser(otherUser, null);

        assertNotNull(taskDisplayArea.getRootHomeTask());
        assertEquals(taskDisplayArea.getTopRootTask(), taskDisplayArea.getRootHomeTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_missingHomeRootTask_restoresHomeOnSupportedDisplays() {
        setBooted(mAtm);
        mockResolveHomeActivity(true /* primaryHome */, false /* forceSystemProvided */);
        mockResolveSecondaryHomeActivity();
        final Task fullscreenTask = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        doReturn(fullscreenTask).when(mRootWindowContainer).getTopDisplayFocusedRootTask();

        final TaskDisplayArea taskDisplayArea = mRootWindowContainer.getDefaultTaskDisplayArea();
        Task rootHomeTask = taskDisplayArea.getRootHomeTask();
        if (rootHomeTask != null) {
            rootHomeTask.removeImmediately();
        }
        assertNull(taskDisplayArea.getRootHomeTask());

        int currentUser = mRootWindowContainer.mCurrentUser;
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(otherUser, DEFAULT_DISPLAY);

        mRootWindowContainer.switchUser(otherUser, null);

        assertNotNull(taskDisplayArea.getRootHomeTask());
        assertEquals(taskDisplayArea.getTopRootTask(), taskDisplayArea.getRootHomeTask());
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_withVisibleRootTasks_storesAllVisibleRootTasksForCurrentUser() {
        // Set up root tasks
        final Task rootTask1 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        final Task rootTask2 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FREEFORM, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        final Task rootTask3 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FREEFORM, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        doReturn(rootTask3).when(mRootWindowContainer).getTopDisplayFocusedRootTask();

        // Set up child tasks inside root tasks and set some of them visible
        final Task task1 = new TaskBuilder(mSupervisor).setOnTop(true).setParentTask(
                rootTask1).build();
        final Task task2 = new TaskBuilder(mSupervisor).setOnTop(true).setParentTask(
                rootTask2).build();
        final Task task3 = new TaskBuilder(mSupervisor).setOnTop(true).setParentTask(
                rootTask3).build();
        rootTask1.mUserId = mRootWindowContainer.mCurrentUser;
        rootTask2.mUserId = mRootWindowContainer.mCurrentUser;
        rootTask3.mUserId = mRootWindowContainer.mCurrentUser;
        doReturn(false).when(task1).isVisible();
        doReturn(true).when(task2).isVisible();
        doReturn(true).when(task3).isVisible();

        // Switch to a different user
        int currentUser = mRootWindowContainer.mCurrentUser;
        int otherUser = currentUser + 1;
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify that the previous user persists it's previous visible root tasks
        assertArrayEquals(
                new int[]{rootTask2.mTaskId, rootTask3.mTaskId},
                mController.mUserVisibleRootTasks.get(currentUser).toArray()
        );
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_withVisibleRootTasks_onlyStoresTasksOnHomeDisplay() {
        // Set up root task on default display (home display)
        final Task rootTask1 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        spyOn(rootTask1);
        doReturn(true).when(rootTask1).isVisible();
        rootTask1.mUserId = mRootWindowContainer.mCurrentUser;

        // Set up root task on secondary display
        final TestDisplayContent secondDisplay =
                addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final Task rootTask2 = secondDisplay.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        spyOn(rootTask2);
        doReturn(true).when(rootTask2).isVisible();
        rootTask2.mUserId = mRootWindowContainer.mCurrentUser;

        // Switch to a different user
        int currentUser = mRootWindowContainer.mCurrentUser;
        int otherUser = currentUser + 1;
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify only the root task on home display is preserved
        assertArrayEquals(
                new int[]{rootTask1.mTaskId},
                mController.mUserVisibleRootTasks.get(currentUser).toArray()
        );
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testUpdateUserRootTask_onlyUpdatesForHomeDisplay() {
        final int otherUserId = 10;
        // Task on home display
        final Task rootTask1 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);

        // Task on secondary display
        final TestDisplayContent secondDisplay =
                addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final Task rootTask2 = secondDisplay.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);

        // Case 1: Task on home display should be updated
        mRootWindowContainer.updateUserRootTask(otherUserId, rootTask1);
        assertEquals(rootTask1.mTaskId,
                mController.mUserVisibleRootTasks.get(otherUserId).get(0));

        // Clear for next case
        mController.mUserVisibleRootTasks.clear();

        // Case 2: Task NOT on home display should NOT be updated
        mRootWindowContainer.updateUserRootTask(otherUserId, rootTask2);
        assertNull(mController.mUserVisibleRootTasks.get(otherUserId));
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_alwaysVisibleUserOnHomeDisplay_stored() {
        // Set up an always-visible user and a task on home display
        final int alwaysVisibleUserId = 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        final UserProperties props = new UserProperties.Builder().setAlwaysVisible(true).build();
        doReturn(props).when(umi).getUserProperties(alwaysVisibleUserId);

        final Task rootTask = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        rootTask.mUserId = alwaysVisibleUserId;
        doReturn(rootTask).when(mRootWindowContainer).getTopDisplayFocusedRootTask();

        // Switch user
        mRootWindowContainer.switchUser(alwaysVisibleUserId + 1, null);

        // Verify task is stored (persisted because it's always-visible and on home display)
        final IntArray storedTasks = mController.mUserVisibleRootTasks.get(
                mRootWindowContainer.mCurrentUser);
        assertNotNull(storedTasks);
        assertEquals(rootTask.mTaskId, storedTasks.get(0));
    }

    @Test
    public void testSwitchUser_alwaysVisibleUserOnSecondaryDisplay_notStored() {
        // Set up an always-visible user and a task on secondary display
        final int alwaysVisibleUserId = 10;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        final UserProperties props = new UserProperties.Builder().setAlwaysVisible(true).build();
        doReturn(props).when(umi).getUserProperties(alwaysVisibleUserId);

        final TestDisplayContent secondDisplay =
                addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final Task rootTask = secondDisplay.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        rootTask.mUserId = alwaysVisibleUserId;
        doReturn(rootTask).when(mRootWindowContainer).getTopDisplayFocusedRootTask();

        // Switch user
        mRootWindowContainer.switchUser(alwaysVisibleUserId + 1, null);

        // Verify task is NOT stored because it's on a secondary display
        final IntArray storedTasks = mController.mUserVisibleRootTasks.get(
                mRootWindowContainer.mCurrentUser);
        assertNull(storedTasks);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_withVisibleRootTasks_storesAllVisibleRootTasksPerDisplay() {
        final int testUserId = 200;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(testUserId).when(umi).getProfileParentId(testUserId);

        // Set up root tasks on different displays
        final Task rootTask1 = mRootWindowContainer.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000).build();
        final Task rootTask2 = secondaryDisplay.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);

        // Mock visibility for both user and tasks
        doReturn(true).when(umi).isUserVisible(testUserId, mDisplayContent.mDisplayId);
        doReturn(true).when(umi).isUserVisible(testUserId, secondaryDisplay.mDisplayId);

        spyOn(rootTask1);
        spyOn(rootTask2);
        rootTask1.mUserId = testUserId;
        rootTask2.mUserId = testUserId;
        doReturn(true).when(rootTask1).isVisible();
        doReturn(true).when(rootTask1).showToCurrentUser();
        doReturn(true).when(rootTask2).isVisible();
        doReturn(true).when(rootTask2).showToCurrentUser();

        // Switch to the test user first so we can switch AWAY from it to trigger preservation
        mRootWindowContainer.mCurrentUser = testUserId;
        int otherUser = testUserId + 1;
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify that the previous user persists its previous visible root tasks per display
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(testUserId);
        assertNotNull(userTasks);

        final IntArray tasks1 = userTasks.get(rootTask1.getDisplayId());
        assertNotNull(tasks1);
        assertEquals(rootTask1.mTaskId, tasks1.get(tasks1.size() - 1));
        final IntArray tasks2 = userTasks.get(rootTask2.getDisplayId());
        assertNotNull(tasks2);
        assertEquals(rootTask2.mTaskId, tasks2.get(tasks2.size() - 1));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_noVisibleRootTasks_launchesHomeOnlyOnSupportedDisplays() {
        setBooted(mAtm);
        mockResolveHomeActivity(true /* primaryHome */, false /* forceSystemProvided */);
        mockResolveSecondaryHomeActivity();
        // Create a secondary display that supports home
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true)
                        .build();
        final TaskDisplayArea secondaryTda = secondaryDisplay.getDefaultTaskDisplayArea();
        final TaskDisplayArea defaultTda = mRootWindowContainer.getDefaultTaskDisplayArea();
        final Task defaultHomeTask = defaultTda.getOrCreateRootHomeTask();

        // Switch user (who has no saved task state yet)
        int otherUser = mRootWindowContainer.mCurrentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());

        mRootWindowContainer.switchUser(otherUser, null);

        // Verify home is launched on default display
        assertEquals(defaultHomeTask, defaultTda.getFocusedRootTask());

        // Verify home IS launched on secondary display because it supports it,
        // even though there was no saved state for this user on this display.
        final Task secondaryHomeTask = secondaryTda.getOrCreateRootHomeTask();
        assertNotNull(secondaryHomeTask);
        assertEquals(secondaryHomeTask, secondaryTda.getFocusedRootTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_secondaryDisplayCannotHostTasks_noHomeLaunched() {
        // Create a secondary display that cannot host tasks (e.g. some virtual displays).
        // This verifies that even if restoration is attempted, we respect the TDA's
        // task hosting capabilities.
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setCanHostTasks(false)
                        .setSystemDecorations(true)
                        .build();
        final TaskDisplayArea secondaryTda = secondaryDisplay.getDefaultTaskDisplayArea();

        // Switch user
        int otherUser = mRootWindowContainer.mCurrentUser + 1;
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify no home is launched on secondary display because it cannot host tasks
        final Task secondaryHomeTask = secondaryTda.getRootHomeTask();
        assertNull(secondaryHomeTask);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_secondaryDisplayNoHomeSupport_noHomeLaunched() {
        // Create a secondary display that does not support home (system decorations disabled).
        // This verifies that we respect the display's system decoration support during fallback.
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(false)
                        .build();

        final TaskDisplayArea secondaryTda = secondaryDisplay.getDefaultTaskDisplayArea();

        // Switch user
        int otherUser = mRootWindowContainer.mCurrentUser + 1;
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify no home is launched on secondary display because it doesn't support home
        final Task secondaryHomeTask = secondaryTda.getRootHomeTask();
        assertNull(secondaryHomeTask);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_savedTaskMissing_launchesHomeOnThatDisplay() {
        setBooted(mAtm);
        mockResolveHomeActivity(true /* primaryHome */, false /* forceSystemProvided */);
        mockResolveSecondaryHomeActivity();
        // Create a secondary display
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true)
                        .build();
        final TaskDisplayArea secondaryTda = secondaryDisplay.getDefaultTaskDisplayArea();

        // Switch user once to store tasks (simulate a previous state)
        int currentUser = mRootWindowContainer.mCurrentUser;
        final Task task = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay).build();
        task.mUserId = currentUser;
        doReturn(true).when(task).isVisible();

        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(currentUser), anyInt());

        mRootWindowContainer.switchUser(otherUser, null);

        // Manually inject a missing task ID for the previous user on the secondary display
        final SparseArray<IntArray> userTasks = new SparseArray<>();
        final IntArray taskIds = new IntArray();
        taskIds.add(9999); // Non-existent task
        userTasks.put(secondaryDisplay.mDisplayId, taskIds);
        mController.mUserVisibleRootTasksPerDisplay.put(currentUser, userTasks);

        // Switch back to the previous user
        mRootWindowContainer.switchUser(currentUser, null);

        // Verify home is launched on the secondary display because the saved task was missing
        assertNotNull(secondaryTda.getRootHomeTask());
        assertEquals(secondaryTda.getFocusedRootTask(), secondaryTda.getRootHomeTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_multipleDisplaysWithSavedTasks_restoresCorrectly() {
        // Create two secondary displays
        final TestDisplayContent display1 = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();
        final TestDisplayContent display2 = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();

        int currentUser = mRootWindowContainer.mCurrentUser;

        // Create tasks on both displays and make them visible
        final Task task1 = new TaskBuilder(mSupervisor).setDisplay(display1)
                .setCreateActivity(true).build();
        task1.mUserId = currentUser;
        doReturn(true).when(task1).isVisible();

        final Task task2 = new TaskBuilder(mSupervisor).setDisplay(display2)
                .setCreateActivity(true).build();
        task2.mUserId = currentUser;
        doReturn(true).when(task2).isVisible();

        // Switch to other user to store tasks
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(currentUser), anyInt());

        mRootWindowContainer.switchUser(otherUser, null);

        // Switch back to original user
        mRootWindowContainer.switchUser(currentUser, null);

        // Verify tasks are focused on their respective displays
        assertEquals(task1, display1.getDefaultTaskDisplayArea().getFocusedRootTask());
        assertEquals(task2, display2.getDefaultTaskDisplayArea().getFocusedRootTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_taskMovedWhileUserSwitchedOut_restoredOnNewDisplay() {
        // Create two secondary displays
        final TestDisplayContent display1 = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();
        final TestDisplayContent display2 = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();

        int currentUser = mRootWindowContainer.mCurrentUser;

        // Create a task on display1
        final Task task = new TaskBuilder(mSupervisor).setDisplay(display1)
                .setCreateActivity(true).build();
        task.mUserId = currentUser;
        doReturn(true).when(task).isVisible();

        // Switch user (stores task on display1)
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(currentUser), anyInt());

        mRootWindowContainer.switchUser(otherUser, null);

        // Move task to display2 while user is switched out
        task.reparent(display2.getDefaultTaskDisplayArea(), true /* onTop */);

        // Switch back to original user
        mRootWindowContainer.switchUser(currentUser, null);

        // Verify task is restored on display2, and display1 is empty (or has home if it falls back)
        assertEquals(task, display2.getDefaultTaskDisplayArea().getFocusedRootTask());
        assertNotEquals(task, display1.getDefaultTaskDisplayArea().getFocusedRootTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_multipleTasksOnSameDisplay_restoresAllInOrder() {
        final TestDisplayContent display = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();
        int currentUser = mRootWindowContainer.mCurrentUser;

        // Create two tasks on the same display
        final Task task1 = new TaskBuilder(mSupervisor).setDisplay(display)
                .setCreateActivity(true).build();
        task1.mUserId = currentUser;
        doReturn(true).when(task1).isVisible();

        final Task task2 = new TaskBuilder(mSupervisor).setDisplay(display)
                .setCreateActivity(true).build();
        task2.mUserId = currentUser;
        doReturn(true).when(task2).isVisible();

        // Switch user to save state
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(currentUser), anyInt());

        mRootWindowContainer.switchUser(otherUser, null);

        // Switch back
        mRootWindowContainer.switchUser(currentUser, null);

        // Both should be restored in order.
        final TaskDisplayArea tda = display.getDefaultTaskDisplayArea();
        assertEquals(task2, tda.getFocusedRootTask());
        // task2 should be on top of task1
        assertTrue(task2.compareTo(task1) > 0);
        // Verify both tasks are in the hierarchy
        assertNotNull(task1.getParent());
        assertNotNull(task2.getParent());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_newDisplayAddedAfterSwitch_launchesHomeOnNewDisplay() {
        setBooted(mAtm);
        mockResolveHomeActivity(true /* primaryHome */, false /* forceSystemProvided */);
        mockResolveSecondaryHomeActivity();
        int currentUser = mRootWindowContainer.mCurrentUser;
        int otherUser = currentUser + 1;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(currentUser), anyInt());

        // 1. Switch to other user
        mRootWindowContainer.switchUser(otherUser, null);

        // 2. Add a new secondary display while otherUser is active
        final TestDisplayContent newDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        final TaskDisplayArea newTda = newDisplay.getDefaultTaskDisplayArea();

        // 3. Switch back to currentUser
        mRootWindowContainer.switchUser(currentUser, null);

        // Verify home IS launched on the new secondary display because it supports it,
        // even though there was no saved state for this user.
        assertNotNull(newTda.getRootHomeTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_restoresChildProfileTasks() {
        final int parentUserId = 100;
        final int childUserId = 101;
        final int otherUserId = 200;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(parentUserId).when(umi).getProfileParentId(childUserId);
        doReturn(parentUserId).when(umi).getProfileParentId(parentUserId);
        doReturn(true).when(umi).isUserVisible(eq(parentUserId), anyInt());

        // 1. Start as parent user
        mRootWindowContainer.mCurrentUser = parentUserId;

        // 2. Create a task for child profile on home display
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task.mUserId = childUserId;
        doReturn(true).when(task).isVisible();

        // 3. Switch to another user to trigger state preservation
        doReturn(true).when(umi).isUserVisible(eq(otherUserId), anyInt());
        mRootWindowContainer.switchUser(otherUserId, null);

        // 4. Verify it's saved under parentUserId
        final SparseArray<IntArray> userTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(parentUserId);
        assertNotNull(userTasks);
        assertEquals(task.getRootTaskId(), userTasks.get(mDisplayContent.mDisplayId).get(0));

        // 5. Switch back to parent user
        mRootWindowContainer.switchUser(parentUserId, null);

        // 6. Verify child profile task is restored to front
        assertEquals(task, mRootWindowContainer.getDefaultTaskDisplayArea().getTopRootTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_displayRemovedAfterSwitch_ignoresSavedTasksForRemovedDisplay() {
        final TestDisplayContent display =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        int currentUser = mRootWindowContainer.mCurrentUser;

        final Task task = new TaskBuilder(mSupervisor).setDisplay(display)
                .setCreateActivity(true).build();
        task.mUserId = currentUser;
        doReturn(true).when(task).isVisible();
        // Switch user to save state
        mRootWindowContainer.switchUser(currentUser + 1, null);

        // Remove display
        display.remove();

        // Switch back - should not crash or attempt to restore to removed display
        mRootWindowContainer.switchUser(currentUser, null);
        // Success if no exception
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_displayRemoving_ignoresPreservationAndRestoration() {
        final TestDisplayContent secondaryDisplay =
                new TestDisplayContent.Builder(mAtm, 1000, 1000)
                        .setSystemDecorations(true).build();
        final TaskDisplayArea secondaryTda = secondaryDisplay.getDefaultTaskDisplayArea();
        final int currentUser = mRootWindowContainer.mCurrentUser;

        // 1. Create a task on secondary display
        final Task task = new TaskBuilder(mSupervisor).setDisplay(secondaryDisplay)
                .setCreateActivity(true).build();
        task.mUserId = currentUser;
        spyOn(task);
        doReturn(true).when(task).isVisible();
        doReturn(true).when(task).showToCurrentUser();

        // 2. Mark display as removing
        spyOn(secondaryDisplay);
        doReturn(true).when(secondaryDisplay).isRemoving();

        // 3. Switch user - should NOT preserve the task on secondary display
        mRootWindowContainer.switchUser(currentUser + 1, null);

        final SparseArray<IntArray> savedTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(currentUser);
        if (savedTasks != null) {
            assertNull(savedTasks.get(secondaryDisplay.mDisplayId));
        }

        // 4. Switch back - should NOT attempt to launch home on removing display
        mRootWindowContainer.switchUser(currentUser, null);
        assertNull(secondaryTda.getRootHomeTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_doesNotStoreVisibleBackgroundFullUserTasks() {
        final int currentUserId = 0;
        final int visibleBgUserId = 10;
        final int nextUserId = 1;

        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(currentUserId).when(umi).getProfileParentId(currentUserId);
        doReturn(visibleBgUserId).when(umi).getProfileParentId(visibleBgUserId);
        // Mock visibleBgUserId as a visible background full user (e.g. Passenger)
        doReturn(true).when(umi).isVisibleBackgroundFullUser(visibleBgUserId);
        // Enable MUMD features statically to allow visible background user checks to run
        doReturn(true).when(() -> UserManager.isVisibleBackgroundUsersEnabled());

        final DisplayContent display0 = mDisplayContent;
        final TestDisplayContent display1 = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();

        // Stub display assignments
        doReturn(currentUserId).when(umi).getUserAssignedToDisplay(display0.mDisplayId);
        doReturn(visibleBgUserId).when(umi).getUserAssignedToDisplay(display1.mDisplayId);

        // 1. Current user has a task on Display 0
        mRootWindowContainer.mCurrentUser = currentUserId;
        final Task currentTask = new TaskBuilder(mSupervisor).setDisplay(display0)
                .setUserId(currentUserId).build();
        spyOn(currentTask);
        doReturn(true).when(currentTask).isVisible();
        doReturn(true).when(currentTask).showToCurrentUser();

        // 2. Visible background user has a task on Display 1
        final Task visibleBgTask = new TaskBuilder(mSupervisor).setDisplay(display1)
                .setUserId(visibleBgUserId).build();
        spyOn(visibleBgTask);
        doReturn(true).when(visibleBgTask).isVisible();
        doReturn(true).when(visibleBgTask).showToCurrentUser();

        // 3. Switch User - only the previous current user's state should be preserved
        mRootWindowContainer.switchUser(nextUserId, null);

        // 4. Verify current user's task is stored
        final SparseArray<IntArray> currentStoredTasks =
                mController.mUserVisibleRootTasksPerDisplay.get(currentUserId);
        assertNotNull(currentStoredTasks);
        assertEquals(currentTask.mTaskId, currentStoredTasks.get(display0.mDisplayId).get(0));

        // 5. Verify visible background user's task is NOT stored (isolation)
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(visibleBgUserId));
        assertNull(currentStoredTasks.get(display1.mDisplayId));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_threeUsers_restoresCorrectly() {
        final int user1 = 700;
        final int user2 = 701;
        final int user3 = 702;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(user1).when(umi).getProfileParentId(user1);
        doReturn(user2).when(umi).getProfileParentId(user2);
        doReturn(user3).when(umi).getProfileParentId(user3);
        doReturn(true).when(umi).isUserVisible(eq(user1), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(user2), anyInt());
        doReturn(true).when(umi).isUserVisible(eq(user3), anyInt());

        // User 1 has Task 1 on Default Display
        mRootWindowContainer.mCurrentUser = user1;
        final Task task1 = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task1.mUserId = user1;
        doReturn(true).when(task1).isVisible();
        doReturn(true).when(task1).showToCurrentUser();

        // Switch to User 2. User 1's Task 1 should be saved.
        mRootWindowContainer.switchUser(user2, null);

        // User 2 has Task 2 on Default Display
        final Task task2 = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task2.mUserId = user2;
        doReturn(true).when(task2).isVisible();
        doReturn(true).when(task2).showToCurrentUser();

        // Switch to User 3. User 2's Task 2 should be saved.
        mRootWindowContainer.switchUser(user3, null);

        // User 3 has Task 3 on Default Display
        final Task task3 = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task3.mUserId = user3;
        doReturn(true).when(task3).isVisible();
        doReturn(true).when(task3).showToCurrentUser();

        // Switch back to User 1
        mRootWindowContainer.switchUser(user1, null);
        assertEquals(task1, mRootWindowContainer.getDefaultTaskDisplayArea().getTopRootTask());

        // Switch back to User 2
        mRootWindowContainer.switchUser(user2, null);
        assertEquals(task2, mRootWindowContainer.getDefaultTaskDisplayArea().getTopRootTask());
        // Switch back to User 3
        mRootWindowContainer.switchUser(user3, null);
        assertEquals(task3, mRootWindowContainer.getDefaultTaskDisplayArea().getTopRootTask());
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_clearsStoredStateAfterRestoration() {
        final int testUser = 900;
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        doReturn(testUser).when(umi).getProfileParentId(testUser);
        doReturn(true).when(umi).isUserVisible(eq(testUser), anyInt());

        final TestDisplayContent display = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setSystemDecorations(true).build();

        // 1. Create a task and set it visible for the test user
        mRootWindowContainer.mCurrentUser = testUser;
        final Task task = new TaskBuilder(mSupervisor).setDisplay(display)
                .setCreateActivity(true).build();
        task.mUserId = testUser;
        doReturn(true).when(task).isVisible();

        // 2. Switch to another user to store the task state
        int otherUser = testUser + 1;
        doReturn(true).when(umi).isUserVisible(eq(otherUser), anyInt());
        mRootWindowContainer.switchUser(otherUser, null);

        // Verify state is stored
        assertNotNull(mController.mUserVisibleRootTasksPerDisplay.get(testUser));

        // 3. Switch back to the original user
        mRootWindowContainer.switchUser(testUser, null);

        // 4. Verify the stored state for the user is now cleared
        assertNull(mController.mUserVisibleRootTasksPerDisplay.get(testUser));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTORE_TASK_STATE_PER_DISPLAY)
    public void testSwitchUser_taskRemovedWhileSwitchedOut_notRestored() {
        int currentUser = mRootWindowContainer.mCurrentUser;
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        task.mUserId = currentUser;
        doReturn(true).when(task).isVisible();

        int otherUser = currentUser + 1;
        mRootWindowContainer.switchUser(otherUser, null);

        // Task removed while user switched out
        task.removeImmediately();

        // Switch back
        mRootWindowContainer.switchUser(currentUser, null);

        // Task should not be restored (it doesn't exist anymore).
        // Since no other task exists on Default Display, it should fall back to home.
        final Task topTask = mRootWindowContainer.getDefaultTaskDisplayArea().getFocusedRootTask();
        assertTrue(topTask.isActivityTypeHome());
        assertNotEquals(task, topTask);
    }


    /**
     * Mock {@link RootWindowContainer#resolveHomeActivity} for returning consistent activity info
     * for test cases.
     *
     * @param primaryHome Indicate to resolve primary home or secondary home.
     * @param forceSystemProvided Indicate to force using system provided home activity.
     */
    private void mockResolveHomeActivity(boolean primaryHome, boolean forceSystemProvided) {
        ActivityInfo targetActivityInfo = getFakeHomeActivityInfo(primaryHome);
        Intent targetIntent;
        if (primaryHome) {
            targetIntent = mAtm.getHomeIntent();
        } else {
            Resources resources = mContext.getResources();
            spyOn(resources);
            doReturn(targetActivityInfo.applicationInfo.packageName).when(resources).getString(
                    com.android.internal.R.string.config_secondaryHomePackage);
            doReturn(forceSystemProvided).when(resources).getBoolean(
                    com.android.internal.R.bool.config_useSystemProvidedLauncherForSecondary);
            targetIntent = mAtm.getSecondaryHomeIntent(null /* preferredPackage */);
        }
        doReturn(targetActivityInfo).when(mRootWindowContainer).resolveHomeActivity(anyInt(),
                refEq(targetIntent));
    }

    /**
     * Mock {@link RootWindowContainer#resolveSecondaryHomeActivity} for returning consistent
     * activity info for test cases.
     */
    private void mockResolveSecondaryHomeActivity() {
        final Intent secondaryHomeIntent = mAtm
                .getSecondaryHomeIntent(null /* preferredPackage */);
        final ActivityInfo aInfoSecondary = getFakeHomeActivityInfo(false);
        doReturn(Pair.create(aInfoSecondary, secondaryHomeIntent)).when(mRootWindowContainer)
                .resolveSecondaryHomeActivity(anyInt(), any());
    }

    private ActivityInfo getFakeHomeActivityInfo(boolean primaryHome) {
        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.name = primaryHome ? "fakeHomeActivity" : "fakeSecondaryHomeActivity";
        aInfo.applicationInfo = new ApplicationInfo();
        aInfo.applicationInfo.packageName =
                primaryHome ? "fakeHomePackage" : "fakeSecondaryHomePackage";
        aInfo.packageName = aInfo.applicationInfo.packageName;
        return  aInfo;
    }
}
