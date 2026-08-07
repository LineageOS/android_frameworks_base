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
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.companion.virtual.computercontrol.allowlist.ComputerControlAllowlistController;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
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
                mDevicePolicyManager, mUserManager, mPermissionManager);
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
