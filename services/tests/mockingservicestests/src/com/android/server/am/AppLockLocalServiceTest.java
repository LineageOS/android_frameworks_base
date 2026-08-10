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

package com.android.server.am;

import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_TOP;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doReturn;

import android.Manifest;
import android.app.AppGlobals;
import android.app.AppLockInternal;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.supervision.SupervisionManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.UserHandle;
import android.permission.IPermissionManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.security.applock.IPackageLockedStateListener;
import android.util.SparseArray;

import androidx.annotation.Nullable;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.am.psc.MockUtils;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.pm.AppLockPackageHelper;
import com.android.server.pm.UserManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.ActivityTaskManagerService;

import com.google.common.collect.ImmutableList;
import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;
import com.google.testing.junit.testparameterinjector.TestParameterValuesProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Test class for {@link com.android.server.am.AppLockLocalService}.
 *
 * Build/Install/Run:
 * atest FrameworksMockingServicesTests:com.android.server.am.AppLockLocalServiceTest
 */
@SuppressWarnings("GuardedBy")
@Presubmit
@SmallTest
@RunWith(TestParameterInjector.class)
public class AppLockLocalServiceTest {

    private static final String TEST_PACKAGE_1 = "testpackage1";
    private static final String TEST_PACKAGE_2 = "testpackage2";
    private static final String TEST_PACKAGE_3 = "testpackage3";
    private static final int TEST_USER_ID_1 = 1234;
    private static final int TEST_USER_ID_2 = 2234;
    private static final int TEST_USER_ID_3 = 3334;
    private static final int APP_UID = 12345;
    private static final int TEST_UID = UserHandle.getUid(TEST_USER_ID_1, APP_UID);
    private static final ComponentName TEST_COMPONENT = new ComponentName(TEST_PACKAGE_1,
            TEST_PACKAGE_1 + ".Foo");
    private static final ComponentName TEST_COMPONENT_2 = new ComponentName(TEST_PACKAGE_1,
            TEST_PACKAGE_1 + ".FooBar");
    private static final UserInfo TEST_USER_FULL_1 = new UserInfo(TEST_USER_ID_1, "user",
            UserInfo.FLAG_FULL);
    private static final UserInfo TEST_USER_FULL_2 = new UserInfo(TEST_USER_ID_2, "user",
            UserInfo.FLAG_FULL);
    private static final UserInfo TEST_USER_PROFILE_1 = new UserInfo(TEST_USER_ID_3, "user",
            UserInfo.FLAG_PROFILE);

    private static final long SHORT_WAIT_MS = 500;

    // TODO(b/302724778): Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }

    @Rule
    public final ApplicationExitInfoTest.ServiceThreadRule mServiceThreadRule =
            new ApplicationExitInfoTest.ServiceThreadRule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final TestInjector mInjector = new TestInjector();
    private final TestPackageLockedStateListener mListener = new TestPackageLockedStateListener();
    private final List<UserInfo> mUserInfos = new ArrayList<>();
    private final List<String> mInstalledPackagesWithAppLockEnabled1 = new ArrayList<>();
    private final List<String> mInstalledPackagesWithAppLockEnabled2 = new ArrayList<>();
    private Context mContext;
    private AppLockLocalService mAppLockLocalService;
    private TestHandler mTestHandler;
    private ActivityManagerService mAms;
    private MockitoSession mMockingSession;
    private AutoCloseable mCloseable;
    private int mCallingUid;
    @Mock
    private AppOpsService mAppOpsService;
    @Mock
    private UserController mUserController;
    @Mock
    private UserManagerInternal mUserManagerInternal;
    @Mock
    private IPackageManager mPackageManager;
    @Mock
    private IPermissionManager mPermissionManager;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock
    private ActivityInfo mActivityInfo;
    @Mock
    private ActivityInfo mActivityInfo2;
    @Mock
    private IPackageLockedStateListener mRemoteListener;
    @Mock
    private DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    @Mock
    private SupervisionManagerInternal mSupervisionManagerInternal;

    @Before
    public void setUp() throws Exception {
        AppLockPackageHelper.resetAppLockInternalForTesting();
        getInstrumentation().getUiAutomation().adoptShellPermissionIdentity(
                Manifest.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE);
        mMockingSession = mockitoSession().initMocks(this).mockStatic(AppGlobals.class)
                .strictness(Strictness.LENIENT).startMocking();
        mCloseable = MockitoAnnotations.openMocks(this);
        mContext = spy(getInstrumentation().getTargetContext());

        // Add Local Services
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.addService(DevicePolicyManagerInternal.class, mDevicePolicyManagerInternal);
        LocalServices.removeServiceForTest(SupervisionManagerInternal.class);
        LocalServices.addService(SupervisionManagerInternal.class, mSupervisionManagerInternal);

        // Mock static and package manager calls
        when(AppGlobals.getPermissionManager()).thenReturn(mPermissionManager);
        when(mPackageManager.getPackagesForUid(eq(Process.myUid()))).thenReturn(new String[]{""});
        when(AppGlobals.getPackageManager()).thenReturn(mPackageManager);
        mCallingUid = Process.SYSTEM_UID;

        // Set up ActivityManagerService
        TestActivityManagerServiceInjector amsInjector = new TestActivityManagerServiceInjector(
                mContext);
        mTestHandler = new TestHandler(mServiceThreadRule.getThread().getLooper());
        when(mUserController.isUserOrItsParentRunning(anyInt())).thenReturn(true);
        mAms = new ActivityManagerService(amsInjector, mServiceThreadRule.getThread(),
                mUserController);
        mAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mAms.mAtmInternal = mActivityTaskManagerInternal;
        mAms.mPackageManagerInt = mPackageManagerInternal;
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_1), anyLong(),
                eq(TEST_USER_ID_1))).thenReturn(TEST_UID);
        when(mPackageManagerInternal.getSystemUiServiceComponent()).thenReturn(TEST_COMPONENT);

        // Set up AppLockLocalService
        mAppLockLocalService = spy(new AppLockLocalService(mAms, mInjector));
        LocalServices.addService(AppLockInternal.class, mAppLockLocalService);
        mAppLockLocalService.registerPackageLockedStateListener(mListener);

        when(mRemoteListener.asBinder()).thenReturn(mock(IBinder.class));

        // Set up App Lock Enabled users and packages
        mUserInfos.add(TEST_USER_FULL_1);
        mUserInfos.add(TEST_USER_FULL_2);
        mUserInfos.add(TEST_USER_PROFILE_1);
        mInstalledPackagesWithAppLockEnabled1.add(TEST_PACKAGE_1);
        when(mPackageManagerInternal.getAppLockEnabledPackagesForUser(
                eq(TEST_USER_ID_1))).thenReturn(mInstalledPackagesWithAppLockEnabled1);
        mInstalledPackagesWithAppLockEnabled2.add(TEST_PACKAGE_1);
        mInstalledPackagesWithAppLockEnabled2.add(TEST_PACKAGE_2);
        when(mPackageManagerInternal.getAppLockEnabledPackagesForUser(
                eq(TEST_USER_ID_2))).thenReturn(mInstalledPackagesWithAppLockEnabled2);
        when(mUserManagerInternal.getUsers(
                eq(UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS))).thenReturn(
                mUserInfos);
    }

    @After
    public void tearDown() throws Exception {
        AppLockPackageHelper.resetAppLockInternalForTesting();
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(AppLockInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.removeServiceForTest(SupervisionManagerInternal.class);
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
        mCloseable.close();
    }

    @Test
    public void getAppLockEnabledPackages_returnsCorrectPackages() throws Exception {
        final String testPackage1 = "test.package.one";
        final String testPackage2 = "test.package.two";
        final String testPackage3 = "test.package.three";
        enableAppLockAndAuthenticate(testPackage1, TEST_USER_ID_1);
        enableAppLockAndAuthenticate(testPackage2, TEST_USER_ID_1);
        enableAppLockAndAuthenticate(testPackage3, TEST_USER_ID_2);

        SparseArray<Set<String>> enabledPackages =
                mAppLockLocalService.getAppLockEnabledPackages();

        assertThat(enabledPackages.size()).isEqualTo(2);

        Set<String> user1Packages = enabledPackages.get(TEST_USER_ID_1);
        assertThat(user1Packages).isNotNull();
        assertThat(user1Packages).containsExactly(testPackage1,
                testPackage2);

        Set<String> user2Packages = enabledPackages.get(TEST_USER_ID_2);
        assertThat(user2Packages).isNotNull();
        assertThat(user2Packages).containsExactly(testPackage3);
    }

    @Test
    public void getAppLockEnabledPackagesForUser_returnsCorrectPackages() throws Exception {
        final String testPackage1 = "test.package.one";
        final String testPackage2 = "test.package.two";
        final String testPackage3 = "test.package.three";
        enableAppLockAndAuthenticate(testPackage1, TEST_USER_ID_1);
        enableAppLockAndAuthenticate(testPackage2, TEST_USER_ID_1);
        enableAppLockAndAuthenticate(testPackage3, TEST_USER_ID_2);

        Set<String> enabledPackagesForUser1 =
                mAppLockLocalService.getAppLockEnabledPackagesForUser(TEST_USER_ID_1);
        Set<String> enabledPackagesForUser2 =
                mAppLockLocalService.getAppLockEnabledPackagesForUser(TEST_USER_ID_2);

        assertThat(enabledPackagesForUser1).isNotNull();
        assertThat(enabledPackagesForUser1).containsExactly(testPackage1,
                testPackage2);

        assertThat(enabledPackagesForUser2).isNotNull();
        assertThat(enabledPackagesForUser2).containsExactly(testPackage3);
    }

    @Test
    public void setAppLockEnabledPackageSuccessfullyAuthenticated_unAuthorizedUid_exception(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid
    ) {
        mCallingUid = callingUid;

        assertThrows(SecurityException.class,
                () -> mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                        TEST_PACKAGE_1, TEST_USER_ID_1));
    }

    @Test
    public void setAppLockEnabledPackageSuccessfullyAuthenticated_authorizedUid_noException(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid
    ) {
        mCallingUid = callingUid;

        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_1,
                TEST_USER_ID_1);
    }

    @Test
    public void isPackageLocked_neverAuthenticatedNoVisibleActivitiesAndInBackground_true() {
        mAppLockLocalService.systemServicesReady();
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_1), anyLong(),
                eq(TEST_USER_ID_1))).thenReturn(TEST_UID);
        when(mPackageManagerInternal.getSystemUiServiceComponent()).thenReturn(TEST_COMPONENT);

        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_appLockNotEnabled_false() {
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_2, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_withinAuthTimeout_false() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);

        CountDownLatch latch = new CountDownLatch(1);
        latch.await(mAppLockLocalService.getAppLockGracePeriodMs() - 100, TimeUnit.MILLISECONDS);

        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_afterAuthTimeout_true() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);

        CountDownLatch latch = new CountDownLatch(1);

        latch.await(mAppLockLocalService.getAppLockGracePeriodMs() + 100, TimeUnit.MILLISECONDS);

        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void systemServicesReady_readsGracePeriodFromConfig() throws Exception {
        mInjector.mMockGracePeriodMs = 12345;

        mAppLockLocalService.systemServicesReady();

        assertThat(mAppLockLocalService.getAppLockGracePeriodMs()).isEqualTo(12345);
    }

    @Test
    public void systemServicesReady_readsNegativeGracePeriodFromConfig_setsToZero()
            throws Exception {
        mInjector.mMockGracePeriodMs = -100;

        mAppLockLocalService.systemServicesReady();

        assertThat(mAppLockLocalService.getAppLockGracePeriodMs()).isEqualTo(0);
    }

    @Test
    public void handleUidChangeLocked_zeroGracePeriod_locksImmediately() throws Exception {
        mInjector.mMockGracePeriodMs = 0;

        mAppLockLocalService.registerPackageLockedStateListener(mListener);
        mAppLockLocalService.systemServicesReady();

        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        when(mActivityTaskManagerInternal.getTopVisibleActivities()).thenReturn(List.of());

        mAppLockLocalService.handleUidChangeLocked(
                record,
                TEST_UID,
                UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);
        mTestHandler.executeRunnables();

        assertThat(mListener.mLocked).isTrue();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void isPackageLocked_deviceLockedAndUnlockedWithinGracePeriod_true() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // Verify unlocked initially
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
        assertThat(mListener.mLocked).isFalse();

        // Lock device
        mAppLockLocalService.onDeviceLockedStateChanged(true);
        mTestHandler.executeRunnables();

        // Verify locked immediately
        assertThat(mListener.mLocked).isTrue();

        // Unlock device
        mAppLockLocalService.onDeviceLockedStateChanged(false);

        // Verify still locked, even if within grace period of original auth
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
        assertThat(mAppLockLocalService.getLastSuccessfulAuthTimeForLockedPackage(TEST_PACKAGE_1,
                TEST_USER_ID_1)).isEqualTo(-1L);
    }

    @Test
    public void isPackageLocked_visibleTasksUnlocked_returnsFalse() {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package has a visible task that is unlocked
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);

        // THEN isPackageLocked returns false
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_visibleTasksHaveOverlay_returnsTrue() {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package has visible tasks but they are all covered by the App Lock overlay
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY);

        // THEN isPackageLocked returns true
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_visibleTasksShowWhenLocked_lastStateLocked_returnsTrue()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package is currently in a locked state (e.g. background, no visible tasks)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // Trigger state update to LOCKED
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // WHEN the visibility changes to 'Show When Locked' (e.g. incoming call)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal
                        .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);

        // THEN isPackageLocked returns true (preserves the previous locked state)
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_visibleTasksShowWhenLocked_neverLocked_returnsTrue()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package was never unlocked, and visibility is CAN_SHOW_WHEN_LOCKED
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);

        // THEN isPackageLocked returns true (locked by default)
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_visibleTasksShowWhenLocked_lastStateUnlocked_returnsFalse()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package is currently in an unlocked state
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);

        // Trigger state update to UNLOCKED via UID change
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);
        mTestHandler.executeRunnables();

        // WHEN the visibility changes to 'Show When Locked'
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);

        // THEN isPackageLocked returns false (preserves the previous unlocked state)
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_deviceLocked_taskVisibilityPermittedWhenLocked_returnsTrue()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 1. Device locks
        mAppLockLocalService.onDeviceLockedStateChanged(/* isDeviceLocked= */ true);
        mTestHandler.executeRunnables();

        // 2. Secure review activity launches over Keyguard (visibility:
        // ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(
                TEST_PACKAGE_1, TEST_USER_ID_1))
                .thenReturn(ActivityTaskManagerInternal
                        .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);

        // 3. Package remains locked
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_visibleTasksIntermediateActivities_lastStateLocked_returnsTrue()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package is currently in a locked state (e.g. background, no visible tasks)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // Trigger state update to LOCKED
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // WHEN the visibility changes to 'Show When Locked' (e.g. incoming call)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal
                        .APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES);

        // THEN isPackageLocked returns true (preserves the previous locked state)
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isPackageLocked_visibleTasksIntermediateActivities_lastStateUnlocked_returnsFalse()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package is currently in an unlocked state
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);

        // Trigger state update to UNLOCKED via UID change
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);
        mTestHandler.executeRunnables();

        // WHEN the visibility changes to 'Show When Locked'
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(ActivityTaskManagerInternal
                .APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES);

        // THEN isPackageLocked returns false (preserves the previous unlocked state)
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_packageIsInForegroundWithoutVisibleTasks_false() {
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        setupProcessAndUidRecord(PROCESS_STATE_TOP);

        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isPackageLocked_lockJobQueued_false() {
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);

        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void setAppLockAuth_multiplePackagesWithVisibleOverlay_allUnlocked()
            throws Exception {
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_2, TEST_USER_ID_1);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_3, TEST_USER_ID_1);
        when(mActivityTaskManagerInternal.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID_1))
                .thenReturn(Set.of(TEST_PACKAGE_1, TEST_PACKAGE_2));

        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_3,
                TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        assertThat(mListener.mUnlockedPackages).containsExactly(TEST_PACKAGE_1, TEST_PACKAGE_2,
                TEST_PACKAGE_3);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_2)).isFalse();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_3)).isFalse();
    }

    @Test
    public void setAppLockAuth_noPackagesWithVisibleOverlay_onlyPassedPackageUnlocked()
            throws Exception {
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        when(mActivityTaskManagerInternal.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID_1))
                .thenReturn(Set.of());

        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_1,
                TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        assertThat(mListener.mUnlockedPackages).containsExactly(TEST_PACKAGE_1);
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void
            setAppLockAuth_packageWithVisibleOverlayButAppLockDisabled_onlyPassedPackageUnlocked()
            throws Exception {
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        when(mActivityTaskManagerInternal.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID_1))
                .thenReturn(Set.of(TEST_PACKAGE_2));

        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_1,
                TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        assertThat(mListener.mUnlockedPackages).containsExactly(TEST_PACKAGE_1);
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mListener.mUnlockedPackages).doesNotContain(TEST_PACKAGE_2);
    }

    @Test
    public void handleUidChangeLocked_enqueuedChangedNotProcessRelevant_noUpdate() {
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, 0, 0);

        assertThat(mListener.hasDefaultValues()).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleUidChangeLocked_noPackagesWithAppLockEnabled_noUpdate() {
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);

        assertThat(mListener.hasDefaultValues()).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleUidChangeLocked_nullUidRecord_noUpdate() {
        mAppLockLocalService.handleUidChangeLocked(null, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);

        assertThat(mListener.hasDefaultValues()).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleUidChangeLocked_packageNewlyUnlocked_listenerReceivedUnlockedUpdate()
            throws Exception {
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);
        mTestHandler.executeRunnables();

        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleUidChangeLocked_packageNewlyLocked_lockJobQueued() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        mListener.reset();
        CountDownLatch latch = new CountDownLatch(1);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);

        assertThat(mListener.hasDefaultValues()).isTrue(); // Hasn't been sent yet
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();
    }

    @Test
    public void handleUidChangeLocked_packageGoesToBackThenFrontInGracePeriod_lockedJobCanceled()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        mListener.reset();
        CountDownLatch latch = new CountDownLatch(1);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        UidRecord record2 = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        assertThat(mListener.hasDefaultValues()).isTrue(); // Never got sent to listener
        mAppLockLocalService.handleUidChangeLocked(record2, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);
    }

    @Test
    public void handleUidChangeLocked_packageMovesToBackground_listenerReceivedLockedUpdateDelayed()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        CountDownLatch latch = new CountDownLatch(1);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        mTestHandler.executeRunnables();

        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);
        latch.await(mAppLockLocalService.getAppLockGracePeriodMs() + SHORT_WAIT_MS,
                TimeUnit.MILLISECONDS);
        mTestHandler.executeRunnables();

        assertThat(mListener.mLocked).isTrue();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleUidChangeLocked_packageMovesToBackgroundImmediatelyAfterAuth_lockJobQueued()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // Verify the package is unlocked
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();

        // Move the package to the background
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);

        // Verify the lock job is queued
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();
    }

    @Test
    public void handleUidChangeLocked_alreadyLocked_noOp() throws Exception {
        mAppLockLocalService.systemServicesReady();
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        // 1. Move package to background and let it become locked.
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);
        // The TestHandler in this suite executes delayed runnables immediately upon executing
        // the queue, so we can process it right away without waiting.
        mTestHandler.executeRunnables();

        // Verify it's locked and the listener was notified.
        assertThat(mListener.mLocked).isTrue();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);

        // Reset listener state to detect any new notifications.
        mListener.reset();

        // 2. Trigger another UID change while still in the background.
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_IMPORTANT_BACKGROUND);
        mTestHandler.executeRunnables();

        // 3. Verify that the listener was not notified again, as there was no state change.
        assertThat(mListener.hasDefaultValues()).isTrue();
    }

    @Test
    public void handleUidChangeLocked_procStateTopDueToPermittedBypassActivity_remainsLocked()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 1. Device locks
        mAppLockLocalService.onDeviceLockedStateChanged(/* isDeviceLocked= */ true);
        mTestHandler.executeRunnables();

        // 2. Secure review activity launches over Keyguard (task visibility is
        //    ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED)
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(
                TEST_PACKAGE_1, TEST_USER_ID_1))
                .thenReturn(ActivityTaskManagerInternal
                        .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED);

        // 3. Process moves to PROCESS_STATE_TOP due to the secure activity
        final UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);
        mListener.mLockedPackages.clear();
        mAppLockLocalService.handleUidChangeLocked(
                record, TEST_UID, UidRecord.CHANGE_PROCSTATE, PROCESS_STATE_TOP);
        mTestHandler.executeRunnables();

        // 4. Package remains locked and no unlocked listener update is sent
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
        assertThat(mListener.mLockedPackages).doesNotContain(TEST_PACKAGE_1);
    }

    @Test
    public void handleLockedState_runnable_abortsIfAppReturnsToForeground() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // Verify the package is unlocked
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();

        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);

        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1))).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);

        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_TOP);
        CountDownLatch latch = new CountDownLatch(1);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        mTestHandler.executeRunnables();

        // Verify the package is still unlocked
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleLockedState_runnable_respectsCurrentPackageState() throws Exception {
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 1. Move package to background and queue a lock job.
        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();

        // 2. Simulate the app becoming visible (but NOT calling handleUidChangeLocked).
        // For example, it might be visible in split screen.
        // This ensures isPackageLocked returns false (unlocked) because there's a visible activity.
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1))).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED);

        // 3. Execute the queued lock runnable.
        mTestHandler.executeRunnables();

        // 4. Verify that the package was NOT locked because isPackageLocked returned false.
        assertThat(mListener.mLocked).isFalse();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void onDeviceLocked_allUnlockedPackagesLockedImmediately() throws Exception {
        mInstalledPackagesWithAppLockEnabled2.clear();
        mAppLockLocalService.systemServicesReady();
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        UidRecord record = setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        mAppLockLocalService.handleUidChangeLocked(record, TEST_UID, UidRecord.CHANGE_PROCSTATE,
                PROCESS_STATE_TOP);
        mTestHandler.executeRunnables();

        mAppLockLocalService.onDeviceLockedStateChanged(true);
        CountDownLatch latch = new CountDownLatch(1);
        latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        mTestHandler.executeRunnables();

        assertThat(mListener.mLocked).isTrue();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
        assertThat(mAppLockLocalService.getLastSuccessfulAuthTimeForLockedPackage(TEST_PACKAGE_1,
                TEST_USER_ID_1)).isEqualTo(-1L);
    }

    @Test
    public void onDeviceLocked_multiplePackages_allLockedImmediately() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // 1. Set up multiple packages across users
        enableAppLockAndAuthenticate(TEST_PACKAGE_1, TEST_USER_ID_1);
        enableAppLockAndAuthenticate(TEST_PACKAGE_2, TEST_USER_ID_2);
        mTestHandler.executeRunnables();

        // 2. Verify both are unlocked
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_2, TEST_USER_ID_2)).isFalse();

        // 3. Lock device
        mAppLockLocalService.onDeviceLockedStateChanged(true);
        mTestHandler.executeRunnables();

        // 4. Verify both are locked immediately
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isTrue();
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_2, TEST_USER_ID_2)).isTrue();
        // Verify listeners were notified (the test listener tracks the last notified package)
        assertThat(mListener.mLockedPackages).contains(TEST_PACKAGE_1);
        assertThat(mListener.mLockedPackages).contains(TEST_PACKAGE_2);
    }

    @Test
    public void systemServicesReady_packageMonitorRegistered_appLockEnabledPackagesInitialized() {
        mAppLockLocalService.systemServicesReady();
        SparseArray<Set<String>> appLockEnabledPackages =
                mAppLockLocalService.getAppLockEnabledPackages();

        Set<String> packagesForUser1 = appLockEnabledPackages.get(TEST_USER_ID_1);
        assertThat(packagesForUser1).isNotNull();
        assertThat(packagesForUser1).containsExactly(TEST_PACKAGE_1);

        Set<String> packagesForUser2 = appLockEnabledPackages.get(TEST_USER_ID_2);
        assertThat(packagesForUser2).isNotNull();
        assertThat(packagesForUser2).containsExactly(TEST_PACKAGE_1, TEST_PACKAGE_2);

        assertThat(appLockEnabledPackages.get(TEST_USER_ID_3)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LOCK_APIS)
    public void onPackageAppLockEnabled_packageAddedToMap() throws Exception {
        mAppLockLocalService.systemServicesReady();
        Intent intent = createPackageAppLockBroadcast(TEST_PACKAGE_2, TEST_USER_ID_1,
                PackageManager.ACTION_PACKAGE_APP_LOCK_ENABLED_STATE_CHANGED, true);
        mAppLockLocalService.mPackageMonitor.doHandlePackageEvent(intent);
        SparseArray<Set<String>> appLockEnabledPackages =
                mAppLockLocalService.getAppLockEnabledPackages();
        mTestHandler.executeRunnables();

        Set<String> packagesForUser1 = appLockEnabledPackages.get(TEST_USER_ID_1);
        assertThat(packagesForUser1).isNotNull();
        assertThat(packagesForUser1).containsExactly(TEST_PACKAGE_1, TEST_PACKAGE_2);

        Set<String> packagesForUser2 = appLockEnabledPackages.get(TEST_USER_ID_2);
        assertThat(packagesForUser2).isNotNull();
        assertThat(packagesForUser2).containsExactly(TEST_PACKAGE_1, TEST_PACKAGE_2);

        assertThat(appLockEnabledPackages.get(TEST_USER_ID_3)).isNull();
    }

    @Test
    public void handleAppLockEnabled_alreadyLocked_notifiesImmediately() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // 1. Mock package in background/not visible
        // GIVEN there are no visible tasks for the package
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // 2. Enable App Lock
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 3. Verify it notified as locked immediately
        assertThat(mListener.mLocked).isTrue();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LOCK_APIS)
    public void onPackageAppLockDisabled_packageRemovedFromMap() throws Exception {
        mAppLockLocalService.systemServicesReady();
        Intent intent = createPackageAppLockBroadcast(TEST_PACKAGE_2, TEST_USER_ID_2,
                PackageManager.ACTION_PACKAGE_APP_LOCK_ENABLED_STATE_CHANGED, false);
        mAppLockLocalService.mPackageMonitor.doHandlePackageEvent(intent);
        mTestHandler.executeRunnables();
        SparseArray<Set<String>> appLockEnabledPackages =
                mAppLockLocalService.getAppLockEnabledPackages();
        mTestHandler.executeRunnables();

        Set<String> packagesForUser1 = appLockEnabledPackages.get(TEST_USER_ID_1);
        assertThat(packagesForUser1).isNotNull();
        assertThat(packagesForUser1).containsExactly(TEST_PACKAGE_1);

        Set<String> packagesForUser2 = appLockEnabledPackages.get(TEST_USER_ID_2);
        assertThat(packagesForUser2).isNotNull();
        assertThat(packagesForUser2).containsExactly(TEST_PACKAGE_1);
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_2);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_2);

        assertThat(appLockEnabledPackages.get(TEST_USER_ID_3)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LOCK_APIS)
    public void onPackageAppLockDisabled_pendingLockJob_jobCanceled() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // 1. Queue a delayed lock job.
        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();

        // 2. Simulate App Lock being disabled for the package.
        Intent intent = createPackageAppLockBroadcast(TEST_PACKAGE_1, TEST_USER_ID_1,
                PackageManager.ACTION_PACKAGE_APP_LOCK_ENABLED_STATE_CHANGED, false);
        mAppLockLocalService.mPackageMonitor.doHandlePackageEvent(intent);
        mTestHandler.executeRunnables();

        // 3. Assert that the pending lock job was canceled.
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void onPackageRemoved_packageRemovedFromMap() throws Exception {
        mAppLockLocalService.systemServicesReady();
        Intent intent = createPackageRemovedBroadcast(TEST_PACKAGE_2, TEST_USER_ID_2,
                Intent.ACTION_PACKAGE_REMOVED);
        mAppLockLocalService.mPackageMonitor.doHandlePackageEvent(intent);
        mTestHandler.executeRunnables();
        SparseArray<Set<String>> appLockEnabledPackages =
                mAppLockLocalService.getAppLockEnabledPackages();

        Set<String> packagesForUser1 = appLockEnabledPackages.get(TEST_USER_ID_1);
        assertThat(packagesForUser1).isNotNull();
        assertThat(packagesForUser1).containsExactly(TEST_PACKAGE_1);

        Set<String> packagesForUser2 = appLockEnabledPackages.get(TEST_USER_ID_2);
        assertThat(packagesForUser2).isNotNull();
        assertThat(packagesForUser2).containsExactly(TEST_PACKAGE_1);

        assertThat(appLockEnabledPackages.get(TEST_USER_ID_3)).isNull();
    }

    @Test
    public void registerPackageLockedStateListener_notifiesOnLockedStateChange()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        mAppLockLocalService.registerPackageLockedStateListener(mRemoteListener);

        // 1. Mock package in background/not visible
        when(mActivityTaskManagerInternal.getTopVisibleActivities()).thenReturn(List.of());
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // 2. Enable App Lock
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 3. Verify it notified as locked
        verify(mRemoteListener).onPackageLockedStateChanged(TEST_PACKAGE_1, TEST_USER_ID_1, true);

        // 4. Authenticate
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_1,
                TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 5. Verify it notified as unlocked
        verify(mRemoteListener).onPackageLockedStateChanged(TEST_PACKAGE_1, TEST_USER_ID_1, false);
    }

    @Test
    public void unregisterPackageLockedStateListener_stopsNotifications()
            throws Exception {
        mAppLockLocalService.systemServicesReady();
        mAppLockLocalService.registerPackageLockedStateListener(mRemoteListener);
        mAppLockLocalService.unregisterPackageLockedStateListener(mRemoteListener);

        // 1. Mock package in background/not visible
        when(mActivityTaskManagerInternal.getTopVisibleActivities()).thenReturn(List.of());
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // 2. Enable App Lock
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 3. Verify it was NOT notified
        verify(mRemoteListener, never()).onPackageLockedStateChanged(anyString(), anyInt(),
                anyBoolean());
    }

    @Test
    public void onPackageRemoved_pendingLockJob_jobCanceled() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // 1. Queue a delayed lock job.
        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();

        // 2. Simulate the package being removed.
        Intent intent = createPackageRemovedBroadcast(TEST_PACKAGE_1, TEST_USER_ID_1,
                Intent.ACTION_PACKAGE_REMOVED);
        mAppLockLocalService.mPackageMonitor.doHandlePackageEvent(intent);
        mTestHandler.executeRunnables();

        // 3. Assert that the pending lock job was canceled.
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleTaskVisibilityChanged_lockedPackage_visible_unlockPackage() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN the package is currently in a locked state
        when(mActivityTaskManagerInternal.getAppLockTaskVisibilityState(TEST_PACKAGE_1,
                TEST_USER_ID_1)).thenReturn(
                ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS);
        setupProcessAndUidRecord(PROCESS_STATE_IMPORTANT_BACKGROUND);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        assertThat(mListener.mLocked).isTrue();
        mListener.reset();
        doReturn(false).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1), eq(false));

        // WHEN the task becomes visible
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_1);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ true);
        mTestHandler.executeRunnables();

        // THEN the package is unlocked
        assertThat(mListener.mLocked).isFalse();
        assertThat(mListener.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(mListener.mUserId).isEqualTo(TEST_USER_ID_1);
    }

    @Test
    public void handleTaskVisibilityChanged_unlockedPackage_hidden_scheduleLock() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN an App Lock enabled package that is currently unlocked
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        mListener.reset();
        doReturn(true).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1), eq(false));

        // WHEN the last visible task for the package becomes hidden
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_1);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ false);

        // THEN a delayed lock job is scheduled
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();
    }

    @Test
    public void handleTaskVisibilityChanged_alreadyUnlocked_alreadyVisible_noOp() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN an unlocked package and a visible task
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        mListener.reset();
        doReturn(false).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1), eq(false));

        // WHEN the task becomes visible (no state change)
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_1);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ true);
        mTestHandler.executeRunnables();

        // THEN no state change is dispatched and no new job is queued
        assertThat(mListener.hasDefaultValues()).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleTaskVisibilityChanged_alreadyLocked_hidden_noOp() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN a locked package with a scheduled lock
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        doReturn(true).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1), eq(false));

        // WHEN the task becomes invisible (no state change)
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_1);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ false);
        mTestHandler.executeRunnables();

        // THEN no state change is dispatched and no new job is queued
        assertThat(mListener.mLocked).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
    }

    @Test
    public void handleTaskVisibilityChanged_mixedPackageSet_handlesCorrectly() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN two packages (TEST_PACKAGE_1, TEST_PACKAGE_3) with App Lock enabled and
        // one package (TEST_PACKAGE_2) without.
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_3, TEST_USER_ID_1);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_3, TEST_USER_ID_1);
        mTestHandler.executeRunnables();
        mListener.reset();

        // AND the enabled packages should be locked when hidden
        doReturn(true).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_1),
                eq(TEST_USER_ID_1), eq(false));
        doReturn(true).when(mAppLockLocalService).isPackageLocked(eq(TEST_PACKAGE_3),
                eq(TEST_USER_ID_1), eq(false));

        // WHEN a task with all packages becomes invisible
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_1);
        packages.add(TEST_PACKAGE_2);
        packages.add(TEST_PACKAGE_3);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ false);

        // THEN a lock job is scheduled for the enabled packages
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_3)).isTrue();
        // AND no lock job is scheduled for the disabled package
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_2)).isFalse();
        // AND no state change has been dispatched yet
        assertThat(mListener.hasDefaultValues()).isTrue();
    }

    @Test
    public void handleTaskVisibilityChanged_appLockDisabled_noOp() throws Exception {
        mAppLockLocalService.systemServicesReady();
        // GIVEN a package that does not have App Lock enabled

        // WHEN handleTaskVisibilityChanged is called for this package
        final ArrayList<String> packages = new ArrayList<>();
        packages.add(TEST_PACKAGE_2);
        mAppLockLocalService.handleTaskVisibilityChanged(packages, TEST_USER_ID_1,
                /* isVisible= */ true);
        mTestHandler.executeRunnables();

        assertThat(mListener.mLocked).isNull();
    }

    @Test
    public void onUserRemoved_appLockDisabledAndAppUnlocked() throws Exception {
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        mAppLockLocalService.onUserRemoved(TEST_USER_ID_1);

        assertThat(mAppLockLocalService.isPackageAppLockEnabled(TEST_PACKAGE_1,
                TEST_USER_ID_1)).isFalse();
        assertThat(mAppLockLocalService.isPackageLocked(TEST_PACKAGE_1, TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void onUserRemoved_multiplePackages_notifiesAll() throws Exception {
        // 1. Enable App Lock for multiple packages for a user
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_2, TEST_USER_ID_1);
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_3, TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 2. Remove the user
        mAppLockLocalService.onUserRemoved(TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 3. Verify user's state is removed and listeners are notified for all packages
        assertThat(mAppLockLocalService.getAppLockEnabledPackages().get(TEST_USER_ID_1)).isNull();
        assertThat(mListener.mUnlockedPackages).containsAtLeast(TEST_PACKAGE_1, TEST_PACKAGE_2,
                TEST_PACKAGE_3);
    }

    @Test
    public void onUserRemoved_userWithNoPackages_noOp() throws Exception {
        // userId 3 is a profile user that was not initialized with App Lock packages
        mAppLockLocalService.onUserRemoved(TEST_USER_ID_3);

        assertThat(mAppLockLocalService.getAppLockEnabledPackages().get(TEST_USER_ID_3)).isNull();
        assertThat(mListener.hasDefaultValues()).isTrue();
    }

    @Test
    public void onUserRemoved_pendingLockJob_canceled() throws Exception {
        // 1. Enable App Lock and queue a delayed lock job (grace period)
        mAppLockLocalService.handleAppLockEnabled(TEST_PACKAGE_1, TEST_USER_ID_1);
        mAppLockLocalService.scheduleLockedStateLocked(TEST_PACKAGE_1, TEST_USER_ID_1);
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isTrue();

        // 2. Remove the user
        mAppLockLocalService.onUserRemoved(TEST_USER_ID_1);
        mTestHandler.executeRunnables();

        // 3. Verify the pending lock job was canceled and listener notified of unlock
        assertThat(mAppLockLocalService.packageHasQueuedAppLockedJob(TEST_USER_ID_1,
                TEST_PACKAGE_1)).isFalse();
        assertThat(mListener.mUnlockedPackages).contains(TEST_PACKAGE_1);
    }

    @Test
    public void isAppLockSupportedForDevice_supported_returnsTrue() {
        mockDeviceSupported();

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isTrue();
    }

    @Test
    public void isAppLockSupportedForDevice_watchFeatureEnabled_returnsFalse() {
        mockDeviceSupport(/* isWatchSupported= */ true, /* isAutomotiveSupported= */ false,
                /* isLeanbackSupported= */ false, /* isAppLockEnabledByConfig= */ true);

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isFalse();
    }

    @Test
    public void isAppLockSupportedForDevice_automotiveFeatureEnabled_returnsFalse() {
        mockDeviceSupport(/* isWatchSupported= */ false, /* isAutomotiveSupported= */ true,
                /* isLeanbackSupported= */ false, /* isAppLockEnabledByConfig= */ true);

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isFalse();
    }

    @Test
    public void isAppLockSupportedForDevice_leanbackFeatureEnabled_returnsFalse() {
        mockDeviceSupport(/* isWatchSupported= */ false, /* isAutomotiveSupported= */ false,
                /* isLeanbackSupported= */ true, /* isAppLockEnabledByConfig= */ true);

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isFalse();
    }

    @Test
    public void isAppLockSupportedForDevice_configDisabled_returnsFalse() {
        mockDeviceSupport(/* isWatchSupported= */ false, /* isAutomotiveSupported= */ false,
                /* isLeanbackSupported= */ false, /* isAppLockEnabledByConfig= */ false);

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isFalse();
    }

    @Test
    public void isAppLockSupportedForDevice_configResourceNotFound_returnsFalse() {
        mockDeviceSupport(/* isWatchSupported= */ false, /* isAutomotiveSupported= */ false,
                /* isLeanbackSupported= */ false, /* isAppLockEnabledByConfig= */ false,
                /* configResourceNotFound= */ true);

        assertThat(mAppLockLocalService.isAppLockSupportedForDevice()).isFalse();
    }

    @Test
    public void isAppLockSupportedForUser_supported_returnsTrue() {
        mockDeviceSupported();
        mockUserSupported();

        assertThat(mAppLockLocalService.isAppLockSupportedForUser(TEST_USER_ID_1)).isTrue();
    }

    @Test
    public void isAppLockSupportedForUser_profileUser_returnsFalse() {
        mockDeviceSupported();
        mockUserSupport(/* userFlags= */ UserInfo.FLAG_PROFILE,
                /* isUserOrganizationManaged= */ false, /* isSupervisedUser= */ false);

        assertThat(mAppLockLocalService.isAppLockSupportedForUser(TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isAppLockSupportedForUser_userOrganizationManaged_returnsFalse() {
        mockDeviceSupported();
        mockUserSupport(/* userFlags= */ UserInfo.FLAG_FULL, /* isUserOrganizationManaged= */ true,
                /* isSupervisedUser= */ false);

        assertThat(mAppLockLocalService.isAppLockSupportedForUser(TEST_USER_ID_1)).isFalse();
    }

    @Test
    public void isAppLockSupportedForUser_supervisedUser_returnsFalse() {
        mockDeviceSupported();
        mockUserSupport(/* userFlags= */ UserInfo.FLAG_FULL, /* isUserOrganizationManaged= */ false,
                /* isSupervisedUser= */ true);

        assertThat(mAppLockLocalService.isAppLockSupportedForUser(TEST_USER_ID_1)).isFalse();
    }

    private void mockDeviceSupported() {
        mockDeviceSupport(/* isWatchSupported= */ false, /* isAutomotiveSupported= */ false,
                /* isLeanbackSupported= */ false, /* isAppLockEnabledByConfig= */ true);
    }

    private void mockUserSupported() {
        mockUserSupport(/* userFlags= */ UserInfo.FLAG_FULL, /* isUserOrganizationManaged= */ false,
                /* isSupervisedUser= */ false);
    }

    private void mockDeviceSupport(boolean isWatchSupported, boolean isAutomotiveSupported,
            boolean isLeanbackSupported, boolean isAppLockEnabledByConfig) {
        mockDeviceSupport(isWatchSupported, isAutomotiveSupported, isLeanbackSupported,
                isAppLockEnabledByConfig, /* configResourceNotFound= */ false);
    }

    private void mockDeviceSupport(boolean isWatchSupported, boolean isAutomotiveSupported,
            boolean isLeanbackSupported, boolean isAppLockEnabledByConfig,
            boolean configResourceNotFound) {
        PackageManager pm = mock(PackageManager.class);
        Resources res = mock(Resources.class);
        doReturn(pm).when(mContext).getPackageManager();
        doReturn(res).when(mContext).getResources();
        when(pm.hasSystemFeature(eq(PackageManager.FEATURE_WATCH)))
                .thenReturn(isWatchSupported);
        when(pm.hasSystemFeature(eq(PackageManager.FEATURE_AUTOMOTIVE)))
                .thenReturn(isAutomotiveSupported);
        when(pm.hasSystemFeature(eq(PackageManager.FEATURE_LEANBACK)))
                .thenReturn(isLeanbackSupported);
        if (configResourceNotFound) {
            when(res.getBoolean(eq(com.android.internal.R.bool.config_enableAppLock)))
                    .thenThrow(new Resources.NotFoundException());
        } else {
            when(res.getBoolean(eq(com.android.internal.R.bool.config_enableAppLock)))
                    .thenReturn(isAppLockEnabledByConfig);
        }
    }

    private void mockUserSupport(int userFlags, boolean isUserOrganizationManaged,
            boolean isSupervisedUser) {
        UserInfo userInfo = new UserInfo(TEST_USER_ID_1, "user", userFlags);
        when(mUserManagerInternal.getUserInfo(eq(TEST_USER_ID_1))).thenReturn(userInfo);
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(eq(TEST_USER_ID_1)))
                .thenReturn(isUserOrganizationManaged);
        when(mSupervisionManagerInternal.isSupervisionEnabledForUser(eq(TEST_USER_ID_1)))
                .thenReturn(isSupervisedUser);
    }

    private UidRecord setupProcessAndUidRecord(int processState) {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = TEST_PACKAGE_1;
        info.processName = TEST_PACKAGE_1;
        info.uid = TEST_UID;
        final ProcessRecord appRec = new ProcessRecord(mAms, info, info.processName, TEST_UID);
        MockUtils.setCurProcState(appRec, processState);
        MockUtils.setSetProcState(appRec, processState);
        final UidRecord record = new UidRecord(TEST_UID, mAms);
        mAms.mProcessStateController.setUidCurProcState(record, processState);
        record.addProcess(appRec);
        mAms.mProcessList.addProcessNameLocked(appRec);
        mAms.mProcessList.mActiveUids.put(TEST_UID, record);

        return record;
    }

    private Intent createPackageRemovedBroadcast(String packageName, int userId, String action) {
        Intent intent = new Intent(action, Uri.fromParts("package", packageName, null));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, userId);
        return intent;
    }

    private Intent createPackageAppLockBroadcast(String packageName, int userId, String action,
            boolean enabled) {
        Intent intent = new Intent(action, Uri.fromParts("package", packageName, null));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, userId);
        final Bundle extras = new Bundle();
        extras.putBoolean(PackageManager.EXTRA_APP_LOCK_NEW_STATE, enabled);
        intent.putExtras(extras);
        return intent;
    }

    private void enableAppLockAndAuthenticate(String packageName, int userId) throws Exception {
        mAppLockLocalService.handleAppLockEnabled(packageName, userId);
        mAppLockLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(packageName, userId);
    }

    private static final class UnauthorizedUidProvider extends TestParameterValuesProvider {
        @Override
        protected List<Integer> provideValues(Context context) {
            return ImmutableList.of(Process.INVALID_UID, APP_UID, TEST_UID);
        }
    }

    private static final class AuthorizedUidProvider extends TestParameterValuesProvider {
        @Override
        protected List<Integer> provideValues(Context context) {
            return ImmutableList.of(
                    Process.SYSTEM_UID,
                    Process.ROOT_UID,
                    UserHandle.getUid(TEST_USER_ID_1, Process.SYSTEM_UID),
                    UserHandle.getUid(TEST_USER_ID_1, Process.ROOT_UID));
        }
    }

    private static class TestHandler extends Handler {
        private final Queue<Runnable> mQueue = new ArrayDeque<>();

        TestHandler(Looper looper) {
            super(looper);
        }

        @Override
        public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
            mQueue.add(msg.getCallback());
            return true;
        }

        void executeRunnables() throws Exception {
            CountDownLatch latch = new CountDownLatch(1);
            while (!mQueue.isEmpty()) {
                mQueue.poll().run();
            }
            latch.await(SHORT_WAIT_MS, TimeUnit.MILLISECONDS);
        }
    }

    private static class TestPackageLockedStateListener implements
            AppLockInternal.PackageLockedStateListener {
        @Nullable
        Boolean mLocked = null;
        String mPackageName = "";
        int mUserId = -1;
        List<String> mUnlockedPackages = new ArrayList<>();
        List<String> mLockedPackages = new ArrayList<>();

        @Override
        public void onPackageLockedStateChanged(String packageName, int userId, boolean locked) {
            this.mPackageName = packageName;
            this.mUserId = userId;
            this.mLocked = locked;
            if (locked) {
                mLockedPackages.add(packageName);
                mUnlockedPackages.remove(packageName);
            } else {
                mUnlockedPackages.add(packageName);
                mLockedPackages.remove(packageName);
            }
        }

        void reset() {
            mLocked = null;
            mPackageName = "";
            mUserId = -1;
            mUnlockedPackages.clear();
            mLockedPackages.clear();
        }

        boolean hasDefaultValues() {
            return (mLocked == null) && mPackageName.isEmpty() && mUserId == -1
                    && mLockedPackages.isEmpty() && mUnlockedPackages.isEmpty();
        }
    }

    private class TestInjector implements AppLockLocalService.Injector {
        long mMockGracePeriodMs = 1000;

        @Override
        public long getAppLockGracePeriodMs(Context context) {
            return mMockGracePeriodMs;
        }

        @Override
        public Handler getHandler() {
            return mTestHandler;
        }

        @Override
        public int getCallingUid() {
            return mCallingUid;
        }
    }

    private class TestActivityManagerServiceInjector extends ActivityManagerService.Injector {
        TestActivityManagerServiceInjector(Context context) {
            super(context);
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mock(PlatformCompat.class);
        }

        @Override
        public AppOpsService getAppOpsService(Handler handler) {
            return mAppOpsService;
        }

        @Override
        public Handler getUiHandler(ActivityManagerService service) {
            return mTestHandler;
        }
    }
}
