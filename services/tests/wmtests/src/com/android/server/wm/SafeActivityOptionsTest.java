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

import static android.Manifest.permission.MANAGE_ACTIVITY_TASKS;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT;
import static android.view.Display.DEFAULT_DISPLAY;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.junit.Assert.assertNotNull;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.PictureInPictureParams;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Looper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.RemoteAnimationAdapter;
import android.window.RemoteTransition;
import android.window.WindowContainerToken;

import androidx.test.filters.MediumTest;

import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

/**
 * Build/Install/Run:
 *  atest WmTests:SafeActivityOptionsTest
 */
@MediumTest
@Presubmit
public class SafeActivityOptionsTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(DEVICE_DEFAULT);

    private MockitoSession mMockingSession;
    private ActivityTaskSupervisor mTaskSupervisor;

    @Before
    public void setUp() {
        mMockingSession = mockitoSession()
                .mockStatic(ActivityTaskManagerService.class)
                .mockStatic(ActivityManager.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
        doReturn(false).when(() -> ActivityManager.isRunningInUserTestHarness());
        mTaskSupervisor = createMockedSupervisor();
    }

    @After
    public void tearDown() {
        mMockingSession.finishMocking();
    }

    @Test
    public void testMerge() {
        final ActivityOptions opts1 = ActivityOptions.makeBasic();
        opts1.setLaunchDisplayId(5);
        final ActivityOptions opts2 = ActivityOptions.makeBasic();
        opts2.setLaunchDisplayId(6);
        final SafeActivityOptions options = new SafeActivityOptions(opts1,
                Binder.getCallingPid(), Binder.getCallingUid());
        final ActivityOptions result = options.mergeActivityOptions(opts1, opts2);
        assertEquals(6, result.getLaunchDisplayId());
    }

    @Test
    public void test_selectiveCloneDisplayOptions() {
        final WindowContainerToken token = mock(WindowContainerToken.class);
        final int launchDisplayId = 5;
        final int callerDisplayId = 6;

        final SafeActivityOptions clone = new SafeActivityOptions(ActivityOptions.makeBasic()
                .setLaunchTaskDisplayArea(token)
                .setLaunchDisplayId(launchDisplayId)
                .setCallerDisplayId(callerDisplayId),
                Binder.getCallingPid(), Binder.getCallingUid())
                .selectiveCloneLaunchOptions();

        assertSame(clone.getOriginalOptions().getLaunchTaskDisplayArea(), token);
        assertEquals(clone.getOriginalOptions().getLaunchDisplayId(), launchDisplayId);
        assertEquals(clone.getOriginalOptions().getCallerDisplayId(), callerDisplayId);
    }

    @Test
    public void test_selectiveCloneLunchRootTask() {
        final WindowContainerToken token = mock(WindowContainerToken.class);
        final SafeActivityOptions clone = new SafeActivityOptions(
                ActivityOptions.makeBasic().setLaunchRootTask(token),
                Binder.getCallingPid(), Binder.getCallingUid())
                .selectiveCloneLaunchOptions();

        assertSame(clone.getOriginalOptions().getLaunchRootTask(), token);
    }

    @Test
    public void test_selectiveCloneLunchRemoteTransition() {
        final RemoteTransition transition = mock(RemoteTransition.class);
        final SafeActivityOptions clone = new SafeActivityOptions(
                ActivityOptions.makeRemoteTransition(transition),
                Binder.getCallingPid(), Binder.getCallingUid())
                .selectiveCloneLaunchOptions();

        assertSame(clone.getOriginalOptions().getRemoteTransition(), transition);
    }

    @Test
    public void test_cloneWithCallerOptions() {
        final ActivityOptions originalOpts = ActivityOptions.makeBasic();
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();
        final SafeActivityOptions original = new SafeActivityOptions(originalOpts,
            callingPid, callingUid);

        final ActivityOptions callerOpts = ActivityOptions.makeBasic();
        final SafeActivityOptions clone = original.cloneWithCallerOptions(callerOpts,
                callingPid + 1, callingUid + 1);

        assertSame(clone.getOriginalOptions(), originalOpts);
        assertSame(original.getOriginalOptions(), originalOpts);
        assertNotSame(original, clone);
        assertEquals(callingPid + 1, clone.getRealCallingPid());
        assertEquals(callingUid + 1, clone.getRealCallingUid());
    }

    @Test
    public void test_getOptions() {
        doReturn(PERMISSION_DENIED).when(() -> ActivityTaskManagerService.checkPermission(
                any(), anyInt(), anyInt()));

        ActivityOptions activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLaunchTaskId(100);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setDisableStartingWindow(true);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setTransientLaunch();
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setDismissKeyguardIfInsecure();
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLaunchActivityType(ACTIVITY_TYPE_STANDARD);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLaunchedFromBubble(true);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setTaskAlwaysOnTop(true);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLaunchDisplayId(DEFAULT_DISPLAY);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLockTaskEnabled(true);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeCustomTaskAnimation(
                getInstrumentation().getContext(), 0, 0, null, null, null);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        RemoteAnimationAdapter remoteAnimationAdapter = mock(RemoteAnimationAdapter.class);
        RemoteTransition remoteTransition = mock(RemoteTransition.class);
        activityOptions = ActivityOptions.makeRemoteAnimation(remoteAnimationAdapter);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeRemoteAnimation(remoteAnimationAdapter,
                remoteTransition);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setRemoteAnimationAdapter(remoteAnimationAdapter);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeRemoteTransition(remoteTransition);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setRemoteTransition(remoteTransition);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setLaunchWindowingMode(WINDOWING_MODE_PINNED);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        activityOptions = ActivityOptions.makeBasic();
        activityOptions.setMovableTaskRequired(true);
        verifySecureExceptionThrown(activityOptions, mTaskSupervisor);

        verifySecureExceptionThrown(activityOptions, mTaskSupervisor, mock(TaskDisplayArea.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_PROTECT_SET_LAUNCH_WINDOWING_MODE_API)
    public void launchWindowingMode_permissionGranted_activityOptionsPass() {
        setPermission(MANAGE_ACTIVITY_TASKS, PERMISSION_GRANTED);

        var opts = ActivityOptions.makeBasic();
        opts.setLaunchWindowingMode(WINDOWING_MODE_FREEFORM);
        SafeActivityOptions safeOptions = new SafeActivityOptions(opts, Binder.getCallingPid(),
                Binder.getCallingUid());

        safeOptions.getOptions(mTaskSupervisor);
    }

    @Test
    @EnableFlags(Flags.FLAG_PROTECT_SET_LAUNCH_WINDOWING_MODE_API)
    public void launchWindowingMode_permissionDenied_securityExceptionThrown() {
        setPermission(MANAGE_ACTIVITY_TASKS, PERMISSION_DENIED);

        var opts = ActivityOptions.makeBasic();
        opts.setLaunchWindowingMode(WINDOWING_MODE_FREEFORM);
        SafeActivityOptions safeOptions = new SafeActivityOptions(opts, Binder.getCallingPid(),
                Binder.getCallingUid());

        assertThrows(SecurityException.class, () -> safeOptions.getOptions(mTaskSupervisor));
    }

    @Test
    public void launchIntoPip_differentUid_securityExceptionThrown() {
        final ActivityOptions opts = ActivityOptions.makeLaunchIntoPip(
                new PictureInPictureParams.Builder().build());
        final SafeActivityOptions safeOptions = new SafeActivityOptions(opts,
                Binder.getCallingPid(), Binder.getCallingUid());

        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.applicationInfo = new ApplicationInfo();
        aInfo.applicationInfo.uid = Binder.getCallingUid() + 1;

        assertThrows(SecurityException.class,
                () -> safeOptions.getOptions(null, aInfo, null, mTaskSupervisor));
    }

    @Test
    public void launchIntoPip_sameUid_activityOptionsPass() {
        final ActivityOptions opts = ActivityOptions.makeLaunchIntoPip(
                new PictureInPictureParams.Builder().build());
        final SafeActivityOptions safeOptions = new SafeActivityOptions(opts,
                Binder.getCallingPid(), Binder.getCallingUid());

        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.applicationInfo = new ApplicationInfo();
        aInfo.applicationInfo.uid = Binder.getCallingUid();

        safeOptions.getOptions(null, aInfo, null, mTaskSupervisor);
    }

    private void verifySecureExceptionThrown(ActivityOptions activityOptions,
            ActivityTaskSupervisor taskSupervisor) {
        verifySecureExceptionThrown(activityOptions, taskSupervisor, null /* mockTda */);
    }

    /**
     * Verifies that when mRealCallingUid is unset, checkPermissions uses callingUid
     * as initiatorUid when checking if launch on display is allowed.
     */
    @Test
    public void getOptions_checkDisplayLaunchPermission_initiatorUidDefaultsToCallingUid() {
        final int callingPid = 1234;
        final int callingUid = 5678;
        final int launchDisplayId = 2;
        final ActivityOptions opts = ActivityOptions.makeBasic();
        opts.setLaunchDisplayId(launchDisplayId);

        final SafeActivityOptions options = new SafeActivityOptions(opts, callingPid, callingUid);
        final ActivityInfo aInfo = new ActivityInfo();
        aInfo.applicationInfo = new ApplicationInfo();
        aInfo.applicationInfo.uid = callingUid;

        // Allow launching on display only when initiatorUid equals callingUid
        doReturn(true).when(mTaskSupervisor.mService.mDisplayLaunchPermissionChecker)
                .isCallerAllowedToLaunchOnDisplay(
                        eq(callingPid), eq(callingUid), eq(callingUid),
                        eq(launchDisplayId), eq(aInfo));

        assertNotNull(options.getOptions(null, aInfo, null, mTaskSupervisor));
    }

    private void verifySecureExceptionThrown(ActivityOptions activityOptions,
            ActivityTaskSupervisor taskSupervisor, TaskDisplayArea mockTda) {
        SafeActivityOptions safeActivityOptions = new SafeActivityOptions(activityOptions,
                Binder.getCallingPid(), Binder.getCallingUid());
        if (mockTda != null) {
            spyOn(safeActivityOptions);
            doReturn(mockTda).when(safeActivityOptions).getLaunchTaskDisplayArea(any(), any());
        }
        final ActivityInfo aInfo = mock(ActivityInfo.class);
        assertThrows(SecurityException.class,
                () -> safeActivityOptions.getOptions(null, aInfo, null, taskSupervisor));
    }

    private ActivityTaskSupervisor createMockedSupervisor() {
        final ActivityTaskManagerService atm = mock(ActivityTaskManagerService.class);
        final LockTaskController lockTaskController = mock(LockTaskController.class);
        doReturn(lockTaskController).when(atm).getLockTaskController();
        doReturn(false).when(lockTaskController).isPackageAllowlisted(anyInt(), any());

        atm.mDisplayLaunchPermissionChecker = new DisplayLaunchPermissionChecker(atm);
        spyOn(atm.mDisplayLaunchPermissionChecker);
        // Default behavior for caller allowed checks
        doReturn(false).when(atm.mDisplayLaunchPermissionChecker)
                .isCallerAllowedToLaunchOnDisplay(anyInt(), anyInt(), anyInt(), anyInt(), any());
        doReturn(false).when(atm.mDisplayLaunchPermissionChecker)
                .isCallerAllowedToLaunchOnTaskDisplayArea(anyInt(), anyInt(),
                        anyInt(), any(), any());

        final ActivityTaskSupervisor taskSupervisor =
                new ActivityTaskSupervisor(atm, mock(Looper.class));
        spyOn(taskSupervisor);

        taskSupervisor.mRecentTasks = mock(RecentTasks.class);
        doReturn(false).when(taskSupervisor.mRecentTasks).isCallerRecents(anyInt());

        return taskSupervisor;
    }

    private void setPermission(String permission, int result) {
        doReturn(result).when(() -> ActivityTaskManagerService.checkPermission(
                eq(permission), anyInt(), anyInt()));
    }
}
