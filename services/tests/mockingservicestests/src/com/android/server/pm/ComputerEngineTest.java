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
package com.android.server.pm;

import static android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES;
import static android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE;
import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.NULL_DEFAULT;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInfoList;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import androidx.test.runner.AndroidJUnit4;

import com.android.internal.pm.parsing.pkg.AndroidPackageHidden;
import com.android.internal.pm.parsing.pkg.PackageImpl;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;
import com.android.server.pm.pkg.PackageStateUnserialized;
import com.android.server.pm.pkg.PackageUserStateInternal;
import com.android.server.utils.WatchedArrayMap;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

// atest ComputerEngineTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public final class ComputerEngineTest {
    private static final String SYSTEM_APP_1_PKG_NAME = "systemApp1";
    private static final String SYSTEM_APP_2_PKG_NAME = "systemApp2";
    private static final String NON_SYSTEM_APP_1_PKG_NAME = "nonSystemApp1";
    private static final String NON_SYSTEM_APP_2_PKG_NAME = "nonSystemApp2";
    private static final String DIRECTORY_FOR_SYSTEM_USER = "/data/user/0/";
    private static final int TEST_UID = 10001;
    private static final int TEST_PID = 1000;
    private static final int TEST_USER_ID = 10;

    private ComputerEngine mCe;

    private Settings mSettings;
    @Mock private UserManagerService mUserManager;
    @Mock private PackageManagerServiceInjector mInjector;
    @Mock private UserManagerInternal mUserManagerInternal;
    @Mock private AppsFilterSnapshot mAppsFilter;
    @Mock private Context mContext;

    // System app installed in one user.
    @Mock private PackageSetting mSystemApp1;
    @Mock private PackageImpl mSystemApp1Pkg;
    @Mock private PackageStateUnserialized mSystemApp1State;
    @Mock private PackageUserStateInternal mSystemApp1ForUser1;
    @Mock private PackageUserStateInternal mSystemApp1ForUser10;
    // System app installed in both users.
    @Mock private PackageSetting mSystemApp2;
    @Mock private PackageImpl mSystemApp2Pkg;
    @Mock private PackageStateUnserialized mSystemApp2State;
    @Mock private PackageUserStateInternal mSystemApp2ForUser1;
    @Mock private PackageUserStateInternal mSystemApp2ForUser10;
    // Non-system app installed in one user.
    @Mock private PackageSetting mNonSystemApp1;
    @Mock private PackageImpl mNonSystemApp1Pkg;
    @Mock private PackageStateUnserialized mNonSystemApp1State;
    @Mock private PackageUserStateInternal mNonSystemApp1ForUser1;
    @Mock private PackageUserStateInternal mNonSystemApp1ForUser10;
    // Non-system app installed in both users.
    @Mock private PackageSetting mNonSystemApp2;
    @Mock private PackageImpl mNonSystemApp2Pkg;
    @Mock private PackageStateUnserialized mNonSystemApp2State;
    @Mock private PackageUserStateInternal mNonSystemApp2ForUser1;
    @Mock private PackageUserStateInternal mNonSystemApp2ForUser10;

    @Rule
    public final MockSystemRule mockSystemRule = new MockSystemRule();

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule(NULL_DEFAULT);

    @Rule
    public final Expect expect = Expect.create();

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        initialiseAllPkgs();
        mSettings = new Settings(getAllPackages());

        when(mInjector.getContext()).thenReturn(mContext);
        when(mUserManager.exists(anyInt())).thenReturn(true);
        when(mInjector.getUserManagerInternal()).thenReturn(mUserManagerInternal);
        when(mUserManagerInternal.isUserUnlockingOrUnlocked(anyInt())).thenReturn(true);
        when(mAppsFilter.shouldFilterApplication(any(), anyInt(), any(), any(), anyInt()))
                .thenReturn(false);
        doReturn(true).when(() -> PackageManagerServiceUtils.isSystemOrRoot(anyInt()));
        mCe = spy(new ComputerEngine(mSettings, mUserManager, mInjector, mAppsFilter, 1));
    }

    private void initialiseAllPkgs() {
        when(mSystemApp1.getPackageName()).thenReturn(SYSTEM_APP_1_PKG_NAME);
        when(mSystemApp2.getPackageName()).thenReturn(SYSTEM_APP_2_PKG_NAME);
        when(mNonSystemApp1.getPackageName()).thenReturn(NON_SYSTEM_APP_1_PKG_NAME);
        when(mNonSystemApp2.getPackageName()).thenReturn(NON_SYSTEM_APP_2_PKG_NAME);

        when(((PackageStateInternal) mSystemApp1).isSystem()).thenReturn(true);
        when(((PackageStateInternal) mSystemApp2).isSystem()).thenReturn(true);
        when(((PackageStateInternal) mSystemApp1).getPkg()).thenReturn(mSystemApp1Pkg);
        when(((PackageStateInternal) mSystemApp2).getPkg()).thenReturn(mSystemApp2Pkg);
        when(((PackageStateInternal) mNonSystemApp1).getPkg()).thenReturn(mNonSystemApp1Pkg);
        when(((PackageStateInternal) mNonSystemApp2).getPkg()).thenReturn(mNonSystemApp2Pkg);
        when(((PackageStateInternal) mSystemApp1).getTransientState()).thenReturn(mSystemApp1State);
        when(((PackageStateInternal) mSystemApp2).getTransientState()).thenReturn(mSystemApp2State);
        when(((PackageStateInternal) mNonSystemApp1).getTransientState())
                .thenReturn(mNonSystemApp1State);
        when(((PackageStateInternal) mNonSystemApp2).getTransientState())
                .thenReturn(mNonSystemApp2State);

        when(((AndroidPackage) mSystemApp1Pkg).getPackageName()).thenReturn(SYSTEM_APP_1_PKG_NAME);
        when(((AndroidPackage) mSystemApp2Pkg).getPackageName()).thenReturn(SYSTEM_APP_2_PKG_NAME);
        when(((AndroidPackage) mNonSystemApp1Pkg).getPackageName())
                .thenReturn(NON_SYSTEM_APP_1_PKG_NAME);
        when(((AndroidPackage) mNonSystemApp2Pkg).getPackageName())
                .thenReturn(NON_SYSTEM_APP_2_PKG_NAME);
        when(((AndroidPackageHidden) mSystemApp1Pkg).toAppInfoWithoutState())
                .thenReturn(new ApplicationInfo());
        when(((AndroidPackageHidden) mSystemApp2Pkg).toAppInfoWithoutState())
                .thenReturn(new ApplicationInfo());
        when(((AndroidPackageHidden) mNonSystemApp1Pkg).toAppInfoWithoutState())
                .thenReturn(new ApplicationInfo());
        when(((AndroidPackageHidden) mNonSystemApp2Pkg).toAppInfoWithoutState())
                .thenReturn(new ApplicationInfo());
        when(mSystemApp1Pkg.getBaseAppDataCredentialProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mSystemApp1Pkg.getBaseAppDataDeviceProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mSystemApp2Pkg.getBaseAppDataCredentialProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mSystemApp2Pkg.getBaseAppDataDeviceProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mNonSystemApp1Pkg.getBaseAppDataCredentialProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mNonSystemApp1Pkg.getBaseAppDataDeviceProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mNonSystemApp2Pkg.getBaseAppDataCredentialProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mNonSystemApp2Pkg.getBaseAppDataDeviceProtectedDirForSystemUser())
                .thenReturn(DIRECTORY_FOR_SYSTEM_USER);
        when(mSystemApp1Pkg.getPermissions()).thenReturn(new ArrayList<>());
        when(mSystemApp1Pkg.getRequestedPermissions()).thenReturn(new HashSet<>());
        when(mSystemApp2Pkg.getPermissions()).thenReturn(new ArrayList<>());
        when(mSystemApp2Pkg.getRequestedPermissions()).thenReturn(new HashSet<>());
        when(mNonSystemApp1Pkg.getPermissions()).thenReturn(new ArrayList<>());
        when(mNonSystemApp1Pkg.getRequestedPermissions()).thenReturn(new HashSet<>());
        when(mNonSystemApp2Pkg.getPermissions()).thenReturn(new ArrayList<>());
        when(mNonSystemApp2Pkg.getRequestedPermissions()).thenReturn(new HashSet<>());

        SparseArray<PackageUserStateInternal> userStatesSystemApp1 = new SparseArray<>();
        userStatesSystemApp1.put(1, mSystemApp1ForUser1);
        userStatesSystemApp1.put(10, mSystemApp1ForUser10);
        doReturn(userStatesSystemApp1).when(mSystemApp1).getUserStates();
        SparseArray<PackageUserStateInternal> userStatesSystemApp2 = new SparseArray<>();
        userStatesSystemApp2.put(1, mSystemApp2ForUser1);
        userStatesSystemApp2.put(10, mSystemApp2ForUser10);
        doReturn(userStatesSystemApp2).when(mSystemApp2).getUserStates();
        SparseArray<PackageUserStateInternal> userStatesNonSystemApp1 = new SparseArray<>();
        userStatesNonSystemApp1.put(1, mNonSystemApp1ForUser1);
        userStatesNonSystemApp1.put(10, mNonSystemApp1ForUser10);
        doReturn(userStatesNonSystemApp1).when(mNonSystemApp1).getUserStates();
        SparseArray<PackageUserStateInternal> userStatesNonSystemApp2 = new SparseArray<>();
        userStatesNonSystemApp2.put(1, mNonSystemApp2ForUser1);
        userStatesNonSystemApp2.put(10, mNonSystemApp2ForUser10);
        doReturn(userStatesNonSystemApp2).when(mNonSystemApp2).getUserStates();

        when(mSystemApp1ForUser1.isInstalled()).thenReturn(true);
        when(mSystemApp1ForUser10.isInstalled()).thenReturn(false);
        when(mSystemApp2ForUser1.isInstalled()).thenReturn(true);
        when(mSystemApp2ForUser10.isInstalled()).thenReturn(true);
        when(mNonSystemApp1ForUser1.isInstalled()).thenReturn(true);
        when(mNonSystemApp1ForUser10.isInstalled()).thenReturn(false);
        when(mNonSystemApp2ForUser1.isInstalled()).thenReturn(true);
        when(mNonSystemApp2ForUser10.isInstalled()).thenReturn(true);
    }

    @Test
    @EnableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledPackages_callerTargetSdkAbove37_systemAppNotReturnedIfNotInstalled() {
        doReturn(Build.VERSION_CODES.CUR_DEVELOPMENT).when(mCe).getUidTargetSdkVersion(anyInt());
        // All the apps will be returned since all are installed in User0.
        PackageInfoList pkgInfoListUser1 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES, 1);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // Only systemApp2 and nonSystemApp2 should be returned for User10.
        PackageInfoList pkgInfoListUser10 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES,
                10);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    @Test
    @EnableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledPackages_callerTargetSdkBelow38_systemAppReturnedIfInstalledForAnyUser() {
        doReturn(Build.VERSION_CODES.CINNAMON_BUN).when(mCe).getUidTargetSdkVersion(anyInt());
        // All the apps will be returned since all are installed in User0.
        PackageInfoList pkgInfoListUser1 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES, 1);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // systemApp1 (system app not installed for User10 but installed for User0), systemApp2 and
        // nonSystemApp2 should be returned for User10.
        PackageInfoList pkgInfoListUser10 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES,
                10);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    @Test
    @DisableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledPackages_systemAppReturnedIfInstalledForAnyUser_flagDisabled() {
        // All the apps will be returned since all are installed in User0.
        PackageInfoList pkgInfoListUser1 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES, 1);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                pkgInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // systemApp1 (system app not installed for User10 but installed for User0), systemApp2 and
        // nonSystemApp2 should be returned for User10.
        PackageInfoList pkgInfoListUser10 = mCe.getInstalledPackages(MATCH_UNINSTALLED_PACKAGES,
                10);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                pkgInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    @Test
    @EnableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledApplications_callerTargetSdkAbove37_systemAppNotReturnedIfNotInstalled() {
        doReturn(Build.VERSION_CODES.CUR_DEVELOPMENT).when(mCe).getUidTargetSdkVersion(anyInt());
        // All the apps will be returned since all are installed in User0.
        List<ApplicationInfo> appInfoListUser1 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 1, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // Only systemApp2 and nonSystemApp2 should be returned for User10.
        List<ApplicationInfo> appInfoListUser10 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 10, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    @Test
    @EnableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledApplications_callerTargetSdkBelow38_systemAppReturnedIfInstalledForAnyUser() {
        doReturn(Build.VERSION_CODES.CINNAMON_BUN).when(mCe).getUidTargetSdkVersion(anyInt());
        // All the apps will be returned since all are installed in User0.
        List<ApplicationInfo> appInfoListUser1 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 1, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // systemApp1 (system app not installed for User10 but installed for User0), systemApp2 and
        // nonSystemApp2 should be returned for User10.
        List<ApplicationInfo> appInfoListUser10 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 10, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    @Test
    @DisableFlags(android.content.pm.Flags.FLAG_RETURN_ONLY_SYSTEM_APPS_INSTALLED_IN_USER)
    public void testGetInstalledApplications_systemAppReturnedIfInstalledForAnyUser_flagDisabled() {
        // All the apps will be returned since all are installed in User0.
        List<ApplicationInfo> appInfoListUser1 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 1, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp2 found on System User").that(appFoundInResult(
                appInfoListUser1, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();

        // systemApp1 (system app not installed for User10 but installed for User0), systemApp2 and
        // nonSystemApp2 should be returned for User10.
        List<ApplicationInfo> appInfoListUser10 = mCe.getInstalledApplications(
                MATCH_UNINSTALLED_PACKAGES, 10, Binder.getCallingUid(), false);
        expect.withMessage("systemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_1_PKG_NAME)).isTrue();
        expect.withMessage("systemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, SYSTEM_APP_2_PKG_NAME)).isTrue();
        expect.withMessage("nonSystemApp1 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_1_PKG_NAME)).isFalse();
        expect.withMessage("nonSystemApp2 found on User10").that(appFoundInResult(
                appInfoListUser10, NON_SYSTEM_APP_2_PKG_NAME)).isTrue();
    }

    private WatchedArrayMap<String, PackageSetting> getAllPackages() {
        WatchedArrayMap<String, PackageSetting> allPkgs = new WatchedArrayMap();
        allPkgs.put(SYSTEM_APP_1_PKG_NAME, mSystemApp1);
        allPkgs.put(SYSTEM_APP_2_PKG_NAME, mSystemApp2);
        allPkgs.put(NON_SYSTEM_APP_1_PKG_NAME, mNonSystemApp1);
        allPkgs.put(NON_SYSTEM_APP_2_PKG_NAME, mNonSystemApp2);
        return allPkgs;
    }

    private boolean appFoundInResult(List<ApplicationInfo> appInfoList, String packageName) {
        for (ApplicationInfo appInfo : appInfoList) {
            if (appInfo.packageName.equals(packageName)) {
                return true;
            }
        }
        return false;
    }

    private boolean appFoundInResult(PackageInfoList pkgInfoList, String packageName) {
        for (PackageInfo pkgInfo : pkgInfoList.getList()) {
            if (pkgInfo.packageName.equals(packageName)) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testEnforceCrossUserPermission_withSingletonPermission_flagDisabled_throws() {
        doReturn(false).when(() -> PackageManagerServiceUtils.isSystemOrRoot(TEST_UID));
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON),
                eq(TEST_PID), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_GRANTED);

        assertThrows(SecurityException.class, () -> mCe.enforceCrossUserPermission(
                TEST_PID, TEST_UID, TEST_USER_ID, true /* requireFullOrSingletonPermission */,
                false /* checkShell */, true /* requirePermissionWhenSameUser */, "test"));
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testEnforceCrossUserPermission_withSingletonPermission_flagEnabled_succeeds() {
        doReturn(false).when(() -> PackageManagerServiceUtils.isSystemOrRoot(TEST_UID));
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON),
                eq(TEST_PID), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_GRANTED);

        mCe.enforceCrossUserPermission(
                TEST_PID, TEST_UID, TEST_USER_ID, true /* requireFullOrSingletonPermission */,
                false /* checkShell */, true /* requirePermissionWhenSameUser */, "test");
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testEnforceCrossUserPermission_withoutPermission_throws() {
        doReturn(false).when(() -> PackageManagerServiceUtils.isSystemOrRoot(TEST_UID));
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON),
                eq(TEST_PID), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class, () -> mCe.enforceCrossUserPermission(
                TEST_PID, TEST_UID, TEST_USER_ID, true /* requireFullOrSingletonPermission */,
                false /* checkShell */, true /* requirePermissionWhenSameUser */, "test"));
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testEnforceCrossUserPermission_withSingletonPermission_invalidPid_throws() {
        doReturn(false).when(() -> PackageManagerServiceUtils.isSystemOrRoot(TEST_UID));
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON),
                eq(Process.INVALID_PID), eq(TEST_UID)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class, () -> mCe.enforceCrossUserPermission(
                Process.INVALID_PID, TEST_UID, TEST_USER_ID,
                true /* requireFullOrSingletonPermission */, false /* checkShell */,
                true /* requirePermissionWhenSameUser */, "test"));
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void
            testEnforceCrossUserOrProfilePermission_withSingletonPermission_flagEnabled_succeeds() {
        doReturn(false).when(() -> PackageManagerServiceUtils.isSystemOrRoot(TEST_UID));
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_FULL),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS),
                anyInt(), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.checkPermission(eq(Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON),
                eq(TEST_PID), eq(TEST_UID))).thenReturn(PackageManager.PERMISSION_GRANTED);

        mCe.enforceCrossUserOrProfilePermission(
                TEST_PID, TEST_UID, TEST_USER_ID, true /* requireFullOrSingletonPermission */,
                false /* checkShell */, "test");
    }

    @Test
    public void testFilterAppAccess_sdkSandboxUid_callingUidIsSandbox_returnsFalse() {
        final int clientAppUid = 10123;
        final int sdkSandboxUid = Process.toSdkSandboxUid(clientAppUid);

        expect.withMessage("Sandbox querying itself should not be filtered")
                .that(mCe.filterAppAccess(sdkSandboxUid, sdkSandboxUid))
                .isFalse();
    }

    @Test
    public void testFilterAppAccess_sdkSandboxUid_callingUidIsClientApp_returnsFalse() {
        final int clientAppUid = 10123;
        final int sdkSandboxUid = Process.toSdkSandboxUid(clientAppUid);

        expect.withMessage("Client app querying its sdk sandbox process should not be filtered")
                .that(mCe.filterAppAccess(sdkSandboxUid, clientAppUid))
                .isFalse();
    }

    @Test
    public void testFilterAppAccess_sdkSandboxUid_callingUidIsOtherApp_returnsTrue() {
        final int clientAppUid = 10123;
        final int otherAppUid = 10124;
        final int sdkSandboxUid = Process.toSdkSandboxUid(clientAppUid);

        expect.withMessage("Other app querying sdk sandbox process must be filtered")
                .that(mCe.filterAppAccess(sdkSandboxUid, otherAppUid))
                .isTrue();
    }

    @Test
    public void testFilterAppAccess_sdkSandboxUid_callingUidIsOtherSandbox_returnsTrue() {
        final int clientAppUid1 = 10123;
        final int clientAppUid2 = 10124;
        final int sdkSandboxUid1 = Process.toSdkSandboxUid(clientAppUid1);
        final int sdkSandboxUid2 = Process.toSdkSandboxUid(clientAppUid2);

        expect.withMessage("Different sdk sandbox querying this sandbox process must be filtered")
                .that(mCe.filterAppAccess(sdkSandboxUid1, sdkSandboxUid2))
                .isTrue();
    }
}
