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

package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.companion.virtual.computercontrol.allowlist.ComputerControlAllowlistController;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlPackageManagerTest {

    private static final int CALLING_USER_ID = 10;

    @Mock private Context mContext;
    @Mock private ComputerControlAllowlistController mAllowlistController;
    @Mock private DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    @Mock private DevicePolicyManager mDevicePolicyManager;
    @Mock private UserManager mUserManager;
    @Mock private UserManagerInternal mUserManagerInternal;
    @Mock private PackageManager mPackageManager;
    @Mock private PermissionManagerServiceInterface mPermissionManager;

    private ComputerControlPackageManager mComputerControlPackageManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.createContextAsUser(any(UserHandle.class), anyInt())).thenReturn(mContext);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);

        mComputerControlPackageManager = new ComputerControlPackageManager(
                mContext, mAllowlistController, mDevicePolicyManagerInternal,
                mDevicePolicyManager, mUserManager, mUserManagerInternal,
                mPermissionManager);
    }

    @Test
    public void getInteractorPackageNames_userNotAllowed_returnsNull() {
        when(mUserManager.isManagedProfile(CALLING_USER_ID)).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getInteractorPackageNames_returnsOnlyApprovedPackages() {
        String pkg1 = "com.pkg1";
        String pkg2 = "com.pkg2";
        String pkg3 = "com.pkg3";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1), createPackageInfo(pkg2),
                        createPackageInfo(pkg3)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg3), any()))
                .thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertEquals(List.of(pkg1, pkg3), result);
    }

    @Test
    public void getInteractorPackageNames_includesTestAgents() throws Exception {
        String pkg1 = "com.pkg1";
        String testAgentPkg = "com.test.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1), createPackageInfo(testAgentPkg)));

        InstrumentationInfo testInstrumentation = new InstrumentationInfo();
        testInstrumentation.packageName = testAgentPkg;
        when(mPackageManager.queryInstrumentation(any(), anyInt())).thenReturn(
                List.of(testInstrumentation));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(testAgentPkg), any()))
                .thenReturn(false);
        when(mPermissionManager.checkUidPermission(anyInt(), any(), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo testAgentAppInfo = createAppInfo(testAgentPkg);
        testAgentAppInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(testAgentPkg), any())).thenReturn(
                testAgentAppInfo);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertEquals(List.of(pkg1, testAgentPkg), result);
    }

    @Test
    public void getInteractorPackageNames_includesSuperAgents() {
        String pkg1 = "com.pkg1";
        String superAgentPkg = "com.super.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        when(mAllowlistController.getSuperAgentPackageNames())
                .thenReturn(List.of(superAgentPkg));
        when(mAllowlistController.isSuperAgent(eq(superAgentPkg), any()))
                .thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertEquals(List.of(pkg1, superAgentPkg), result);
    }

    @Test
    public void getInteractorPackageNames_excludesNonInstalledOrInvalidSuperAgents() {
        String pkg1 = "com.pkg1";
        String superAgentPkg = "com.super.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        when(mAllowlistController.getSuperAgentPackageNames())
                .thenReturn(List.of(superAgentPkg));
        when(mAllowlistController.isSuperAgent(eq(superAgentPkg), any()))
                .thenReturn(false);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertEquals(List.of(pkg1), result);
    }

    @Test
    public void getTargetPackageNamesForInteractor_nonApprovedAgent_returnsNull() {
        String ownerPackageName = "com.interactor.pkg";
        String pkg1 = "com.pkg1";
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(ownerPackageName),
                any())).thenReturn(false);

        List<String> result = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName, CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getTargetPackageNamesForInteractor_userNotAllowed_returnsNull() {
        String ownerPackageName = "com.interactor.pkg";
        when(mUserManager.isManagedProfile(CALLING_USER_ID)).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName, CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getTargetPackageNamesForInteractor_returnsOnlyTargetablePackages() {
        String ownerPackageName = "com.interactor.pkg";
        String pkg1 = "com.pkg1";
        String pkg2 = "com.pkg2";
        String pkg3 = "com.pkg3";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(ownerPackageName)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(pkg1), createAppInfo(pkg2), createAppInfo(pkg3)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(ownerPackageName),
                any())).thenReturn(true);
        when(mAllowlistController.isPackageTargetableForAutomation(eq(pkg1), any(),
                anyBoolean())).thenReturn(true);
        when(mAllowlistController.isPackageTargetableForAutomation(eq(pkg3), any(),
                anyBoolean())).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName, CALLING_USER_ID);

        assertEquals(List.of(pkg1, pkg3), result);
    }

    @Test
    public void getTargetPackageNamesForInteractor_superAgent_returnsAllInstalledPackages() {
        String ownerPackageName = "com.interactor.pkg";
        String pkg1 = "com.pkg1";
        String pkg2 = "com.pkg2";
        String pkg3 = "com.pkg3";
        String pkg4 = "com.pkg4";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(ownerPackageName)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(pkg1), createAppInfo(pkg2), createAppInfo(pkg3),
                        createAppInfo(pkg4)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(ownerPackageName),
                any())).thenReturn(true);
        when(mAllowlistController.isSuperAgent(eq(ownerPackageName), any())).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName, CALLING_USER_ID);

        assertEquals(List.of(pkg1, pkg2, pkg3, pkg4), result);
    }

    @Test
    public void getTargetPackageNamesForInteractor_testAgent_returnsTestTargetPackages()
            throws Exception {
        String testAgentPkg = "com.test.agent";
        String testTargetPkg = "com.test.target";
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(testTargetPkg)));

        InstrumentationInfo testInstrumentation = new InstrumentationInfo();
        testInstrumentation.packageName = testAgentPkg;
        when(mPackageManager.queryInstrumentation(any(), anyInt())).thenReturn(
                List.of(testInstrumentation));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(testAgentPkg), any()))
                .thenReturn(false);
        when(mPermissionManager.checkUidPermission(anyInt(), any(), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo testAgentAppInfo = createAppInfo(testAgentPkg);
        testAgentAppInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(testAgentPkg), any())).thenReturn(
                testAgentAppInfo);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(testTargetPkg), any(),
                eq(true))).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                testAgentPkg, CALLING_USER_ID);

        assertEquals(List.of(testTargetPkg), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_userNotAllowed_returnsNull() {
        String targetPackage = "com.target.pkg";
        when(mUserManager.isManagedProfile(CALLING_USER_ID)).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_returnsOnlyTargetableAgents() {
        String targetPackage = "com.target.pkg";
        String agent1 = "com.agent1";
        String agent2 = "com.agent2";
        String agent3 = "com.agent3";
        String agent4 = "com.agent4";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent1), createPackageInfo(agent2),
                        createPackageInfo(agent3), createPackageInfo(agent4)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent2), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent3), any()))
                .thenReturn(true);
        when(mAllowlistController.isSuperAgent(eq(agent3), any())).thenReturn(true);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                anyBoolean())).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertEquals(List.of(agent1, agent2, agent3), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_testTarget_returnsTestAgentInteractors()
            throws Exception {
        String testTargetPkg = "com.test.target";
        String testAgentPkg = "com.test.agent";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(testAgentPkg)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(testTargetPkg)));

        InstrumentationInfo testInstrumentation = new InstrumentationInfo();
        testInstrumentation.packageName = testAgentPkg;
        when(mPackageManager.queryInstrumentation(any(), anyInt())).thenReturn(
                List.of(testInstrumentation));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(testAgentPkg), any()))
                .thenReturn(false);
        when(mPermissionManager.checkUidPermission(anyInt(), any(), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo testAgentAppInfo = createAppInfo(testAgentPkg);
        testAgentAppInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(testAgentPkg), any())).thenReturn(
                testAgentAppInfo);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(testTargetPkg), any(),
                eq(true))).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                testTargetPkg, CALLING_USER_ID);

        assertEquals(List.of(testAgentPkg), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_invalidTarget_hasSuperAgent_returnsSuperAgent() {
        String targetPackage = "com.target.pkg";
        String agent1 = "com.agent1";
        String agent2 = "com.agent2";
        String agent3 = "com.agent3";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent1), createPackageInfo(agent2),
                        createPackageInfo(agent3)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent2), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent3), any()))
                .thenReturn(true);
        when(mAllowlistController.isSuperAgent(eq(agent3), any())).thenReturn(true);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                anyBoolean())).thenReturn(false);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertEquals(List.of(agent3), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_invalidTarget_noSuperAgent_returnsNull() {
        String targetPackage = "com.target.pkg";
        String agent1 = "com.agent1";
        String agent2 = "com.agent2";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent1), createPackageInfo(agent2)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent2), any()))
                .thenReturn(true);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                anyBoolean())).thenReturn(false);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getInteractorPackageNames_cachesResult() {
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        List<String> result1 = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);
        List<String> result2 = mComputerControlPackageManager.getInteractorPackageNames(
                CALLING_USER_ID);

        assertEquals(List.of(pkg1), result1);
        assertEquals(List.of(pkg1), result2);
        verify(mPackageManager, times(1)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void getTargetPackageNamesForInteractor_cachesTargetableResultForStandardAgents() {
        String ownerPackageName1 = "com.interactor.pkg1";
        String ownerPackageName2 = "com.interactor.pkg2";
        String targetPkg = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(ownerPackageName1),
                        createPackageInfo(ownerPackageName2)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPkg)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(any(), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPkg), any(),
                anyBoolean())).thenReturn(true);

        List<String> result1 = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName1, CALLING_USER_ID);
        List<String> result2 = mComputerControlPackageManager.getTargetPackageNamesForInteractor(
                ownerPackageName2, CALLING_USER_ID);

        assertEquals(List.of(targetPkg), result1);
        assertEquals(List.of(targetPkg), result2);
        verify(mPackageManager, times(1)).getInstalledApplications(any());
    }

    @Test
    public void clearCache_invalidatesCachedResults() {
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        mComputerControlPackageManager.clearCache();
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);

        verify(mPackageManager, times(2)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void allowlistChangeListener_invalidatesCachedResults() {
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        ArgumentCaptor<ComputerControlAllowlistController.OnAllowlistChangedListener> captor =
                ArgumentCaptor.forClass(
                        ComputerControlAllowlistController.OnAllowlistChangedListener.class);
        verify(mAllowlistController).addOnAllowlistChangedListener(captor.capture());
        ComputerControlAllowlistController.OnAllowlistChangedListener listener =
                captor.getValue();

        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        listener.onAllowlistChanged();
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);

        verify(mPackageManager, times(2)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void packageChangeReceiver_invalidatesCachedResultsForUser() {
        final int secondaryUserId = 11;
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);
        verify(mContext).registerReceiverForAllUsers(
                receiverCaptor.capture(), filterCaptor.capture(), eq(null), eq(null));
        BroadcastReceiver receiver = receiverCaptor.getValue();

        // Populate cache for both users
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        mComputerControlPackageManager.getInteractorPackageNames(secondaryUserId);
        verify(mPackageManager, times(2)).getPackagesHoldingPermissions(any(), any());

        // Send package change for CALLING_USER_ID
        Intent intent = new Intent(Intent.ACTION_PACKAGE_ADDED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, CALLING_USER_ID);
        receiver.onReceive(mContext, intent);

        // Querying CALLING_USER_ID should hit package manager again
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        verify(mPackageManager, times(3)).getPackagesHoldingPermissions(any(), any());

        // Querying secondaryUserId should still use cache (no additional call)
        mComputerControlPackageManager.getInteractorPackageNames(secondaryUserId);
        verify(mPackageManager, times(3)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void packageChangeReceiver_allUsers_invalidatesCachedResultsForAllUsers() {
        final int secondaryUserId = 11;
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(
                receiverCaptor.capture(), any(), eq(null), eq(null));
        BroadcastReceiver receiver = receiverCaptor.getValue();

        // Populate cache for both users
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        mComputerControlPackageManager.getInteractorPackageNames(secondaryUserId);
        verify(mPackageManager, times(2)).getPackagesHoldingPermissions(any(), any());

        // Send broadcast targeting USER_ALL
        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_ALL);
        receiver.onReceive(mContext, intent);

        // Querying both users should hit package manager again
        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);
        mComputerControlPackageManager.getInteractorPackageNames(secondaryUserId);
        verify(mPackageManager, times(4)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void userLifecycleListener_onUserRemoved_clearsCacheForUser() {
        String pkg1 = "com.pkg1";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(pkg1)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(pkg1), any()))
                .thenReturn(true);

        ArgumentCaptor<UserManagerInternal.UserLifecycleListener> captor =
                ArgumentCaptor.forClass(UserManagerInternal.UserLifecycleListener.class);
        verify(mUserManagerInternal).addUserLifecycleListener(captor.capture());
        UserManagerInternal.UserLifecycleListener listener = captor.getValue();

        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);

        UserInfo userInfo = new UserInfo(CALLING_USER_ID, "user", 0);
        listener.onUserRemoved(userInfo);

        mComputerControlPackageManager.getInteractorPackageNames(CALLING_USER_ID);

        verify(mPackageManager, times(2)).getPackagesHoldingPermissions(any(), any());
    }

    @Test
    public void getInteractorPackageNamesForTarget_noRepeatedTargetableChecks() {
        String targetPackage = "com.target.pkg";
        String agent1 = "com.agent1";
        String agent2 = "com.agent2";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent1), createPackageInfo(agent2)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent2), any()))
                .thenReturn(true);

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                eq(false))).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertEquals(List.of(agent1, agent2), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_noInteractors_targetable_returnsEmptyList() {
        String targetPackage = "com.target.pkg";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of());
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                eq(false))).thenReturn(true);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertEquals(List.of(), result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_noInteractors_notTargetable_returnsNull() {
        String targetPackage = "com.target.pkg";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of());
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                eq(false))).thenReturn(false);

        List<String> result = mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        assertNull(result);
    }

    @Test
    public void getInteractorPackageNamesForTarget_usesCachedTargets() {
        String targetPackage = "com.target.pkg";
        String agent1 = "com.agent1";

        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent1)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(targetPackage)));

        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent1), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageTargetableForAutomation(eq(targetPackage), any(),
                eq(false))).thenReturn(true);

        mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);
        mComputerControlPackageManager.getInteractorPackageNamesForTarget(
                targetPackage, CALLING_USER_ID);

        verify(mPackageManager, times(1)).getInstalledApplications(any());
    }

    @Test
    public void dump_outputsInteractorsAndTargets() {
        String agent = "com.agent.pkg";
        String target = "com.target.pkg";

        UserInfo userInfo = new UserInfo(CALLING_USER_ID, "user", 0);
        when(mUserManager.getAliveUsers()).thenReturn(List.of(userInfo));
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(true);
        when(mAllowlistController.isPackageTargetableForAutomation(eq(target), any(),
                eq(false))).thenReturn(true);

        java.io.StringWriter writer = new java.io.StringWriter();
        android.util.IndentingPrintWriter ipw = new android.util.IndentingPrintWriter(
                new java.io.PrintWriter(writer), "  ");
        mComputerControlPackageManager.dump(ipw);

        String output = writer.toString();
        org.junit.Assert.assertTrue(output.contains("ComputerControlPackageManager:"));
        org.junit.Assert.assertTrue(output.contains("User " + CALLING_USER_ID));
        org.junit.Assert.assertTrue(output.contains(agent));
        org.junit.Assert.assertTrue(output.contains(target));
    }

    @Test
    public void initialize_delegatesToAllowlistController() {
        mComputerControlPackageManager.initialize();
        verify(mAllowlistController).initialize();
    }

    @Test
    public void monitor_delegatesToAllowlistController() {
        mComputerControlPackageManager.monitor();
        verify(mAllowlistController).monitor();
    }

    @Test
    public void isPackageApprovedToRunAutomation_standardAgent_returnsTrue() {
        String agent = "com.agent.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(true);

        assertTrue(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                agent, CALLING_USER_ID));
    }

    @Test
    public void isPackageApprovedToRunAutomation_superAgent_returnsTrue() {
        String superAgent = "com.super.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(superAgent)));
        when(mAllowlistController.isSuperAgent(eq(superAgent), any())).thenReturn(true);

        assertTrue(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                superAgent, CALLING_USER_ID));
    }

    @Test
    public void isPackageApprovedToRunAutomation_notApproved_returnsFalse() {
        String agent = "com.agent.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(false);

        assertFalse(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                agent, CALLING_USER_ID));
    }

    @Test
    public void isSuperAgent_superAgent_returnsTrue() {
        String superAgent = "com.super.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(superAgent)));
        when(mAllowlistController.isSuperAgent(eq(superAgent), any())).thenReturn(true);

        assertTrue(mComputerControlPackageManager.isSuperAgent(superAgent, CALLING_USER_ID));
    }

    @Test
    public void isSuperAgent_standardAgent_returnsFalse() {
        String agent = "com.agent.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(true);
        when(mAllowlistController.isSuperAgent(eq(agent), any())).thenReturn(false);

        assertFalse(mComputerControlPackageManager.isSuperAgent(agent, CALLING_USER_ID));
    }

    @Test
    public void isTestAgent_testAgent_returnsTrue() throws Exception {
        String testAgent = "com.test.agent";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(testAgent)));
        InstrumentationInfo testInstrumentation = new InstrumentationInfo();
        testInstrumentation.packageName = testAgent;
        when(mPackageManager.queryInstrumentation(any(), anyInt())).thenReturn(
                List.of(testInstrumentation));
        when(mPackageManager.getPackageUidAsUser(eq(testAgent), eq(CALLING_USER_ID)))
                .thenReturn(10001);
        when(mPermissionManager.checkUidPermission(eq(10001), any(), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo appInfo = createAppInfo(testAgent);
        appInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(testAgent), any())).thenReturn(appInfo);

        assertTrue(mComputerControlPackageManager.isTestAgent(testAgent, CALLING_USER_ID));
    }

    @Test
    public void isPackageTargetableForAutomation_standardTarget_returnsTrue() {
        String target = "com.target.pkg";
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));
        when(mAllowlistController.isPackageTargetableForAutomation(eq(target), any(), eq(false)))
                .thenReturn(true);

        assertTrue(mComputerControlPackageManager.isPackageTargetableForAutomation(
                target, CALLING_USER_ID));
    }

    @Test
    public void isPackageTargetableForAutomation_nonTargetable_returnsFalse() {
        String target = "com.target.pkg";
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));
        when(mAllowlistController.isPackageTargetableForAutomation(eq(target), any(), eq(false)))
                .thenReturn(false);

        assertFalse(mComputerControlPackageManager.isPackageTargetableForAutomation(
                target, CALLING_USER_ID));
    }

    @Test
    public void isPackageTargetableForInteractor_superAgent_returnsTrue() {
        String superAgent = "com.super.agent";
        String target = "com.target.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(superAgent)));
        when(mAllowlistController.isSuperAgent(eq(superAgent), any())).thenReturn(true);
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));

        assertTrue(mComputerControlPackageManager.isPackageTargetableForInteractor(
                target, superAgent, CALLING_USER_ID));
    }

    @Test
    public void isPackageTargetableForInteractor_standardAgent_targetableTarget_returnsTrue() {
        String agent = "com.agent.pkg";
        String target = "com.target.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(true);
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));
        when(mAllowlistController.isPackageTargetableForAutomation(eq(target), any(), eq(false)))
                .thenReturn(true);

        assertTrue(mComputerControlPackageManager.isPackageTargetableForInteractor(
                target, agent, CALLING_USER_ID));
    }

    @Test
    public void isPackageTargetableForInteractor_standardAgent_nonTargetableTarget_returnsFalse() {
        String agent = "com.agent.pkg";
        String target = "com.target.pkg";
        when(mPackageManager.getPackagesHoldingPermissions(any(), any())).thenReturn(
                List.of(createPackageInfo(agent)));
        when(mAllowlistController.isPackageApprovedToRunAutomation(eq(agent), any()))
                .thenReturn(true);
        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(target)));
        when(mAllowlistController.isPackageTargetableForAutomation(eq(target), any(), eq(false)))
                .thenReturn(false);

        assertFalse(mComputerControlPackageManager.isPackageTargetableForInteractor(
                target, agent, CALLING_USER_ID));
    }


    @Test
    public void isPackageTargetableForInteractor_testAgent_testOnlyApp_returnsTrue()
            throws Exception {
        String testAgent = "com.test.agent";
        String testPkg = "com.test.app";
        InstrumentationInfo testInstrumentation = new InstrumentationInfo();
        testInstrumentation.packageName = testAgent;
        when(mPackageManager.queryInstrumentation(any(), anyInt())).thenReturn(
                List.of(testInstrumentation));
        when(mPackageManager.getPackageUidAsUser(eq(testAgent), eq(CALLING_USER_ID)))
                .thenReturn(10001);
        when(mPermissionManager.checkUidPermission(eq(10001), any(), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo agentAppInfo = createAppInfo(testAgent);
        agentAppInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(testAgent), any())).thenReturn(agentAppInfo);

        when(mPackageManager.getInstalledApplications(any())).thenReturn(
                List.of(createAppInfo(testPkg)));
        when(mAllowlistController.isPackageTargetableForAutomation(eq(testPkg), any(), eq(true)))
                .thenReturn(true);

        assertTrue(mComputerControlPackageManager.isPackageTargetableForInteractor(
                testPkg, testAgent, CALLING_USER_ID));
    }

    private PackageInfo createPackageInfo(String packageName) {
        PackageInfo pkg = new PackageInfo();
        pkg.packageName = packageName;
        return pkg;
    }

    private ApplicationInfo createAppInfo(String packageName) {
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = packageName;
        return app;
    }
}
