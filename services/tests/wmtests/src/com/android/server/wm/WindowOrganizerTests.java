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

package com.android.server.wm;

import static android.Manifest.permission.CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS;
import static android.app.ActivityManager.START_CANCELED;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED;
import static android.content.pm.ActivityInfo.CONFIG_UI_MODE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSET;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.content.res.Configuration.SCREEN_HEIGHT_DP_UNDEFINED;
import static android.content.res.Configuration.SCREEN_WIDTH_DP_UNDEFINED;
import static android.content.res.Configuration.UI_MODE_NIGHT_NO;
import static android.content.res.Configuration.UI_MODE_NIGHT_YES;
import static android.view.InsetsSource.FLAG_FORCE_CONSUMING;
import static android.view.WindowInsets.Side.LEFT;
import static android.view.WindowInsets.Side.TOP;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;
import static android.window.DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER;
import static android.window.DisplayAreaOrganizer.FEATURE_ROOT;
import static android.window.DisplayAreaOrganizer.FEATURE_VENDOR_FIRST;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.never;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.times;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.server.wm.ActivityRecord.State.RESTARTING_PROCESS;
import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.WindowContainer.POSITION_TOP;
import static com.android.server.wm.WindowContainer.SYNC_STATE_READY;
import static com.android.server.wm.WindowContainer.fromBinder;
import static com.android.server.wm.WindowState.BLAST_TIMEOUT_DURATION;
import static com.android.server.wm.testing.Assert.assertThrows;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.quality.Strictness.LENIENT;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager.RootTaskInfo;
import android.app.IRequestFinishCallback;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ParceledListSlice;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.util.ArrayMap;
import android.util.Rational;
import android.view.Display;
import android.view.InsetsBoundingRect;
import android.view.InsetsSource;
import android.view.SurfaceControl;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.window.IDisplayAreaOrganizer;
import android.window.ITaskFragmentOrganizer;
import android.window.ITaskOrganizer;
import android.window.IWindowContainerTransactionCallback;
import android.window.RemoteTransition;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;
import android.window.TaskFragmentOrganizer;
import android.window.TaskPropertiesRequest;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;

import com.android.server.wm.TaskOrganizerController.PendingTaskEvent;
import com.android.server.wm.utils.StubOrganizer;
import com.android.window.flags.Flags;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockitoSession;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Test class for {@link ITaskOrganizer} and {@link android.window.ITaskOrganizerController}.
 *
 * Build/Install/Run:
 *  atest WmTests:WindowOrganizerTests
 */

// TODO revert parts of this set to set the flag to test the behavior
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class WindowOrganizerTests extends WindowTestsBase {
    IDisplayAreaOrganizer mMockTDAOrg;
    IDisplayAreaOrganizer mMockRDOrg;
    private final ITaskOrganizer mMockTaskOrg = createMockOrganizer();

    private ITaskOrganizer createMockOrganizer() {
        final ITaskOrganizer organizer = mock(ITaskOrganizer.class);
        when(organizer.asBinder()).thenReturn(new Binder());
        return organizer;
    }

    private ITaskOrganizer registerMockOrganizer(ArrayList<TaskAppearedInfo> existingTasks) {
        final ITaskOrganizer organizer = createMockOrganizer();
        ParceledListSlice<TaskAppearedInfo> tasks =
                mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(organizer);
        if (existingTasks != null) {
            existingTasks.addAll(tasks.getList());
        }
        return organizer;
    }

    private ITaskOrganizer registerMockOrganizer() {
        return registerMockOrganizer(null);
    }

    IDisplayAreaOrganizer registerDAOrganizer(int featureId) {
        final IDisplayAreaOrganizer organ = mock(IDisplayAreaOrganizer.class);
        when(organ.asBinder()).thenReturn(new Binder());
        mAtm.mWindowOrganizerController.mDisplayAreaOrganizerController.registerOrganizer(
                organ, featureId);
        return organ;
    }

    @Before
    public void setupOrganizers() {
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(mMockTaskOrg);
        mMockRDOrg = registerDAOrganizer(FEATURE_ROOT);
        mMockTDAOrg = registerDAOrganizer(FEATURE_DEFAULT_TASK_CONTAINER);
        mDisplayContent.setIgnoreOrientationRequest(false);
        mDisplayContent.getDisplayRotation().setFixedToUserRotation(
                android.view.IWindowManager.FIXED_TO_USER_ROTATION_DISABLED);
    }

    void unsetupOrganizers() {
        // This is making some of the tests check more things than necessary, but this should work
        // if everything is correct anyways.
        mAtm.mTaskOrganizerController.unregisterTaskOrganizer(mMockTaskOrg);
        mAtm.mWindowOrganizerController.mDisplayAreaOrganizerController.unregisterOrganizer(
                mMockTDAOrg);
        mAtm.mWindowOrganizerController.mDisplayAreaOrganizerController.unregisterOrganizer(
                mMockRDOrg);
    }

    Task createTask(Task rootTask, boolean fakeDraw) {
        final Task task = createTaskInRootTask(rootTask, 0);

        if (fakeDraw) {
            task.setHasBeenVisible(true);
        }
        return task;
    }

    Task createTask(Task rootTask) {
        // Fake draw notifications for most of our tests.
        return createTask(rootTask, true);
    }

    Task createRootTask() {
        return createTask(mDisplayContent);
    }

    @Test
    public void testAppearVanish() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));

        rootTask.removeImmediately();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskVanished(any());
    }

    @Test
    public void testNoMigrationOnTaskRemoval() throws RemoteException {
        final StubOrganizer organizer = new StubOrganizer();
        mAtm.mTaskOrganizerController.registerTaskOrganizer(organizer);
        final Task task = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM)
                .build();
        task.setHasBeenVisible(true);
        task.setTaskOrganizer(organizer);
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        assertTrue(task.isOrganized());
        assertTrue(task.mTaskAppearedSent);

        // Spy on the task to check if migrateToNewSurfaceControl is called
        spyOn(task);

        // Remove the task. This should trigger removeTask in TaskOrganizerController.
        task.removeImmediately();

        // Verify that migrateToNewSurfaceControl was NOT called because mRemoving was true.
        // This prevents leaking old leashes when the removal transaction is lost.
        verify(task, never()).migrateToNewSurfaceControl(any());
    }

    @Test
    public void testNoLifecycleEffectOnFailedLaunchTask() {
        final int nonExistentTaskId = 999999;
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.startTask(nonExistentTaskId, null /* options */);

        spyOn(mAtm.mRootWindowContainer);

        mAtm.mWindowOrganizerController.applyTransaction(wct);

        // Lifecycle effect should NOT be set because the task launch failed.
        // If it was set, ensureActivitiesVisible and resumeFocusedTasksTopActivities would be
        // called.
        verify(mAtm.mRootWindowContainer, never()).ensureActivitiesVisible(any(), anyBoolean());
        verify(mAtm.mRootWindowContainer, never()).resumeFocusedTasksTopActivities(any(), any(),
                any(), anyBoolean());
    }

    @Test
    public void testAppearWaitsForVisibility() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask, false);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer, never())
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        rootTask.setHasBeenVisible(true);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        assertTrue(rootTask.getHasBeenVisible());

        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));

        rootTask.removeImmediately();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskVanished(any());
    }

    @Test
    public void testNoVanishedIfNoAppear() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask, false /* hasBeenVisible */);

        // In this test we skip making the Task visible, and verify
        // that even though a TaskOrganizer is set remove doesn't emit
        // a vanish callback, because we never emitted appear.
        rootTask.setTaskOrganizer(organizer);
        verify(organizer, never())
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        rootTask.removeImmediately();
        verify(organizer, never()).onTaskVanished(any());
    }

    @Test
    public void testTaskNoDraw() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask, false /* fakeDraw */);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer, never())
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        assertTrue(rootTask.isOrganized());

        mWm.mAtmService.mTaskOrganizerController.unregisterTaskOrganizer(organizer);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(0)).onTaskVanished(any());
    }

    @Test
    public void testClearOrganizer() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        assertTrue(rootTask.isOrganized());

        rootTask.setTaskOrganizer(null);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer).onTaskVanished(any());
        assertFalse(rootTask.isOrganized());
    }

    @Test
    public void testRemoveWithOrganizerRemovesTask() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setTaskDisplayArea(mDisplayContent.getDefaultTaskDisplayArea())
                .setRemoveWithTaskOrganizer(true)
                .build();
        createTask(rootTask);
        assertTrue(rootTask.mRemoveWithTaskOrganizer);

        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        assertTrue(rootTask.isOrganized());

        spyOn(mWm.mAtmService);
        rootTask.setTaskOrganizer(null);
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(mWm.mAtmService).removeTask(eq(rootTask), any(), anyInt(), anyInt());
    }

    @Test
    public void testNoRemoveWithOrganizerNoRemoveTask() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        createTask(rootTask);
        assertFalse(rootTask.mRemoveWithTaskOrganizer);

        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        assertTrue(rootTask.isOrganized());

        spyOn(mWm.mAtmService);
        rootTask.setTaskOrganizer(null);
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(mWm.mAtmService, never()).removeTask(eq(rootTask), any(), anyInt(), anyInt());
    }

    @Test
    public void testUnregisterOrganizer() throws RemoteException {
        unsetupOrganizers();
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer).onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        assertTrue(rootTask.isOrganized());

        mWm.mAtmService.mTaskOrganizerController.unregisterTaskOrganizer(organizer);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer, times(0)).onTaskVanished(any());
        assertFalse(rootTask.isOrganized());
    }

    @Test
    public void testUnregisterOrganizerReturnsRegistrationToPrevious() throws RemoteException {
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final Task rootTask2 = createRootTask();
        final Task task2 = createTask(rootTask2);
        final Task rootTask3 = createRootTask();
        final Task task3 = createTask(rootTask3);
        final ArrayList<TaskAppearedInfo> existingTasks = new ArrayList<>();
        final ITaskOrganizer organizer = registerMockOrganizer(existingTasks);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        // verify that tasks are returned and taskAppeared is not called
        assertContainsTasks(existingTasks, rootTask, rootTask2, rootTask3);
        verify(organizer, times(0)).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer, times(0)).onTaskVanished(any());
        assertTrue(rootTask.isOrganized());

        // Now we replace the registration and verify the new organizer receives existing tasks
        final ArrayList<TaskAppearedInfo> existingTasks2 = new ArrayList<>();
        final ITaskOrganizer organizer2 = registerMockOrganizer(existingTasks2);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        assertContainsTasks(existingTasks2, rootTask, rootTask2, rootTask3);
        verify(organizer2, times(0)).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer2, times(0)).onTaskVanished(any());
        // Removed tasks from the original organizer
        assertTaskVanished(organizer, true /* expectVanished */, rootTask, rootTask2, rootTask3);
        assertTrue(rootTask2.isOrganized());

        // Now we unregister the second one, the first one should automatically be reregistered
        // so we verify that it's now seeing changes.
        mWm.mAtmService.mTaskOrganizerController.unregisterTaskOrganizer(organizer2);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(3))
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        verify(organizer2, times(0)).onTaskVanished(any());
    }

    @Test
    public void testUnregisterOrganizer_removesTasksCreatedByIt() throws RemoteException {
        unsetupOrganizers();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final Task rootTask2 = createRootTask();
        rootTask2.mCreatedByOrganizer = true;
        final Task task2 = createTask(rootTask2);
        final ArrayList<TaskAppearedInfo> existingTasks = new ArrayList<>();
        final ITaskOrganizer organizer = registerMockOrganizer(existingTasks);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        // verify that tasks are returned and taskAppeared is called only for rootTask2 since it
        // is the one created by this organizer.
        assertContainsTasks(existingTasks, rootTask);
        verify(organizer, times(1)).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer, times(0)).onTaskVanished(any());
        assertTrue(rootTask.isOrganized());

        // Now we replace the registration and verify the new organizer receives existing tasks
        final ArrayList<TaskAppearedInfo> existingTasks2 = new ArrayList<>();
        final ITaskOrganizer organizer2 = registerMockOrganizer(existingTasks2);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        assertContainsTasks(existingTasks2, rootTask);
        verify(organizer2, never()).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer2, times(0)).onTaskVanished(any());
        // The non-CreatedByOrganizer task is removed from the original organizer.
        assertTaskVanished(organizer, true /* expectVanished */, rootTask);
        assertEquals(organizer2, rootTask.mTaskOrganizer);
        // The CreatedByOrganizer task should be still organized by the original organizer.
        assertEquals(organizer, rootTask2.mTaskOrganizer);

        clearInvocations(organizer);
        // Now we unregister the second one, the first one should automatically be reregistered
        // so we verify that it's now seeing changes.
        mWm.mAtmService.mTaskOrganizerController.unregisterTaskOrganizer(organizer2);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        verify(organizer, times(2))
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));

        // Unregister the first one. The CreatedByOrganizer task created by it must be removed.
        mWm.mAtmService.mTaskOrganizerController.unregisterTaskOrganizer(organizer);
        assertFalse(rootTask2.isAttached());
        assertFalse(task2.isAttached());
        // Normal task should keep.
        assertTrue(task.isAttached());
        verify(organizer2, times(0)).onTaskVanished(any());
    }

    @Test
    public void testOrganizerDeathReturnsRegistrationToPrevious() throws RemoteException {
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final Task rootTask2 = createRootTask();
        final Task task2 = createTask(rootTask2);
        final Task rootTask3 = createRootTask();
        final Task task3 = createTask(rootTask3);
        final ArrayList<TaskAppearedInfo> existingTasks = new ArrayList<>();
        final ITaskOrganizer organizer = registerMockOrganizer(existingTasks);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        // verify that tasks are returned and taskAppeared is not called
        assertContainsTasks(existingTasks, rootTask, rootTask2, rootTask3);
        verify(organizer, times(0)).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer, times(0)).onTaskVanished(any());
        assertTrue(rootTask.isOrganized());

        // Now we replace the registration and verify the new organizer receives existing tasks
        final ArrayList<TaskAppearedInfo> existingTasks2 = new ArrayList<>();
        final ITaskOrganizer organizer2 = registerMockOrganizer(existingTasks2);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        assertContainsTasks(existingTasks2, rootTask, rootTask2, rootTask3);
        verify(organizer2, times(0)).onTaskAppeared(any(RunningTaskInfo.class),
                any(SurfaceControl.class));
        verify(organizer2, times(0)).onTaskVanished(any());
        // Removed tasks from the original organizer
        assertTaskVanished(organizer, true /* expectVanished */, rootTask, rootTask2, rootTask3);
        assertTrue(rootTask2.isOrganized());

        // Trigger binderDied for second one, the first one should automatically be reregistered
        // so we verify that it's now seeing changes.
        mWm.mAtmService.mTaskOrganizerController.getTaskOrganizerState(organizer2.asBinder())
                .getDeathRecipient().binderDied();

        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(3))
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
        verify(organizer2, times(0)).onTaskVanished(any());
    }

    @Test
    public void testRegisterTaskOrganizerWithExistingTasks() throws RemoteException {
        unsetupOrganizers();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final Task rootTask2 = createRootTask();
        final Task task2 = createTask(rootTask2);
        ArrayList<TaskAppearedInfo> existingTasks = new ArrayList<>();
        final ITaskOrganizer organizer = registerMockOrganizer(existingTasks);
        assertContainsTasks(existingTasks, rootTask, rootTask2);

        // Verify we don't get onTaskAppeared if we are returned the tasks
        verify(organizer, never())
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
    }

    @Test
    public void testRegisterTaskOrganizerWithExistingTasks_noSurfaceControl()
            throws RemoteException {
        unsetupOrganizers();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final Task rootTask2 = createRootTask();
        final Task task2 = createTask(rootTask2);
        rootTask2.setSurfaceControl(null);
        ArrayList<TaskAppearedInfo> existingTasks = new ArrayList<>();
        final ITaskOrganizer organizer = registerMockOrganizer(existingTasks);
        assertContainsTasks(existingTasks, rootTask);

        // Verify we don't get onTaskAppeared if we are returned the tasks
        verify(organizer, never())
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));
    }

    @Test
    public void testTaskTransaction() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task = rootTask.getTopMostTask();
        testTransaction(task);
    }

    @Test
    public void testRootTaskTransaction() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        RootTaskInfo info =
                mWm.mAtmService.getRootTaskInfo(WINDOWING_MODE_FREEFORM, ACTIVITY_TYPE_STANDARD);
        assertEquals(rootTask.mRemoteToken.toWindowContainerToken(), info.token);
        testTransaction(rootTask);
    }

    @Test
    public void testDisplayAreaTransaction() {
        removeGlobalMinSizeRestriction();
        final DisplayArea displayArea = mDisplayContent.getDefaultTaskDisplayArea();
        testTransaction(displayArea);
    }

    private void testTransaction(WindowContainer wc) {
        WindowContainerTransaction t = new WindowContainerTransaction();
        Rect newBounds = new Rect(10, 10, 100, 100);
        t.setBounds(wc.mRemoteToken.toWindowContainerToken(), new Rect(10, 10, 100, 100));
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertEquals(newBounds, wc.getBounds());
    }

    @Test
    public void testSetWindowingMode() {
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        testSetWindowingMode(rootTask, WINDOWING_MODE_FULLSCREEN);

        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(rootTask).build();
        testSetWindowingMode(rootTask, WINDOWING_MODE_UNDEFINED);
        // The resolved windowing mode remains fullscreen (no-op), so Task#setWindowingModeInner
        // should not add the activity to the no-animation list.
        assertFalse(mAtm.mTaskSupervisor.mNoAnimActivities.contains(activity));
        verify(activity, never()).abortAndClearOptionsAnimation();

        final DisplayArea displayArea = mDisplayContent.getDefaultTaskDisplayArea();
        displayArea.setWindowingMode(WINDOWING_MODE_FREEFORM);
        testSetWindowingMode(displayArea, WINDOWING_MODE_FULLSCREEN);
    }

    private void testSetWindowingMode(WindowContainer wc, int windowingMode) {
        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setWindowingMode(wc.mRemoteToken.toWindowContainerToken(), windowingMode);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        if (windowingMode != WINDOWING_MODE_UNDEFINED) {
            assertEquals(windowingMode, wc.getWindowingMode());
        }
    }

    @Test
    @RequiresFlagsDisabled(com.android.wm.shell.Flags.FLAG_ENABLE_PIP2)
    public void testSetActivityWindowingMode() {
        final ActivityRecord record = makePipableActivity();
        final Task rootTask = record.getRootTask();
        final WindowContainerTransaction t = new WindowContainerTransaction();

        t.setWindowingMode(rootTask.mRemoteToken.toWindowContainerToken(), WINDOWING_MODE_PINNED);
        t.setActivityWindowingMode(
                rootTask.mRemoteToken.toWindowContainerToken(), WINDOWING_MODE_FULLSCREEN);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        assertEquals(WINDOWING_MODE_FULLSCREEN, record.getWindowingMode());
        // Get the root task from the PIP activity record again, since the PIP root task may have
        // changed when the activity entered PIP mode.
        final Task pipRootTask = record.getRootTask();
        assertEquals(WINDOWING_MODE_PINNED, pipRootTask.getWindowingMode());
    }

    @Test
    public void testContainerFocusableChanges() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task = rootTask.getTopMostTask();
        WindowContainerTransaction t = new WindowContainerTransaction();
        assertTrue(task.isFocusable());
        t.setFocusable(rootTask.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertFalse(task.isFocusable());
        t.setFocusable(rootTask.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue(task.isFocusable());
    }

    @Test
    public void testContainerHiddenChanges() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        WindowContainerTransaction t = new WindowContainerTransaction();
        assertTrue(rootTask.shouldBeVisible(null));
        t.setHidden(rootTask.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertFalse(rootTask.shouldBeVisible(null));
        t.setHidden(rootTask.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue(rootTask.shouldBeVisible(null));
    }

    @Test
    public void testTaskFragmentHiddenFocusableTranslucentChanges() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN).build();

        final WindowContainerTransaction t = new WindowContainerTransaction();
        final TaskFragmentOrganizer organizer =
                createTaskFragmentOrganizer(t, true /* isSystemOrganizer */);

        final IBinder token = new Binder();
        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(rootTask)
                .setFragmentToken(token)
                .setOrganizer(organizer)
                .createActivityCount(1)
                .build();

        // Should be visible and focusable initially.
        assertTrue(rootTask.shouldBeVisible(null));
        assertTrue(taskFragment.shouldBeVisible(null));
        assertTrue(taskFragment.isFocusable());
        assertTrue(taskFragment.isTopActivityFocusable());
        assertFalse(taskFragment.isForceTranslucent());

        // Apply transaction to the TaskFragment hidden and not focusable.
        t.setHidden(taskFragment.mRemoteToken.toWindowContainerToken(), true);
        t.setFocusable(taskFragment.mRemoteToken.toWindowContainerToken(), false);
        t.setForceTranslucent(taskFragment.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTaskFragmentTransactionLocked(
                t, TaskFragmentOrganizer.TASK_FRAGMENT_TRANSIT_CHANGE,
                false /* shouldApplyIndependently */, null /* remoteTransition */);

        // Should be not visible and not focusable after the transaction.
        assertFalse(taskFragment.shouldBeVisible(null));
        assertFalse(taskFragment.isFocusable());
        assertFalse(taskFragment.isTopActivityFocusable());
        assertTrue(taskFragment.isForceTranslucent());

        // Apply transaction to the TaskFragment not hidden and focusable.
        t.setHidden(taskFragment.mRemoteToken.toWindowContainerToken(), false);
        t.setFocusable(taskFragment.mRemoteToken.toWindowContainerToken(), true);
        t.setForceTranslucent(taskFragment.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTaskFragmentTransactionLocked(
                t, TaskFragmentOrganizer.TASK_FRAGMENT_TRANSIT_CHANGE,
                false /* shouldApplyIndependently */, null /* remoteTransition */);

        // Should be visible and focusable after the transaction.
        assertTrue(taskFragment.shouldBeVisible(null));
        assertTrue(taskFragment.isFocusable());
        assertTrue(taskFragment.isTopActivityFocusable());
        assertFalse(taskFragment.isForceTranslucent());
    }

    @Test
    public void testStartActivityInTaskFragment_checkCallerPermission() {
        final ActivityStartController activityStartController =
                mWm.mAtmService.getActivityStartController();
        spyOn(activityStartController);
        final ArgumentCaptor<SafeActivityOptions> activityOptionsCaptor =
                ArgumentCaptor.forClass(SafeActivityOptions.class);

        final int uid = Binder.getCallingUid();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN).build();
        final WindowContainerTransaction t = new WindowContainerTransaction();
        final TaskFragmentOrganizer organizer =
                createTaskFragmentOrganizer(t, true /* isSystemOrganizer */);
        final IBinder token = new Binder();
        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(rootTask)
                .setFragmentToken(token)
                .setOrganizer(organizer)
                .createActivityCount(1)
                .build();
        mWm.mAtmService.mWindowOrganizerController.mLaunchTaskFragments.put(token, taskFragment);
        final ActivityRecord ownerActivity = taskFragment.getTopMostActivity();

        // Start Activity in TaskFragment with remote transition.
        final RemoteTransition transition = mock(RemoteTransition.class);
        final ActivityOptions options = ActivityOptions.makeRemoteTransition(transition);
        final Intent intent = new Intent();
        t.startActivityInTaskFragment(token, ownerActivity.token, intent, options.toBundle());
        mWm.mAtmService.mWindowOrganizerController.applyTaskFragmentTransactionLocked(
                t, TaskFragmentOrganizer.TASK_FRAGMENT_TRANSIT_OPEN,
                false /* shouldApplyIndependently */, null /* remoteTransition */);

        // Get the ActivityOptions.
        verify(activityStartController).startActivityInTaskFragment(
                eq(taskFragment), eq(intent), activityOptionsCaptor.capture(),
                eq(ownerActivity.token), eq(uid), anyInt(), any());
        final SafeActivityOptions safeActivityOptions = activityOptionsCaptor.getValue();

        final MockitoSession session =
                mockitoSession().strictness(LENIENT).spyStatic(ActivityTaskManagerService.class)
                        .startMocking();
        try {
            // Without the CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS permission, start activity with
            // remote transition is not allowed.
            doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS), anyInt(), eq(uid)));
            assertThrows(SecurityException.class,
                    () -> safeActivityOptions.getOptions(mWm.mAtmService.mTaskSupervisor));

            // With the CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS permission, start activity with
            // remote transition is allowed.
            doReturn(PERMISSION_GRANTED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS), anyInt(), eq(uid)));
            safeActivityOptions.getOptions(mWm.mAtmService.mTaskSupervisor);
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testTaskFragmentChangeHidden_throwsWhenNotSystemOrganizer() {
        // Non-system organizers are not allow to update the hidden state.
        testTaskFragmentChangesWithoutSystemOrganizerThrowException(
                (t, windowContainerToken) -> t.setHidden(windowContainerToken, true));
    }

    @Test
    public void testTaskFragmentChangeFocusable_throwsWhenNotSystemOrganizer() {
        // Non-system organizers are not allow to update the focusable state.
        testTaskFragmentChangesWithoutSystemOrganizerThrowException(
                (t, windowContainerToken) -> t.setFocusable(windowContainerToken, false));
    }

    @Test
    public void testTaskFragmentChangeTranslucent_throwsWhenNotSystemOrganizer() {
        // Non-system organizers are not allow to update the translucent state.
        testTaskFragmentChangesWithoutSystemOrganizerThrowException(
                (t, windowContainerToken) -> t.setForceTranslucent(windowContainerToken, true));
    }

    private void testTaskFragmentChangesWithoutSystemOrganizerThrowException(
            BiConsumer<WindowContainerTransaction, WindowContainerToken> addOp) {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN).build();

        final WindowContainerTransaction t = new WindowContainerTransaction();
        final TaskFragmentOrganizer organizer =
                createTaskFragmentOrganizer(t, false /* isSystemOrganizer */);

        final TaskFragment taskFragment = new TaskFragmentBuilder(mAtm)
                .setParentTask(rootTask)
                .setFragmentToken(new Binder())
                .setOrganizer(organizer)
                .createActivityCount(1)
                .build();

        addOp.accept(t, taskFragment.mRemoteToken.toWindowContainerToken());

        assertThrows(SecurityException.class, () ->
                mWm.mAtmService.mWindowOrganizerController.applyTaskFragmentTransactionLocked(
                        t, TaskFragmentOrganizer.TASK_FRAGMENT_TRANSIT_CHANGE,
                        false /* shouldApplyIndependently */, null /* remoteTransition */)
        );
    }

    @Test
    public void testContainerTranslucentChanges() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_FULLSCREEN).build();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(rootTask).build();
        WindowContainerTransaction t = new WindowContainerTransaction();
        assertFalse(rootTask.isTranslucent(activity));
        t.setForceTranslucent(rootTask.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue(rootTask.isTranslucent(activity));
        t.setForceTranslucent(rootTask.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertFalse(rootTask.isTranslucent(activity));
    }

    @Test
    public void testSetIgnoreOrientationRequest_taskDisplayArea() {
        removeGlobalMinSizeRestriction();
        final TaskDisplayArea taskDisplayArea = mDisplayContent.getDefaultTaskDisplayArea();
        final Task rootTask = taskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(rootTask).build();
        taskDisplayArea.setIgnoreOrientationRequest(true /* ignoreOrientationRequest */);
        mDisplayContent.setFocusedApp(activity);
        activity.setRequestedOrientation(SCREEN_ORIENTATION_LANDSCAPE);

        // TDA returns UNSET when ignoreOrientationRequest == true
        // DC is UNSPECIFIED when child returns UNSET
        assertThat(taskDisplayArea.getOrientation()).isEqualTo(SCREEN_ORIENTATION_UNSET);
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_UNSPECIFIED);

        WindowContainerTransaction t = new WindowContainerTransaction();
        t.setIgnoreOrientationRequest(
                taskDisplayArea.mRemoteToken.toWindowContainerToken(),
                false /* ignoreOrientationRequest */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        // TDA returns app request orientation when ignoreOrientationRequest == false
        // DC uses the same as TDA returns when it is not UNSET.
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_LANDSCAPE);
        assertThat(taskDisplayArea.getOrientation()).isEqualTo(SCREEN_ORIENTATION_LANDSCAPE);

        t.setIgnoreOrientationRequest(
                taskDisplayArea.mRemoteToken.toWindowContainerToken(),
                true /* ignoreOrientationRequest */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        // TDA returns UNSET when ignoreOrientationRequest == true
        // DC is UNSPECIFIED when child returns UNSET
        assertThat(taskDisplayArea.getOrientation()).isEqualTo(SCREEN_ORIENTATION_UNSET);
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_UNSPECIFIED);
    }

    @Test
    public void testSetIgnoreOrientationRequest_displayContent() {
        removeGlobalMinSizeRestriction();
        final TaskDisplayArea taskDisplayArea = mDisplayContent.getDefaultTaskDisplayArea();
        final Task rootTask = taskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(rootTask).build();
        mDisplayContent.setFocusedApp(activity);
        activity.setRequestedOrientation(SCREEN_ORIENTATION_LANDSCAPE);

        // DC uses the orientation request from app
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_LANDSCAPE);

        WindowContainerTransaction t = new WindowContainerTransaction();
        t.setIgnoreOrientationRequest(
                mDisplayContent.mRemoteToken.toWindowContainerToken(),
                true /* ignoreOrientationRequest */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        // DC returns UNSPECIFIED when ignoreOrientationRequest == true
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_UNSPECIFIED);

        t.setIgnoreOrientationRequest(
                mDisplayContent.mRemoteToken.toWindowContainerToken(),
                false /* ignoreOrientationRequest */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        // DC uses the orientation request from app after mIgnoreOrientationRequest is set to false
        assertThat(mDisplayContent.getLastOrientation()).isEqualTo(SCREEN_ORIENTATION_LANDSCAPE);
    }

    @Test
    public void testOverrideConfigSize() {
        removeGlobalMinSizeRestriction();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task = rootTask.getTopMostTask();
        WindowContainerTransaction t = new WindowContainerTransaction();
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        final int origScreenWDp = task.getConfiguration().screenHeightDp;
        final int origScreenHDp = task.getConfiguration().screenHeightDp;
        t = new WindowContainerTransaction();
        // verify that setting config overrides on parent restricts children.
        t.setScreenSizeDp(rootTask.mRemoteToken
                .toWindowContainerToken(), origScreenWDp, origScreenHDp / 2);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertEquals(origScreenHDp / 2, task.getConfiguration().screenHeightDp);
        t = new WindowContainerTransaction();
        t.setScreenSizeDp(rootTask.mRemoteToken.toWindowContainerToken(), SCREEN_WIDTH_DP_UNDEFINED,
                SCREEN_HEIGHT_DP_UNDEFINED);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertEquals(origScreenHDp, task.getConfiguration().screenHeightDp);
    }

    @WindowTestsBase.UseTestDisplay(addAllCommonWindows = true)
    @Test
    public void testOverrideSystemBarVisibility() {
        final WindowContainerToken displayToken =
                mDisplayContent.mRemoteToken.toWindowContainerToken();
        final InsetsPolicy policy = mDisplayContent.getInsetsPolicy();
        final Binder caller = new Binder();

        WindowContainerTransaction t = new WindowContainerTransaction();
        t.setSystemBarVisibilityOverride(
                displayToken,
                caller,
                0 /* forciblyShowingInsetsTypes */,
                WindowInsets.Type.statusBars() /* forciblyHidingInsetsTypes */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertFalse("statusBars must not be forcibly shown.",
                policy.areTypesForciblyShown(WindowInsets.Type.statusBars()));
        assertFalse("navigationBars must not be forcibly shown.",
                policy.areTypesForciblyShown(WindowInsets.Type.navigationBars()));
        assertTrue("statusBars must be forcibly hidden.",
                policy.areTypesForciblyHidden(WindowInsets.Type.statusBars()));
        assertFalse("navigationBars must not be forcibly hidden.",
                policy.areTypesForciblyHidden(WindowInsets.Type.navigationBars()));

        t = new WindowContainerTransaction();
        t.setSystemBarVisibilityOverride(
                displayToken,
                caller,
                WindowInsets.Type.statusBars() /* forciblyShowingInsetsTypes */,
                0 /* forciblyHidingInsetsTypes */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue("statusBars must not be forcibly shown.",
                policy.areTypesForciblyShown(WindowInsets.Type.statusBars()));
        assertFalse("navigationBars must not be forcibly shown.",
                policy.areTypesForciblyShown(WindowInsets.Type.navigationBars()));
        assertFalse("statusBars must not be forcibly hidden.",
                policy.areTypesForciblyHidden(WindowInsets.Type.statusBars()));
        assertFalse("navigationBars must not be forcibly hidden.",
                policy.areTypesForciblyHidden(WindowInsets.Type.navigationBars()));

        assertThrows(
                IllegalArgumentException.class,
                () -> new WindowContainerTransaction().setSystemBarVisibilityOverride(
                        displayToken,
                        caller,
                        WindowInsets.Type.statusBars() /* forciblyShowingInsetsTypes */,
                        WindowInsets.Type.statusBars() /* forciblyHidingInsetsTypes */));
    }

    @Test
    public void testCreateDeleteRootTasks() {
        DisplayContent dc = mWm.mRoot.getDisplayContent(Display.DEFAULT_DISPLAY);

        Task task1 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
                        .build());
        RunningTaskInfo info1 = task1.getTaskInfo();
        assertEquals(WINDOWING_MODE_FULLSCREEN,
                info1.configuration.windowConfiguration.getWindowingMode());
        assertEquals(ACTIVITY_TYPE_UNDEFINED, info1.topActivityType);

        Task task2 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        RunningTaskInfo info2 = task2.getTaskInfo();
        assertEquals(WINDOWING_MODE_MULTI_WINDOW,
                info2.configuration.windowConfiguration.getWindowingMode());
        assertEquals(ACTIVITY_TYPE_UNDEFINED, info2.topActivityType);

        List<Task> infos = getTasksCreatedByOrganizer(dc);
        assertEquals(2, infos.size());

        assertTrue(mWm.mAtmService.mTaskOrganizerController.deleteTask(info1.token));
        infos = getTasksCreatedByOrganizer(dc);
        assertEquals(1, infos.size());
        assertEquals(WINDOWING_MODE_MULTI_WINDOW, infos.get(0).getWindowingMode());
    }

    @Test
    public void testSetAdjacentLaunchRoot() {
        DisplayContent dc = mWm.mRoot.getDisplayContent(Display.DEFAULT_DISPLAY);

        final Task task1 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final RunningTaskInfo info1 = task1.getTaskInfo();
        final Task task2 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final RunningTaskInfo info2 = task2.getTaskInfo();

        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.setAdjacentRoots(info1.token, info2.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(task1.isAdjacentTo(task2));
        assertTrue(task2.isAdjacentTo(task1));

        wct = new WindowContainerTransaction();
        wct.setLaunchAdjacentFlagRoot(info1.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertEquals(dc.getDefaultTaskDisplayArea().mLaunchAdjacentFlagRootTask, task1);

        wct = new WindowContainerTransaction();
        wct.clearAdjacentRoots(info1.token);
        wct.clearLaunchAdjacentFlagRoot(info1.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(task1.hasAdjacentTaskFragment());
        assertFalse(task2.hasAdjacentTaskFragment());
        assertEquals(dc.getDefaultTaskDisplayArea().mLaunchAdjacentFlagRootTask, null);
    }

    @Test
    public void testSetAdjacentLaunchRootSet() {
        final DisplayContent dc = mWm.mRoot.getDisplayContent(Display.DEFAULT_DISPLAY);

        final Task task1 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final RunningTaskInfo info1 = task1.getTaskInfo();
        final Task task2 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final RunningTaskInfo info2 = task2.getTaskInfo();
        final Task task3 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(dc.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final RunningTaskInfo info3 = task3.getTaskInfo();

        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.setAdjacentRoots(info1.token, info2.token, info3.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(task1.hasAdjacentTaskFragment());
        assertTrue(task2.hasAdjacentTaskFragment());
        assertTrue(task3.hasAdjacentTaskFragment());
        assertTrue(task1.isAdjacentTo(task2));
        assertTrue(task1.isAdjacentTo(task3));
        assertTrue(task2.isAdjacentTo(task3));

        wct = new WindowContainerTransaction();
        wct.clearAdjacentRoots(info1.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(task1.hasAdjacentTaskFragment());
        assertTrue(task2.hasAdjacentTaskFragment());
        assertTrue(task3.hasAdjacentTaskFragment());
        assertFalse(task1.isAdjacentTo(task2));
        assertFalse(task1.isAdjacentTo(task3));
        assertTrue(task2.isAdjacentTo(task3));

        wct = new WindowContainerTransaction();
        wct.clearAdjacentRoots(info2.token);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(task2.hasAdjacentTaskFragment());
        assertFalse(task3.hasAdjacentTaskFragment());
        assertFalse(task2.isAdjacentTo(task3));
    }

    @Test
    public void testTileAddRemoveChild() {
        final StubOrganizer listener = new StubOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(listener);
        Task task = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        RunningTaskInfo info1 = task.getTaskInfo();

        final Task rootTask = createTask(
                mDisplayContent, WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_STANDARD);
        assertEquals(mDisplayContent.getWindowingMode(), rootTask.getWindowingMode());
        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(), info1.token, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertEquals(info1.configuration.windowConfiguration.getWindowingMode(),
                rootTask.getWindowingMode());

        // Info should reflect new membership
        List<Task> infos = getTasksCreatedByOrganizer(mDisplayContent);
        info1 = infos.get(0).getTaskInfo();
        assertEquals(ACTIVITY_TYPE_STANDARD, info1.topActivityType);

        // Children inherit configuration
        Rect newSize = new Rect(10, 10, 300, 300);
        Task task1 = WindowContainer.fromBinder(info1.token.asBinder()).asTask();
        Configuration c = new Configuration(task1.getRequestedOverrideConfiguration());
        c.windowConfiguration.setBounds(newSize);
        doNothing().when(rootTask).adjustForMinimalTaskDimensions(any(), any(), any());
        task1.onRequestedOverrideConfigurationChanged(c);
        assertEquals(newSize, rootTask.getBounds());

        wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(), null, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertEquals(mDisplayContent.getWindowingMode(), rootTask.getWindowingMode());
        infos = getTasksCreatedByOrganizer(mDisplayContent);
        info1 = infos.get(0).getTaskInfo();
        assertEquals(ACTIVITY_TYPE_UNDEFINED, info1.topActivityType);
    }

    @Test
    public void testAddInsetsSource() {
        final Task rootTask = createOrganizerTask(mDisplayContent);

        final Task navigationBarInsetsReceiverTask = createTaskInRootTask(rootTask, 0);
        navigationBarInsetsReceiverTask.getConfiguration().windowConfiguration.setBounds(new Rect(
                0, 200, 1080, 700));

        final WindowContainerTransaction wct = new WindowContainerTransaction();
        if (com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (InsetsBoundingRect[]) null /* boundingRects */,
                    0 /* flags */);
        } else {
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (Rect[]) null /* boundingRects */,
                    0 /* flags */);
        }
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertThat(navigationBarInsetsReceiverTask.mLocalInsetsSources
                .valueAt(0).getType()).isEqualTo(
                        WindowInsets.Type.systemOverlays());
    }

    @Test
    public void testAddInsetsSource_withBoundingRects() {
        final Task rootTask = createOrganizerTask(mDisplayContent);

        final Task navigationBarInsetsReceiverTask = createTaskInRootTask(rootTask, 0);
        navigationBarInsetsReceiverTask.getConfiguration().windowConfiguration.setBounds(new Rect(
                0, 200, 1080, 700));

        final WindowContainerTransaction wct = new WindowContainerTransaction();
        if (com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            final InsetsBoundingRect[] boundingRects = new InsetsBoundingRect[]{
                    new InsetsBoundingRect(LEFT | TOP, 0, 0, 10, 10),
                    new InsetsBoundingRect(LEFT | TOP, 100, 100, 200, 100)
            };
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    boundingRects,
                    0 /* flags */);
            mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

            assertArrayEquals(boundingRects, navigationBarInsetsReceiverTask.mLocalInsetsSources
                    .valueAt(0).getInsetsBoundingRects());
        } else {
            final Rect[] boundingRects = new Rect[]{
                    new Rect(0, 0, 10, 10),
                    new Rect(100, 100, 200, 100)
            };
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    boundingRects,
                    0 /* flags */);
            mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

            assertArrayEquals(boundingRects, navigationBarInsetsReceiverTask.mLocalInsetsSources
                    .valueAt(0).getBoundingRects());
        }
    }

    @Test
    public void testAddInsetsSource_withFlags() {
        final Task rootTask = createOrganizerTask(mDisplayContent);

        final Task insetsReceiverTask = createTaskInRootTask(rootTask, 0);
        insetsReceiverTask.getConfiguration().windowConfiguration
                .setBounds(new Rect(0, 200, 1080, 700));

        final @InsetsSource.Flags int flags = FLAG_FORCE_CONSUMING;
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        if (com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            wct.addInsetsSource(
                    insetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (InsetsBoundingRect[]) null /* boundingRects */,
                    flags);
        } else {
            wct.addInsetsSource(
                    insetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    new Binder(),
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (Rect[]) null /* boundingRects */,
                    flags);
        }
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertEquals(flags, insetsReceiverTask.mLocalInsetsSources.valueAt(0).getFlags());
    }

    @Test
    public void testRemoveInsetsSource() {
        final Task rootTask = createOrganizerTask(mDisplayContent);

        final Task navigationBarInsetsReceiverTask = createTaskInRootTask(rootTask, 0);
        navigationBarInsetsReceiverTask.getConfiguration().windowConfiguration.setBounds(new Rect(
                0, 200, 1080, 700));
        final Binder owner = new Binder();
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        if (com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    owner,
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (InsetsBoundingRect[]) null /* boundingRects */,
                    0 /* flags */);
        } else {
            wct.addInsetsSource(
                    navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                    owner,
                    0 /* index */,
                    WindowInsets.Type.systemOverlays(),
                    new Rect(0, 0, 1080, 200),
                    (Rect[]) null /* boundingRects */,
                    0 /* flags */);
        }
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        final WindowContainerTransaction wct2 = new WindowContainerTransaction();
        wct2.removeInsetsSource(
                navigationBarInsetsReceiverTask.mRemoteToken.toWindowContainerToken(),
                owner,
                0 /* index */,
                WindowInsets.Type.systemOverlays());
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct2);

        assertThat(navigationBarInsetsReceiverTask.mLocalInsetsSources.size()).isEqualTo(0);
    }

    @Test
    public void testTaskInfoCallback() {
        final ArrayList<RunningTaskInfo> lastReportedTiles = new ArrayList<>();
        final boolean[] called = {false};
        final StubOrganizer listener = new StubOrganizer() {
            @Override
            public void onTaskInfoChanged(RunningTaskInfo info) {
                lastReportedTiles.add(info);
                called[0] = true;
            }
        };
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(listener);
        Task task = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        RunningTaskInfo info1 = task.getTaskInfo();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        lastReportedTiles.clear();
        called[0] = false;

        final Task rootTask = createTask(
                mDisplayContent, WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_STANDARD);
        Task task1 = WindowContainer.fromBinder(info1.token.asBinder()).asTask();
        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(), info1.token, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(called[0]);
        assertEquals(ACTIVITY_TYPE_STANDARD, lastReportedTiles.get(0).topActivityType);

        lastReportedTiles.clear();
        called[0] = false;
        final Task rootTask2 = mDisplayContent.getDefaultTaskDisplayArea().getRootHomeTask();
        wct = new WindowContainerTransaction();
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(),
                info1.token, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(called[0]);
        assertEquals(ACTIVITY_TYPE_HOME, lastReportedTiles.get(0).topActivityType);

        lastReportedTiles.clear();
        called[0] = false;
        task1.positionChildAt(POSITION_TOP, rootTask, false /* includingParents */);
        mAtm.mTaskOrganizerController.dispatchPendingEvents();
        assertTrue(called[0]);
        assertEquals(ACTIVITY_TYPE_STANDARD, lastReportedTiles.get(0).topActivityType);

        lastReportedTiles.clear();
        called[0] = false;
        wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(),
                null, true /* onTop */);
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(),
                null, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(called[0]);
        assertEquals(ACTIVITY_TYPE_UNDEFINED, lastReportedTiles.get(0).topActivityType);
    }

    @Test
    public void testHierarchyTransaction() {
        final ArrayMap<IBinder, RunningTaskInfo> lastReportedTiles = new ArrayMap<>();
        final StubOrganizer listener = new StubOrganizer() {
            @Override
            public void onTaskInfoChanged(RunningTaskInfo info) {
                lastReportedTiles.put(info.token.asBinder(), info);
            }
        };
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(listener);

        Task task1 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        RunningTaskInfo info1 = task1.getTaskInfo();
        Task task2 = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        RunningTaskInfo info2 = task2.getTaskInfo();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();

        // 2 + 1 (home) = 3
        final int initialRootTaskCount = mWm.mAtmService.mTaskOrganizerController.getRootTasks(
                mDisplayContent.mDisplayId, null /* activityTypes */).size();
        final Task rootTask = createTask(
                mDisplayContent, WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_STANDARD);

        // Check getRootTasks works
        List<RunningTaskInfo> roots = mWm.mAtmService.mTaskOrganizerController.getRootTasks(
                mDisplayContent.mDisplayId, null /* activityTypes */);
        assertEquals(initialRootTaskCount + 1, roots.size());

        lastReportedTiles.clear();
        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(),
                info1.token, true /* onTop */);
        final Task rootTask2 = mDisplayContent.getDefaultTaskDisplayArea().getRootHomeTask();
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(),
                info2.token, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(lastReportedTiles.isEmpty());
        assertEquals(ACTIVITY_TYPE_STANDARD,
                lastReportedTiles.get(info1.token.asBinder()).topActivityType);
        assertEquals(ACTIVITY_TYPE_HOME,
                lastReportedTiles.get(info2.token.asBinder()).topActivityType);

        lastReportedTiles.clear();
        wct = new WindowContainerTransaction();
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(),
                info1.token, false /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(lastReportedTiles.isEmpty());
        // Standard should still be on top of tile 1, so no change there
        assertFalse(lastReportedTiles.containsKey(info1.token.asBinder()));
        // But tile 2 has no children, so should become undefined
        assertEquals(ACTIVITY_TYPE_UNDEFINED,
                lastReportedTiles.get(info2.token.asBinder()).topActivityType);

        // Check the getChildren call
        List<RunningTaskInfo> children =
                mWm.mAtmService.mTaskOrganizerController.getChildTasks(info1.token,
                        null /* activityTypes */);
        assertEquals(2, children.size());
        children = mWm.mAtmService.mTaskOrganizerController.getChildTasks(info2.token,
                null /* activityTypes */);
        assertEquals(0, children.size());

        // Check that getRootTasks doesn't include children of tiles
        roots = mWm.mAtmService.mTaskOrganizerController.getRootTasks(mDisplayContent.mDisplayId,
                null /* activityTypes */);
        // Home (rootTask2) was moved into task1, so only remain 2 roots: task1 and task2.
        assertEquals(initialRootTaskCount - 1, roots.size());

        lastReportedTiles.clear();
        wct = new WindowContainerTransaction();
        wct.reorder(rootTask2.mRemoteToken.toWindowContainerToken(), true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        // Home should now be on top. No change occurs in second tile, so not reported
        assertEquals(1, lastReportedTiles.size());
        assertEquals(ACTIVITY_TYPE_HOME,
                lastReportedTiles.get(info1.token.asBinder()).topActivityType);

        // This just needs to not crash (ie. it should be possible to reparent to display twice)
        wct = new WindowContainerTransaction();
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(), null, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        wct = new WindowContainerTransaction();
        wct.reparent(rootTask2.mRemoteToken.toWindowContainerToken(), null, true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
    }

    @Test
    public void testRemoveTaskHierarchyOp_removeFromRecentNotSet_removesFromRecents() {
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        Task leafTask = createTaskInRootTask(rootTask, rootTask.mUserId);
        spyOn(mWm.mAtmService.mTaskSupervisor);
        mWm.mAtmService.getRecentTasks().add(leafTask);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.removeTask(leafTask.mRemoteToken.toWindowContainerToken());
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        verify(mWm.mAtmService.mTaskSupervisor).removeTask(
                eq(leafTask),
                /* killProcess= */ eq(true),
                /* removeFromRecents= */ eq(true),
                eq("remove-task-through-hierarchyOp"),
                anyInt(),
                anyInt(),
                any());
        assertThat(mWm.mAtmService.getRecentTasks().getRawTasks()).isEmpty();
    }

    @Test
    public void testRemoveTaskHierarchyOp_removeFromRecentIsFalse_doesNotRemoveFromRecents() {
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        Task leafTask = createTaskInRootTask(rootTask, rootTask.mUserId);
        spyOn(mWm.mAtmService.mTaskSupervisor);
        mWm.mAtmService.getRecentTasks().add(leafTask);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.removeTask(leafTask.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        verify(mWm.mAtmService.mTaskSupervisor).removeTask(
                eq(leafTask),
                /* killProcess= */ eq(true),
                /* removeFromRecents= */ eq(false),
                eq("remove-task-through-hierarchyOp"),
                anyInt(),
                anyInt(),
                any());
        assertThat(mWm.mAtmService.getRecentTasks().getRawTasks().get(0).mTaskId).isEqualTo(
                leafTask.mTaskId);
    }
    private List<Task> getTasksCreatedByOrganizer(DisplayContent dc) {
        final ArrayList<Task> out = new ArrayList<>();
        dc.forAllRootTasks(task -> {
            if (task.mCreatedByOrganizer) {
                out.add(task);
            }
        });
        return out;
    }

    @Test
    public void testBLASTCallbackWithActivityChildren() {
        final Task rootTaskController1 = createRootTask();
        final Task task = createTask(rootTaskController1);
        final WindowState w = createAppWindow(task, TYPE_APPLICATION, "Enlightened Window");

        w.mActivityRecord.setVisibleRequested(true);
        w.mActivityRecord.setVisible(true);

        BLASTSyncEngine bse = new BLASTSyncEngine(mWm);

        BLASTSyncEngine.TransactionReadyListener transactionListener =
                mock(BLASTSyncEngine.TransactionReadyListener.class);

        final int id = bse.startSyncSet(transactionListener, BLAST_TIMEOUT_DURATION, "Test",
                false /* parallel */);
        bse.addToSyncSet(id, task);
        bse.setReady(id);
        bse.onSurfacePlacement();

        // Even though w is invisible (and thus activity isn't waiting on it), activity will
        // continue to wait until it has at-least 1 visible window.
        // Since we have a child window we still shouldn't be done.
        verify(transactionListener, never()).onTransactionReady(anyInt(), any());

        makeWindowVisible(w);
        bse.onSurfacePlacement();
        w.immediatelyNotifyBlastSync();
        bse.onSurfacePlacement();

        verify(transactionListener).onTransactionReady(anyInt(), any());
    }

    private ActivityRecord makePipableActivity() {
        final ActivityRecord record = createActivityRecordWithParentTask(mDisplayContent,
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD);
        record.info.flags |= ActivityInfo.FLAG_SUPPORTS_PICTURE_IN_PICTURE;
        record.setPictureInPictureParams(new PictureInPictureParams.Builder()
                .setAutoEnterEnabled(true).build());
        spyOn(record);
        doReturn(true).when(record).checkEnterPictureInPictureState(any(), anyBoolean());

        record.getTask().setHasBeenVisible(true);
        return record;
    }

    @Test
    @RequiresFlagsDisabled(com.android.wm.shell.Flags.FLAG_ENABLE_PIP2)
    public void testEnterPipParams() {
        final StubOrganizer o = new StubOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        final ActivityRecord record = makePipableActivity();

        final PictureInPictureParams p = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(1, 2)).build();
        assertTrue(mWm.mAtmService.mActivityClientController.enterPictureInPictureMode(
                record.token, p));
        waitUntilHandlersIdle();
        assertNotNull(o.mInfo);
        assertNotNull(o.mInfo.pictureInPictureParams);
    }

    @Test
    @RequiresFlagsDisabled(com.android.wm.shell.Flags.FLAG_ENABLE_PIP2)
    public void testChangePipParams() {
        class ChangeSavingOrganizer extends StubOrganizer {
            RunningTaskInfo mChangedInfo;
            @Override
            public void onTaskInfoChanged(RunningTaskInfo info) {
                mChangedInfo = info;
            }
        }
        ChangeSavingOrganizer o = new ChangeSavingOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);

        final ActivityRecord record = makePipableActivity();
        final PictureInPictureParams p = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(1, 2)).build();
        assertTrue(mWm.mAtmService.mActivityClientController.enterPictureInPictureMode(
                record.token, p));
        waitUntilHandlersIdle();
        assertNotNull(o.mInfo);
        assertNotNull(o.mInfo.pictureInPictureParams);

        // Bypass the quota check, which causes NPE in current test setup.
        if (mWm.mAtmService.mActivityClientController.mSetPipAspectRatioQuotaTracker != null) {
            mWm.mAtmService.mActivityClientController.mSetPipAspectRatioQuotaTracker
                    .setEnabled(false);
        }

        final PictureInPictureParams p2 = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(3, 4)).build();
        mWm.mAtmService.mActivityClientController.setPictureInPictureParams(record.token, p2);
        waitUntilHandlersIdle();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        assertNotNull(o.mChangedInfo);
        assertNotNull(o.mChangedInfo.pictureInPictureParams);
        final Rational ratio = o.mChangedInfo.pictureInPictureParams.getAspectRatio();
        assertEquals(3, ratio.getNumerator());
        assertEquals(4, ratio.getDenominator());
    }

    @Test
    public void testChangeTaskDescription() {
        class ChangeSavingOrganizer extends StubOrganizer {
            RunningTaskInfo mChangedInfo;
            @Override
            public void onTaskInfoChanged(RunningTaskInfo info) {
                mChangedInfo = info;
            }
        }
        ChangeSavingOrganizer o = new ChangeSavingOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);

        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord record = createActivityRecordAndDispatchPendingEvents(task);

        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        record.setTaskDescription(new ActivityManager.TaskDescription("TestDescription"));
        mAtm.mTaskOrganizerController.dispatchPendingEvents();
        assertEquals("TestDescription", o.mChangedInfo.taskDescription.getLabel());
    }

    @Test
    public void testPreventDuplicateAppear() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask, false /* fakeDraw */);

        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        rootTask.setTaskOrganizer(organizer);
        // setHasBeenVisible was already called once by the set-up code.
        rootTask.setHasBeenVisible(true);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(1))
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));

        rootTask.setTaskOrganizer(null);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(1)).onTaskVanished(any());
        rootTask.setTaskOrganizer(organizer);
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(2))
                .onTaskAppeared(any(RunningTaskInfo.class), any(SurfaceControl.class));

        rootTask.removeImmediately();
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(2)).onTaskVanished(any());
    }

    @Test
    public void testInterceptBackPressedOnTaskRoot() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        task.setTaskOrganizer(organizer);
        final ActivityRecord activity = createActivityRecord(rootTask.mDisplayContent, task);

        assertTrue(rootTask.isOrganized());
        assertTrue(task.isOrganized());

        // Verify a back pressed does not call the organizer
        mWm.mAtmService.mActivityClientController.onBackPressed(activity.token,
                new IRequestFinishCallback.Default());
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, never()).onBackOnTaskRoot(any(), anyBoolean(), anyBoolean(),
                anyBoolean());

        // Enable intercepting back
        mWm.mAtmService.mTaskOrganizerController.setInterceptBackPressedOnTaskRoot(
                rootTask.mTaskId, true);

        // Verify now that the back press does call the organizer
        mWm.mAtmService.mActivityClientController.onBackPressed(activity.token,
                new IRequestFinishCallback.Default());
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(1)).onBackOnTaskRoot(any(), anyBoolean(), anyBoolean(),
                anyBoolean());

        // Disable intercepting back
        mWm.mAtmService.mTaskOrganizerController.setInterceptBackPressedOnTaskRoot(
                rootTask.mTaskId, false);

        // Verify now that the back press no longer calls the organizer
        mWm.mAtmService.mActivityClientController.onBackPressed(activity.token,
                new IRequestFinishCallback.Default());
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, times(1)).onBackOnTaskRoot(any(), anyBoolean(), anyBoolean(),
                anyBoolean());
    }

    @Test
    public void testInterceptBackPressedOnTaskRootForUnOrganizedTask() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task unorganizedTask = createTask(rootTask);
        final ActivityRecord activity = createActivityRecord(rootTask.mDisplayContent,
                unorganizedTask);

        assertTrue(rootTask.isOrganized());
        assertFalse(unorganizedTask.isOrganized());

        // Verify a back pressed does not call the organizer
        mWm.mAtmService.mActivityClientController.onBackPressed(activity.token,
                new IRequestFinishCallback.Default());
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, never()).onBackOnTaskRoot(any(), anyBoolean(), anyBoolean(),
                anyBoolean());

        // Enable intercepting back
        mWm.mAtmService.mTaskOrganizerController.setInterceptBackPressedOnTaskRoot(
                rootTask.mTaskId, true);

        // Verify again that the back press does not call the organizer as task is not organized
        mWm.mAtmService.mActivityClientController.onBackPressed(activity.token,
                new IRequestFinishCallback.Default());
        // Ensure events dispatch to organizer.
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, never()).onBackOnTaskRoot(any(), anyBoolean(), anyBoolean(),
                anyBoolean());
    }

    @Test
    public void testBLASTCallbackWithWindows() throws Exception {
        final Task rootTaskController = createRootTask();
        final Task task = createTask(rootTaskController);
        final WindowState w1 = createAppWindow(task, TYPE_APPLICATION, "Enlightened Window 1");
        final WindowState w2 = createAppWindow(task, TYPE_APPLICATION, "Enlightened Window 2");
        makeWindowVisible(w1);
        makeWindowVisible(w2);

        IWindowContainerTransactionCallback mockCallback =
                mock(IWindowContainerTransactionCallback.class);
        int id = mWm.mAtmService.mWindowOrganizerController.startSyncWithOrganizer(mockCallback);
        mWm.mSyncEngine.setSyncMethod(id, BLASTSyncEngine.METHOD_BLAST);

        mWm.mAtmService.mWindowOrganizerController.addToSyncSet(id, task);
        mWm.mAtmService.mWindowOrganizerController.setSyncReady(id);

        // Since we have a window we have to wait for it to draw to finish sync.
        verify(mockCallback, never()).onTransactionReady(anyInt(), any());
        assertTrue(w1.syncNextBuffer());
        assertTrue(w2.syncNextBuffer());

        // Make second (bottom) ready. If we started with the top, since activities fillsParent
        // by default, the sync would be considered finished.
        w2.immediatelyNotifyBlastSync();
        mWm.mSyncEngine.onSurfacePlacement();
        verify(mockCallback, never()).onTransactionReady(anyInt(), any());

        // Both windows are using blast sync, so the top window is still waiting
        assertTrue(w1.syncNextBuffer());
        assertEquals(SYNC_STATE_READY, w2.mSyncState);

        // Once both windows are done, it should finish
        w1.immediatelyNotifyBlastSync();
        mWm.mSyncEngine.onSurfacePlacement();
        verify(mockCallback).onTransactionReady(anyInt(), any());
        assertFalse(w1.syncNextBuffer());
        assertFalse(w2.syncNextBuffer());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ALWAYS_SEQ_ID_LAYOUT)
    public void testNonBLASTWindowSyncWithNoChanges() throws Exception {
        final Task rootTaskController = createRootTask();
        final Task task = createTask(rootTaskController);
        final WindowState w1 = createAppWindow(task, TYPE_APPLICATION, "Enlightened Window 1");
        final WindowState w2 = createAppWindow(task, TYPE_APPLICATION, "Enlightened Window 2");
        makeWindowVisible(w1);
        makeWindowVisible(w2);
        // Simulate window 1 as having no changes (hence no need to redraw)
        w1.mWinAnimator.mDrawState = WindowStateAnimator.HAS_DRAWN;
        w1.setLastConfigReportedToClientForTest(true);

        IWindowContainerTransactionCallback mockCallback =
                mock(IWindowContainerTransactionCallback.class);
        int id = mWm.mAtmService.mWindowOrganizerController.startSyncWithOrganizer(mockCallback);
        mWm.mSyncEngine.setSyncMethod(id, BLASTSyncEngine.METHOD_NONE);

        mWm.mAtmService.mWindowOrganizerController.addToSyncSet(id, task);
        mWm.mAtmService.mWindowOrganizerController.setSyncReady(id);

        verify(mockCallback, never()).onTransactionReady(anyInt(), any());
        assertTrue(w1.syncNextBuffer());
        assertTrue(w2.syncNextBuffer());

        // Make w2 ready and since w1 has no changes, the whole sync should finish.
        w2.immediatelyNotifyBlastSync();
        mWm.mSyncEngine.onSurfacePlacement();
        verify(mockCallback).onTransactionReady(anyInt(), any());
    }

    @Test
    public void testDisplayAreaHiddenTransaction() {
        removeGlobalMinSizeRestriction();

        WindowContainerTransaction trx = new WindowContainerTransaction();

        TaskDisplayArea taskDisplayArea = mDisplayContent.getDefaultTaskDisplayArea();

        trx.setHidden(taskDisplayArea.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(trx);

        taskDisplayArea.forAllTasks(daTask -> {
            assertTrue(daTask.isForceHidden());
        });

        trx.setHidden(taskDisplayArea.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(trx);

        taskDisplayArea.forAllTasks(daTask -> {
            assertFalse(daTask.isForceHidden());
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_SAFE_REGION_LETTERBOXING_V1)
    public void testSetSafeRegionBoundsOnRootTask() {
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
                        .build());
        final Task task1 = createRootTask();
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        WindowContainerTransaction wct = new WindowContainerTransaction();
        Rect safeRegionBounds = new Rect(50, 50, 200, 300);

        wct.setSafeRegionBounds(rootTask.mRemoteToken.toWindowContainerToken(), safeRegionBounds);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertEquals(rootTask.getSafeRegionBounds(), safeRegionBounds);
        assertEquals(task2.getSafeRegionBounds(), safeRegionBounds);
        assertNull(task1.getSafeRegionBounds());
    }

    @Test
    @EnableFlags(Flags.FLAG_SAFE_REGION_LETTERBOXING_V1)
    public void testSetSafeRegionBoundsOnRootTask_resetSafeRegionBounds() {
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
                        .build());
        final Task task1 = createRootTask();
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        WindowContainerTransaction wct = new WindowContainerTransaction();
        Rect safeRegionBounds = new Rect(50, 50, 200, 300);

        wct.setSafeRegionBounds(rootTask.mRemoteToken.toWindowContainerToken(), safeRegionBounds);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertEquals(rootTask.getSafeRegionBounds(), safeRegionBounds);
        assertEquals(task2.getSafeRegionBounds(), safeRegionBounds);
        assertNull(task1.getSafeRegionBounds());

        // Reset safe region bounds on the root task
        wct.setSafeRegionBounds(rootTask.mRemoteToken.toWindowContainerToken(),
                /* safeRegionBounds */null);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertNull(rootTask.getSafeRegionBounds());
        assertNull(task2.getSafeRegionBounds());
        assertNull(task1.getSafeRegionBounds());
    }

    @Test
    public void testSetTaskForceExcludedFromRecents() {
        final Task rootTask = createOrganizerTask(mDisplayContent);
        final Task task = createTaskInRootTask(rootTask, 0 /* userId */);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        final WindowContainerToken token = task.mRemoteToken.toWindowContainerToken();

        wct.setTaskForceExcludedFromRecents(token, true /* forceExcluded */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertTrue(task.isForceExcludedFromRecents());
    }

    @Test
    public void testSetTaskForceExcludedFromRecents_resetsTaskForceExcludedFromRecents() {
        final Task rootTask = createRootTask();
        final Task task = createTaskInRootTask(rootTask, 0 /* userId */);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        final WindowContainerToken token = task.mRemoteToken.toWindowContainerToken();
        wct.setTaskForceExcludedFromRecents(token, true /* forceExcluded */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        // Reset excludedFromRecents on the task.
        wct.setTaskForceExcludedFromRecents(token, false /* forceExcluded */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        assertFalse(task.isForceExcludedFromRecents());
    }

    @Test
    public void testReparentToOrganizedTask() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final Task task1 = createRootTask();
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(task1.mRemoteToken.toWindowContainerToken(),
                rootTask.mRemoteToken.toWindowContainerToken(), true /* onTop */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(task1.isOrganized());
        assertTrue(task2.isOrganized());
    }

    @Test
    public void testAppearDeferThenInfoChange() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        // Flush EVENT_APPEARED.
        mAtm.mTaskOrganizerController.dispatchPendingEvents();

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        final Task task = createTask(rootTask);
        final ActivityRecord record = createActivityRecord(rootTask.mDisplayContent, task);

        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        record.setTaskDescription(new ActivityManager.TaskDescription("TestDescription"));
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_APPEARED, pendingEvents.get(0).mEventType);
        assertEquals("TestDescription",
                pendingEvents.get(0).mTask.getTaskInfo().taskDescription.getLabel());
    }

    @Test
    public void testAppearFailed_ignoreOtherLifecycleCalls() throws RemoteException {
        // Set up a task organizer that throws from onTaskAppeared
        final ITaskOrganizer organizer = createMockOrganizer();
        doThrow(new RemoteException()).when(organizer).onTaskAppeared(any(), any());
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(organizer);

        // Create a task and notify the organizer
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        task.setTaskOrganizer(organizer);
        final ActivityRecord activity = createActivityRecord(rootTask.mDisplayContent, task);
        mAtm.mTaskOrganizerController.dispatchPendingEvents();

        // Ensure that the exception resulted in the task appeared state to be reset and future
        // updates are not sent to it
        assertThat(task.mTaskAppearedSent).isFalse();

        // Ignore subsequent task info changes
        activity.setTaskDescription(new ActivityManager.TaskDescription("TestDescription"));
        mAtm.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, never()).onTaskInfoChanged(any());

        // Ignore subsequent vanished calls
        rootTask.removeImmediately();
        mAtm.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer, never()).onTaskVanished(any());
    }

    @Test
    public void testReorderWithParents() {
        /*
                  default TDA
               ____|______
               |         |
           firstTda    secondTda
               |             |
         firstRootTask    secondRootTask

         */
        final TaskDisplayArea firstTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "FirstTaskDisplayArea",
                FEATURE_VENDOR_FIRST);
        final TaskDisplayArea secondTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "SecondTaskDisplayArea",
                FEATURE_VENDOR_FIRST + 1);
        final Task firstRootTask = firstTaskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final Task secondRootTask = secondTaskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final ActivityRecord firstActivity = new ActivityBuilder(mAtm)
                .setTask(firstRootTask).build();
        final ActivityRecord secondActivity = new ActivityBuilder(mAtm)
                .setTask(secondRootTask).build();
        WindowContainerTransaction wct = new WindowContainerTransaction();

        // Reorder to top
        wct.reorder(firstRootTask.mRemoteToken.toWindowContainerToken(), true /* onTop */,
                true /* includingParents */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        // firstRootTask can only be on the top if its TDA was also reordered to the Top which
        // in-turn ensures that the reorder happened including the parents.
        assertThat(mDisplayContent.getTopRootTask()).isEqualTo(firstRootTask);

        // Reorder to bottom
        wct.reorder(firstRootTask.mRemoteToken.toWindowContainerToken(), false /* onTop */,
                true /* includingParents */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        // firstRootTask can only be on the bottom if its TDA was also reordered to the bottom
        // which in-turn ensures that the reorder happened including the parents.
        assertThat(mDisplayContent.getBottomMostTask()).isEqualTo(firstRootTask);
    }

    @Test
    public void testReorderDisplayArea() {
        /*
                  defaultTda
               ____|______
               |         |
           firstTda    secondTda
               |             |
         firstRootTask    secondRootTask

         */
        final TaskDisplayArea firstTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "FirstTaskDisplayArea",
                FEATURE_VENDOR_FIRST);
        registerDAOrganizer(FEATURE_VENDOR_FIRST);
        final TaskDisplayArea secondTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "SecondTaskDisplayArea",
                FEATURE_VENDOR_FIRST + 1);
        registerDAOrganizer(FEATURE_VENDOR_FIRST + 1);
        final Task firstRootTask = firstTaskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final Task secondRootTask = secondTaskDisplayArea.createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, false /* onTop */);
        final ActivityRecord firstActivity = new ActivityBuilder(mAtm)
                .setTask(firstRootTask).build();
        final ActivityRecord secondActivity = new ActivityBuilder(mAtm)
                .setTask(secondRootTask).build();

        WindowContainerTransaction wct = new WindowContainerTransaction();

        // Reorder to top
        wct.reorder(firstTaskDisplayArea.mRemoteToken.toWindowContainerToken(), true /* onTop */,
                true /* includingParents */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertThat(mDisplayContent.getTopRootTask()).isEqualTo(firstRootTask);

        // Reorder to bottom
        wct.reorder(firstTaskDisplayArea.mRemoteToken.toWindowContainerToken(), false /* onTop */,
                true /* includingParents */);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertThat(mDisplayContent.getBottomMostTask()).isEqualTo(firstRootTask);
    }

    @Test
    public void testReparentToSameRootTask() {
        // Create a parent root task and a child task in that root
        final ITaskOrganizer organizer = registerMockOrganizer();
        Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final Task task1 = createTask(rootTask, false /* fakeDraw */);
        final Task task2 = createTask(rootTask, false /* fakeDraw */);

        // Reparent the child task to the same parent but reorder to the bottom
        WindowContainerTransaction wct1 = new WindowContainerTransaction();
        wct1.reparent(task1.mRemoteToken.toWindowContainerToken(),
                rootTask.mRemoteToken.toWindowContainerToken(),
                true /* onTop */
        );
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct1);
        assertThat(rootTask.getTopMostTask()).isEqualTo(task1);

        // Reparent the child task to the same parent but reorder to the bottom
        WindowContainerTransaction wct2 = new WindowContainerTransaction();
        wct2.reparent(task1.mRemoteToken.toWindowContainerToken(),
                rootTask.mRemoteToken.toWindowContainerToken(),
                false /* onTop */
        );
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct2);
        assertThat(rootTask.getBottomMostTask()).isEqualTo(task1);
    }

    @Test
    public void testReparentDisplayAreaUnsupported() {
        final TaskDisplayArea firstTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "FirstTaskDisplayArea",
                FEATURE_VENDOR_FIRST);
        registerDAOrganizer(FEATURE_VENDOR_FIRST);
        final TaskDisplayArea secondTaskDisplayArea = createTaskDisplayArea(
                mDisplayContent, mRootWindowContainer.mWmService, "SecondTaskDisplayArea",
                FEATURE_VENDOR_FIRST + 1);
        registerDAOrganizer(FEATURE_VENDOR_FIRST + 1);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(firstTaskDisplayArea.mRemoteToken.toWindowContainerToken(),
                secondTaskDisplayArea.mRemoteToken.toWindowContainerToken(),
                true /* onTop */
        );

        assertThrows(UnsupportedOperationException.class, () ->
                mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct)
        );
    }

    @Test
    public void testAppearDeferThenVanish() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        // Flush EVENT_APPEARED.
        mAtm.mTaskOrganizerController.dispatchPendingEvents();

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        final Task task = createTask(rootTask);

        rootTask.removeImmediately();
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(0, pendingEvents.size());
    }

    @Test
    public void testInfoChangeDeferMultiple() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord record = createActivityRecordAndDispatchPendingEvents(task);

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        record.setTaskDescription(new ActivityManager.TaskDescription("TestDescription"));
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_INFO_CHANGED, pendingEvents.get(0).mEventType);
        assertEquals("TestDescription",
                pendingEvents.get(0).mTask.getTaskInfo().taskDescription.getLabel());

        record.setTaskDescription(new ActivityManager.TaskDescription("TestDescription2"));
        waitUntilHandlersIdle();

        pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_INFO_CHANGED, pendingEvents.get(0).mEventType);
        assertEquals("TestDescription2",
                pendingEvents.get(0).mTask.getTaskInfo().taskDescription.getLabel());
    }

    @Test
    public void testInfoChangDeferThenVanish() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord record = createActivityRecordAndDispatchPendingEvents(task);

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        record.setTaskDescription(new ActivityManager.TaskDescription("TestDescription"));

        rootTask.removeImmediately();
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_VANISHED, pendingEvents.get(0).mEventType);
        assertEquals("TestDescription",
                pendingEvents.get(0).mTask.getTaskInfo().taskDescription.getLabel());
    }

    @Test
    public void testVanishDeferThenInfoChange() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        createActivityRecordAndDispatchPendingEvents(task);

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        rootTask.removeImmediately();
        rootTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_VANISHED, pendingEvents.get(0).mEventType);
    }

    @Test
    public void testVanishDeferThenBackOnRoot() {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord record = createActivityRecordAndDispatchPendingEvents(task);

        // Assume layout defer
        mWm.mWindowPlacerLocked.deferLayout();

        rootTask.removeImmediately();
        mWm.mAtmService.mActivityClientController.onBackPressed(record.token,
                new IRequestFinishCallback.Default());
        waitUntilHandlersIdle();

        ArrayList<PendingTaskEvent> pendingEvents = getTaskPendingEvent(organizer, rootTask);
        assertEquals(1, pendingEvents.size());
        assertEquals(PendingTaskEvent.EVENT_VANISHED, pendingEvents.get(0).mEventType);
    }

    private ArrayList<PendingTaskEvent> getTaskPendingEvent(ITaskOrganizer organizer, Task task) {
        ArrayList<PendingTaskEvent> total =
                mWm.mAtmService.mTaskOrganizerController
                        .getTaskOrganizerPendingEvents(organizer.asBinder())
                        .getPendingEventList();
        ArrayList<PendingTaskEvent> result = new ArrayList();

        for (int i = 0; i < total.size(); i++) {
            PendingTaskEvent entry = total.get(i);
            if (entry.mTask.mTaskId == task.mTaskId) {
                result.add(entry);
            }
        }

        return result;
    }

    @Test
    public void testReparentNonResizableTaskToSplitScreen() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE)
                .setScreenOrientation(SCREEN_ORIENTATION_LANDSCAPE)
                .build();
        final Task rootTask = activity.getRootTask();
        rootTask.setResizeMode(activity.info.resizeMode);
        final Task splitPrimaryRootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.reparent(rootTask.mRemoteToken.toWindowContainerToken(),
                splitPrimaryRootTask.mRemoteToken.toWindowContainerToken(), true /* onTop */);

        // Can't reparent non-resizable to split screen
        mAtm.mSupportsNonResizableMultiWindow = -1;
        mAtm.mWindowOrganizerController.applyTransaction(wct);

        assertEquals(rootTask, activity.getRootTask());

        // Allow reparent non-resizable to split screen
        mAtm.mSupportsNonResizableMultiWindow = 1;
        mAtm.mWindowOrganizerController.applyTransaction(wct);

        assertEquals(splitPrimaryRootTask, activity.getRootTask());
    }

    @Test
    public void testSizeCompatModeChangedOnFirstOrganizedTask() throws RemoteException {
        final ITaskOrganizer organizer = registerMockOrganizer();
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord activity = createActivityRecordAndDispatchPendingEvents(task);
        final ArgumentCaptor<RunningTaskInfo> infoCaptor =
                ArgumentCaptor.forClass(RunningTaskInfo.class);

        assertTrue(rootTask.isOrganized());

        doReturn(true).when(activity).inSizeCompatMode();
        doReturn(true).when(activity).isState(RESUMED);

        // Ensure task info show top activity in size compat.
        rootTask.onSizeCompatActivityChanged();
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskInfoChanged(infoCaptor.capture());
        RunningTaskInfo info = infoCaptor.getValue();
        assertEquals(rootTask.mTaskId, info.taskId);
        assertTrue(info.appCompatTaskInfo.isTopActivityInSizeCompat());

        // Ensure task info show top activity that is not visible as not in size compat.
        clearInvocations(organizer);
        doReturn(false).when(activity).isVisible();
        rootTask.onSizeCompatActivityChanged();
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskInfoChanged(infoCaptor.capture());
        info = infoCaptor.getValue();
        assertEquals(rootTask.mTaskId, info.taskId);
        assertFalse(info.appCompatTaskInfo.isTopActivityInSizeCompat());

        // Ensure task info show non size compat top activity as not in size compat.
        clearInvocations(organizer);
        doReturn(true).when(activity).isVisible();
        doReturn(false).when(activity).inSizeCompatMode();
        rootTask.onSizeCompatActivityChanged();
        mWm.mAtmService.mTaskOrganizerController.dispatchPendingEvents();
        verify(organizer).onTaskInfoChanged(infoCaptor.capture());
        info = infoCaptor.getValue();
        assertEquals(rootTask.mTaskId, info.taskId);
        assertFalse(info.appCompatTaskInfo.isTopActivityInSizeCompat());
    }

    @Test
    public void testStartTasksInTransaction() {
        WindowContainerTransaction wct = new WindowContainerTransaction();
        ActivityOptions testOptions = ActivityOptions.makeBasic();
        testOptions.setTransientLaunch();
        wct.startTask(1, null /* options */);
        wct.startTask(2, testOptions.toBundle());
        spyOn(mWm.mAtmService.mTaskSupervisor);
        doReturn(START_CANCELED).when(mWm.mAtmService.mTaskSupervisor).startActivityFromRecents(
                anyInt(), anyInt(), anyInt(), any());
        clearInvocations(mWm.mAtmService);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);

        verify(mWm.mAtmService.mTaskSupervisor, times(1)).startActivityFromRecents(
                anyInt(), anyInt(), eq(1), any());

        final ArgumentCaptor<SafeActivityOptions> optionsCaptor =
                ArgumentCaptor.forClass(SafeActivityOptions.class);
        verify(mWm.mAtmService.mTaskSupervisor, times(1)).startActivityFromRecents(
                anyInt(), anyInt(), eq(2), optionsCaptor.capture());
        assertTrue(optionsCaptor.getValue().getOriginalOptions().getTransientLaunch());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @RequiresFlagsDisabled(com.android.wm.shell.Flags.FLAG_ENABLE_PIP2)
    public void testResumeTopsWhenLeavingPinned() {
        final ActivityRecord home = new ActivityBuilder(mAtm).setTask(
                mRootWindowContainer.getDefaultTaskDisplayArea().getRootHomeTask()).build();
        final Task homeTask = home.getTask();
        final ActivityRecord pipActivity = makePipableActivity();

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setWindowingMode(pipActivity.getTask().mRemoteToken.toWindowContainerToken(),
                WINDOWING_MODE_PINNED);
        clearInvocations(homeTask);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        if (WindowOrganizerController.shouldApplyLifecycleEffectOnPipChange()) {
            verify(homeTask).resumeTopActivityUncheckedLocked(any(), any(), anyBoolean());
        } else {
            verify(homeTask, never()).resumeTopActivityUncheckedLocked(any(), any(), anyBoolean());
        }

        // Undo the effect of legacy logic in RootWindowContainer#moveActivityToPinnedRootTask.
        if (pipActivity.mWaitForEnteringPinnedMode) {
            pipActivity.mWaitForEnteringPinnedMode = false;
            pipActivity.setWindowingMode(WINDOWING_MODE_UNDEFINED);
        }
        assertFalse(pipActivity.isFocusable());

        // The token for the PIP root task may have changed when the task entered PIP mode, so do
        // not reuse the one from above.
        final Task pipTask = pipActivity.getTask();
        final WindowContainerToken newToken = pipTask.mRemoteToken.toWindowContainerToken();
        t.setWindowingMode(newToken, WINDOWING_MODE_FULLSCREEN);
        clearInvocations(pipTask);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue(pipActivity.isFocusable());
        verify(pipTask).resumeTopActivityUncheckedLocked(any(), any(), anyBoolean());
    }

    @Test
    public void testSetAlwaysOnTop() {
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        testSetAlwaysOnTop(rootTask);

        final DisplayArea displayArea = mDisplayContent.getDefaultTaskDisplayArea();
        displayArea.setWindowingMode(WINDOWING_MODE_FREEFORM);
        testSetAlwaysOnTop(displayArea);
    }

    @Test
    public void testSetPreserveLeafTaskIfRelaunch() {
        registerMockOrganizer();
        final Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        final WindowContainerToken token = rootTask.mRemoteToken.toWindowContainerToken();

        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.setPreserveLeafTaskIfRelaunch(token, true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertTrue(rootTask.mPreserveLeafTaskIfRelaunch);

        wct.setPreserveLeafTaskIfRelaunch(token, false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertFalse(rootTask.mPreserveLeafTaskIfRelaunch);
    }

    @Test
    public void testSetPreserveLeafTaskIfRelaunch_reparentLeafTaskEnabled_throwsException() {
        registerMockOrganizer();
        final Task rootTask = mWm.mAtmService.mTaskOrganizerController.createTaskInner(
                new TaskCreationParams.Builder()
                        .setDisplayId(mDisplayContent.getDisplayId())
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());
        rootTask.setReparentLeafTaskIfRelaunch(true);
        final WindowContainerToken token = rootTask.mRemoteToken.toWindowContainerToken();

        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.setPreserveLeafTaskIfRelaunch(token, true);
        assertThrows(IllegalArgumentException.class, () ->
                mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct));
    }

    @Test
    public void testConfigurationsAreEqualForOrganizer() {
        Configuration config1 = new Configuration();
        config1.smallestScreenWidthDp = 300;
        config1.uiMode = UI_MODE_NIGHT_YES;

        Configuration config2 = new Configuration(config1);
        config2.uiMode = UI_MODE_NIGHT_NO;

        Configuration config3 = new Configuration(config1);
        config3.smallestScreenWidthDp = 500;

        // Should be equal for non-controllable configuration changes.
        assertTrue(WindowOrganizerController.configurationsAreEqualForOrganizer(config1, config2));

        // Should be unequal for non-controllable configuration changes if the organizer is
        // interested in that change.
        assertFalse(WindowOrganizerController.configurationsAreEqualForOrganizer(
                config1, config2, CONFIG_UI_MODE));

        // Should be unequal for controllable configuration changes.
        assertFalse(WindowOrganizerController.configurationsAreEqualForOrganizer(config1, config3));
    }

    @Test
    public void testBoundsChange_fillsParent_effectsLifecycle() {
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task1 = createTask(rootTask, false /* fakeDraw */);
        task1.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect(10, 10, 300, 300));
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        task2.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect(20, 20, 310, 310));

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setBounds(task2.mRemoteToken.toWindowContainerToken(), new Rect());
        clearInvocations(mRootWindowContainer);

        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        verify(mRootWindowContainer).ensureActivitiesVisible();
    }


    @Test
    public void testBoundsChange_stopsFillingParent_effectsLifecycle() {
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task1 = createTask(rootTask, false /* fakeDraw */);
        task1.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect(10, 10, 300, 300));
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        task2.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect());

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setBounds(task2.mRemoteToken.toWindowContainerToken(), new Rect(20, 20, 310, 310));
        clearInvocations(mRootWindowContainer);

        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        verify(mRootWindowContainer).ensureActivitiesVisible();
    }

    @Test
    public void testBoundsChange_noFillingParentChange_doesNotEffectLifecycle() {
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        final Task task1 = createTask(rootTask, false /* fakeDraw */);
        task1.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect(10, 10, 300, 300));
        final Task task2 = createTask(rootTask, false /* fakeDraw */);
        task2.getRequestedOverrideConfiguration().windowConfiguration
                .setBounds(new Rect(20, 20, 310, 310));

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setBounds(task2.mRemoteToken.toWindowContainerToken(), new Rect(30, 30, 320, 320));
        clearInvocations(mRootWindowContainer);

        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        verify(mRootWindowContainer, never()).ensureActivitiesVisible();
    }

    @Test
    public void testCreateTask_setParentContainer_inRootTask() {
        registerMockOrganizer();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreatedByOrganizer(true).build();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setParentContainer(rootTask.mRemoteToken.toWindowContainerToken())
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);
        assertEquals(params.getLaunchCookie(), newTask.mLaunchCookie);
        assertEquals(rootTask, newTask.getParent());
    }

    @Test
    public void testCreateTask_setParentContainer_inTaskDisplayArea() {
        registerMockOrganizer();
        final TaskDisplayArea tda = createTaskDisplayArea(mDisplayContent, mWm, "test", 1000);
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setParentContainer(tda.mRemoteToken.toWindowContainerToken())
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);
        assertEquals(params.getLaunchCookie(), newTask.mLaunchCookie);
        assertEquals(tda, newTask.getParent());
    }

    @Test
    public void testCreateTask_setParentContainer_inRootTaskOfNonDefaultDisplay() {
        registerMockOrganizer();
        final DisplayContent dc = createNewDisplay();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setDisplay(dc)
                .setCreatedByOrganizer(true)
                .build();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setDisplayId(dc.mDisplayId)
                .setParentContainer(rootTask.mRemoteToken.toWindowContainerToken())
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);
        assertEquals(params.getLaunchCookie(), newTask.mLaunchCookie);
        assertEquals(rootTask, newTask.getParent());
    }

    @Test
    public void testCreateTask_setParentContainer_inValidRootTask() {
        registerMockOrganizer();
        final Task rootTask = new TaskBuilder(mSupervisor).setCreatedByOrganizer(false).build();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setParentContainer(rootTask.mRemoteToken.toWindowContainerToken())
                .build();

        assertNull(mWm.mAtmService.mTaskOrganizerController.createTask(params));
    }

    @Test
    public void testCreateTask_setParentContainer_unmatchedDisplay() {
        registerMockOrganizer();
        final DisplayContent dc = createNewDisplay();
        final Task rootTask = new TaskBuilder(mSupervisor)
                .setDisplay(dc)
                .setCreatedByOrganizer(true)
                .build();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setDisplayId(mDisplayContent.mDisplayId) // Not the same as the rootTask's display
                .setParentContainer(rootTask.mRemoteToken.toWindowContainerToken())
                .build();

        assertNull(mWm.mAtmService.mTaskOrganizerController.createTask(params));
    }

    @Test
    public void testCreateTask_setVisibilityBarrier() {
        registerMockOrganizer();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setVisibilityBarrier(true)
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);
        assertEquals(params.getLaunchCookie(), newTask.mLaunchCookie);
        assertTrue(newTask.isVisibilityBarrier());
    }

    @Test
    public void testCreateTask_setForceLeafTasksNonOccluding() {
        registerMockOrganizer();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setTaskPropertiesRequest(
                        new TaskPropertiesRequest().setForceLeafTasksNonOccluding(true))
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);
        assertEquals(params.getLaunchCookie(), newTask.mLaunchCookie);
        assertTrue(newTask.isForceLeafTasksNonOccluding());
    }

    @Test
    public void testCreateTask_setTaskProperties() {
        registerMockOrganizer();
        final TaskCreationParams params = new TaskCreationParams.Builder()
                .setTaskPropertiesRequest(
                        new TaskPropertiesRequest()
                                .setReparentLeafTaskIfRelaunchFromHome(true)
                                .setDisallowOverrideWindowingModeForChildren(true)
                                .setPreserveLeafTaskIfRelaunch(true)
                                .setTaskForceExcludedFromRecents(true)
                                .setDisablePip(true)
                                .setDisableLaunchAdjacent(true)
                                .setForceTranslucent(true))
                .build();

        final TaskAppearedInfo taskAppearedInfo =
                mWm.mAtmService.mTaskOrganizerController.createTask(params);

        assertNotNull(taskAppearedInfo);
        final WindowContainerToken token = taskAppearedInfo.getTaskInfo().getToken();
        assertNotNull(fromBinder(token.asBinder()));
        final Task newTask = fromBinder(token.asBinder()).asTask();
        assertNotNull(newTask);

        assertTrue(newTask.mReparentLeafTaskIfRelaunchFromHome);
        assertTrue(newTask.mPreserveLeafTaskIfRelaunch);
        assertTrue(newTask.isForceExcludedFromRecents());
        assertTrue(newTask.isDisablePip());
        assertTrue(newTask.isLaunchAdjacentDisabled());
        assertTrue(newTask.isForceTranslucent());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTaskPropertiesRequest_setForceOpaque_conflict() {
        new TaskPropertiesRequest().setForceTranslucent(true).setForceOpaque(true);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTaskPropertiesRequest_setForceTranslucent_conflict() {
        new TaskPropertiesRequest().setForceOpaque(true).setForceTranslucent(true);
    }

    @Test(expected = UnsupportedOperationException.class)
    @DisableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testTaskPropertiesRequest_setCanLeafTasksResizeFreely_flagDisabled() {
        new TaskPropertiesRequest().setCanLeafTasksResizeFreely(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testTaskPropertiesRequest_setCanLeafTasksResizeFreely_flagEnabled() {
        final TaskPropertiesRequest request = new TaskPropertiesRequest()
                .setCanLeafTasksResizeFreely(true);
        assertTrue(request.canLeafTasksResizeFreely());
    }

    @Test(expected = UnsupportedOperationException.class)
    @DisableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testTaskPropertiesRequest_setIsTaskMoveAllowed_flagDisabled() {
        new TaskPropertiesRequest().setIsTaskMoveAllowed(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testTaskPropertiesRequest_setIsTaskMoveAllowed_flagEnabled() {
        final TaskPropertiesRequest request = new TaskPropertiesRequest()
                .setIsTaskMoveAllowed(true);
        assertTrue(request.isTaskMoveAllowed());
    }

    @Test
    public void testBoundsChange_withWindowingModeChange_resetLeafTaskBoundsFromOptions() {
        final Task task = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        task.setBoundsWithSource(new Rect(10, 10, 300, 300), /* fromActivityOptions= */ true);
        assertTrue(task.getTaskInfo().leafTaskBoundsFromOptions);

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setWindowingMode(task.mRemoteToken.toWindowContainerToken(), WINDOWING_MODE_FULLSCREEN);
        t.setBounds(task.mRemoteToken.toWindowContainerToken(), new Rect());
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        assertFalse(task.getTaskInfo().leafTaskBoundsFromOptions);
    }

    @Test
    public void testBoundsChange_withoutWindowingModeChange_resetLeafTaskBoundsFromOptions() {
        final Task task = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_FREEFORM).build();
        task.setBoundsWithSource(new Rect(10, 10, 300, 300), /* fromActivityOptions= */ true);
        assertTrue(task.getTaskInfo().leafTaskBoundsFromOptions);

        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setBounds(task.mRemoteToken.toWindowContainerToken(), new Rect(20, 10, 300, 300));
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);

        assertFalse(task.getTaskInfo().leafTaskBoundsFromOptions);
    }

    private void testSetAlwaysOnTop(WindowContainer wc) {
        final WindowContainerTransaction t = new WindowContainerTransaction();
        t.setAlwaysOnTop(wc.mRemoteToken.toWindowContainerToken(), true);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertTrue(wc.isAlwaysOnTop());

        t.setAlwaysOnTop(wc.mRemoteToken.toWindowContainerToken(), false);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(t);
        assertFalse(wc.isAlwaysOnTop());
    }

    private ActivityRecord createActivityRecordAndDispatchPendingEvents(Task task) {
        final ActivityRecord record = createActivityRecord(task);
        // Flush EVENT_APPEARED.
        mAtm.mTaskOrganizerController.dispatchPendingEvents();
        return record;
    }

    /**
     * Verifies that task vanished is called for a specific task.
     */
    private void assertTaskVanished(ITaskOrganizer organizer, boolean expectVanished, Task... tasks)
            throws RemoteException {
        ArgumentCaptor<RunningTaskInfo> arg = ArgumentCaptor.forClass(RunningTaskInfo.class);
        verify(organizer, atLeastOnce()).onTaskVanished(arg.capture());
        List<RunningTaskInfo> taskInfos = arg.getAllValues();

        HashSet<Integer> vanishedTaskIds = new HashSet<>();
        for (int i = 0; i < taskInfos.size(); i++) {
            vanishedTaskIds.add(taskInfos.get(i).taskId);
        }
        HashSet<Integer> taskIds = new HashSet<>();
        for (int i = 0; i < tasks.length; i++) {
            taskIds.add(tasks[i].mTaskId);
        }

        assertTrue(expectVanished
                ? vanishedTaskIds.containsAll(taskIds)
                : !vanishedTaskIds.removeAll(taskIds));
    }

    private void assertContainsTasks(List<TaskAppearedInfo> taskInfos, Task... expectedTasks) {
        HashSet<Integer> taskIds = new HashSet<>();
        for (int i = 0; i < taskInfos.size(); i++) {
            taskIds.add(taskInfos.get(i).getTaskInfo().taskId);
        }
        for (int i = 0; i < expectedTasks.length; i++) {
            assertTrue(taskIds.contains(expectedTasks[i].mTaskId));
        }
    }

    @NonNull
    @Test
    public void testRestartTaskProcessIfVisible() {
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setTask(task).build();
        final ActivityRecord activity2 = new ActivityBuilder(mAtm).setTask(task).build();

        spyOn(activity1);
        spyOn(activity2);
        // activity1 is at the bottom, activity2 is at the top.
        doReturn(true).when(activity1).attachedToProcess();
        doReturn(true).when(activity2).attachedToProcess();
        activity1.setVisibleRequested(true);
        activity2.setVisibleRequested(true);
        activity1.setState(RESUMED, "test");
        activity2.setState(RESUMED, "test");

        mWm.mAtmService.mTaskOrganizerController.restartTaskProcessIfVisible(
                task.mRemoteToken.toWindowContainerToken());

        assertEquals(RESTARTING_PROCESS, activity2.getState());
        verify(activity1).resetCompatConfiguration();
        verify(activity2).resetCompatConfiguration();
        verify(activity2).restartProcessIfVisible();
    }

    @Test
    public void testRestartTaskProcessIfVisible_nullTopActivity() {
        final Task rootTask = createRootTask();
        final Task task = createTask(rootTask);
        final ActivityRecord activity1 = new ActivityBuilder(mAtm).setTask(task).build();
        spyOn(activity1);
        activity1.finishing = true;

        mWm.mAtmService.mTaskOrganizerController.restartTaskProcessIfVisible(
                task.mRemoteToken.toWindowContainerToken());

        verify(activity1, never()).resetCompatConfiguration();
        verify(activity1, never()).restartProcessIfVisible();
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void focusTopTask_applyTransaction_collectsTopTask() {
        registerTestTransitionPlayer();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final Transition transition = mWm.mAtmService.getTransitionController()
                .createTransition(WindowManager.TRANSIT_OPEN);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.focusTopTask(mDisplayContent.mDisplayId);

        mWm.mAtmService.mWindowOrganizerController.startTransition(transition.getToken(), wct);

        assertTrue(transition.mParticipants.contains(task));
    }

    private TaskFragmentOrganizer createTaskFragmentOrganizer(
            @NonNull WindowContainerTransaction t, boolean isSystemOrganizer) {
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        final ITaskFragmentOrganizer organizerInterface =
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder());
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()),
                isSystemOrganizer);
        t.setTaskFragmentOrganizer(organizerInterface);

        return organizer;
    }
}
