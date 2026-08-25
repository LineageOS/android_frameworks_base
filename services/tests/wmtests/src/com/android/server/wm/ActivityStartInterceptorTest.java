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

import static android.content.pm.ActivityInfo.LOCK_TASK_LAUNCH_MODE_DEFAULT;
import static android.content.pm.ApplicationInfo.FLAG_SUSPENDED;
import static android.provider.Settings.ACTION_SHOW_SUSPENDED_PACKAGE_ADMIN_SUPPORT_DETAILS;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.times;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.server.pm.PackageManagerService.PLATFORM_PACKAGE_NAME;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.TaskInfo;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.SuspendDialogInfo;
import android.content.pm.UserInfo;
import android.content.pm.UserPackage;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.MediaStore;
import android.testing.DexmakerShareClassLoaderRule;
import android.util.Pair;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;

import com.android.internal.app.BlockedAppActivity;
import com.android.internal.app.HarmfulAppWarningActivity;
import com.android.internal.app.LockedAppActivity;
import com.android.internal.app.SuspendedAppActivity;
import com.android.internal.app.UnlaunchableAppActivity;
import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService;
import com.android.server.am.psc.ProcessRecordInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;

/**
 * Unit tests for {@link ActivityStartInterceptorTest}.
 *
 * Build/Install/Run:
 * atest WmTests:ActivityStartInterceptorTest
 */
@SmallTest
@Presubmit
public class ActivityStartInterceptorTest {
    private static final int TEST_USER_ID = 1;
    private static final int TEST_REAL_CALLING_UID = 2;
    private static final int TEST_REAL_CALLING_PID = 3;
    private static final String TEST_CALLING_PACKAGE = "com.test.caller";
    private static final int TEST_START_FLAGS = 4;
    private static final Intent ADMIN_SUPPORT_INTENT =
            new Intent("com.test.ADMIN_SUPPORT");
    private static final Intent CONFIRM_CREDENTIALS_INTENT =
            new Intent("com.test.CONFIRM_CREDENTIALS");
    private static final UserInfo PARENT_USER_INFO = new UserInfo(0 /* userId */, "parent",
            0 /* flags */);
    private static final String TEST_PACKAGE_NAME = "com.test.package";
    private static final int TEST_SOURCE_DISPLAY_ID = 99;
    private static final int TEST_REQUEST_CODE = 100;

    @Rule
    public final DexmakerShareClassLoaderRule mDexmakerShareClassLoaderRule =
            new DexmakerShareClassLoaderRule();

    @Mock
    private Context mContext;
    @Mock
    private ActivityManagerService mAm;
    @Mock
    private ActivityTaskManagerService mService;
    @Mock
    private WindowManagerService mWmService;
    @Mock
    private RootWindowContainer mRootWindowContainer;
    @Mock
    private ActivityTaskSupervisor mSupervisor;
    @Mock
    private DevicePolicyManagerInternal mDevicePolicyManager;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private UserManager mUserManager;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private IPackageManager mPackageManager;
    @Mock
    private ActivityManagerInternal mAmInternal;
    @Mock
    private LockTaskController mLockTaskController;
    @Mock
    private TaskDisplayArea mTaskDisplayArea;

    private TaskInfo mTaskInfo = new RunningTaskInfo();

    private ActivityStartInterceptor mInterceptor;
    private ActivityInfo mAInfo = new ActivityInfo();

    private SparseArray<ActivityInterceptorCallback> mActivityInterceptorCallbacks =
            new SparseArray<>();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() throws RemoteException {
        MockitoAnnotations.initMocks(this);
        mService.mContext = mContext;
        mService.mAmInternal = mAmInternal;
        mService.mRootWindowContainer = mRootWindowContainer;
        mService.mWindowManager = mWmService;
        mInterceptor = new ActivityStartInterceptor(mService, mSupervisor, mContext);
        mInterceptor.setStates(TEST_USER_ID, TEST_REAL_CALLING_PID, TEST_REAL_CALLING_UID,
                TEST_START_FLAGS, TEST_CALLING_PACKAGE, /* callingFeatureId= */ null,
                TEST_SOURCE_DISPLAY_ID, TEST_REQUEST_CODE, TEST_REAL_CALLING_UID);

        // Mock ActivityManagerInternal
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mAmInternal);

        // Mock DevicePolicyManagerInternal
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.addService(DevicePolicyManagerInternal.class,
                mDevicePolicyManager);
        when(mDevicePolicyManager.createShowAdminSupportIntent(TEST_USER_ID, true))
                .thenReturn(ADMIN_SUPPORT_INTENT);
        when(mService.getPackageManagerInternalLocked()).thenReturn(mPackageManagerInternal);

        // Mock UserManager
        when(mContext.getSystemService(Context.USER_SERVICE)).thenReturn(mUserManager);
        when(mUserManager.getProfileParent(TEST_USER_ID)).thenReturn(PARENT_USER_INFO);

        // Mock KeyguardManager
        when(mContext.getSystemService(Context.KEYGUARD_SERVICE)).thenReturn(mKeyguardManager);
        when(mKeyguardManager.createConfirmDeviceCredentialIntent(
                nullable(CharSequence.class), nullable(CharSequence.class), eq(TEST_USER_ID),
                eq(true))).thenReturn(CONFIRM_CREDENTIALS_INTENT);

        // Mock PackageManager
        when(mService.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.getHarmfulAppWarning(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(null);

        // Mock LockTaskController
        mAInfo.lockTaskLaunchMode = LOCK_TASK_LAUNCH_MODE_DEFAULT;
        when(mService.getLockTaskController()).thenReturn(mLockTaskController);
        when(mLockTaskController.isActivityAllowed(
                TEST_USER_ID, TEST_PACKAGE_NAME, LOCK_TASK_LAUNCH_MODE_DEFAULT))
                .thenReturn(true);

        // Mock the activity start callbacks
        when(mService.getActivityInterceptorCallbacks()).thenReturn(mActivityInterceptorCallbacks);
        when(mService.getSysUiServiceComponentLocked()).thenReturn(
                new ComponentName("com.android.systemui", "SysUiService"));

        // Initialise activity info
        mAInfo.applicationInfo = new ApplicationInfo();
        mAInfo.packageName = mAInfo.applicationInfo.packageName = TEST_PACKAGE_NAME;
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    public void testSuspendedByAdminPackage_suspendPackageDialogEnabled() {
        // GIVEN the package we're about to launch is currently suspended
        mAInfo.applicationInfo.flags = FLAG_SUSPENDED;

        when(mPackageManagerInternal.getSuspendingPackage(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(UserPackage.of(TEST_USER_ID, PLATFORM_PACKAGE_NAME));

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // THEN the returned intent is the admin support intent
        assertEquals(ACTION_SHOW_SUSPENDED_PACKAGE_ADMIN_SUPPORT_DETAILS,
                mInterceptor.mIntent.getAction());
    }

    @Test
    @DisableFlags(android.app.admin.flags.Flags.FLAG_POLICY_TRANSPARENCY_REFACTOR_ENABLED)
    public void testSuspendedByAdminPackage_suspendPackageDialogDisabled() {
        // GIVEN the package we're about to launch is currently suspended
        mAInfo.applicationInfo.flags = FLAG_SUSPENDED;

        when(mPackageManagerInternal.getSuspendingPackage(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(UserPackage.of(TEST_USER_ID, PLATFORM_PACKAGE_NAME));

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // THEN the returned intent is the admin support intent
        assertEquals(ADMIN_SUPPORT_INTENT, mInterceptor.mIntent);
    }

    @Test
    public void testSuspendedPackage() {
        final String suspendingPackage = "com.test.suspending.package";
        final SuspendDialogInfo dialogInfo = suspendPackage(suspendingPackage);
        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // Check intent parameters
        assertEquals(dialogInfo,
                mInterceptor.mIntent.getParcelableExtra(SuspendedAppActivity.EXTRA_DIALOG_INFO));
        assertEquals(suspendingPackage,
                mInterceptor.mIntent.getStringExtra(SuspendedAppActivity.EXTRA_SUSPENDING_PACKAGE));
        assertEquals(TEST_PACKAGE_NAME,
                mInterceptor.mIntent.getStringExtra(SuspendedAppActivity.EXTRA_SUSPENDED_PACKAGE));
        assertEquals(TEST_USER_ID, mInterceptor.mIntent.getIntExtra(Intent.EXTRA_USER_ID, -1000));
    }

    private SuspendDialogInfo suspendPackage(String suspendingPackage) {
        mAInfo.applicationInfo.flags = FLAG_SUSPENDED;
        final SuspendDialogInfo dialogInfo = new SuspendDialogInfo.Builder()
                .setMessage("Test Message")
                .setIcon(0x11110001)
                .build();
        UserPackage suspender = UserPackage.of(TEST_USER_ID, suspendingPackage);
        when(mPackageManagerInternal.getSuspendingPackage(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(suspender);
        when(mPackageManagerInternal.getSuspendedDialogInfo(TEST_PACKAGE_NAME, suspender,
                TEST_USER_ID)).thenReturn(dialogInfo);
        return dialogInfo;
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testLockedByAppLock_interceptedByAppLock() {
        // GIVEN the package is locked by App Lock.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(null, null, mAInfo, null, null, null, 0,
                0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted and the intent is replaced with the locked app intent.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
        assertThat(mInterceptor.mIntent.getFlags() & Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                .isEqualTo(0);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_interceptedWithResult_addsForwardResultFlagToOriginalIntent() {
        // GIVEN the package is locked by App Lock and an original intent is provided.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        final Intent originalIntent = new Intent(Intent.ACTION_MAIN);

        // WHEN the interceptor is run with a result expected (mRequestCode >= 0).
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted, the original intent receives
        // FLAG_ACTIVITY_FORWARD_RESULT, and the locked app interceptor intent does NOT receive
        // FLAG_ACTIVITY_FORWARD_RESULT.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
        assertThat(originalIntent.getFlags() & Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                .isNotEqualTo(0);
        assertThat(mInterceptor.mIntent.getFlags() & Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                .isEqualTo(0);
        assertThat(mInterceptor.mIntent.getBooleanExtra(
                LockedAppActivity.EXTRA_EXPECTS_RESULT, false)).isTrue();
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_intercepted_noResult() {
        // GIVEN the package is locked by App Lock.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);

        // Set request code to -1
        mInterceptor.setStates(TEST_USER_ID, TEST_REAL_CALLING_PID, TEST_REAL_CALLING_UID,
                TEST_START_FLAGS, TEST_CALLING_PACKAGE, /* callingFeatureId= */ null,
                TEST_SOURCE_DISPLAY_ID, -1, TEST_REAL_CALLING_UID);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(null, null, mAInfo, null, null, null, 0,
                0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted and does NOT have the FORWARD_RESULT flag.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
        assertThat(mInterceptor.mIntent.getFlags() & Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                .isEqualTo(0);
        assertThat(mInterceptor.mIntent.getBooleanExtra(
                LockedAppActivity.EXTRA_EXPECTS_RESULT, false)).isFalse();
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_interceptedWithInTask_setsTaskOverlayAndLaunchTaskId() {
        // GIVEN the package is locked by App Lock and an inTask is provided.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        Task mockTask = mock(Task.class);
        // mTaskId is read directly in ActivityStartInterceptor, and because we cannot easily
        // construct a real Task object in this test class, we use reflection to set the final
        // mTaskId field.
        try {
            Field field = Task.class.getDeclaredField("mTaskId");
            field.setAccessible(true);
            field.set(mockTask, 123);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        mInterceptor.mInTask = mockTask;
        // WHEN the interceptor is run.
        mInterceptor.intercept(null, null, mAInfo, null, mockTask, null, 0, 0, null,
                mTaskDisplayArea, false);

        // THEN the ActivityOptions are updated with taskOverlay and launchTaskId.
        final ActivityOptions options = mInterceptor.mActivityOptions;
        assertThat(options).isNotNull();
        assertThat(options.getTaskOverlay()).isTrue();
        assertThat(options.canTaskOverlayResume()).isTrue();
        assertThat(options.getLaunchTaskId()).isEqualTo(123);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_showWhenLocked_intercepted() {
        // GIVEN the package is locked and the activity sets showWhenLocked, but showWhenLocked
        // activities are not exempt from App Lock.
        Intent originalIntent = new Intent();
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        mAInfo.flags |= ActivityInfo.FLAG_SHOW_WHEN_LOCKED;

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_activityPermittedToBypass_userUnlocked_notIntercepted() {
        // GIVEN the package is locked, the activity is permitted to bypass and the user is
        // unlocked.
        Intent originalIntent = new Intent(MediaStore.ACTION_REVIEW_SECURE);
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        when(mWmService.isActivityPermittedToBypassAppLock(eq(originalIntent), eq(mAInfo),
                isNull(), eq(TEST_USER_ID), anyInt()))
                .thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(true);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted.
        assertFalse(intercepted);
        assertEquals(originalIntent, mInterceptor.mIntent);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_activityPermittedToBypass_onSecondaryDisplay_notIntercepted() {
        // GIVEN the launch targets a secondary display where Keyguard is locked, and bypass is
        // permitted.
        final int secondaryDisplayId = 2;
        when(mTaskDisplayArea.getDisplayId()).thenReturn(secondaryDisplayId);
        final ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchDisplayId(secondaryDisplayId);
        Intent originalIntent = new Intent(MediaStore.ACTION_REVIEW_SECURE);
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        when(mWmService.isActivityPermittedToBypassAppLock(eq(originalIntent), eq(mAInfo),
                isNull(), eq(TEST_USER_ID), eq(secondaryDisplayId)))
                .thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(true);

        // WHEN the interceptor is run with target display options.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, options, mTaskDisplayArea, false);

        // THEN the launch is not intercepted.
        assertFalse(intercepted);
        assertEquals(originalIntent, mInterceptor.mIntent);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_activityNotPermittedToBypass_intercepted() {
        // GIVEN the package is locked, the activity is NOT permitted to bypass and the user is
        // unlocked.
        Intent originalIntent = new Intent(Intent.ACTION_MAIN);
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        when(mWmService.isActivityPermittedToBypassAppLock(eq(originalIntent), eq(mAInfo),
                isNull(), eq(TEST_USER_ID), anyInt()))
                .thenReturn(false);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(true);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testLockedByAppLock_bypassPermitted_userLocked_notDirectBootAware_intercepted() {
        // GIVEN the package is locked and the activity is permitted to bypass, but user is locked
        // and activity is not direct boot aware.
        Intent originalIntent = new Intent(MediaStore.ACTION_REVIEW_SECURE);
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        when(mWmService.isActivityPermittedToBypassAppLock(eq(originalIntent), eq(mAInfo),
                isNull(), eq(TEST_USER_ID), anyInt()))
                .thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(false);
        mAInfo.directBootAware = false;

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @SuppressWarnings("GuardedBy")
    @Test
    public void testNotLockedByAppLock_notInterceptedByAppLock() {
        // GIVEN the package is not locked by App Lock.
        Intent originalIntent = new Intent();
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(false);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted.
        assertFalse(intercepted);
        assertEquals(originalIntent, mInterceptor.mIntent);
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testLockedByAppLockAndQuietModeEnabled_interceptedByQuietMode() {
        // GIVEN the package is locked, but the user profile is in quiet mode.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        when(mUserManager.isQuietModeEnabled(eq(UserHandle.of(TEST_USER_ID)))).thenReturn(true);

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(null, null, mAInfo, null, null, null, 0,
                0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted by the quiet mode logic, which has higher priority.
        assertTrue(intercepted);
        assertTrue(UnlaunchableAppActivity.createInQuietModeDialogIntent(TEST_USER_ID)
                .filterEquals(mInterceptor.mIntent));
    }

    @EnableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testLockedByAppLockAndSuspended_interceptedByAppLock() {
        // GIVEN the package is both locked and suspended.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        suspendPackage("com.test.suspending.package");

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(null, null, mAInfo, null, null, null, 0,
                0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted by the App Lock logic, which has higher priority.
        assertTrue(intercepted);
        verifyLockedAppIntercepted(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @DisableFlags({android.security.Flags.FLAG_APP_LOCK_APIS,
            android.security.Flags.FLAG_APP_LOCK_CORE})
    @Test
    public void testLockedByAppLock_flagsDisabled_doesNotIntercept() {
        // GIVEN the package is locked, but the feature flags are disabled.
        when(mWmService.isPackageLockedByAppLockLocked(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(true);
        Intent originalIntent = new Intent();

        // WHEN the interceptor is run.
        final boolean intercepted = mInterceptor.intercept(originalIntent, null, mAInfo, null,
                null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted.
        assertFalse(intercepted);
        assertEquals(originalIntent, mInterceptor.mIntent);
    }

    @Test
    public void testInterceptIncorrectHomeIntent() {
        // Create a non-standard home intent
        final Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        // Ensure the intent is intercepted and normalized to standard home intent.
        assertTrue(mInterceptor.intercept(homeIntent, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
        assertTrue(ActivityRecord.isHomeIntent(homeIntent));
    }

    @Test
    public void testInterceptLockTaskModeViolationPackage() {
        when(mLockTaskController.isActivityAllowed(
                TEST_USER_ID, TEST_PACKAGE_NAME, LOCK_TASK_LAUNCH_MODE_DEFAULT))
                .thenReturn(false);

        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        assertTrue(BlockedAppActivity.createIntent(TEST_USER_ID, TEST_PACKAGE_NAME)
                .filterEquals(mInterceptor.mIntent));
    }

    @Test
    public void testInterceptQuietProfile() {
        // GIVEN that the user the activity is starting as is currently in quiet mode
        when(mUserManager.isQuietModeEnabled(eq(UserHandle.of(TEST_USER_ID)))).thenReturn(true);

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // THEN the returned intent is the quiet mode intent
        assertTrue(UnlaunchableAppActivity.createInQuietModeDialogIntent(TEST_USER_ID)
                .filterEquals(mInterceptor.mIntent));
    }

    @Test
    public void testInterceptQuietProfileWhenPackageSuspended() {
        suspendPackage("com.test.suspending.package");
        // GIVEN that the user the activity is starting as is currently in quiet mode
        when(mUserManager.isQuietModeEnabled(eq(UserHandle.of(TEST_USER_ID)))).thenReturn(true);

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // THEN the returned intent is the quiet mode intent
        assertTrue(UnlaunchableAppActivity.createInQuietModeDialogIntent(TEST_USER_ID)
                .filterEquals(mInterceptor.mIntent));
    }

    @Test
    public void testLockedManagedProfile() {
        // GIVEN that the user the activity is starting as is currently locked
        when(mAmInternal.shouldConfirmCredentials(TEST_USER_ID)).thenReturn(true);

        // THEN calling intercept returns true
        mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false);

        // THEN the returned intent is the confirm credentials intent
        assertTrue(CONFIRM_CREDENTIALS_INTENT.filterEquals(mInterceptor.mIntent));
    }

    @Test
    public void testLockedManagedProfileShowWhenLocked() {
        Intent originalIntent = new Intent();
        // GIVEN that the user is locked but its storage is unlocked and the activity has
        // showWhenLocked flag
        when(mAmInternal.shouldConfirmCredentials(TEST_USER_ID)).thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(true);
        mAInfo.flags |= ActivityInfo.FLAG_SHOW_WHEN_LOCKED;

        // THEN calling intercept returns true
        mInterceptor.intercept(originalIntent, null, mAInfo, null, null, null, 0, 0, null, null,
                false);

        // THEN the returned intent is original intent
        assertSame(originalIntent, mInterceptor.mIntent);
    }

    @Test
    public void testLockedManagedProfileShowWhenLockedEncryptedStorage() {
        // GIVEN that the user storage is locked, activity has showWhenLocked flag but no
        // directBootAware flag
        when(mAmInternal.shouldConfirmCredentials(TEST_USER_ID)).thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(false);
        mAInfo.flags |= ActivityInfo.FLAG_SHOW_WHEN_LOCKED;
        mAInfo.directBootAware = false;

        // THEN calling intercept returns true
        mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false);

        // THEN the returned intent is the confirm credentials intent
        assertTrue(CONFIRM_CREDENTIALS_INTENT.filterEquals(mInterceptor.mIntent));
    }

    @Test
    public void testLockedManagedProfileShowWhenLockedEncryptedStorageDirectBootAware() {
        Intent originalIntent = new Intent();
        // GIVEN that the user storage is locked, activity has showWhenLocked flag and
        // directBootAware flag
        when(mAmInternal.shouldConfirmCredentials(TEST_USER_ID)).thenReturn(true);
        when(mUserManager.isUserUnlocked(eq(TEST_USER_ID))).thenReturn(false);
        mAInfo.flags |= ActivityInfo.FLAG_SHOW_WHEN_LOCKED;
        mAInfo.directBootAware = true;

        // THEN calling intercept returns true
        mInterceptor.intercept(originalIntent, null, mAInfo, null, null, null, 0, 0, null, null,
                false);

        // THEN the returned intent is original intent
        assertSame(originalIntent, mInterceptor.mIntent);
    }

    @Test
    public void testHarmfulAppWarning() throws RemoteException {
        // GIVEN the package we're about to launch has a harmful app warning set
        when(mPackageManager.getHarmfulAppWarning(TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn("This app is bad");

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));

        // THEN the returned intent is the harmful app warning intent
        assertEquals(HarmfulAppWarningActivity.class.getName(),
                mInterceptor.mIntent.getComponent().getClassName());
    }

    @Test
    public void testHomeIntentInterception() {
        // GIVEN a primary home intent and a display area that doesn't support it but supports
        // secondary home activities
        Intent originalIntent = new Intent(Intent.ACTION_MAIN);
        originalIntent.addCategory(Intent.CATEGORY_HOME);

        Intent expectedIntent = new Intent(Intent.ACTION_MAIN);
        expectedIntent.addCategory(Intent.CATEGORY_SECONDARY_HOME);
        expectedIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        final int secondaryDisplayId = 7;
        when(mTaskDisplayArea.getDisplayId()).thenReturn(secondaryDisplayId);
        when(mRootWindowContainer.shouldPlacePrimaryHomeOnDisplay(eq(secondaryDisplayId)))
                .thenReturn(false);
        when(mRootWindowContainer.shouldPlaceSecondaryHomeOnDisplayArea(eq(mTaskDisplayArea)))
                .thenReturn(true);
        when(mRootWindowContainer.resolveSecondaryHomeActivity(
                eq(TEST_USER_ID), eq(mTaskDisplayArea)))
                .thenReturn(Pair.create(null, expectedIntent));

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(originalIntent, null, mAInfo, null, null, null, 0, 0,
                null, mTaskDisplayArea, false));

        // THEN the returned intent is the secondary home intent
        assertSame(expectedIntent, mInterceptor.mIntent);
    }

    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    @Test
    public void testAutomatedAppIntentInterception() {
        // GIVEN the package we're about to launch is automated
        Intent originalIntent = new Intent();

        Intent expectedIntent = new Intent(Intent.ACTION_MAIN);
        expectedIntent.addCategory(Intent.CATEGORY_SECONDARY_HOME);
        expectedIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        final int secondaryDisplayId = 7;
        when(mTaskDisplayArea.getDisplayId()).thenReturn(secondaryDisplayId);
        when(mSupervisor.createAutomatedAppLaunchWarningIntent(
                TEST_PACKAGE_NAME, TEST_USER_ID, TEST_CALLING_PACKAGE, secondaryDisplayId))
                .thenReturn(expectedIntent);

        // THEN calling intercept returns true
        assertTrue(mInterceptor.intercept(originalIntent, null, mAInfo, null, null, null, 0, 0,
                null, mTaskDisplayArea, false));

        // THEN the returned intent is the replacement intent
        assertSame(expectedIntent, mInterceptor.mIntent);
    }

    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    @Test
    public void testShouldInterceptStartActivityFromRecents_withAutomatedAppIntentInterception() {
        // GIVEN the package we're about to launch is automated
        final int secondaryDisplayId = 7;
        when(mSupervisor.createAutomatedAppLaunchWarningIntent(
                TEST_PACKAGE_NAME, TEST_USER_ID, TEST_CALLING_PACKAGE, secondaryDisplayId))
                .thenReturn(new Intent(Intent.ACTION_MAIN));
        mTaskInfo.baseIntent = new Intent().setClassName(TEST_PACKAGE_NAME, "activity");
        mTaskInfo.userId = TEST_USER_ID;

        // THEN startActivityFromRecents should intercept it
        boolean shouldIntercept = ActivityStartInterceptor.shouldInterceptStartActivityFromRecents(
                    mSupervisor,
                    mTaskInfo,
                    TEST_CALLING_PACKAGE,
                    ActivityOptions.makeBasic().setLaunchDisplayId(secondaryDisplayId));
        assertTrue(shouldIntercept);
    }

    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    @Test
    public void testShouldInterceptStartActivityFromRecents_nullOptions() {
        // GIVEN the package we're about to launch is automated
        when(mSupervisor.createAutomatedAppLaunchWarningIntent(
                TEST_PACKAGE_NAME, TEST_USER_ID, TEST_CALLING_PACKAGE, DEFAULT_DISPLAY))
                .thenReturn(new Intent(Intent.ACTION_MAIN));
        mTaskInfo.baseIntent = new Intent().setClassName(TEST_PACKAGE_NAME, "activity");
        mTaskInfo.userId = TEST_USER_ID;

        // WHEN shouldInterceptStartActivityFromRecents is called with null options
        // THEN it should be intercepted, and not crash.
        assertTrue("Interception should occur for automated app launch with null options",
                ActivityStartInterceptor.shouldInterceptStartActivityFromRecents(
                        mSupervisor,
                        mTaskInfo,
                        TEST_CALLING_PACKAGE,
                        null /* options */));

        // GIVEN the package we're about to launch is not automated
        when(mSupervisor.createAutomatedAppLaunchWarningIntent(
                TEST_PACKAGE_NAME, TEST_USER_ID, TEST_CALLING_PACKAGE, DEFAULT_DISPLAY))
                .thenReturn(null);

        // WHEN shouldInterceptStartActivityFromRecents is called with null options
        // THEN it should not be intercepted
        assertFalse("Interception should not occur for non-automated app launch with null options",
                ActivityStartInterceptor.shouldInterceptStartActivityFromRecents(
                        mSupervisor,
                        mTaskInfo,
                        TEST_CALLING_PACKAGE,
                        null /* options */));
    }

    @Test
    public void testNoInterception() {
        // GIVEN that none of the interception conditions are met

        // THEN calling intercept returns false
        assertFalse(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted
        assertThat(intercepted).isTrue();
        assertThat(mInterceptor.mIntent.getAction())
                .isEqualTo(Intent.ACTION_WELLBEING_CONFIRM_WITH_SPEEDBUMP);
        assertThat(mInterceptor.mIntent.getPackage()).isEqualTo("com.android.wellbeing");
        assertThat(mInterceptor.mIntent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))
                .isEqualTo(TEST_PACKAGE_NAME);
        assertThat(mInterceptor.mIntent.hasExtra(Intent.EXTRA_INTENT)).isTrue();
        assertThat(mInterceptor.mIntent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        assertThat(mInterceptor.mIntent.getIntExtra(
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE,
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_UNKNOWN))
                .isEqualTo(Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_UNKNOWN);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted_startSourceLauncher() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        when(mService.getSysUiServiceComponentLocked()).thenReturn(
                new ComponentName("com.android.systemui", "SysUiService"));
        ApplicationInfo homeAppInfo = new ApplicationInfo();
        homeAppInfo.packageName = "homePkg";
        homeAppInfo.uid = TEST_REAL_CALLING_UID;
        WindowProcessController homeProcess = new WindowProcessController(
                mService, homeAppInfo, "homeProc", TEST_REAL_CALLING_UID, TEST_USER_ID,
                mock(ProcessRecordInternal.class), mock(WindowProcessListener.class));
        mService.mHomeProcess = homeProcess;

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted
        assertThat(intercepted).isTrue();
        assertThat(mInterceptor.mIntent.getAction())
                .isEqualTo(Intent.ACTION_WELLBEING_CONFIRM_WITH_SPEEDBUMP);
        assertThat(mInterceptor.mIntent.getIntExtra(
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE,
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_UNKNOWN))
                .isEqualTo(Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_LAUNCHER);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted_startSourceNotification() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        ActivityOptions options = ActivityOptions.makeBasic();
        options.setSourceInfo(ActivityOptions.SourceInfo.TYPE_NOTIFICATION, 1000L);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, options,
                mTaskDisplayArea, false);

        // THEN the launch is intercepted
        assertThat(intercepted).isTrue();
        assertThat(mInterceptor.mIntent.getAction())
                .isEqualTo(Intent.ACTION_WELLBEING_CONFIRM_WITH_SPEEDBUMP);
        assertThat(mInterceptor.mIntent.getIntExtra(
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE,
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_UNKNOWN))
                .isEqualTo(Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_NOTIFICATION);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted_startSourceLockScreen() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        ActivityOptions options = ActivityOptions.makeBasic();
        options.setSourceInfo(ActivityOptions.SourceInfo.TYPE_LOCKSCREEN, 1000L);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, options,
                mTaskDisplayArea, false);

        // THEN the launch is intercepted
        assertThat(intercepted).isTrue();
        assertThat(mInterceptor.mIntent.getAction())
                .isEqualTo(Intent.ACTION_WELLBEING_CONFIRM_WITH_SPEEDBUMP);
        assertThat(mInterceptor.mIntent.getIntExtra(
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE,
                Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_UNKNOWN))
                .isEqualTo(Intent.EXTRA_WELLBEING_SPEEDBUMP_ACTIVITY_START_SOURCE_LOCK_SCREEN);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted_noResult() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        // Set request code to -1
        mInterceptor.setStates(TEST_USER_ID, TEST_REAL_CALLING_PID, TEST_REAL_CALLING_UID,
                TEST_START_FLAGS, TEST_CALLING_PACKAGE, /* callingFeatureId= */ null,
                TEST_SOURCE_DISPLAY_ID, -1, TEST_REAL_CALLING_UID);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is intercepted and has NEW_TASK flag
        assertThat(intercepted).isTrue();
        assertThat(mInterceptor.mIntent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_intercepted_clearsLaunchAdjacentFlag() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        // GIVEN the original intent has FLAG_ACTIVITY_LAUNCH_ADJACENT
        Intent originalIntent = new Intent();
        originalIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                originalIntent, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false);

        // THEN the launch is intercepted
        assertThat(intercepted).isTrue();
        // THEN the FLAG_ACTIVITY_LAUNCH_ADJACENT flag is cleared in the original intent
        assertThat((originalIntent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)).isEqualTo(0);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_hasForegroundActivity_notIntercepted() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(new ActivityInfo());

        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, TEST_USER_ID))
                .thenReturn(TEST_REAL_CALLING_UID);

        WindowProcessControllerMap processMap = new WindowProcessControllerMap();
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE_NAME;
        appInfo.uid = TEST_REAL_CALLING_UID;
        WindowProcessController wpc = new WindowProcessController(
                mService, appInfo, "testProc", TEST_REAL_CALLING_UID, TEST_USER_ID,
                mock(ProcessRecordInternal.class), mock(WindowProcessListener.class));
        spyOn(wpc);
        doReturn(true).when(wpc).hasForegroundActivities();
        processMap.put(1001 /* pid */, wpc);
        setProcessMap(mService, processMap);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted
        assertFalse(intercepted);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_wellbeingPackageCannotResolve_notIntercepted() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mSupervisor.resolveIntent(any(), any(), anyInt(), anyLong(), anyInt(), anyInt()))
                .thenReturn(new ResolveInfo());
        when(mSupervisor.resolveActivity(any(), any(), anyInt(), any()))
                .thenReturn(null);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted
        assertFalse(intercepted);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_noWellbeingPackage_notIntercepted() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        // BUT wellbeing package name is null
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn(null);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted
        assertFalse(intercepted);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testDistractingPackage_fromWellbeing_notIntercepted() {
        // GIVEN the package is currently marked as distracting with speedbumps restriction
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn(TEST_CALLING_PACKAGE);
        when(mPackageManagerInternal.getPackageUid(TEST_CALLING_PACKAGE, 0, TEST_USER_ID))
                .thenReturn(TEST_REAL_CALLING_UID);

        mInterceptor.setStates(TEST_USER_ID, TEST_REAL_CALLING_PID, TEST_REAL_CALLING_UID,
                0 /* startFlags */, TEST_CALLING_PACKAGE, null /* callingFeatureId */,
                DEFAULT_DISPLAY /* sourceDisplayId */, TEST_REQUEST_CODE, TEST_REAL_CALLING_UID);

        // WHEN the interceptor is run
        final boolean intercepted = mInterceptor.intercept(
                new Intent(), null, mAInfo, null, null, null, 0, 0, null, mTaskDisplayArea, false);

        // THEN the launch is not intercepted
        assertFalse(intercepted);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_distractingPackage_returnsTrue() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertTrue(result);
    }

    @DisableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_flagDisabled_returnsFalse() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_hasForegroundActivities_returnsFalse() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, TEST_USER_ID))
                .thenReturn(TEST_REAL_CALLING_UID);

        WindowProcessControllerMap processMap = new WindowProcessControllerMap();
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE_NAME;
        appInfo.uid = TEST_REAL_CALLING_UID;
        WindowProcessController wpc = new WindowProcessController(
                mService, appInfo, "testProc", TEST_REAL_CALLING_UID, TEST_USER_ID,
                mock(ProcessRecordInternal.class), mock(WindowProcessListener.class));
        spyOn(wpc);
        doReturn(true).when(wpc).hasForegroundActivities();
        processMap.put(1001 /* pid */, wpc);
        setProcessMap(mService, processMap);

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_fromWellbeing_returnsFalse() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");
        when(mPackageManagerInternal.getPackageUid("com.android.wellbeing", 0, TEST_USER_ID))
                .thenReturn(TEST_REAL_CALLING_UID);

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_noWellbeingPackage_returnsFalse() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager
                        .RESTRICTION_CONFIRM_WITH_SPEEDBUMP);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn(null);

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_noSpeedbumpRestriction_returnsFalse() {
        when(mPackageManagerInternal.getDistractingPackageRestrictions(
                TEST_PACKAGE_NAME, TEST_USER_ID))
                .thenReturn(android.content.pm.PackageManager.RESTRICTION_NONE);

        android.content.pm.PackageManager mockPm = mock(android.content.pm.PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getWellbeingPackageName()).thenReturn("com.android.wellbeing");

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    @EnableFlags(com.android.window.flags.Flags.FLAG_ACTIVITY_START_INTERCEPTOR_SPEEDBUMPS)
    @Test
    public void testCheckSpeedbumpRestrictions_pmiNull_returnsFalse() {
        when(mService.getPackageManagerInternalLocked()).thenReturn(null);

        boolean result = ActivityStartInterceptor.checkSpeedbumpRestrictions(
                mService, TEST_PACKAGE_NAME, TEST_USER_ID, TEST_REAL_CALLING_UID);

        assertFalse(result);
    }

    public void addMockInterceptorCallback(
            @Nullable Intent intent, @Nullable ActivityOptions activityOptions) {
        addMockInterceptorCallback(intent, activityOptions, false);
    }

    public void addMockInterceptorCallback(
            @Nullable Intent intent, @Nullable ActivityOptions activityOptions,
            boolean skipResolving) {
        int size = mActivityInterceptorCallbacks.size();
        mActivityInterceptorCallbacks.put(size, new ActivityInterceptorCallback() {
            @Override
            public ActivityInterceptResult onInterceptActivityLaunch(@NonNull
                    ActivityInterceptorInfo info) {
                if (intent == null && activityOptions == null) {
                    return null;
                }
                return new ActivityInterceptResult(
                        intent != null ? intent : info.getIntent(),
                        activityOptions != null ? activityOptions : info.getCheckedOptions(),
                        skipResolving);
            }
        });
    }

    @Test
    public void testInterceptionCallback_singleCallback() {
        addMockInterceptorCallback(
                new Intent("android.test.foo"),
                ActivityOptions.makeBasic().setLaunchDisplayId(3));

        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
        assertEquals("android.test.foo", mInterceptor.mIntent.getAction());
        assertEquals(3, mInterceptor.mActivityOptions.getLaunchDisplayId());
    }

    @Test
    public void testInterceptionCallback_singleCallbackReturnsNull() {
        addMockInterceptorCallback(null, null);

        assertFalse(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
    }

    @Test
    public void testInterceptionCallback_fallbackToSecondCallback() {
        addMockInterceptorCallback(null, null);
        addMockInterceptorCallback(new Intent("android.test.second"), null);

        assertTrue(mInterceptor.intercept(null, null, mAInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
        assertEquals("android.test.second", mInterceptor.mIntent.getAction());
    }

    @Test
    public void testInterceptionCallback_skipResolving() {
        addMockInterceptorCallback(
                new Intent("android.test.foo"),
                ActivityOptions.makeBasic().setLaunchDisplayId(3), true);
        ActivityInfo aInfo = mAInfo;
        assertTrue(mInterceptor.intercept(null, null, aInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
        assertEquals("android.test.foo", mInterceptor.mIntent.getAction());
        assertEquals(3, mInterceptor.mActivityOptions.getLaunchDisplayId());
        assertEquals(aInfo, mInterceptor.mAInfo); // mAInfo should not be resolved
    }

    @Test
    public void testInterceptionCallback_NoSkipResolving() throws InterruptedException {
        addMockInterceptorCallback(
                new Intent("android.test.foo"),
                ActivityOptions.makeBasic().setLaunchDisplayId(3));
        ActivityInfo aInfo = mAInfo;
        assertTrue(mInterceptor.intercept(null, null, aInfo, null, null, null, 0, 0, null,
                mTaskDisplayArea, false));
        assertEquals("android.test.foo", mInterceptor.mIntent.getAction());
        assertEquals(3, mInterceptor.mActivityOptions.getLaunchDisplayId());
        assertNotEquals(aInfo, mInterceptor.mAInfo); // mAInfo should be resolved after intercept
    }

    @Test
    public void testActivityLaunchedCallback_singleCallback() {
        addMockInterceptorCallback(null, null);

        assertEquals(1, mActivityInterceptorCallbacks.size());
        final ActivityInterceptorCallback callback = mActivityInterceptorCallbacks.valueAt(0);
        spyOn(callback);
        mInterceptor.onActivityLaunched(null, mock(ActivityRecord.class));

        verify(callback, times(1)).onActivityLaunched(any(), any(), any());
    }

    private void verifyLockedAppIntercepted(String expectedPackageName, int expectedUserId) {
        final Intent expectedIntent = LockedAppActivity.createLockedAppActivityIntent(
                expectedPackageName, expectedUserId, null);
        final Intent resultIntent = mInterceptor.mIntent;

        assertThat(resultIntent.getComponent()).isEqualTo(expectedIntent.getComponent());
        assertThat(resultIntent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(
                expectedPackageName);
        assertThat(resultIntent.getIntExtra(Intent.EXTRA_USER_ID, -1)).isEqualTo(expectedUserId);
        assertThat(resultIntent.hasExtra(Intent.EXTRA_INTENT)).isTrue();
        assertThat(resultIntent.getParcelableExtra(Intent.EXTRA_INTENT, IntentSender.class))
                .isNotNull();
    }

    private static void setProcessMap(ActivityTaskManagerService service,
            WindowProcessControllerMap processMap) {
        try {
            Field field = ActivityTaskManagerService.class.getDeclaredField("mProcessMap");
            field.setAccessible(true);
            field.set(service, processMap);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

}
