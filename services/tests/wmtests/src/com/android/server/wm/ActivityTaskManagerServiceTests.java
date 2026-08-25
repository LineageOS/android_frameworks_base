/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING;
import static android.content.pm.ActivityInfo.PERSIST_ACROSS_REBOOTS;
import static android.content.pm.ActivityInfo.RESIZE_MODE_RESIZEABLE;
import static android.content.pm.ActivityInfo.RESIZE_MODE_UNRESIZEABLE;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.view.WindowManager.TRANSIT_TO_FRONT;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE;
import static com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;
import static com.android.server.wm.ActivityInterceptorCallback.MAINLINE_FIRST_ORDERED_ID;
import static com.android.server.wm.ActivityInterceptorCallback.SYSTEM_FIRST_ORDERED_ID;
import static com.android.server.wm.ActivityInterceptorCallback.SYSTEM_LAST_ORDERED_ID;
import static com.android.server.wm.ActivityRecord.State.PAUSED;
import static com.android.server.wm.ActivityRecord.State.PAUSING;
import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.ActivityRecord.State.STOPPING;
import static com.android.window.flags.Flags.FLAG_DEPRECATE_ACTIVITY_EMBEDDING_PERMISSION;
import static com.android.window.flags.Flags.FLAG_ENABLE_RECENTS_WITH_ALWAYS_ON_TOP_TASKS_BUGFIX;
import static com.android.window.flags.Flags.FLAG_ENABLE_SYS_DECORS_CALLBACKS_VIA_WM;
import static com.android.window.flags.Flags.FLAG_SHELL_CONTROLLED_LAUNCH_PARAMS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManager.TaskDescription;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.AppGlobals;
import android.app.ApplicationExitInfo;
import android.app.HandoffActivityData;
import android.app.HandoffActivityParams;
import android.app.HandoffFailureCode;
import android.app.IAppTask;
import android.app.IApplicationThread;
import android.app.IHandoffTaskDataReceiver;
import android.app.PictureInPictureParams;
import android.app.PictureInPictureUiState;
import android.app.ProfilerInfo;
import android.app.servertransaction.ClientTransactionItem;
import android.app.servertransaction.EnterPipRequestedItem;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.PowerManagerInternal;
import android.os.Process;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.IDisplayWindowListener;
import android.view.WindowManager;

import androidx.test.filters.MediumTest;

import com.android.server.LocalServices;
import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.wm.utils.StubOrganizer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tests for the {@link ActivityTaskManagerService} class.
 *
 * Build/Install/Run:
 *  atest WmTests:ActivityTaskManagerServiceTests
 */
@Presubmit
@MediumTest
@RunWith(WindowTestRunner.class)
public class ActivityTaskManagerServiceTests extends WindowTestsBase {

    private static final String DEFAULT_PACKAGE_NAME = "my.application.package";
    private static final int DEFAULT_USER_ID = 100;
    private static final int TEST_UID = 10000;
    private static final int TEST_PID = 12345;
    private static final int TEST_DEVICE_ID = 123;
    private static final int TEST_ANOTHER_DEVICE_ID = 456;

    private static class TestDisplayWindowListenerBase extends IDisplayWindowListener.Stub {
        @Override
        public void onDisplayAdded(int displayId) {}

        @Override
        public void onDisplayConfigurationChanged(int displayId, Configuration newConfig) {}

        @Override
        public void onDisplayRemoved(int displayId) {}

        @Override
        public void onFixedRotationStarted(int displayId, int newRotation) {}

        @Override
        public void onFixedRotationFinished(int displayId) {}

        @Override
        public void onKeepClearAreasChanged(int displayId, List<Rect> restricted,
                List<Rect> unrestricted) {}

        @Override
        public void onDesktopModeEligibleChanged(int displayId) {}

        @Override
        public void onDisplayAddSystemDecorations(int displayId) {}

        @Override
        public void onDisplayRemoveSystemDecorations(int displayId) {}

        @Override
        public void onDisplayAnimationsDisabledChanged(int displayId, boolean disabled) {}
    }

    private static class TestHandoffTaskDataReceiver extends IHandoffTaskDataReceiver.Stub {

        private final List<Integer> receivedTaskIds = new ArrayList<>();
        private final List<List<HandoffActivityData>> receivedHandoffActivityData =
                new ArrayList<>();
        private final List<Integer> receivedErrorCodes = new ArrayList<>();

        @Override
        public void onHandoffTaskDataRequestSucceeded(
            int taskId,
            List<HandoffActivityData> handoffActivityData
        ) {
            receivedTaskIds.add(taskId);
            receivedHandoffActivityData.add(handoffActivityData);
        }

        @Override
        public void onHandoffTaskDataRequestFailed(int taskId, int errorCode) {
            receivedTaskIds.add(taskId);
            receivedErrorCodes.add(errorCode);
        }

        public void verifySucceeded(
            int expectedTaskId,
            HandoffActivityData expectedHandoffActivityData) {
            assertEquals(receivedTaskIds.size(), 1);
            assertEquals((int) receivedTaskIds.get(0), expectedTaskId);
            assertEquals(receivedHandoffActivityData.size(), 1);
            assertEquals(receivedHandoffActivityData.get(0).size(), 1);
            assertEquals(receivedHandoffActivityData.get(0).get(0), expectedHandoffActivityData);
        }

        public void verifyFailed(int expectedTaskId, int expectedErrorCode) {
            assertEquals(receivedTaskIds.size(), 1);
            assertEquals((int) receivedTaskIds.get(0), expectedTaskId);
            assertEquals(receivedErrorCodes.size(), 1);
            assertEquals((int) receivedErrorCodes.get(0), expectedErrorCode);
        }
    }

    @Before
    public void setUp() throws Exception {
        setBooted(mAtm);
        // Because the booted state is set, avoid starting real home if there is no task.
        doReturn(false).when(mRootWindowContainer).resumeHomeActivity(any(), anyString(), any());
    }

    /** Verify that activity is finished correctly upon request. */
    @Test
    public void testActivityFinish() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        assertTrue("Activity must be finished", mAtm.mActivityClientController.finishActivity(
                activity.token, 0 /* resultCode */, null /* resultData */,
                Activity.DONT_FINISH_TASK_WITH_ACTIVITY));
        assertTrue(activity.finishing);

        assertTrue("Duplicate activity finish request must also return 'true'",
                mAtm.mActivityClientController.finishActivity(activity.token, 0 /* resultCode */,
                        null /* resultData */, Activity.DONT_FINISH_TASK_WITH_ACTIVITY));
    }

    @Test
    public void testOnPictureInPictureRequested() throws RemoteException {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        final ClientLifecycleManager mockLifecycleManager = mock(ClientLifecycleManager.class);
        doReturn(mockLifecycleManager).when(mAtm).getLifecycleManager();
        doReturn(true).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        clearInvocations(mClientLifecycleManager);

        mAtm.mActivityClientController.requestPictureInPictureMode(activity);

        final ArgumentCaptor<ClientTransactionItem> clientTransactionItemCaptor =
                ArgumentCaptor.forClass(ClientTransactionItem.class);
        verify(mockLifecycleManager).scheduleTransactionItem(any(),
                clientTransactionItemCaptor.capture());
        final ClientTransactionItem transactionItem = clientTransactionItemCaptor.getValue();
        // Check that only an enter pip request item callback was scheduled.
        assertTrue(transactionItem instanceof EnterPipRequestedItem);
    }

    @Test
    public void testOnPictureInPictureRequested_cannotEnterPip() throws RemoteException {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        doReturn(false).when(activity).inPinnedWindowingMode();
        doReturn(false).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        clearInvocations(mClientLifecycleManager);

        mAtm.mActivityClientController.requestPictureInPictureMode(activity);

        verify(mClientLifecycleManager, never()).scheduleTransactionItem(any(), any());
    }

    @Test
    public void testOnPictureInPictureRequested_alreadyInPIPMode() throws RemoteException {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        doReturn(true).when(activity).inPinnedWindowingMode();
        clearInvocations(mClientLifecycleManager);

        mAtm.mActivityClientController.requestPictureInPictureMode(activity);

        verify(mClientLifecycleManager, never()).scheduleTransactionItem(any(), any());
    }

    @Test
    @DisableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testAddHandoffEnablementListener_doesNotNotifyIfFlagDisabled() {
        ActivityTaskManagerInternal.HandoffEnablementListener handoffEnablementListener =
                mock(ActivityTaskManagerInternal.HandoffEnablementListener.class);
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        mAtm.getAtmInternal().registerHandoffEnablementListener(handoffEnablementListener);
        setHandoffEnabled(activity, true, null);
        verify(handoffEnablementListener, never())
            .onHandoffEnabledChanged(activity.getRootTaskId(), true);
        setHandoffEnabled(activity, false, null);
        verify(handoffEnablementListener, never())
            .onHandoffEnabledChanged(activity.getRootTaskId(), false);
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testRegisterHandoffEnablementListener_notifiesListenerOnChange() {
        ActivityTaskManagerInternal.HandoffEnablementListener handoffEnablementListener =
                mock(ActivityTaskManagerInternal.HandoffEnablementListener.class);
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        mAtm.getAtmInternal().registerHandoffEnablementListener(handoffEnablementListener);
        setHandoffEnabled(activity, true, null);
        verify(handoffEnablementListener)
            .onHandoffEnabledChanged(anyInt(), anyBoolean());
        setHandoffEnabled(activity, false, null);
        verify(handoffEnablementListener)
            .onHandoffEnabledChanged(activity.getRootTaskId(), false);
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testUnregisterHandoffEnablementListener_doesNotNotifyListenerOnChange() {
        ActivityTaskManagerInternal.HandoffEnablementListener handoffEnablementListener =
                mock(ActivityTaskManagerInternal.HandoffEnablementListener.class);
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        mAtm.getAtmInternal().registerHandoffEnablementListener(handoffEnablementListener);
        mAtm.getAtmInternal().unregisterHandoffEnablementListener(handoffEnablementListener);
        setHandoffEnabled(activity, true, null);
        verify(handoffEnablementListener, never())
            .onHandoffEnabledChanged(activity.getRootTaskId(), true);
        setHandoffEnabled(activity, false, null);
        verify(handoffEnablementListener, never())
            .onHandoffEnabledChanged(activity.getRootTaskId(), false);
    }

    @Test
    @DisableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testIsHandoffEnabledForTask_returnsFalseIfFlagDisabled() {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(true).when(activity).isHandoffEnabled();
        assertFalse(mAtm.getAtmInternal().isHandoffEnabledForTask(task.getRootTaskId()));
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testIsHandoffEnabledForTask_returnsTrueIfHandoffEnabled() {
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        setHandoffEnabled(activity, true, null);
        assertTrue(mAtm.getAtmInternal().isHandoffEnabledForTask(task.getRootTaskId()));
        setHandoffEnabled(activity, false, null);
        assertFalse(mAtm.getAtmInternal().isHandoffEnabledForTask(task.getRootTaskId()));
    }

    private void setHandoffEnabled(
        ActivityRecord r, boolean enabled, HandoffActivityParams handoffActivityParams) {
        r.setHandoffEnabled(enabled, handoffActivityParams);
        // HandoffEnablementListener#onHandoffEnabledChanged runs on handler.
        waitHandlerIdle(mAtm.mH);
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testIsHandoffEnabledForTask_returnsFalseIfNoSuchTask() {
        assertFalse(mAtm.getAtmInternal().isHandoffEnabledForTask(1000));
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testGetHandoffActivityParamsForTask_returnsNullIfNoSuchTask() {
        assertNull(mAtm.getAtmInternal().getHandoffActivityParamsForTask(1000));
    }

    @Test
    @DisableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testGetHandoffActivityParamsForTask_returnsNullIfFlagDisabled() {
        HandoffActivityParams handoffActivityParams =
        new HandoffActivityParams.Builder()
                .build();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        setHandoffActivityParams(activity, handoffActivityParams);

        HandoffActivityParams result = mAtm
            .getAtmInternal()
            .getHandoffActivityParamsForTask(task.getRootTaskId());
        assertNull(result);
    }

    @Test
    public void testGetHandoffActivityParamsForTask_returnsNullIfHandoffDisabled() {
        HandoffActivityParams params = new HandoffActivityParams.Builder().build();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        activity.setHandoffEnabled(false, params);
        // HandoffEnablementListener#onHandoffEnabledChanged runs on handler.
        waitHandlerIdle(mAtm.mH);

        HandoffActivityParams result = mAtm
            .getAtmInternal()
            .getHandoffActivityParamsForTask(task.getRootTaskId());
        assertNull(result);
    }

    @Test
    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testGetHandoffActivityParamsForTask_returnsSpecifiedOptions() {
        HandoffActivityParams params = new HandoffActivityParams.Builder().build();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        setHandoffActivityParams(activity, params);

        assertEquals(
            params,
            mAtm.getAtmInternal().getHandoffActivityParamsForTask(
                task.getRootTaskId()));
    }

    private void setHandoffActivityParams(
            ActivityRecord r,
            HandoffActivityParams handoffActivityParams) {
        r.setHandoffEnabled(true, handoffActivityParams);
        // HandoffEnablementListener#onHandoffEnabledChanged runs on handler.
        waitHandlerIdle(mAtm.mH);
    }

    @Test
    @DisableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    public void testRequestHandoffTaskData_failsIfFlagDisabled() {
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        // Verify that the result code is failure.
        receiver.verifyFailed(task.getRootTaskId(),
                HandoffFailureCode.HANDOFF_FAILURE_UNSUPPORTED_DEVICE);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsIfNoTaskWithId() {
        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(0 /* taskId */, receiver);

        // Verify that the result code is failure.
        receiver.verifyFailed(0, HandoffFailureCode.HANDOFF_FAILURE_UNKNOWN_TASK);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsIfNoActivityInTask() {
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor).build();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        // Verify that the result code is failure.
        receiver.verifyFailed(
            task.getRootTaskId(),
            HandoffFailureCode.HANDOFF_FAILURE_EMPTY_TASK);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsIfHandoffDisabledForActivity() {
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(false).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        // Verify that the result code is failure.
        receiver.verifyFailed(
            task.getRootTaskId(),
            HandoffFailureCode.HANDOFF_FAILURE_UNSUPPORTED_TASK);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_succeedsWithActivityInForeground()
        throws Exception{
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor)
                              .setComponent(new ComponentName("pkg", "cls"))
                              .setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(true).when(activity).attachedToProcess();
        doReturn(true).when(activity).isState(RESUMED);
        WindowProcessController mockWindowProcessController = mock(WindowProcessController.class);
        activity.app = mockWindowProcessController;
        IApplicationThread mockThread = mock(IApplicationThread.class);
        doReturn(mockThread).when(mockWindowProcessController).getThread();
        doReturn(true).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        ArgumentCaptor<IBinder> requestTokenCaptor = ArgumentCaptor.forClass(IBinder.class);
        ArgumentCaptor<List<IBinder>> activityTokenCaptor = ArgumentCaptor.forClass(List.class);
        verify(mockThread).requestHandoffActivityData(
            requestTokenCaptor.capture(),
            activityTokenCaptor.capture());

        // Finish the request
        HandoffActivityData handoffActivityData
            = new HandoffActivityData.Builder(new ComponentName("pkg", "cls"))
                .build();

        mAtm.reportHandoffActivityData(
            requestTokenCaptor.getValue(),
            List.of(handoffActivityData));

        // Verify that the result code is success.
        receiver.verifySucceeded(task.getRootTaskId(), handoffActivityData);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_succeedsWithActivityInBackground()
        throws Exception{
        // Create a test task.
        final HandoffActivityData handoffActivityData
            = new HandoffActivityData.Builder(new ComponentName("pkg", "cls"))
                .build();
        final Task task = new TaskBuilder(mSupervisor)
                         .setComponent(new ComponentName("pkg", "cls"))
                         .setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(false).when(activity).attachedToProcess();
        doReturn(handoffActivityData).when(activity).getHandoffActivityData();
        doReturn(false).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        final TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        // Verify that the result code is success.
        receiver.verifySucceeded(task.getRootTaskId(), handoffActivityData);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_succeedsWhenPassingURL()
        throws Exception{
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor)
                              .setComponent(new ComponentName("pkg", "cls"))
                              .setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(true).when(activity).attachedToProcess();
        doReturn(true).when(activity).isState(RESUMED);
        WindowProcessController mockWindowProcessController = mock(WindowProcessController.class);
        activity.app = mockWindowProcessController;
        IApplicationThread mockThread = mock(IApplicationThread.class);
        doReturn(mockThread).when(mockWindowProcessController).getThread();
        doReturn(true).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        ArgumentCaptor<IBinder> requestTokenCaptor = ArgumentCaptor.forClass(IBinder.class);
        ArgumentCaptor<List<IBinder>> activityTokenCaptor = ArgumentCaptor.forClass(List.class);
        verify(mockThread).requestHandoffActivityData(
            requestTokenCaptor.capture(),
            activityTokenCaptor.capture());

        // Finish the request
        HandoffActivityData handoffActivityData
            = HandoffActivityData.createWebHandoff(Uri.parse("https://www.google.com"));

        mAtm.reportHandoffActivityData(
            requestTokenCaptor.getValue(),
            List.of(handoffActivityData));

        // Verify that the result code is success.
        receiver.verifySucceeded(task.getRootTaskId(), handoffActivityData);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsIfNoDataReturned()
        throws Exception{
        // Create a test task.
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(true).when(activity).attachedToProcess();
        WindowProcessController mockWindowProcessController = mock(WindowProcessController.class);
        activity.app = mockWindowProcessController;
        IApplicationThread mockThread = mock(IApplicationThread.class);
        doReturn(mockThread).when(mockWindowProcessController).getThread();
        doReturn(true).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();
        doReturn(true).when(activity).isState(RESUMED);

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        ArgumentCaptor<IBinder> requestTokenCaptor = ArgumentCaptor.forClass(IBinder.class);
        ArgumentCaptor<List<IBinder>> activityTokenCaptor
            = ArgumentCaptor.forClass(List.class);
        verify(mockThread).requestHandoffActivityData(
            requestTokenCaptor.capture(),
            activityTokenCaptor.capture());

        // Finish the request
        List<HandoffActivityData> handoffActivityDataList = new ArrayList<>();
        handoffActivityDataList.add(null);
        mAtm.reportHandoffActivityData(
            requestTokenCaptor.getValue(),
            handoffActivityDataList);

        // Verify that the result code is failure.
        receiver.verifyFailed(
            task.getRootTaskId(),
            HandoffFailureCode.HANDOFF_FAILURE_APP_DID_NOT_REPORT_HANDOFF_DATA);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsMismatchedComponentNameInBacground()
            throws Exception {
        // Create a test task.
        final ComponentName generatingComponent =
                new ComponentName("com.example.generating", "TestActivity");
        final Task task = new TaskBuilder(mSupervisor)
                            .setComponent(generatingComponent)
                            .setCreateActivity(true)
                            .build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();

        // Create HandoffActivityData with a different package name
        final HandoffActivityData handoffActivityData = new HandoffActivityData.Builder(
                new ComponentName("com.example.different", "SomeActivity")).build();

        doReturn(false).when(activity).attachedToProcess();
        doReturn(handoffActivityData).when(activity).getHandoffActivityData();
        doReturn(false).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        final TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        // Verify that the result code is failure.
        receiver.verifyFailed(task.getRootTaskId(),
                HandoffFailureCode.HANDOFF_FAILURE_APP_DID_NOT_REPORT_HANDOFF_DATA);
    }

    @EnableFlags(android.companion.Flags.FLAG_TASK_CONTINUITY)
    @Test
    public void testRequestHandoffTaskData_failsMismatchedComponentNameRunningActivity()
            throws Exception {
        // Create a test task.
        final ComponentName generatingComponent =
                new ComponentName("com.example.generating", "TestActivity");
        final Task task = new TaskBuilder(mSupervisor)
                            .setComponent(generatingComponent)
                            .setCreateActivity(true)
                            .build();
        final ActivityRecord activity = task.getTopNonFinishingActivity();
        doReturn(true).when(activity).attachedToProcess();
        WindowProcessController mockWindowProcessController = mock(WindowProcessController.class);
        activity.app = mockWindowProcessController;
        IApplicationThread mockThread = mock(IApplicationThread.class);
        doReturn(mockThread).when(mockWindowProcessController).getThread();
        doReturn(true).when(activity).isProcessRunning();
        doReturn(true).when(activity).isHandoffEnabled();

        // Setup a fake receiver to receive the result.
        TestHandoffTaskDataReceiver receiver = new TestHandoffTaskDataReceiver();

        // Request Handoff
        requestHandoffTaskData(task.getRootTaskId(), receiver);

        ArgumentCaptor<IBinder> requestTokenCaptor = ArgumentCaptor.forClass(IBinder.class);
        ArgumentCaptor<List<IBinder>> activityTokenCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(mockThread).requestHandoffActivityData(
                requestTokenCaptor.capture(),
                activityTokenCaptor.capture());

        // Finish the request with mismatched package name
        HandoffActivityData handoffActivityData = new HandoffActivityData.Builder(
                new ComponentName("com.example.different", "SomeActivity")).build();
        mAtm.reportHandoffActivityData(
                requestTokenCaptor.getValue(),
                List.of(handoffActivityData));

        // Verify that the result code is failure.
        receiver.verifyFailed(
                task.getRootTaskId(),
                HandoffFailureCode.HANDOFF_FAILURE_APP_DID_NOT_REPORT_HANDOFF_DATA);
    }

    private void requestHandoffTaskData(int taskId, IHandoffTaskDataReceiver receiver) {
        mAtm.requestHandoffTaskData(taskId, receiver);
        // IHandoffTaskDataReceiver runs on handler.
        waitHandlerIdle(mAtm.mH);
    }

    @Test
    public void testDisplayWindowListener() {
        final ArrayList<Integer> added = new ArrayList<>();
        final ArrayList<Integer> changed = new ArrayList<>();
        final ArrayList<Integer> removed = new ArrayList<>();
        IDisplayWindowListener listener = new TestDisplayWindowListenerBase() {
            @Override
            public void onDisplayAdded(int displayId) {
                added.add(displayId);
            }

            @Override
            public void onDisplayConfigurationChanged(int displayId, Configuration newConfig) {
                changed.add(displayId);
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                removed.add(displayId);
            }
        };
        int[] displayIds = mAtm.mWindowManager.registerDisplayWindowListener(listener);
        for (int i = 0; i < displayIds.length; i++) {
            added.add(displayIds[i]);
        }
        // Check that existing displays call added
        assertEquals(mRootWindowContainer.getChildCount(), added.size());
        assertEquals(0, changed.size());
        assertEquals(0, removed.size());
        added.clear();
        // Check adding a display
        DisplayContent newDisp1 = new TestDisplayContent.Builder(mAtm, 600, 800).build();
        assertEquals(1, added.size());
        assertEquals(0, changed.size());
        assertEquals(0, removed.size());
        added.clear();
        // Check that changes are reported
        Configuration c = new Configuration(newDisp1.getRequestedOverrideConfiguration());
        c.windowConfiguration.setBounds(new Rect(0, 0, 1000, 1300));
        newDisp1.performDisplayOverrideConfigUpdate(c);
        assertEquals(0, added.size());
        assertEquals(1, changed.size());
        assertEquals(0, removed.size());
        changed.clear();

        // Check that removal is reported
        newDisp1.remove();
        assertEquals(0, added.size());
        assertEquals(0, changed.size());
        assertEquals(1, removed.size());
    }

    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    @Test
    public void testDisplayWindowListener_desktopModeEligibleChanged() {
        final ArrayList<Integer> desktopModeEligibleChanged = new ArrayList<>();
        IDisplayWindowListener listener = new TestDisplayWindowListenerBase() {
            @Override
            public void onDesktopModeEligibleChanged(int displayId) {
                desktopModeEligibleChanged.add(displayId);
            }
        };
        mAtm.mWindowManager.registerDisplayWindowListener(listener);
        DisplayContent newDisp1 = new TestDisplayContent.Builder(mAtm, 600, 800).build();

        // Check adding decoration
        doReturn(true).when(newDisp1).allowContentModeSwitch();
        doReturn(true).when(newDisp1).isSystemDecorationsSupported();
        mAtm.mWindowManager.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(newDisp1, true);
        assertEquals(1, desktopModeEligibleChanged.size());
        assertEquals(newDisp1.mDisplayId, (int) desktopModeEligibleChanged.get(0));
        desktopModeEligibleChanged.clear();
        // Check removing decoration
        doReturn(false).when(newDisp1).isSystemDecorationsSupported();
        mAtm.mWindowManager.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(newDisp1, false);
        assertEquals(1, desktopModeEligibleChanged.size());
        assertEquals(newDisp1.mDisplayId, (int) desktopModeEligibleChanged.get(0));
        desktopModeEligibleChanged.clear();
    }

    @EnableFlags(FLAG_ENABLE_SYS_DECORS_CALLBACKS_VIA_WM)
    @Test
    public void testDisplayWindowListener_systemDecorations() {
        final ArrayList<Integer> displayAddSystemDecorations = new ArrayList<>();
        final ArrayList<Integer> displayRemoveSystemDecorations = new ArrayList<>();
        IDisplayWindowListener listener = new TestDisplayWindowListenerBase() {
            @Override
            public void onDisplayAddSystemDecorations(int displayId) {
                displayAddSystemDecorations.add(displayId);
            }

            @Override
            public void onDisplayRemoveSystemDecorations(int displayId) {
                displayRemoveSystemDecorations.add(displayId);
            }
        };
        mAtm.mWindowManager.registerDisplayWindowListener(listener);
        DisplayContent newDisp1 = new TestDisplayContent.Builder(mAtm, 600, 800).build();

        // Check adding decoration
        doReturn(true).when(newDisp1).isSystemDecorationsSupported();
        mAtm.mWindowManager.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(newDisp1, true);
        assertEquals(1, displayAddSystemDecorations.size());
        assertEquals(newDisp1.mDisplayId, (int) displayAddSystemDecorations.get(0));
        displayAddSystemDecorations.clear();

        // Check removing decoration
        doReturn(false).when(newDisp1).isSystemDecorationsSupported();
        mAtm.mWindowManager.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(newDisp1, false);
        assertEquals(1, displayRemoveSystemDecorations.size());
        assertEquals(newDisp1.mDisplayId, (int) displayRemoveSystemDecorations.get(0));
        displayRemoveSystemDecorations.clear();
    }

    @Test
    public void testSetLockScreenShownWithVirtualDisplay() {
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.copyFrom(mDisplayInfo);
        displayInfo.type = Display.TYPE_VIRTUAL;
        DisplayContent virtualDisplay = createNewDisplay(displayInfo);
        final KeyguardController keyguardController = mSupervisor.getKeyguardController();

        // Make sure we're starting out with 2 unlocked displays
        assertEquals(2, mRootWindowContainer.getChildCount());
        mRootWindowContainer.forAllDisplays(displayContent -> {
            assertFalse(displayContent.isKeyguardLocked());
            assertFalse(keyguardController.isAodShowing(displayContent.mDisplayId));
        });

        // Check that setLockScreenShown locks both displays
        mAtm.setLockScreenShown(true, true);
        mRootWindowContainer.forAllDisplays(displayContent -> {
            assertTrue(displayContent.isKeyguardLocked());
            assertTrue(keyguardController.isAodShowing(displayContent.mDisplayId));
        });

        // Check setLockScreenShown unlocking both displays
        mAtm.setLockScreenShown(false, false);
        mRootWindowContainer.forAllDisplays(displayContent -> {
            assertFalse(displayContent.isKeyguardLocked());
            assertFalse(keyguardController.isAodShowing(displayContent.mDisplayId));
        });
    }

    @Test
    public void testSetLockScreenShownWithAlwaysUnlockedVirtualDisplay() {
        assertEquals(Display.DEFAULT_DISPLAY, mRootWindowContainer.getChildAt(0).getDisplayId());
        final KeyguardController keyguardController = mSupervisor.getKeyguardController();

        // The default display is locked before creating the virtual display
        mAtm.setLockScreenShown(true, true);

        // Create the virtual display
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.copyFrom(mDisplayInfo);
        displayInfo.type = Display.TYPE_VIRTUAL;
        displayInfo.displayGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
        displayInfo.flags = Display.FLAG_OWN_DISPLAY_GROUP | Display.FLAG_ALWAYS_UNLOCKED;
        DisplayContent newDisplay = createNewDisplay(displayInfo);

        assertEquals(2, mRootWindowContainer.getChildCount());
        assertTrue(mDefaultDisplay.isKeyguardLocked());
        assertFalse(newDisplay.isKeyguardLocked());

        // Unlock the default display (this should have no effect for FLAG_ALWAYS_UNLOCKED)
        mAtm.keyguardGoingAway(0x0);
        mAtm.setLockScreenShown(false, false);

        // Make sure we now have both displays unlocked
        mRootWindowContainer.forAllDisplays(displayContent -> {
            assertFalse(displayContent.isKeyguardLocked());
            assertFalse(displayContent.isKeyguardGoingAway());
            assertFalse(keyguardController.isAodShowing(displayContent.mDisplayId));
        });

        // setLockScreenShown should only lock the default display, not the virtual one
        mAtm.setLockScreenShown(true, true);

        assertTrue(mDefaultDisplay.isKeyguardLocked());
        assertTrue(keyguardController.isAodShowing(mDefaultDisplay.mDisplayId));

        DisplayContent virtualDisplay = mRootWindowContainer.getDisplayContent(
                newDisplay.getDisplayId());
        assertNotEquals(Display.DEFAULT_DISPLAY, virtualDisplay.getDisplayId());
        assertFalse(virtualDisplay.isKeyguardLocked());
        assertFalse(keyguardController.isAodShowing(virtualDisplay.mDisplayId));
    }

    /*
        a test to verify b/144045134 - ignore PIP mode request for destroyed activity.
        mocks r.getParent() to return null to cause NPE inside enterPipRunnable#run() in
        ActivityTaskMangerservice#enterPictureInPictureMode(), which rebooted the device.
        It doesn't fully simulate the issue's reproduce steps, but this should suffice.
     */
    @Test
    public void testEnterPipModeWhenRecordParentChangesToNull() {
        final ActivityRecord record = new ActivityBuilder(mAtm).setCreateTask(true).build();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        record.pictureInPictureArgs = params;

        //mock operations in private method ensureValidPictureInPictureActivityParamsLocked()
        doReturn(true).when(record).supportsPictureInPicture();
        doReturn(false).when(params).hasSetAspectRatio();

        //mock other operations
        doReturn(true).when(record)
                .checkEnterPictureInPictureState("enterPictureInPictureMode", false);
        doReturn(false).when(record).inPinnedWindowingMode();
        doReturn(false).when(record).isKeyguardLocked();

        //to simulate NPE
        doReturn(null).when(record).getParent();

        mAtm.mActivityClientController.enterPictureInPictureMode(record.token, params);
        //if record's null parent is not handled gracefully, test will fail with NPE
    }

    @Test
    public void testEnterPipModeWhenResumed_autoEnterEnabled_returnTrue() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        activity.pictureInPictureArgs = params;

        doReturn(true).when(activity).isState(RESUMED);
        doReturn(false).when(activity).inPinnedWindowingMode();
        doReturn(true).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        doReturn(true).when(params).isAutoEnterEnabled();

        assertTrue(mAtm.enterPictureInPictureMode(activity, params,
                true /* fromClient */, true /* isAutoEnter */));
    }

    @Test
    public void testEnterPipModeWhenResumed_autoEnterDisabled_returnTrue() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        activity.pictureInPictureArgs = params;

        doReturn(true).when(activity).isState(RESUMED);
        doReturn(false).when(activity).inPinnedWindowingMode();
        doReturn(true).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        doReturn(false).when(params).isAutoEnterEnabled();

        assertTrue(mAtm.enterPictureInPictureMode(activity, params,
                true /* fromClient */, false /* isAutoEnter */));
    }

    @Test
    public void testEnterPipModeWhenPausing_autoEnterEnabled_returnFalse() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        activity.pictureInPictureArgs = params;

        doReturn(true).when(activity).isState(PAUSING);
        doReturn(false).when(activity).inPinnedWindowingMode();
        doReturn(true).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        doReturn(true).when(params).isAutoEnterEnabled();

        assertFalse(mAtm.enterPictureInPictureMode(activity, params,
                true /* fromClient */, true /* isAutoEnter */));
    }

    @Test
    public void testEnterPipModeWhenPausing_autoEnterDisabled_returnTrue() {
        final Task stack = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord activity = stack.getBottomMostTask().getTopNonFinishingActivity();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        activity.pictureInPictureArgs = params;

        doReturn(true).when(activity).isState(PAUSING);
        doReturn(false).when(activity).inPinnedWindowingMode();
        doReturn(true).when(activity).checkEnterPictureInPictureState(anyString(), anyBoolean());
        doReturn(false).when(params).isAutoEnterEnabled();

        assertTrue(mAtm.enterPictureInPictureMode(activity, params,
                true /* fromClient */, false /* isAutoEnter */));
    }

    @Test
    public void testResumeNextActivityOnCrashedAppDied() {
        final ActivityRecord homeActivity = new ActivityBuilder(mAtm)
                .setTask(mRootWindowContainer.getDefaultTaskDisplayArea().getOrCreateRootHomeTask())
                .build();
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.setState(RESUMED, "test");

        assertEquals(activity.app, mAtm.mInternal.getTopApp());

        // Assume the activity is finishing and hidden because it was crashed.
        activity.finishing = true;
        activity.setVisibleRequested(false);
        activity.setVisible(false);
        activity.getTask().setPausingActivity(activity);
        homeActivity.setState(PAUSED, "test");

        // Even the visibility states are invisible, the next activity should be resumed because
        // the crashed activity was pausing.
        mAtm.mInternal.handleAppDied(activity.app, false /* restarting */,
                null /* finishInstrumentationCallback */);
        assertEquals(RESUMED, homeActivity.getState());
        assertEquals(homeActivity.app, mAtm.mInternal.getTopApp());
    }

    @Test
    public void testUpdateSleep() {
        doCallRealMethod().when(mWm.mRoot).hasAwakeDisplay();
        mSupervisor.mGoingToSleepWakeLock =
                mSystemServicesTestRule.createStubbedWakeLock(true /* needVerification */);
        final Task rootHomeTask = mWm.mRoot.getDefaultTaskDisplayArea().getOrCreateRootHomeTask();
        final ActivityRecord homeActivity = new ActivityBuilder(mAtm).setTask(rootHomeTask).build();
        final ActivityRecord topActivity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        topActivity.setState(RESUMED, "test");

        final Consumer<ActivityRecord> assertTopNonSleeping = activity -> {
            assertFalse(mAtm.mInternal.isSleeping());
            assertEquals(ActivityManager.PROCESS_STATE_TOP, mAtm.mInternal.getTopProcessState());
            assertEquals(activity.app, mAtm.mInternal.getTopApp());
        };
        assertTopNonSleeping.accept(topActivity);

        // Sleep all displays.
        mWm.mRoot.forAllDisplays(display -> {
            doReturn(true).when(display).shouldSleep();
            display.sleepIfNeeded();
        });
        // Simulate holding sleep wake lock if it is acquired.
        verify(mSupervisor.mGoingToSleepWakeLock).acquire();
        doReturn(true).when(mSupervisor.mGoingToSleepWakeLock).isHeld();

        assertEquals(PAUSING, topActivity.getState());
        assertTrue(mAtm.mInternal.isSleeping());
        assertEquals(ActivityManager.PROCESS_STATE_TOP_SLEEPING,
                mAtm.mInternal.getTopProcessState());
        // The top app should not change while sleeping.
        assertEquals(topActivity.app, mAtm.mInternal.getTopApp());

        mAtm.startPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY
                | ActivityTaskManagerService.POWER_MODE_REASON_UNKNOWN_VISIBILITY);
        assertEquals(ActivityManager.PROCESS_STATE_TOP, mAtm.mInternal.getTopProcessState());
        // Because there is no unknown visibility record, the state will be restored if other
        // reasons are all done.
        mAtm.endPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
        assertEquals(ActivityManager.PROCESS_STATE_TOP_SLEEPING,
                mAtm.mInternal.getTopProcessState());

        // If all activities are stopped, the sleep wake lock must be released.
        final Task topRootTask = topActivity.getRootTask();
        doReturn(true).when(rootHomeTask).goToSleepIfPossible(anyBoolean());
        doReturn(true).when(topRootTask).goToSleepIfPossible(anyBoolean());
        topActivity.setState(STOPPING, "test");
        topActivity.activityStopped(null /* newIcicle */, null /* newPersistentState */,
                null /* handoffActivityData */, null /* description */);
        verify(mSupervisor.mGoingToSleepWakeLock).release();

        // Move the current top to back, the top app should update to the next activity.
        topRootTask.moveToBack("test", null /* self */);
        assertEquals(homeActivity.app, mAtm.mInternal.getTopApp());

        // Wake all displays.
        mWm.mRoot.forAllDisplays(display -> {
            doReturn(false).when(display).shouldSleep();
            display.wakeIfNeeded();
        });

        assertTopNonSleeping.accept(homeActivity);
    }

    @Test
    public void testSetPowerMode() {
        // Depends on the mocked power manager set in SystemServicesTestRule#setUpLocalServices.
        mAtm.onInitPowerManagement();

        // Apply different power modes according to the reasons.
        mAtm.startPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
        verify(mWm.mPowerManagerInternal).setPowerMode(
                PowerManagerInternal.MODE_LAUNCH, true);
        mAtm.startPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_CHANGE_DISPLAY);
        verify(mWm.mPowerManagerInternal).setPowerMode(
                PowerManagerInternal.MODE_DISPLAY_CHANGE, true);

        // If there is unknown visibility launching app, the launch power mode won't be canceled
        // even if REASON_START_ACTIVITY is cleared.
        mAtm.startPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_UNKNOWN_VISIBILITY);
        mDisplayContent.mUnknownAppVisibilityController.notifyLaunched(mock(ActivityRecord.class));
        mAtm.endPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
        verify(mWm.mPowerManagerInternal, never()).setPowerMode(
                PowerManagerInternal.MODE_LAUNCH, false);

        mDisplayContent.mUnknownAppVisibilityController.clear();
        mAtm.endPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
        verify(mWm.mPowerManagerInternal).setPowerMode(
                PowerManagerInternal.MODE_LAUNCH, false);

        mAtm.endPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_CHANGE_DISPLAY);
        verify(mWm.mPowerManagerInternal).setPowerMode(
                PowerManagerInternal.MODE_DISPLAY_CHANGE, false);
    }

    @Test
    public void testUpdatePreviousProcess() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).build();
        activity.lastVisibleTime = 1;
        mAtm.mTopApp = mock(WindowProcessController.class);
        mAtm.updatePreviousProcess(activity);

        assertEquals(activity.app, mAtm.mPreviousProcess);

        final ActivityRecord recentsActivity = new ActivityBuilder(mAtm)
                .setUid("recents".hashCode()).build();
        final RecentTasks recentTasks = mAtm.getRecentTasks();
        spyOn(recentTasks);
        doReturn(true).when(recentTasks).isRecentsComponent(
                eq(recentsActivity.mActivityComponent),
                eq(recentsActivity.info.applicationInfo.uid));
        recentsActivity.lastVisibleTime = 2;
        mAtm.updatePreviousProcess(recentsActivity);

        assertEquals("RecentsActivity must not occupy 'previous process'",
                activity.app, mAtm.mPreviousProcess);
    }

    @Test
    public void testSupportsMultiWindow_resizable() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setResizeMode(RESIZE_MODE_RESIZEABLE)
                .build();
        final Task task = activity.getTask();

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());
    }

    @Test
    public void testSupportsMultiWindow_nonResizable() {
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setComponent(getUniqueComponentName(mContext.getPackageName()))
                .setCreateTask(true)
                .setResizeMode(RESIZE_MODE_UNRESIZEABLE)
                .build();
        final Task task = activity.getTask();
        final TaskDisplayArea tda = task.getDisplayArea();

        // Device config as not support.
        mAtm.mSupportsNonResizableMultiWindow = -1;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());

        // Device config as always support.
        mAtm.mSupportsNonResizableMultiWindow = 1;

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());

        // The default config is relying on the screen size.
        mAtm.mSupportsNonResizableMultiWindow = 0;

        // Supports on large screen.
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP;

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());

        // Not supports on small screen.
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());
    }

    @Test
    public void testSupportsMultiWindow_activityMinWidthHeight_largerThanSupport() {
        final ActivityInfo.WindowLayout windowLayout =
                createWindowLayoutWithMinSize(
                        WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP,
                        WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP,
                        mContext.getResources().getDisplayMetrics(),
                        TypedValue.COMPLEX_UNIT_DIP);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setWindowLayout(windowLayout)
                .setResizeMode(RESIZE_MODE_RESIZEABLE)
                .build();
        final Task task = activity.getTask();
        final TaskDisplayArea tda = task.getDisplayArea();
        // Ensure the display is not a large screen
        if (tda.getConfiguration().smallestScreenWidthDp
                >= WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP) {
            resizeDisplay(activity.mDisplayContent, 500, 800);
        }

        // Ignore the activity min width/height for determine multi window eligibility.
        mAtm.mRespectsActivityMinWidthHeightMultiWindow = -1;

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());

        // Always check the activity min width/height.
        mAtm.mRespectsActivityMinWidthHeightMultiWindow = 1;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());

        // The default config is relying on the screen size.
        mAtm.mRespectsActivityMinWidthHeightMultiWindow = 0;

        // Ignore on large screen.
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP;

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());

        // Check on small screen.
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());
    }

    @Test
    public void testSupportsMultiWindow_landscape_checkActivityMinWidth() {
        // This is smaller than the min dimensions device support in multi window,
        // the activity will be supported in multi window
        final ActivityInfo.WindowLayout windowLayout =
                createWindowLayoutWithMinSize(
                        (int) (WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP
                                * mAtm.mMinPercentageMultiWindowSupportWidth),
                        0,
                        mContext.getResources().getDisplayMetrics(),
                        TypedValue.COMPLEX_UNIT_DIP);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setWindowLayout(windowLayout)
                .setResizeMode(RESIZE_MODE_RESIZEABLE)
                .build();
        final Task task = activity.getTask();
        final TaskDisplayArea tda = task.getDisplayArea();
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;
        tda.getConfiguration().screenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;
        tda.getConfiguration().orientation = ORIENTATION_LANDSCAPE;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());

        tda.getConfiguration().screenWidthDp = (int) Math.ceil(
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP
                        / mAtm.mMinPercentageMultiWindowSupportWidth);

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());
    }

    @Test
    public void testSupportsMultiWindow_portrait_checkActivityMinHeight() {
        // This is smaller than the min dimensions device support in multi window,
        // the activity will be supported in multi window
        final ActivityInfo.WindowLayout windowLayout =
                createWindowLayoutWithMinSize(
                        0,
                        (int) (WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP
                                * mAtm.mMinPercentageMultiWindowSupportHeight),
                        mContext.getResources().getDisplayMetrics(),
                        TypedValue.COMPLEX_UNIT_DIP);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setWindowLayout(windowLayout)
                .setResizeMode(RESIZE_MODE_RESIZEABLE)
                .build();
        final Task task = activity.getTask();
        final TaskDisplayArea tda = task.getDisplayArea();
        tda.getConfiguration().smallestScreenWidthDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;
        tda.getConfiguration().screenHeightDp =
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP - 1;
        tda.getConfiguration().orientation = ORIENTATION_PORTRAIT;

        assertFalse(activity.supportsMultiWindow());
        assertFalse(task.supportsMultiWindow());

        tda.getConfiguration().screenHeightDp = (int) Math.ceil(
                WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP
                        / mAtm.mMinPercentageMultiWindowSupportHeight);

        assertTrue(activity.supportsMultiWindow());
        assertTrue(task.supportsMultiWindow());
    }

    @Test
    public void testPackageConfigUpdate_locales_successfullyApplied() {
        registerTestTransitionPlayer();
        addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final DisplayContent dc0 = mRootWindowContainer.getChildAt(0);
        final DisplayContent dc1 = mRootWindowContainer.getChildAt(1);
        new TaskBuilder(mSupervisor).setCreateActivity(true).setDisplay(dc0).build();
        new TaskBuilder(mSupervisor).setCreateActivity(true).setDisplay(dc1).build();
        dc0.setLastHasContent();
        dc1.setLastHasContent();
        final Configuration config = new Configuration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateConfigurationLocked(config, true /* initLocale */, true /* persistent */,
                DEFAULT_USER_ID);

        assertTrue(dc0.inTransition());
        assertTrue(dc1.inTransition());

        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();
        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB")).commit();

        WindowProcessController wpcAfterConfigChange = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_nightMode_successfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));
        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertTrue(wpcAfterConfigChange.getConfiguration().isNightModeActive());
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpcAfterConfigChange.getConfiguration().getLocales());
    }

    @Test
    public void testPackageConfigUpdate_multipleLocaleUpdates_successfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        WindowProcessController wpc = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), wpc);
        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpc.getConfiguration().getLocales());

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("ja-XC,en-XC")).commit();

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        assertEquals(LocaleList.forLanguageTags("ja-XC,en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());
        assertEquals(LocaleList.forLanguageTags("ja-XC,en-XC"),
                wpc.getConfiguration().getLocales());
    }

    @Test
    public void testPackageConfigUpdate_multipleNightModeUpdates_successfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));
        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());

        packageConfigUpdater.setNightMode(Configuration.UI_MODE_NIGHT_NO).commit();

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_onPackageUninstall_configShouldNotApply() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));
        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());

        mAtm.mInternal.onPackageUninstalled(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_LocalesEmptyAndNightModeUndefined_configShouldNotApply() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        WindowProcessController wpc = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), wpc);
        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();
        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpc.getConfiguration().getLocales());

        packageConfigUpdater.setLocales(LocaleList.getEmptyLocaleList())
                .setNightMode(Configuration.UI_MODE_NIGHT_UNDEFINED).commit();

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpc.getConfiguration().getLocales());
    }

    @Test
    public void testPackageConfigUpdate_WhenUserRemoved_configShouldNotApply() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());

        mAtm.mInternal.removeUser(DEFAULT_USER_ID);

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_setLocaleListToEmpty_doesNotOverlayLocaleListInWpc() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());

        packageConfigUpdater.setLocales(LocaleList.getEmptyLocaleList()).commit();

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_resetNightMode_doesNotOverrideNightModeInWpc() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID));

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater();

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        WindowProcessController wpcAfterConfigChange1 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange1.getConfiguration().getLocales());
        assertTrue(wpcAfterConfigChange1.getConfiguration().isNightModeActive());

        packageConfigUpdater.setNightMode(Configuration.UI_MODE_NIGHT_UNDEFINED).commit();

        WindowProcessController wpcAfterConfigChange2 = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange2.getConfiguration().getLocales());
        assertFalse(wpcAfterConfigChange2.getConfiguration().isNightModeActive());
    }

    @Test
    public void testPackageConfigUpdate_localesNotSet_localeConfigRetrievedNull() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true,
                DEFAULT_USER_ID);
        WindowProcessController wpc = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), wpc);

        ActivityTaskManagerInternal.PackageConfig appSpecificConfig = mAtm.mInternal
                .getApplicationConfig(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        // when no configuration is set we get a null object.
        assertNull(appSpecificConfig);

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater(DEFAULT_PACKAGE_NAME,
                        DEFAULT_USER_ID);
        packageConfigUpdater.setNightMode(Configuration.UI_MODE_NIGHT_YES).commit();

        ActivityTaskManagerInternal.PackageConfig appSpecificConfig2 = mAtm.mInternal
                .getApplicationConfig(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertNotNull(appSpecificConfig2);
        assertNull(appSpecificConfig2.mLocales);
        assertEquals(appSpecificConfig2.mNightMode.intValue(), Configuration.UI_MODE_NIGHT_YES);
    }

    @Test
    public void testPackageConfigUpdate_appNotRunning_configSuccessfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true,
                DEFAULT_USER_ID);

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater(DEFAULT_PACKAGE_NAME,
                        DEFAULT_USER_ID);
        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB")).commit();

        // Verifies if the persisted app-specific configuration is same as the committed
        // configuration.
        ActivityTaskManagerInternal.PackageConfig appSpecificConfig = mAtm.mInternal
                .getApplicationConfig(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertNotNull(appSpecificConfig);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB"), appSpecificConfig.mLocales);

        // Verifies if the persisted configuration for an arbitrary app is applied correctly when
        // a new WindowProcessController is created for it.
        WindowProcessController wpcAfterConfigChange = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpcAfterConfigChange.getConfiguration().getLocales());
    }

    @Test
    public void testPackageConfigUpdate_appRunning_configSuccessfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true,
                DEFAULT_USER_ID);
        WindowProcessController wpc = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), wpc);

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater(DEFAULT_PACKAGE_NAME,
                        DEFAULT_USER_ID);

        packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB")).commit();

        ActivityTaskManagerInternal.PackageConfig appSpecificConfig = mAtm.mInternal
                .getApplicationConfig(DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);

        // Verifies if the persisted app-specific configuration is same as the committed
        // configuration.
        assertNotNull(appSpecificConfig);
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB"), appSpecificConfig.mLocales);

        // Verifies if the committed configuration is successfully applied to the required
        // application while it is currently running.
        assertEquals(LocaleList.forLanguageTags("en-XA,ar-XB,en-XC"),
                wpc.getConfiguration().getLocales());
    }

    @Test
    public void testPackageConfigUpdate_commitConfig_configSuccessfullyApplied() {
        Configuration config = mAtm.getGlobalConfiguration();
        config.setLocales(LocaleList.forLanguageTags("en-XC"));
        mAtm.updateGlobalConfigurationLocked(config, true, true,
                DEFAULT_USER_ID);
        WindowProcessController wpc = createWindowProcessController(
                DEFAULT_PACKAGE_NAME, DEFAULT_USER_ID);
        mAtm.mProcessMap.put(Binder.getCallingPid(), wpc);

        ActivityTaskManagerInternal.PackageConfigurationUpdater packageConfigUpdater =
                mAtm.mInternal.createPackageConfigurationUpdater(DEFAULT_PACKAGE_NAME,
                        DEFAULT_USER_ID);

        // committing empty locales, when no config is set should return false.
        assertFalse(packageConfigUpdater.setLocales(LocaleList.getEmptyLocaleList()).commit());

        // committing new configuration returns true;
        assertTrue(packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .commit());
        // applying the same configuration returns false.
        assertFalse(packageConfigUpdater.setLocales(LocaleList.forLanguageTags("en-XA,ar-XB"))
                .commit());

        // committing empty locales and undefined nightMode should return true (deletes the
        // pre-existing record) if some config was previously set.
        assertTrue(packageConfigUpdater.setLocales(LocaleList.getEmptyLocaleList())
                .setNightMode(Configuration.UI_MODE_NIGHT_UNDEFINED).commit());
    }

    @Test
    public void testStopAndKillAppForUpdate_processWithActivities_callsOrganizer() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();
            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        activity.getTask().mHandlePackageUpdate = true;
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity.app.addPackage(activity.packageName);
        mAtm.mProcessMap.put(activity.app.getPid(), activity.app);
        String packageName = activity.packageName;
        int userId = activity.mUserId;
        int appId = activity.app.mUid;
        doReturn(true).when(mAtm).isCallerSystem(anyInt());

        mAtm.mInternal.stopAndKillAppForUpdate(packageName, userId, appId);

        assertEquals(o.mUpdatingTaskInfos.get(0).taskId, activity.getTask().mTaskId);
    }

    @Test
    public void testStopAndKillAppForUpdate_noActiveProcesses_killsImmediately() {
        final String packageName = "com.example.test";
        final int uid = 10001;
        final int appId = 20001;
        WindowProcessController wpc = createWindowProcessController(packageName, uid);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        doReturn(true).when(mAtm).isCallerSystem(anyInt());
        mAtm.mProcessMap.put(wpc.getPid(), wpc);

        mAtm.mInternal.stopAndKillAppForUpdate(packageName, uid, appId);
        waitHandlerIdle(mAtm.mH);

        verify(mAtm.mAmInternal).killApplicationSync(
                packageName,
                appId,
                uid,
                "killDueToPackageUpdate",
                ApplicationExitInfo.REASON_PACKAGE_UPDATED,
                ApplicationExitInfo.SUBREASON_UNKNOWN
        );
    }

    private WindowProcessController createWindowProcessController(String packageName,
            int userId) {
        WindowProcessListener mMockListener = Mockito.mock(WindowProcessListener.class);
        ProcessRecordInternal owner = mock(ProcessRecordInternal.class);
        ApplicationInfo info = mock(ApplicationInfo.class);
        info.packageName = packageName;
        WindowProcessController wpc = new WindowProcessController(
                mAtm, info, packageName, 0, userId, owner, mMockListener);
        mAtm.mInternal.preBindApplication(wpc, info);
        if (com.android.window.flags.Flags.reduceLockOnProcessStart()) {
            final int pid = nextPid();
            wpc.setPid(pid);
            mAtm.mInternal.onProcessMapped(pid, wpc);
        } else {
            mAtm.mInternal.onProcessAdded(wpc);
        }
        wpc.setThread(mock(IApplicationThread.class));
        return wpc;
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_REDUCE_LOCK_ON_PROCESS_START)
    public void testProcessMapManagement() {
        final String name = DEFAULT_COMPONENT_PACKAGE_NAME;
        final int pid = TEST_PID;
        final int uid = TEST_UID;

        final ApplicationInfo info = new ApplicationInfo();
        info.packageName = name;
        info.uid = uid;
        final WindowProcessController wpc = new WindowProcessController(mAtm, info,
                name, uid, 0 /* userId */, mock(ProcessRecordInternal.class),
                mock(WindowProcessListener.class));

        mAtm.mInternal.onProcessAdded(wpc);
        assertNull(mAtm.getProcessController(name, uid));

        wpc.setPid(pid);
        mAtm.mInternal.onProcessMapped(pid, wpc);
        assertEquals(wpc, mAtm.getProcessController(name, uid));
        assertEquals(wpc, mAtm.getProcessController(pid, uid));

        mAtm.mInternal.onProcessUnMapped(pid, wpc);
        assertNull(mAtm.getProcessController(name, uid));
        assertNull(mAtm.getProcessController(pid, uid));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterActivityStartInterceptor_IndexTooSmall() {
        mAtm.mInternal.registerActivityStartInterceptor(SYSTEM_FIRST_ORDERED_ID - 1,
                new ActivityInterceptorCallback() {
                    @Nullable
                    @Override
                    public ActivityInterceptResult onInterceptActivityLaunch(
                            @NonNull ActivityInterceptorInfo info) {
                        return null;
                    }
                });
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterActivityStartInterceptor_IndexTooLarge() {
        mAtm.mInternal.registerActivityStartInterceptor(SYSTEM_LAST_ORDERED_ID + 1,
                new ActivityInterceptorCallback() {
                    @Nullable
                    @Override
                    public ActivityInterceptResult onInterceptActivityLaunch(
                            @NonNull ActivityInterceptorInfo info) {
                        return null;
                    }
                });
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterActivityStartInterceptor_DuplicateId() {
        mAtm.mInternal.registerActivityStartInterceptor(SYSTEM_FIRST_ORDERED_ID,
                new ActivityInterceptorCallback() {
                    @Nullable
                    @Override
                    public ActivityInterceptResult onInterceptActivityLaunch(
                            @NonNull ActivityInterceptorInfo info) {
                        return null;
                    }
                });
        mAtm.mInternal.registerActivityStartInterceptor(SYSTEM_FIRST_ORDERED_ID,
                new ActivityInterceptorCallback() {
                    @Nullable
                    @Override
                    public ActivityInterceptResult onInterceptActivityLaunch(
                            @NonNull ActivityInterceptorInfo info) {
                        return null;
                    }
                });
    }

    @Test
    public void testRegisterActivityStartInterceptor() {
        assertEquals(0, mAtm.getActivityInterceptorCallbacks().size());

        mAtm.mInternal.registerActivityStartInterceptor(SYSTEM_FIRST_ORDERED_ID,
                new ActivityInterceptorCallback() {
                    @Nullable
                    @Override
                    public ActivityInterceptResult onInterceptActivityLaunch(
                            @NonNull ActivityInterceptorInfo info) {
                        return null;
                    }
                });

        assertEquals(1, mAtm.getActivityInterceptorCallbacks().size());
        assertTrue(mAtm.getActivityInterceptorCallbacks().contains(SYSTEM_FIRST_ORDERED_ID));
    }

    @Test
    public void testSystemAndMainlineOrderIdsNotOverlapping() {
        assertTrue(MAINLINE_FIRST_ORDERED_ID - SYSTEM_LAST_ORDERED_ID > 1);
    }

    @Test
    public void testUnregisterActivityStartInterceptor() {
        int size = mAtm.getActivityInterceptorCallbacks().size();
        int orderId = SYSTEM_FIRST_ORDERED_ID;

        mAtm.mInternal.registerActivityStartInterceptor(orderId,
                (ActivityInterceptorCallback) info -> null);
        assertEquals(size + 1, mAtm.getActivityInterceptorCallbacks().size());
        assertTrue(mAtm.getActivityInterceptorCallbacks().contains(orderId));

        mAtm.mInternal.unregisterActivityStartInterceptor(orderId);
        assertEquals(size, mAtm.getActivityInterceptorCallbacks().size());
        assertFalse(mAtm.getActivityInterceptorCallbacks().contains(orderId));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnregisterActivityStartInterceptor_IdNotExist() {
        assertEquals(0, mAtm.getActivityInterceptorCallbacks().size());
        mAtm.mInternal.unregisterActivityStartInterceptor(SYSTEM_FIRST_ORDERED_ID);
    }

    @Test
    public void testFocusTopTask() {
        final ActivityRecord homeActivity = new ActivityBuilder(mAtm)
                .setTask(mRootWindowContainer.getDefaultTaskDisplayArea().getOrCreateRootHomeTask())
                .build();
        final Task pinnedTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_PINNED)
                .build();
        mAtm.focusTopTask(mDisplayContent.mDisplayId);

        assertTrue(homeActivity.getTask().isFocused());
        assertFalse(pinnedTask.isFocused());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_RECENTS_WITH_ALWAYS_ON_TOP_TASKS_BUGFIX)
    public void testFocusTopTask_withSkippingPinnedTasks() {
        final Task aotTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW).build();
        aotTask.setAlwaysOnTop(true);
        final Task standardTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW).build();
        mAtm.focusTopTask(mDisplayContent.mDisplayId);

        assertTrue(standardTask.isFocused());
        assertFalse(aotTask.isFocused());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_RECENTS_WITH_ALWAYS_ON_TOP_TASKS_BUGFIX)
    public void testFocusTopTask_withoutSkippingPinnedTasks() {
        final Task aotTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW).build();
        aotTask.setAlwaysOnTop(true);
        final Task standardTask = new TaskBuilder(mSupervisor).setCreateActivity(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW).build();
        mAtm.focusTopTask(mDisplayContent.mDisplayId);

        assertTrue(aotTask.isFocused());
        assertFalse(standardTask.isFocused());
    }

    @Test
    public void testContinueWindowLayout_notifyClientLifecycleManager() {
        clearInvocations(mClientLifecycleManager);
        mAtm.deferWindowLayout();

        verify(mClientLifecycleManager, never()).onLayoutContinued();

        mAtm.continueWindowLayout();

        verify(mClientLifecycleManager).onLayoutContinued();
    }

    @Test
    public void testGetTaskDescriptionIcon_matchingUid() {
        // Ensure that we do not hold MANAGE_ACTIVITY_TASKS
        doThrow(new SecurityException()).when(mAtm).enforceActivityTaskPermission(any());

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setUid(android.os.Process.myUid())
                .setCreateTask(true)
                .build();
        final Icon icon = Icon.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        final TaskDescription td = new TaskDescription.Builder().setIcon(icon).build();
        activity.setTaskDescription(td);
        final String filePath = activity.taskDescription.getIconFilename();

        // Verify this calls and does not throw a security exception
        try {
            mAtm.getTaskDescriptionIcon(filePath, activity.mUserId);
        } catch (SecurityException e) {
            fail("Unexpected security exception: " + e);
        } catch (IllegalArgumentException e) {
            // Ok, the file doesn't actually exist
        }
    }

    @Test
    public void testGetTaskDescriptionIcon_noMatchingActivity_expectException() {
        // Ensure that we do not hold MANAGE_ACTIVITY_TASKS
        doThrow(new SecurityException()).when(mAtm).enforceActivityTaskPermission(any());

        final String filePath = "/data/system_ce/0/recent_images/0_activity_icon_test.png";

        // Verify this throws a security exception due to no matching activity
        assertThrows(SecurityException.class,
                () -> mAtm.getTaskDescriptionIcon(filePath, UserHandle.myUserId()));
    }

    @Test
    public void testGetTaskDescriptionIcon_noMatchingUid_expectException() {
        // Ensure that we do not hold MANAGE_ACTIVITY_TASKS
        doThrow(new SecurityException()).when(mAtm).enforceActivityTaskPermission(any());

        // Create an activity with a task description at the test icon filepath
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setUid(101010)
                .build();
        final Icon icon = Icon.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        final TaskDescription td = new TaskDescription.Builder().setIcon(icon).build();
        activity.setTaskDescription(td);
        final String filePath = activity.taskDescription.getIconFilename();

        // Verify this throws a security exception due to no matching UID
        assertThrows(SecurityException.class,
                () -> mAtm.getTaskDescriptionIcon(filePath, activity.mUserId));
    }

    @Test
    public void testRequestEnterPipModeWhenTaskIsDisabledPip_notEnterPip() {
        final ActivityRecord record = new ActivityBuilder(mAtm).setCreateTask(true).build();
        PictureInPictureParams params = mock(PictureInPictureParams.class);
        record.pictureInPictureArgs = params;

        //mock operations in private method ensureValidPictureInPictureActivityParamsLocked()
        doReturn(true).when(record).supportsPictureInPicture();
        doReturn(false).when(params).hasSetAspectRatio();

        record.getTask().setDisablePip(true);

        assertFalse(mAtm.mActivityClientController.enterPictureInPictureMode(record.token, params));
        assertFalse(record.inPinnedWindowingMode());
    }

    @Test
    public void testStartActivitiesAsPackage_passesCallingActivityToken() {
        final IBinder callingActivityToken = new Binder();
        final ActivityStartController mockStartController = mock(ActivityStartController.class);
        doReturn(mockStartController).when(mAtm).getActivityStartController();

        mAtm.mInternal.startActivitiesAsPackage(callingActivityToken,
                DEFAULT_COMPONENT_PACKAGE_NAME, null /* featureId */, DEFAULT_USER_ID,
                new Intent[]{}, null /* bOptions */);

        verify(mockStartController).startActivitiesInPackage(
                anyInt(), eq(DEFAULT_COMPONENT_PACKAGE_NAME), any(), any(), any(),
                eq(callingActivityToken), any(), eq(DEFAULT_USER_ID), anyBoolean(), any(),
                anyBoolean());
    }

    @Test
    public void onPictureInPictureUiStateChanged_defaultDisplay_sendsToPinnedTask() {
        // Spy on the client controller to verify the call.
        spyOn(mAtm.mActivityClientController);

        // Create a pinned task with an activity on the default display.
        final Task pinnedTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_PINNED)
                .setCreateActivity(true)
                .build();
        final ActivityRecord pinnedActivity = pinnedTask.getTopMostActivity();
        final PictureInPictureUiState pipState = new PictureInPictureUiState.Builder().build();

        // Call the method under test for the default display.
        mAtm.onPictureInPictureUiStateChanged(pipState, Display.DEFAULT_DISPLAY);

        // Verify the state is dispatched to the correct activity.
        verify(mAtm.mActivityClientController).onPictureInPictureUiStateChanged(
                eq(pinnedActivity), eq(pipState));
    }

    @Test
    public void onPictureInPictureUiStateChanged_defaultDisplay_sendsToStandardTaskIfNoPinned() {
        // Spy on the client controller to verify the call.
        spyOn(mAtm.mActivityClientController);

        // Create a standard task with an activity on the default display.
        final Task standardTask = new TaskBuilder(mSupervisor)
                .setCreateActivity(true)
                .build();
        final ActivityRecord standardActivity = standardTask.getTopMostActivity();
        final PictureInPictureUiState pipState = new PictureInPictureUiState.Builder().build();

        // Ensure no pinned task exists on the default display.
        assertNull(mDefaultDisplay.getDefaultTaskDisplayArea().getRootPinnedTask());

        // Call the method under test for the default display.
        mAtm.onPictureInPictureUiStateChanged(pipState, Display.DEFAULT_DISPLAY);

        // Verify the state is dispatched to the correct activity.
        verify(mAtm.mActivityClientController).onPictureInPictureUiStateChanged(
                eq(standardActivity), eq(pipState));
    }

    @Test
    public void onPictureInPictureUiStateChanged_secondaryDisplay_sendsToPinnedTask() {
        // Spy on the client controller to verify the call.
        spyOn(mAtm.mActivityClientController);

        // Create a secondary display.
        final DisplayContent secondaryDisplay = new TestDisplayContent.Builder(mAtm, 1000, 1500)
                .build();

        // Create a pinned task with an activity on the secondary display.
        final Task pinnedTask = new TaskBuilder(mSupervisor)
                .setWindowingMode(WINDOWING_MODE_PINNED)
                .setCreateActivity(true)
                .setDisplay(secondaryDisplay)
                .build();
        final ActivityRecord pinnedActivity = pinnedTask.getTopMostActivity();
        final PictureInPictureUiState pipState = new PictureInPictureUiState.Builder().build();

        // Call the method under test for the secondary display.
        mAtm.onPictureInPictureUiStateChanged(pipState, secondaryDisplay.getDisplayId());

        // Verify the state is dispatched to the correct activity.
        verify(mAtm.mActivityClientController).onPictureInPictureUiStateChanged(
                eq(pinnedActivity), eq(pipState));
    }

    @Test
    public void onPictureInPictureUiStateChanged_secondaryDisplay_sendsToStandardTaskIfNoPinned() {
        // Spy on the client controller to verify the call.
        spyOn(mAtm.mActivityClientController);

        // Create a secondary display.
        final DisplayContent secondaryDisplay = new TestDisplayContent.Builder(mAtm, 1000, 1500)
                .build();

        // Create a standard task with an activity on the secondary display.
        final Task standardTask = new TaskBuilder(mSupervisor)
                .setCreateActivity(true)
                .setDisplay(secondaryDisplay)
                .build();
        final ActivityRecord standardActivity = standardTask.getTopMostActivity();
        final PictureInPictureUiState pipState = new PictureInPictureUiState.Builder().build();

        // Ensure no pinned task exists on the secondary display.
        assertNull(secondaryDisplay.getDefaultTaskDisplayArea().getRootPinnedTask());

        // Call the method under test for the secondary display.
        mAtm.onPictureInPictureUiStateChanged(pipState, secondaryDisplay.getDisplayId());

        // Verify the state is dispatched to the correct activity.
        verify(mAtm.mActivityClientController).onPictureInPictureUiStateChanged(
                eq(standardActivity), eq(pipState));
    }

    @Test
    public void onPictureInPictureUiStateChanged_invalidDisplay_doesNothing() {
        // Spy on the client controller to verify no calls are made.
        spyOn(mAtm.mActivityClientController);

        final int invalidDisplayId = 999;
        final PictureInPictureUiState pipState = new PictureInPictureUiState.Builder().build();

        // Call the method under test with an invalid display ID.
        mAtm.onPictureInPictureUiStateChanged(pipState, invalidDisplayId);

        // Verify the controller is never called.
        verify(mAtm.mActivityClientController, never()).onPictureInPictureUiStateChanged(any(),
                any());
    }

    private static final String DREAM_PACKAGE_NAME = "com.android.dream";
    private static final int DREAM_UID = 1000;
    private static final int DREAM_PID = 2000;

    @Test
    public void startDreamActivity_usesFreshApplicationInfo() throws Exception {
        // Depends on the mocked package manager set in SystemServicesTestRule#setUpLocalServices.
        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        // Setup mocks for fresh app info
        final ApplicationInfo freshAppInfo = new ApplicationInfo();
        freshAppInfo.packageName = DREAM_PACKAGE_NAME;
        freshAppInfo.uid = DREAM_UID;
        freshAppInfo.flags = ApplicationInfo.FLAG_SYSTEM; // A different flag for verification.
        final int userId = UserHandle.getUserId(DREAM_UID);
        doReturn(freshAppInfo).when(pmi).getApplicationInfo(
                eq(DREAM_PACKAGE_NAME), anyLong(), eq(DREAM_UID), eq(userId));

        // Setup process with stale app info
        final ApplicationInfo staleAppInfo = new ApplicationInfo();
        staleAppInfo.packageName = DREAM_PACKAGE_NAME;
        staleAppInfo.uid = DREAM_UID;
        staleAppInfo.flags = ApplicationInfo.FLAG_PERSISTENT;
        setupDreamProcess(DREAM_PACKAGE_NAME, DREAM_UID, DREAM_PID, staleAppInfo);

        // Capture what is passed to ActivityStarter
        final ActivityStarter starter = setupStarterMock();

        // Call the method
        final Intent intent = new Intent().setPackage(DREAM_PACKAGE_NAME);
        final IAppTask task = mAtm.mInternal.startDreamActivity(intent, DREAM_UID, DREAM_PID);

        // Verify
        assertNotNull("startDreamActivity should return a non-null task", task);
        final ArgumentCaptor<ActivityInfo> activityInfoCaptor =
                ArgumentCaptor.forClass(ActivityInfo.class);
        verify(starter).setActivityInfo(activityInfoCaptor.capture());
        final ApplicationInfo usedAppInfo = activityInfoCaptor.getValue().applicationInfo;
        assertEquals("Fresh ApplicationInfo should be used", freshAppInfo.flags, usedAppInfo.flags);
    }

    @Test
    public void startDreamActivity_noProcess_returnsNull() {
        // No process is set up, so getProcess will return null.

        // Call and verify
        final Intent intent = new Intent().setPackage(DREAM_PACKAGE_NAME);
        assertNull(mAtm.mInternal.startDreamActivity(intent, DREAM_UID, DREAM_PID));
    }

    @Test
    public void startDreamActivity_noAppInfo_returnsNull() {
        // Depends on the mocked package manager set in SystemServicesTestRule#setUpLocalServices.
        final PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        final int userId = UserHandle.getUserId(DREAM_UID);
        doReturn(null).when(pmi).getApplicationInfo(
                eq(DREAM_PACKAGE_NAME), anyInt(), eq(DREAM_UID), eq(userId));

        // Setup process
        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = DREAM_PACKAGE_NAME;
        appInfo.uid = DREAM_UID;
        setupDreamProcess(DREAM_PACKAGE_NAME, DREAM_UID, DREAM_PID, appInfo);

        // Call and verify
        final Intent intent = new Intent().setPackage(DREAM_PACKAGE_NAME);
        assertNull(mAtm.mInternal.startDreamActivity(intent, DREAM_UID, DREAM_PID));
    }

    @Test
    public void testStartNextMatchingActivity_differentAppId_propagatesIntermediary()
            throws RemoteException {
        // App A (Original Caller)
        final int appAUid = 10001;
        final String appAPackage = "com.app.a";

        // App B (Intermediary - untrusted different UID)
        final int appBUid = 10002;
        final String appBPackage = "com.app.b";

        ActivityStarter starter =
                setupStartNextMatchingActivityMock(appAUid, appAPackage, appBUid, appBPackage);

        // Intermediary is untrusted, so identity is squashed to App B
        verify(starter).setCallingUid(eq(appBUid));
        verify(starter).setCallingPackage(eq(appBPackage));
        verify(starter, never()).setCallingUid(eq(appAUid));
    }

    @Test
    public void testStartNextMatchingActivity_sameAppId_propagatesOriginalCaller()
            throws RemoteException {
        // App A (Original Caller)
        final int appAUid = 10001;
        final String appAPackage = "com.app.a";

        // App B (Intermediary - shares same App ID)
        final int appBUid = 10001; // Same UID
        final String appBPackage = "com.app.b";

        ActivityStarter starter =
                setupStartNextMatchingActivityMock(appAUid, appAPackage, appBUid, appBPackage);

        // Intermediary is trusted (same app), so propagate App A
        verify(starter).setCallingUid(eq(appAUid));
        verify(starter).setCallingPackage(eq(appAPackage));
    }

    @Test
    public void testStartNextMatchingActivity_systemUid_propagatesOriginalCaller()
            throws RemoteException {
        // App A (Original Caller)
        final int appAUid = 10001;
        final String appAPackage = "com.app.a";

        // App B (Intermediary - SYSTEM UID like ChooserActivity)
        final int appBUid = android.os.Process.SYSTEM_UID;
        final String appBPackage = "android";

        ActivityStarter starter =
                setupStartNextMatchingActivityMock(appAUid, appAPackage, appBUid, appBPackage);

        // Intermediary is trusted (System), so propagate App A
        verify(starter).setCallingUid(eq(appAUid));
        verify(starter).setCallingPackage(eq(appAPackage));
    }

    @Test
    public void testStartNextMatchingActivity_addsCreatorTokenAfterComponentResolved()
            throws RemoteException {
        // App A (Original Caller)
        final int appAUid = 10001;
        final String appAPackage = "com.app.a";

        // App B (Intermediary - untrusted different UID)
        final int appBUid = 10002;
        final String appBPackage = "com.app.b";

        ActivityManagerInternal amInternal = mock(ActivityManagerInternal.class);
        mAtm.mAmInternal = amInternal;

        // The targetComponent (com.app.target/TargetActivity) is the next matching activity
        // set up by setupStartNextMatchingActivityMock. We want to verify that when
        // addCreatorToken is called, the intent's component has already been updated to this
        // target, rather than still pointing to the caller's component.
        final ComponentName targetComponent = new ComponentName("com.app.target", "TargetActivity");

        final boolean[] calledWithCorrectComponent = {false};
        doAnswer(invocation -> {
            Intent intent = invocation.getArgument(0);
            if (targetComponent.equals(intent.getComponent())) {
                calledWithCorrectComponent[0] = true;
            }
            return null;
        }).when(amInternal).addCreatorToken(any(Intent.class), anyString());

        setupStartNextMatchingActivityMock(appAUid, appAPackage, appBUid, appBPackage);

        assertTrue("addCreatorToken should be called with resolved target component",
                calledWithCorrectComponent[0]);
    }

    @Test
    public void testHasActiveVisibleWindowForDevice_visibleActivity() {
        spyOn(mSupervisor);
        final DisplayContent dc = addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final WindowProcessController wpc = mSystemServicesTestRule.addProcess(
                "pkg", "pkg", TEST_PID, TEST_UID);
        final Task task = new TaskBuilder(mSupervisor).setDisplay(dc).build();
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(wpc)
                .setUid(TEST_UID)
                .build();
        activity.setVisibleRequested(true);

        doReturn(TEST_DEVICE_ID).when(mSupervisor).getDeviceIdForDisplayId(dc.mDisplayId);

        assertTrue(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_DEVICE_ID));
        assertFalse(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_ANOTHER_DEVICE_ID));
    }

    @Test
    public void testHasActiveVisibleWindowForDevice_nonAppWindow() {
        spyOn(mSupervisor);
        final DisplayContent dc = addNewDisplayContentAt(DisplayContent.POSITION_TOP);
        final WindowState window = newWindowBuilder("overlay",
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                .setDisplay(dc)
                .setOwnerId(TEST_UID)
                .build();
        spyOn(window);
        doReturn(true).when(window).isVisible();

        doReturn(TEST_DEVICE_ID).when(mSupervisor).getDeviceIdForDisplayId(dc.mDisplayId);

        assertTrue(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_DEVICE_ID));
        assertFalse(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_ANOTHER_DEVICE_ID));
    }

    @Test
    public void testHasActiveVisibleWindowForDevice_untrustedDisplay_returnsFalse() {
        spyOn(mSupervisor);
        // Create an untrusted display
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm,
                1000 /* width */, 1500 /* height */)
                .setPosition(DisplayContent.POSITION_TOP)
                .build();
        doReturn(false).when(dc).isTrusted();

        final WindowProcessController wpc = mSystemServicesTestRule.addProcess(
                "pkg", "pkg", TEST_PID, TEST_UID);
        final Task task = new TaskBuilder(mSupervisor).setDisplay(dc).build();
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(wpc)
                .setUid(TEST_UID)
                .build();
        activity.setVisibleRequested(true);

        doReturn(TEST_DEVICE_ID).when(mSupervisor).getDeviceIdForDisplayId(dc.mDisplayId);

        // Even though the activity is visible requested, it's on untrusted display,
        // so it should return false.
        assertFalse(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_DEVICE_ID));
    }

    @Test
    public void testHasActiveVisibleWindowForDevice_untrustedDisplay_nonApp_returnsFalse() {
        spyOn(mSupervisor);
        // Create an untrusted display
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm,
                1000 /* width */, 1500 /* height */)
                .setPosition(DisplayContent.POSITION_TOP)
                .build();
        doReturn(false).when(dc).isTrusted();

        final WindowState window = newWindowBuilder("overlay",
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                .setDisplay(dc)
                .setOwnerId(TEST_UID)
                .build();
        spyOn(window);
        doReturn(true).when(window).isVisible();

        doReturn(TEST_DEVICE_ID).when(mSupervisor).getDeviceIdForDisplayId(dc.mDisplayId);

        // Even though the system window is visible, it's on untrusted display,
        // so it should return false.
        assertFalse(mAtm.hasActiveVisibleWindowForDevice(TEST_UID, TEST_DEVICE_ID));
    }

    private ActivityStarter setupStartNextMatchingActivityMock(
            int origUid, String origPackage, int intermediaryUid, String intermediaryPackage)
            throws RemoteException {
        final ComponentName intermediaryComponent =
                new ComponentName(intermediaryPackage, "IntermediaryActivity");
        final Intent intent = new Intent("TEST_ACTION")
                .setPackage(intermediaryPackage)
                .setComponent(intermediaryComponent);

        ActivityRecord intermediaryApp = new ActivityBuilder(mAtm)
                .setComponent(intermediaryComponent)
                .setUid(intermediaryUid)
                .setCreateTask(true)
                .setLaunchedFromPackage(origPackage)
                .setLaunchedFromUid(origUid)
                .setIntent(intent)
                .build();

        intermediaryApp.app = mock(WindowProcessController.class);
        when(intermediaryApp.app.getThread()).thenReturn(mock(IApplicationThread.class));
        when(intermediaryApp.app.hasThread()).thenReturn(true);

        List<ResolveInfo> resolves = new ArrayList<>();

        // Intermediary ResolveInfo (the current activity)
        ResolveInfo res = new ResolveInfo();
        res.activityInfo = new ActivityInfo();
        res.activityInfo.packageName = intermediaryPackage;
        res.activityInfo.name = intermediaryComponent.getClassName();
        res.activityInfo.applicationInfo = new ApplicationInfo();
        res.activityInfo.applicationInfo.packageName = intermediaryPackage;
        res.activityInfo.applicationInfo.uid = intermediaryUid;
        resolves.add(res);

        // Target ResolveInfo (the victim/next activity)
        ResolveInfo nextRes = new ResolveInfo();
        nextRes.activityInfo = new ActivityInfo();
        nextRes.activityInfo.packageName = "com.app.target";
        nextRes.activityInfo.name = "TargetActivity";
        nextRes.activityInfo.applicationInfo = new ApplicationInfo();
        nextRes.activityInfo.applicationInfo.packageName = "com.app.target";
        nextRes.activityInfo.applicationInfo.uid = 10003;
        resolves.add(nextRes);

        final IPackageManager mockIPackageManager = mock(IPackageManager.class);

        final MockitoSession session = mockitoSession()
                .spyStatic(AppGlobals.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
        try {
            doReturn(mockIPackageManager).when(AppGlobals::getPackageManager);
            doReturn(new ParceledListSlice<>(resolves)).when(mockIPackageManager)
                    .queryIntentActivities(any(Intent.class), any(), anyLong(), anyInt());

            ActivityStartController startController = spy(mAtm.getActivityStartController());
            doReturn(startController).when(mAtm).getActivityStartController();

            ActivityStarter starter = spy(new ActivityStarter(startController, mAtm,
                    mSupervisor, mock(ActivityStartInterceptor.class), mock(UserHelper.class)));
            doReturn(starter).when(startController).obtainStarter(any(Intent.class), anyString());
            doReturn(ActivityManager.START_SUCCESS).when(starter).execute();

            mAtm.startNextMatchingActivity(intermediaryApp.token, intent, null);

            return starter;
        } finally {
            session.finishMocking();
        }
    }

    private WindowProcessController setupDreamProcess(String packageName, int uid, int pid,
            ApplicationInfo appInfo) {
        final int userId = UserHandle.getUserId(uid);

        final WindowProcessController wpc = new WindowProcessController(mAtm, appInfo,
                packageName, uid, userId, mock(ProcessRecordInternal.class) /* owner */,
                mock(WindowProcessListener.class));
        wpc.setPid(pid);
        wpc.setThread(mock(IApplicationThread.class));

        mAtm.mProcessMap.put(pid, wpc);
        mAtm.mProcessNames.put(packageName, uid, wpc);
        return wpc;
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void focusTopTask_withTransition_collectsIntoTransition() {
        registerTestTransitionPlayer();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final Transition transition = mAtm.getTransitionController().createTransition(
                WindowManager.TRANSIT_OPEN);

        mAtm.focusTopTask(mDisplayContent.mDisplayId, transition);

        assertTrue(transition.mParticipants.contains(task));
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void focusTopTask_withoutTransition_doesNotCollectIntoActiveTransition() {
        registerTestTransitionPlayer();
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final Transition transition = mAtm.getTransitionController().createTransition(
                WindowManager.TRANSIT_OPEN);

        mAtm.focusTopTask(mDisplayContent.mDisplayId);

        assertFalse(transition.mParticipants.contains(task));
    }

    @Test
    public void testStartActivityAsCaller_ignoreTargetSecurity_nonSystemUid_throwsException() {
        final MockitoSession session =
                mockitoSession().strictness(Strictness.LENIENT)
                        .spyStatic(ActivityTaskManagerService.class)
                        .startMocking();
        try {
            doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(Manifest.permission.START_ACTIVITY_AS_CALLER), anyInt(), anyInt()));

            final ActivityRecord sourceRecord = new ActivityBuilder(mAtm)
                    .setCreateTask(true)
                    .setComponent(new ComponentName("android", "NfcResolverActivity"))
                    .setUid(1027)
                    .setLaunchedFromUid(1027)
                    .build();

            final Intent intent = new Intent();
            intent.setComponent(new ComponentName("com.test", "TargetActivity"));

            assertThrows(SecurityException.class, () ->
                    mAtm.startActivityAsCaller(null /* caller */, "android" /* callingPackage */,
                            intent, null /* resolvedType */, sourceRecord.token /* resultTo */,
                            null /* resultWho */, 0 /* requestCode */, 0 /* startFlags */,
                            null /* profilerInfo */, null /* bOptions */,
                            true /* ignoreTargetSecurity */, 0 /* userId */));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testStartActivityAsCaller_ignoreTargetSecurity_systemUid_allowed() {
        final ActivityStarter starter = setupStarterMock();
        doReturn(starter).when(starter).setCallingFeatureId(any());
        doReturn(starter).when(starter).setResolvedType(any());
        doReturn(starter).when(starter).setResultTo(any());
        doReturn(starter).when(starter).setResultWho(any());
        doReturn(starter).when(starter).setRequestCode(anyInt());
        doReturn(starter).when(starter).setStartFlags(anyInt());
        doReturn(starter).when(starter).setUserId(anyInt());
        doReturn(starter).when(starter).setIgnoreTargetSecurity(anyBoolean());
        doReturn(starter).when(starter).setFilterCallingUid(anyInt());

        final ActivityRecord sourceRecord = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setComponent(new ComponentName("android", "ChooserActivity"))
                .setUid(Process.SYSTEM_UID)
                .setLaunchedFromUid(1027)
                .build();

        final Intent intent = new Intent();
        intent.setComponent(new ComponentName("com.test", "TargetActivity"));

        mAtm.startActivityAsCaller(null /* caller */, "android" /* callingPackage */,
                intent, null /* resolvedType */, sourceRecord.token /* resultTo */,
                null /* resultWho */, 0 /* requestCode */, 0 /* startFlags */,
                null /* profilerInfo */, null /* bOptions */,
                true /* ignoreTargetSecurity */, 0 /* userId */);
    }

    private ActivityStarter setupStarterMock() {
        final ActivityStartController startController = mock(ActivityStartController.class);
        doReturn(startController).when(mAtm).getActivityStartController();
        final ActivityStarter starter = mock(ActivityStarter.class, Mockito.RETURNS_DEEP_STUBS);
        doReturn(starter).when(startController).obtainStarter(any(), anyString());

        // Ensure builder methods return the starter mock
        doReturn(starter).when(starter).setCallingUid(anyInt());
        doReturn(starter).when(starter).setCallingPid(anyInt());
        doReturn(starter).when(starter).setCallingPackage(any());
        doReturn(starter).when(starter).setActivityInfo(any());
        doReturn(starter).when(starter).setActivityOptions(any());
        doReturn(starter).when(starter).setRealCallingUid(anyInt());
        doReturn(starter).when(starter).setAllowBalExemptionForSystemProcess(anyBoolean());

        // We need to return a real task for AppTaskImpl.
        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        doAnswer(invocation -> {
            Object[] args = invocation.getArguments();
            ((ActivityRecord[]) args[0])[0] = activityRecord;
            return starter;
        }).when(starter).setOutActivity(any());

        doReturn(ActivityManager.START_SUCCESS).when(starter).execute();
        return starter;
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveAllTasks_invalidFromDisplay_noOp() {
        spyOn(mAtm.mWindowOrganizerController);
        final DisplayContent toDc = createNewDisplay();
        mAtm.getAtmInternal().moveAllTasks(99999, toDc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());
        verify(mAtm.mWindowOrganizerController, never()).startNewTransition(anyInt(), any());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveAllTasks_invalidToDisplay_noOp() {
        spyOn(mAtm.mWindowOrganizerController);
        final DisplayContent fromDc = createNewDisplay();
        mAtm.getAtmInternal().moveAllTasks(fromDc.getDisplayId(), 99999,
                android.os.Process.myPid(), android.os.Process.myUid());
        verify(mAtm.mWindowOrganizerController, never()).startNewTransition(anyInt(), any());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveAllTasks_sameDisplay_noOp() {
        spyOn(mAtm.mWindowOrganizerController);
        final DisplayContent dc = createNewDisplay();
        mAtm.getAtmInternal().moveAllTasks(dc.getDisplayId(), dc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());
        verify(mAtm.mWindowOrganizerController, never()).startNewTransition(anyInt(), any());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveAllTasks_validDisplays_issuesReparentTasksTransition() {
        spyOn(mAtm.mWindowOrganizerController);
        final DisplayContent fromDc = createNewDisplay();
        final DisplayContent toDc = createNewDisplay();
        mAtm.getAtmInternal().moveAllTasks(fromDc.getDisplayId(), toDc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());
        verify(mAtm.mWindowOrganizerController).startNewTransition(eq(TRANSIT_TO_FRONT), any());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveAllTasks_placementDenied_throwsSecurityException() {
        final DisplayContent fromDc = createNewDisplay();
        final DisplayContent toDc = createNewDisplay();
        final Task task = new TaskBuilder(mSupervisor).setDisplay(fromDc).build();

        spyOn(mAtm.mDisplayLaunchPermissionChecker);
        doReturn(false).when(mAtm.mDisplayLaunchPermissionChecker).canPlaceEntityOnDisplay(
                anyInt(), anyInt(), anyInt(), anyInt(), any(Task.class));

        assertThrows(SecurityException.class, () -> {
            mAtm.getAtmInternal().moveAllTasks(fromDc.getDisplayId(), toDc.getDisplayId(),
                    android.os.Process.myPid(), android.os.Process.myUid());
        });
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveRecordedTask_validTarget_startsTransitionAndReparentsTask() {
        final DisplayContent dc = createNewDisplay();
        spyOn(dc);
        doReturn(true).when(dc).isCurrentlyRecording();
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        doReturn(task).when(dc).getCurrentlyRecordedTask();

        mAtm.getAtmInternal().moveRecordedTask(dc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());

        assertEquals(dc.getDefaultTaskDisplayArea(), task.getDisplayArea());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveRecordedTask_sameDisplay_noOp() {
        final DisplayContent dc = createNewDisplay();
        spyOn(dc);
        doReturn(true).when(dc).isCurrentlyRecording();
        final Task task = new TaskBuilder(mSupervisor).setDisplay(dc).build();
        doReturn(task).when(dc).getCurrentlyRecordedTask();

        mAtm.getAtmInternal().moveRecordedTask(dc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());

        assertEquals(dc.getDefaultTaskDisplayArea(), task.getDisplayArea());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveRecordedTask_placementDenied_throwsSecurityException() {
        final DisplayContent dc = createNewDisplay();
        spyOn(dc);
        doReturn(true).when(dc).isCurrentlyRecording();
        final Task task = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        doReturn(task).when(dc).getCurrentlyRecordedTask();

        spyOn(mAtm.mDisplayLaunchPermissionChecker);
        doReturn(false).when(mAtm.mDisplayLaunchPermissionChecker).canPlaceEntityOnDisplay(
                anyInt(), anyInt(), anyInt(), anyInt(), any(Task.class));

        assertThrows(SecurityException.class, () -> {
            mAtm.getAtmInternal().moveRecordedTask(dc.getDisplayId(),
                    android.os.Process.myPid(), android.os.Process.myUid());
        });
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMoveRecordedTask_invalidDisplayOrNotRecording_noOp() {
        spyOn(mAtm.mWindowOrganizerController);
        final DisplayContent dc = createNewDisplay();
        mAtm.getAtmInternal().moveRecordedTask(dc.getDisplayId(),
                android.os.Process.myPid(), android.os.Process.myUid());
        verify(mAtm.mWindowOrganizerController, never()).startNewTransition(anyInt(), any());
    }

    @Test
    @DisableFlags(FLAG_DEPRECATE_ACTIVITY_EMBEDDING_PERMISSION)
    public void testMoveTaskToFront_demotesToUntrustedDisplay_throwsSecurityException() {
        // Create a virtual display (untrusted) owned by the calling UID
        final DisplayContent virtualDisplay = new TestDisplayContent.Builder(mAtm, 1000, 1000)
                .setType(Display.TYPE_VIRTUAL)
                .removeFlags(Display.FLAG_TRUSTED)
                .setOwnerUid(Binder.getCallingUid())
                .build();

        // Create a task with two activities: one allowed to be embedded/moved to the display,
        // and one disallowed.
        final Task task = new TaskBuilder(mSupervisor).setCreateActivity(true).build();
        final ActivityRecord allowedActivity = task.getTopNonFinishingActivity();
        assertNotNull(allowedActivity);
        allowedActivity.info.flags |= ActivityInfo.FLAG_ALLOW_EMBEDDED;

        final ActivityRecord disallowedActivity = new ActivityBuilder(mAtm).setTask(task).build();
        disallowedActivity.info.flags &= ~ActivityInfo.FLAG_ALLOW_EMBEDDED;

        // Prepare options targeting the virtual display
        final ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchDisplayId(virtualDisplay.mDisplayId);
        final Bundle bOptions = options.toBundle();

        // Run with mocked permissions
        final MockitoSession session =
                mockitoSession().strictness(Strictness.LENIENT)
                        .spyStatic(ActivityTaskManagerService.class)
                        .startMocking();
        try {
            // Grant REORDER_TASKS to allow entering the API
            doReturn(PERMISSION_GRANTED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(android.Manifest.permission.REORDER_TASKS), anyInt(), anyInt()));
            // Grant ACTIVITY_EMBEDDING so the allowedActivity can pass embedding permission checks
            doReturn(PERMISSION_GRANTED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(android.Manifest.permission.ACTIVITY_EMBEDDING), anyInt(), anyInt()));
            // Deny INTERNAL_SYSTEM_WINDOW to ensure display checks are enforced
            doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(android.Manifest.permission.INTERNAL_SYSTEM_WINDOW), anyInt(), anyInt()));

            // Verify that calling moveTaskToFront throws SecurityException due to the disallowed
            // activity
            assertThrows(SecurityException.class, () -> {
                mAtm.moveTaskToFront(null /* appThread */, DEFAULT_PACKAGE_NAME, task.mTaskId,
                        0 /* flags */, bOptions);
            });
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testEnforceActivityProfilerOrDebugPermissions() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        doThrow(new SecurityException("Permission Denial"))
                .when(mAtm.mAmInternal)
                .enforceCallingPermission(eq(android.Manifest.permission.SET_ACTIVITY_WATCHER),
                        anyString());

        // Normal start (no profiler info, no debug flags) should not throw
        mAtm.enforceActivityProfilerOrDebugPermissions(0, null, "test");

        // ProfilerInfo non-null should throw SecurityException
        assertThrows(SecurityException.class,
                () -> mAtm.enforceActivityProfilerOrDebugPermissions(0,
                        new ProfilerInfo("f", null, 0, false, false, null, false, 0, false, 0),
                        "test"));

        // START_FLAG_DEBUG should throw SecurityException
        assertThrows(SecurityException.class,
                () -> mAtm.enforceActivityProfilerOrDebugPermissions(
                        ActivityManager.START_FLAG_DEBUG, null, "test"));

        // START_FLAG_NATIVE_DEBUGGING should throw SecurityException
        assertThrows(SecurityException.class,
                () -> mAtm.enforceActivityProfilerOrDebugPermissions(
                        ActivityManager.START_FLAG_NATIVE_DEBUGGING, null, "test"));

        // START_FLAG_TRACK_ALLOCATION should throw SecurityException
        assertThrows(SecurityException.class,
                () -> mAtm.enforceActivityProfilerOrDebugPermissions(
                        ActivityManager.START_FLAG_TRACK_ALLOCATION, null, "test"));

        // START_FLAG_DEBUG_SUSPEND should throw SecurityException
        assertThrows(SecurityException.class,
                () -> mAtm.enforceActivityProfilerOrDebugPermissions(
                        ActivityManager.START_FLAG_DEBUG_SUSPEND, null, "test"));

        // Verify all 5 IActivityTaskManager entry points that accept ProfilerInfo
        final ProfilerInfo profilerInfo =
                new ProfilerInfo("f", null, 0, false, false, null, false, 0, false, 0);

        assertThrows(SecurityException.class,
                () -> mAtm.startActivityAsUser(null, "pkg", null, new Intent(), null, null,
                        null, 0, 0, profilerInfo, null, 0));

        assertThrows(SecurityException.class,
                () -> mAtm.startActivity(null, "pkg", null, new Intent(), null, null,
                        null, 0, 0, profilerInfo, null));

        assertThrows(SecurityException.class,
                () -> mAtm.startActivityAndWait(null, "pkg", null, new Intent(), null, null,
                        null, 0, 0, profilerInfo, null, 0));

        assertThrows(SecurityException.class,
                () -> mAtm.startActivityAsCaller(null, "pkg", new Intent(), null, null, null,
                        0, 0, profilerInfo, null, false, 0));

        assertThrows(SecurityException.class,
                () -> mAtm.startVoiceActivity("pkg", null, 0, 0, new Intent(), null, null,
                        null, 0, profilerInfo, null, 0));
    }

    @Test
    @EnableFlags(FLAG_SHELL_CONTROLLED_LAUNCH_PARAMS)
    public void testGetLaunchParamsControllerV2_initialized_returnsController() {
        assertNotNull(mAtm.getLaunchParamsControllerV2());
    }

    private ActivityStarter setupPrewarmStarterMock(ActivityRecord activityRecord) {
        final ActivityStarter starter = mock(ActivityStarter.class, Mockito.RETURNS_DEEP_STUBS);
        final ActivityStartController startController = mAtm.getActivityStartController();
        spyOn(startController);
        doReturn(starter).when(startController).obtainStarter(any(), anyString());

        doReturn(starter).when(starter).setActivityOptions(any());
        doReturn(starter).when(starter).setUserId(anyInt());

        if (activityRecord != null) {
            spyOn(activityRecord);
            doReturn(false).when(activityRecord).attachedToProcess();
        }

        doAnswer(invocation -> {
            Object[] args = invocation.getArguments();
            ((ActivityRecord[]) args[0])[0] = activityRecord;
            return starter;
        }).when(starter).setOutActivity(any());

        doReturn(ActivityManager.START_SUCCESS).when(starter).execute();

        spyOn(mAtm.mTaskSupervisor);
        doNothing().when(mAtm.mTaskSupervisor)
                .startSpecificActivity(any(), anyBoolean(), anyBoolean());

        return starter;
    }

    @Test
    public void testPrewarmPackage_permissionDenied_throwsSecurityException() {
        final MockitoSession session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(ActivityTaskManagerService.class)
                .startMocking();
        try {
            doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(Manifest.permission.MANAGE_ACTIVITY_TASKS), anyInt(), anyInt()));
            doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                    eq(Manifest.permission.MANAGE_ACTIVITY_STACKS), anyInt(), anyInt()));

            assertThrows(SecurityException.class, () ->
                    mAtm.prewarmPackage("com.test.app", mock(RemoteCallback.class), 0));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    @DisableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_flagDisabled_returnsFalseAndNotifiesCallback() {
        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage("com.test.app", callback, 0);

        assertFalse(result);
        verify(callback).sendResult(isNull());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_nullPackageName_returnsFalseAndNotifiesCallback() {
        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(null, callback, 0);

        assertFalse(result);
        verify(callback).sendResult(isNull());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_noExportedMainActivity_returnsFalseAndNotifiesCallback() {
        final String packageName = "com.test.noexport";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        doReturn(null).when(pm).getLaunchIntentForPackage(packageName);

        final ResolveInfo unexportedInfo = new ResolveInfo();
        unexportedInfo.activityInfo = new ActivityInfo();
        unexportedInfo.activityInfo.packageName = packageName;
        unexportedInfo.activityInfo.name = "UnexportedActivity";
        unexportedInfo.activityInfo.exported = false;
        unexportedInfo.activityInfo.enabled = true;

        final ResolveInfo disabledInfo = new ResolveInfo();
        disabledInfo.activityInfo = new ActivityInfo();
        disabledInfo.activityInfo.packageName = packageName;
        disabledInfo.activityInfo.name = "DisabledActivity";
        disabledInfo.activityInfo.exported = true;
        disabledInfo.activityInfo.enabled = false;

        doReturn(List.of(unexportedInfo, disabledInfo)).when(pm)
                .queryIntentActivities(any(Intent.class), anyInt());
        doReturn(List.of(unexportedInfo, disabledInfo)).when(pm)
                .queryIntentActivities(any(Intent.class),
                        any(PackageManager.ResolveInfoFlags.class));

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertFalse(result);
        verify(callback).sendResult(isNull());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_launchIntentAvailable_startsActivityWithFlags() {
        final String packageName = "com.test.launchintent";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityStarter starter = setupPrewarmStarterMock(activityRecord);
        final ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        final ActivityStartController startController = mAtm.getActivityStartController();
        doReturn(starter).when(startController)
                .obtainStarter(intentCaptor.capture(), eq("start-in-bg"));

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertTrue(result);
        final Intent capturedIntent = intentCaptor.getValue();
        assertEquals(new ComponentName(packageName, "MainActivity"), capturedIntent.getComponent());
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION,
                capturedIntent.getFlags()
                        & (Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_fallbackToExportedMainActivity_resolvesComponent() {
        final String packageName = "com.test.fallback";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        doReturn(null).when(pm).getLaunchIntentForPackage(packageName);

        final ResolveInfo exportedInfo = new ResolveInfo();
        exportedInfo.activityInfo = new ActivityInfo();
        exportedInfo.activityInfo.packageName = packageName;
        exportedInfo.activityInfo.name = "ExportedMainActivity";
        exportedInfo.activityInfo.exported = true;
        exportedInfo.activityInfo.enabled = true;
        exportedInfo.activityInfo.applicationInfo = new ApplicationInfo();
        exportedInfo.activityInfo.applicationInfo.packageName = packageName;
        exportedInfo.activityInfo.applicationInfo.enabled = true;

        doReturn(List.of(exportedInfo)).when(pm).queryIntentActivities(any(), anyInt());
        doReturn(List.of(exportedInfo)).when(pm)
                .queryIntentActivities(any(), any(PackageManager.ResolveInfoFlags.class));

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityStarter starter = setupPrewarmStarterMock(activityRecord);
        final ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        final ActivityStartController startController = mAtm.getActivityStartController();
        doReturn(starter).when(startController)
                .obtainStarter(intentCaptor.capture(), eq("start-in-bg"));

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertTrue(result);
        final Intent capturedIntent = intentCaptor.getValue();
        assertEquals(new ComponentName(packageName, "ExportedMainActivity"),
                capturedIntent.getComponent());
        assertEquals(Intent.ACTION_MAIN, capturedIntent.getAction());
        assertEquals(packageName, capturedIntent.getPackage());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_startResultFailed_returnsFalseAndNotifiesCallback() {
        final String packageName = "com.test.startfailed";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityStarter starter = setupPrewarmStarterMock(activityRecord);
        doReturn(ActivityManager.START_ABORTED).when(starter).execute();

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertFalse(result);
        verify(callback).sendResult(isNull());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_outActivityNull_returnsFalseAndNotifiesCallback() {
        final String packageName = "com.test.nulloutactivity";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        setupPrewarmStarterMock(null);

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertFalse(result);
        verify(callback).sendResult(isNull());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void
            testPrewarmPackage_activityAlreadyAttachedToProcess_sendsEmptyBundleAndReturnsTrue() {
        final String packageName = "com.test.attached";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        setupPrewarmStarterMock(activityRecord);
        doReturn(true).when(activityRecord).attachedToProcess();

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertTrue(result);
        verify(callback).sendResult(eq(Bundle.EMPTY));
        assertFalse(activityRecord.mPrewarming);
        assertNull(activityRecord.mStartInBgCompleteCallback);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void
            testPrewarmPackage_activityNotAttached_marksPrewarmingAndStartsSpecificActivity() {
        final String packageName = "com.test.notattached";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        setupPrewarmStarterMock(activityRecord);

        final RemoteCallback callback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, callback,
                mAtm.mContext.getUserId());

        assertTrue(result);
        assertTrue(activityRecord.mPrewarming);
        assertEquals(callback, activityRecord.mStartInBgCompleteCallback);
        verify(mAtm.mTaskSupervisor)
                .startSpecificActivity(eq(activityRecord), eq(false), eq(false));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testPrewarmPackage_multipleCallbacks_chainsCallbacks() {
        final String packageName = "com.test.chain";
        final PackageManager pm = mAtm.mContext.getPackageManager();
        final Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(packageName, "MainActivity"));
        doReturn(launchIntent).when(pm).getLaunchIntentForPackage(packageName);

        final ActivityRecord activityRecord = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final RemoteCallback firstCallback = mock(RemoteCallback.class);
        activityRecord.mStartInBgCompleteCallback = firstCallback;
        activityRecord.mPrewarming = true;

        setupPrewarmStarterMock(activityRecord);

        final RemoteCallback secondCallback = mock(RemoteCallback.class);
        final boolean result = mAtm.prewarmPackage(packageName, secondCallback,
                mAtm.mContext.getUserId());

        assertTrue(result);
        assertNotNull(activityRecord.mStartInBgCompleteCallback);
        verify(mAtm.mTaskSupervisor, never())
                .startSpecificActivity(any(), anyBoolean(), anyBoolean());

        // Verify that triggering the combined callback notifies both callbacks
        final Bundle testResult = new Bundle();
        testResult.putString("key", "value");
        activityRecord.mStartInBgCompleteCallback.sendResult(testResult);

        verify(firstCallback).sendResult(eq(testResult));
        verify(secondCallback).sendResult(eq(testResult));
    }
}
