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

package com.android.server.companion.virtual.computercontrol.allowlist;

import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;

import static com.android.server.companion.virtual.computercontrol.allowlist.DeviceConfigAllowlistBackend.COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY;
import static com.android.server.companion.virtual.computercontrol.allowlist.DeviceConfigAllowlistBackend.COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY;
import static com.android.server.companion.virtual.computercontrol.allowlist.DeviceConfigAllowlistBackend.COMPUTER_CONTROL_NAMESPACE;
import static com.android.server.companion.virtual.computercontrol.allowlist.DeviceConfigAllowlistBackend.COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.virtualdevice.flags.Flags;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningInfo;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.util.ArrayMap;
import android.util.PackageUtils;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.annotations.GuardedBy;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import com.google.common.util.concurrent.MoreExecutors;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

@Presubmit
@RunWith(JUnitParamsRunner.class)
public class ComputerControlAllowlistControllerTest {

    private static final long TIMEOUT_MILLIS = 1000L;
    private static final Random RANDOM = new Random();
    private static final String AGENT_PACKAGE = "com.normal.agent";
    private static final String SUPER_AGENT_PACKAGE = "com.super.agent";
    private static final String PERMISSION_CONTROLLER_PACKAGE = "permission.controller.package";
    private static final UserHandle USER_HANDLE = new UserHandle(0);

    @Mock
    private PackageManager mPackageManager;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private PermissionManagerServiceInterface mPermissionManager;
    @Mock
    private Resources mResources;
    @Mock
    private RoleManager mRoleManager;
    @Mock
    private AllowlistManager mAllowlistManager;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private AutoCloseable mMockitoSession;
    private ComputerControlAllowlistController mAllowlistController;
    private File mSessionOwnerAllowlistFile;
    private File mAutomatableAppAllowlistFile;
    private File mAutomatableAppDenylistFile;
    private Context mSpyContext;
    private final DeviceConfigWriter mDeviceConfigWriter = new DeviceConfigWriter();
    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mSpyContext = spy(new ContextWrapper(mContext));
        doReturn(mResources).when(mSpyContext).getResources();
        doNothing().when(mSpyContext).enforceCallingOrSelfPermission(anyString(), anyString());
        doReturn(mRoleManager).when(mSpyContext).getSystemService(RoleManager.class);
        doReturn(mAllowlistManager).when(mSpyContext).getSystemService(AllowlistManager.class);
        doReturn(mSpyContext).when(mSpyContext).createContextAsUser(any(), anyInt());
        doReturn(mPackageManager).when(mSpyContext).getPackageManager();

        // Error response from AllowlistManager by default.
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            consumer.accept(createAllowlistErrorResponse());
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        final Signature signature = generateSignature((byte) 42);
        final String superAgentCertificateDigest = preparePackage(SUPER_AGENT_PACKAGE, signature);
        when(mResources.getStringArray(anyInt()))
                .thenReturn(new String[]{SUPER_AGENT_PACKAGE + ":" + superAgentCertificateDigest});

        when(mPackageManager.getPermissionControllerPackageName())
                .thenReturn(PERMISSION_CONTROLLER_PACKAGE);
        when(mPackageManager.getLaunchIntentForPackage(anyString())).thenReturn(new Intent());
        // Use a separate folder for each test case, for better isolation.
        final String folderName = String.valueOf(RANDOM.nextInt() & Integer.MAX_VALUE);
        mSessionOwnerAllowlistFile =
                new File(new File(mContext.getFilesDir(), folderName), "session_owners.txt");
        mAutomatableAppAllowlistFile =
                new File(new File(mContext.getFilesDir(), folderName), "automatable_apps.txt");
        mAutomatableAppDenylistFile =
                new File(new File(mContext.getFilesDir(), folderName), "blocked_apps.txt");
        createAllowlistController(/* buildIsDebuggable */ true);

        when(mPermissionManager.checkUidPermission(anyInt(), eq(ACCESS_COMPUTER_CONTROL), any()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(AGENT_PACKAGE));
    }

    @After
    public void tearDown() throws Exception {
        if (mAllowlistController != null) {
            mAllowlistController.close();
        }
        mDeviceConfigWriter.reset();
        mSessionOwnerAllowlistFile.delete();
        mAutomatableAppDenylistFile.delete();
        mAutomatableAppAllowlistFile.delete();
        reset(mAllowlistManager);
        mMockitoSession.close();
    }

    @Test
    public void isPackageAllowedToCreateSession_nullPackageName_returnsFalse() {
        assertFalse(mAllowlistController
                .isPackageAllowedToCreateSession(
                        null, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAutomatable_nullPackageName_returnsFalse() {
        assertFalse(mAllowlistController.isPackageAutomatable(
                "hello", USER_HANDLE.getIdentifier(), null, mPackageManager));
        assertFalse(mAllowlistController.isPackageAutomatable(
                null, USER_HANDLE.getIdentifier(), "hello", mPackageManager));
        assertFalse(mAllowlistController.isPackageAutomatable(
                null, USER_HANDLE.getIdentifier(), null, mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_allowlistedAgentInDeviceConfig_sameUid_returnsTrue()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_allowlistedAgentsInDeviceConfig_sameUid_returnsTrue()
            throws Exception {
        final Signature signature1 = generateSignature((byte) 1);
        final String certificateDigest1 = preparePackage(AGENT_PACKAGE, signature1);
        final String packageName2 = "com.hello.appp2";
        final Signature signature2 = generateSignature((byte) 2);
        final String certificateDigest2 = preparePackage(packageName2, signature2);
        final List<SignedPackage> sessionOwners = List.of(
                new SignedPackage(AGENT_PACKAGE, certificateDigest1),
                new SignedPackage(packageName2, certificateDigest2));
        // Make PackageManager infer that any package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(any(), anyInt()))
                .thenReturn(Process.myUid());
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(AGENT_PACKAGE, packageName2));

        mDeviceConfigWriter.allowlistSessionOwners(sessionOwners);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                packageName2, Process.myUid(), mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_allowlistedInDeviceConfig_differentUid_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 2);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is not associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid() + 1);

        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_notAllowlistedInDeviceConfig_sameUid_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5)
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_isNotAssistant_allowlistedInDeviceConfig_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of("com.another.app"));

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAllowedToCreateSession_superAgent_debuggableBuild_returnsTrue()
            throws Exception {
        doCallRealMethod().when(mSpyContext)
                .enforceCallingOrSelfPermission(anyString(), anyString());

        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(SUPER_AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                SUPER_AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAllowedToCreateSession_superAgent_nonDebuggableBuild_throws()
            throws Exception {
        doCallRealMethod().when(mSpyContext)
                .enforceCallingOrSelfPermission(anyString(), anyString());

        createAllowlistController(/* buildIsDebuggable */ false);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(SUPER_AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        assertThrows(SecurityException.class, () ->
                mAllowlistController.isPackageAllowedToCreateSession(
                        SUPER_AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAllowedToCreateSession_noPermission_testOnly_returnsTrue()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        preparePackage(AGENT_PACKAGE, signature, /* preinstalled= */ false, /* testOnly= */ true);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        when(mPermissionManager.checkUidPermission(
                eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAllowedToCreateSession_noPermission_nonTestOnly_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        when(mPermissionManager.checkUidPermission(
                eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL), any()))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    public void isPackageAutomatable_testSession_nullPackage_returnsFalse() {
        assertFalse(mAllowlistController.isPackageAutomatable(
                null, USER_HANDLE.getIdentifier(), /* isTestSession= */ true, "com.agent",
                mPackageManager, mKeyguardManager));
    }

    @Test
    public void isPackageAutomatable_testSession_nonTestOnlyApp_returnsFalse() throws Exception {
        final String packageName = "com.hello.test";
        preparePackage(packageName, generateSignature((byte) 2));

        assertFalse(
                mAllowlistController.isPackageAutomatable(
                        packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ true,
                        "com.agent", mPackageManager, mKeyguardManager));
    }

    @Test
    public void isPackageAutomatable_testSession_secureKeyguard_returnsFalse() throws Exception {
        final String packageName = "com.hello.test";
        preparePackage(packageName, generateSignature((byte) 2), /* preinstalled= */ false,
                /* testOnly= */ true);
        when(mKeyguardManager.isKeyguardSecure()).thenReturn(true);

        assertFalse(
                mAllowlistController.isPackageAutomatable(
                        packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ true,
                        "com.agent", mPackageManager, mKeyguardManager));
    }

    @Test
    public void isPackageAutomatable_testSession_returnsTrue() throws Exception {
        final String packageName = "com.hello.test";
        preparePackage(packageName, generateSignature((byte) 2), /* preinstalled= */ false,
                /* testOnly= */ true);
        when(mKeyguardManager.isKeyguardSecure()).thenReturn(false);

        assertTrue(
                mAllowlistController.isPackageAutomatable(
                        packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ true,
                        "com.agent", mPackageManager, mKeyguardManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allowlistedAgentInDeviceConfig_returnsFalse()
            throws Exception {
        final String packageName = "com.hello.agent";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistSessionOwner(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(
                mAllowlistController.isPackageAutomatable(
                        packageName, USER_HANDLE.getIdentifier(), "com.some.owner",
                        mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allowlistedAppInDeviceConfig_returnsTrue() throws Exception {
        final String packageName = "com.hello.good";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allowlistedAppsInDeviceConfig_returnsTrue() throws Exception {
        final String packageName1 = "com.hello.appp1";
        final Signature signature1 = generateSignature((byte) 1);
        final String certificateDigest1 = preparePackage(packageName1, signature1);
        final String packageName2 = "com.hello.appp2";
        final Signature signature2 = generateSignature((byte) 2);
        final String certificateDigest2 = preparePackage(packageName2, signature2);
        final List<SignedPackage> apps = List.of(
                new SignedPackage(packageName1, certificateDigest1),
                new SignedPackage(packageName2, certificateDigest2));

        mDeviceConfigWriter.allowlistAutomatableApps(apps);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName1, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName2, USER_HANDLE.getIdentifier(), "com.some.owner2", mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allowlistedAppInDeviceConfig_preinstalled_returnsTrue()
            throws Exception {
        final String packageName = "com.hello.appp1";
        final Signature signature = generateSignature((byte) 1);
        final String unused = preparePackage(packageName, signature, /* preinstalled= */ true,
                /* testOnly= */ false);
        final List<SignedPackage> apps = List.of(
                new SignedPackage(packageName, "PREINSTALLED"));

        mDeviceConfigWriter.allowlistAutomatableApps(apps);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
    }

    @Test
    @Parameters(method = "getDeviceConfigAllowlistStringsIncludingEverything")
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allAppsAllowlistedInDeviceConfig_returnsTrue(
            String allowlistStringIncludingEverything) throws Exception {
        final String packageName1 = "com.hello.foo";
        final Signature signature1 = generateSignature((byte) 1);
        preparePackage(packageName1, signature1);
        final String packageName2 = "com.hello.bar";
        final Signature signature2 = generateSignature((byte) 5);
        preparePackage(packageName2, signature2);

        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY,
                allowlistStringIncludingEverything);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName1, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName2, USER_HANDLE.getIdentifier(), "com.some.owner2", mPackageManager));
    }

    @Test
    public void isPackageAutomatable_notAllowlistedApp_returnsFalse() throws Exception {
        final String packageName = "com.hello.app1";
        final Signature signature = generateSignature((byte) 1);
        preparePackage(packageName, signature);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    public void isPackageAutomatable_sessionOwnedBySuperAgent_debuggableBuild_returnsTrue()
            throws Exception {
        final String packageName = "com.hello.app1";
        final Signature signature = generateSignature((byte) 1);
        preparePackage(packageName, signature);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), SUPER_AGENT_PACKAGE, mPackageManager));
    }

    @Test
    public void isPackageAutomatable_sessionOwnedBySuperAgent_nonDebuggableBuild_returnsFalse()
            throws Exception {
        createAllowlistController(/* buildIsDebuggable */ false);
        final String packageName = "com.hello.app1";
        final Signature signature = generateSignature((byte) 1);
        preparePackage(packageName, signature);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), SUPER_AGENT_PACKAGE, mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_noLaunchIntent_allowlistedInDeviceConfig_returnsFalse()
            throws Exception {
        when(mPackageManager.getLaunchIntentForPackage(anyString())).thenReturn(null);
        final String packageName = "com.hello.good";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_permissionController_allowlistedInDeviceConfig_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(PERMISSION_CONTROLLER_PACKAGE, signature);

        mDeviceConfigWriter.allowlistAutomatableApp(
                PERMISSION_CONTROLLER_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAutomatable(
                PERMISSION_CONTROLLER_PACKAGE, USER_HANDLE.getIdentifier(), "com.some.owner",
                mPackageManager));
    }

    @Test
    public void isPackageAutomatable_sessionOwnedBySuperAgent_noLaunchIntent_returnsTrue()
            throws Exception {
        when(mPackageManager.getLaunchIntentForPackage(anyString())).thenReturn(null);
        final String packageName = "com.hello.app1";
        final Signature signature = generateSignature((byte) 1);
        preparePackage(packageName, signature);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), SUPER_AGENT_PACKAGE, mPackageManager));
    }

    @Test
    public void isPackageAutomatable_sessionOwnedBySuperAgent_permissionController_returnsTrue()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        preparePackage(PERMISSION_CONTROLLER_PACKAGE, signature);

        assertTrue(mAllowlistController.isPackageAutomatable(
                PERMISSION_CONTROLLER_PACKAGE, USER_HANDLE.getIdentifier(), SUPER_AGENT_PACKAGE,
                mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_multipleAllowlistedAppsAndMultipleDenylistedAppsInDeviceConfig()
            throws Exception {
        final String packageName1 = "com.hello.app1";
        final Signature signature1 = generateSignature((byte) 1);
        final String certificateDigest1 = preparePackage(packageName1, signature1);
        final String packageName2 = "com.hello.app2";
        final Signature signature2 = generateSignature((byte) 2);
        final String certificateDigest2 = preparePackage(packageName2, signature2);
        final String packageName3 = "com.hello.app3";
        final Signature signature3 = generateSignature((byte) 3);
        final String certificateDigest3 = preparePackage(packageName3, signature3);
        final List<SignedPackage> apps = List.of(
                new SignedPackage(packageName1, certificateDigest1),
                new SignedPackage(packageName2, certificateDigest2),
                new SignedPackage(packageName3, certificateDigest3));

        mDeviceConfigWriter.allowlistAutomatableApps(apps);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName1, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName2, USER_HANDLE.getIdentifier(), "com.some.owner2", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName3, USER_HANDLE.getIdentifier(), "com.some.owner3", mPackageManager));

        final List<SignedPackage> blocked = List.of(
                new SignedPackage(packageName1, certificateDigest1),
                new SignedPackage(packageName2, certificateDigest2));
        mDeviceConfigWriter.denylistAutomatableApps(blocked);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName1, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName2, USER_HANDLE.getIdentifier(), "com.some.owner2", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName3, USER_HANDLE.getIdentifier(), "com.some.owner3", mPackageManager));
    }

    @Test
    @Parameters(method = "getDeviceConfigAllowlistStringsIncludingEverything")
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_denylistedAppWithAllAppsAllowlistedInDeviceConfig_returnsFalse(
            String allowlistStringIncludingEverything) throws Exception {
        final String packageName = "com.hello.fun";
        final Signature signature = generateSignature((byte) 7);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist all packages via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY,
                allowlistStringIncludingEverything);
        // Denylist the given package via DeviceConfig.
        mDeviceConfigWriter.denylistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @Parameters(method = "getDeviceConfigMalformedValues")
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigMalformedValue_agentAllowlist_usesLastPersistedValue(
            String malformedValue) throws Exception {
        final Signature signature = generateSignature((byte) 9);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        // Allowlist the package via DeviceConfig.
        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is actually allowlisted and the allowlist is persisted to disk.
        final Path filePath = Paths.get(mSessionOwnerAllowlistFile.getAbsolutePath());
        final String expectedFileContent = AGENT_PACKAGE + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));

        // Write malformed value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY,
                malformedValue);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is still allowlisted, based on the last persisted allowlist.
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigEmptyString_clearsSessionOwnerAllowlist() throws Exception {
        final Signature signature = generateSignature((byte) 9);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        // Allowlist the package via DeviceConfig.
        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is actually allowlisted and the allowlist is persisted to disk.
        final Path filePath = Paths.get(mSessionOwnerAllowlistFile.getAbsolutePath());
        final String expectedFileContent = AGENT_PACKAGE + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));

        // Write empty value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY, "");
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the allowlist is cleared.
        assertEquals("", Files.readString(filePath));
        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @Parameters(method = "getDeviceConfigMalformedValues")
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigMalformedValue_automatableAppAllowlist_usesLastPersistedValue(
            String malformedValue) throws Exception {
        final String packageName = "com.hello.app4";
        final Signature signature = generateSignature((byte) 5);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist the package via DeviceConfig.
        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is actually allowlisted and the allowlist is persisted to disk.
        final Path filePath = Paths.get(mAutomatableAppAllowlistFile.getAbsolutePath());
        final String expectedFileContent = packageName + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));

        // Write malformed value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY,
                malformedValue);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is still allowlisted, based on the last persisted allowlist.
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigEmptyString_clearsAutomatableAppAllowlist() throws Exception {
        final String packageName = "com.hello.app4";
        final Signature signature = generateSignature((byte) 9);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist the package via DeviceConfig.
        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is actually allowlisted and the allowlist is persisted to disk.
        final Path filePath = Paths.get(mAutomatableAppAllowlistFile.getAbsolutePath());
        final String expectedFileContent = packageName + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));

        // Write empty value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY, "");
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the allowlist is cleared.
        assertEquals("", Files.readString(filePath));
        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @Parameters(method = "getDeviceConfigMalformedValues")
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigMalformedValue_automatableAppDenylist_usesLastPersistedValue(
            String malformedValue) throws Exception {
        final String packageName = "com.hello.app4";
        final Signature signature = generateSignature((byte) 8);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist all packages via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY, "*");
        SystemClock.sleep(TIMEOUT_MILLIS);
        // Denylist the package via DeviceConfig.
        mDeviceConfigWriter.denylistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is actually denylisted and the denylist is persisted to disk.
        final Path filePath = Paths.get(mAutomatableAppDenylistFile.getAbsolutePath());
        final String expectedFileContent = packageName + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));

        // Write malformed value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY,
                malformedValue);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the package is still denylisted, based on the last persisted allowlist.
        assertEquals(expectedFileContent, Files.readString(filePath));
        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void deviceConfigEmptyString_clearsAutomatableAppDenylist() throws Exception {
        final String packageName = "com.hello.app4";
        final Signature signature = generateSignature((byte) 9);
        final String certificateDigest = preparePackage(packageName, signature);

        // Denylist the package via DeviceConfig.
        mDeviceConfigWriter.denylistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the denylist is persisted to disk.
        final Path filePath = Paths.get(mAutomatableAppDenylistFile.getAbsolutePath());
        final String expectedFileContent = packageName + ":" + certificateDigest;
        assertEquals(expectedFileContent, Files.readString(filePath));

        // Write empty value via DeviceConfig.
        mDeviceConfigWriter.writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY, "");
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Verify that the denylist is cleared.
        assertEquals("", Files.readString(filePath));
    }

    @Test
    public void isPackageApprovedToRunAutomation_notAllowlisted_returnsFalse() throws Exception {
        final String packageName = "com.not.allowlisted";
        preparePackage(packageName, generateSignature((byte) 1));

        assertFalse(mAllowlistController.isPackageApprovedToRunAutomation(packageName,
                UserHandle.SYSTEM.getIdentifier()));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageApprovedToRunAutomation_allowlistedInDeviceConfig_returnsTrue()
            throws Exception {
        final String packageName = "com.allowlisted.agent";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistSessionOwner(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageApprovedToRunAutomation(packageName,
                UserHandle.SYSTEM.getIdentifier()));
    }

    @Test
    public void isPackageApprovedToRunAutomation_superAgent_debuggableBuild_returnsTrue() {
        assertTrue(mAllowlistController.isPackageApprovedToRunAutomation(SUPER_AGENT_PACKAGE,
                UserHandle.SYSTEM.getIdentifier()));
    }

    @Test
    public void isPackageApprovedToRunAutomation_superAgent_nonDebuggableBuild_throws() {
        createAllowlistController(/* buildIsDebuggable */ false);
        assertFalse(mAllowlistController.isPackageApprovedToRunAutomation(SUPER_AGENT_PACKAGE,
                UserHandle.SYSTEM.getIdentifier()));
    }

    @Test
    public void getSuperAgentPackageNames_debuggableBuild_returnsConfiguredPackageNames() {
        final List<String> superAgents = mAllowlistController.getSuperAgentPackageNames();

        assertEquals(List.of(SUPER_AGENT_PACKAGE), superAgents);
    }

    @Test
    public void getSuperAgentPackageNames_nonDebuggableBuild_returnsEmptyList() {
        createAllowlistController(/* buildIsDebuggable */ false);

        final List<String> superAgents = mAllowlistController.getSuperAgentPackageNames();

        assertTrue(superAgents.isEmpty());
    }

    @Test
    public void isPackageTargetableForAutomation_notAllowlisted_returnsFalse() throws Exception {
        final String packageName = "com.not.allowlisted.target";
        preparePackage(packageName, generateSignature((byte) 1));

        assertFalse(mAllowlistController.isPackageTargetableForAutomation(packageName,
                UserHandle.SYSTEM.getIdentifier(), /* isTestAgent= */ false));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageTargetableForAutomation_allowlistedInDeviceConfig_returnsTrue()
            throws Exception {
        final String packageName = "com.allowlisted.target";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mAllowlistController.isPackageTargetableForAutomation(packageName,
                UserHandle.SYSTEM.getIdentifier(), /* isTestAgent= */ false));
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageTargetableForAutomation_denylistedInDeviceConfig_returnsFalse()
            throws Exception {
        final String packageName = "com.denylisted.target";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        mDeviceConfigWriter.denylistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageTargetableForAutomation(packageName,
                UserHandle.SYSTEM.getIdentifier(), /* isTestAgent= */ false));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_denylistedInAllowlistManager_returnsFalse(String responseKey)
            throws Exception {
        final String packageName = "com.hello.denied";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse denylistResponse =
                createNonEmptyAllowlistSuccessResponse(responseKey, pkg,
                        /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId()
                    == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS) {
                consumer.accept(denylistResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_allowlistedInAllowlistManager_returnsTrue(String responseKey)
            throws Exception {
        final String packageName = "com.hello.good";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse automatableResponse =
                createNonEmptyAllowlistSuccessResponse(responseKey, pkg,
                        /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(automatableResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_allAgentsAllowlistedInAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = "com.hello.any";
        preparePackage(packageName, generateSignature((byte) 1));
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                "*", new byte[0]);
        final AllowlistResponse automatableResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ true);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(automatableResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                packageName, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_allAppsAllowlistedInAllowlistManager_returnsTrue(
            String responseKey) throws Exception {
        final String packageName = "com.hello.any";
        preparePackage(packageName, generateSignature((byte) 1));
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                "*", new byte[0]);
        final AllowlistResponse automatableResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(automatableResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_denylistedAppWithAllAppsAllowlistedInAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = "com.hello.blocked";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                "*", new byte[0]);
        final AllowlistResponse automatableResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        final android.content.pm.SignedPackage denied = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse denylistResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, denied, /* isPreinstalledAgent= */ false);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(automatableResponse);
            } else if (req.getAllowlistId()
                    == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS) {
                consumer.accept(denylistResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_multipleAllowlistedAppsAndMultipleDenylistedAppsInAllowlistManager(
            String responseKey) throws Exception {
        final String packageName1 = "com.hello.app1";
        final Signature signature1 = generateSignature((byte) 1);
        final String certificateDigest1 = preparePackage(packageName1, signature1);
        final String packageName2 = "com.hello.app2";
        final Signature signature2 = generateSignature((byte) 2);
        final String certificateDigest2 = preparePackage(packageName2, signature2);
        final String packageName3 = "com.hello.app3";
        final Signature signature3 = generateSignature((byte) 3);
        final String certificateDigest3 = preparePackage(packageName3, signature3);
        final android.content.pm.SignedPackage pkg1 = new android.content.pm.SignedPackage(
                packageName1, HexFormat.of().parseHex(certificateDigest1));
        final android.content.pm.SignedPackage pkg2 = new android.content.pm.SignedPackage(
                packageName2, HexFormat.of().parseHex(certificateDigest2));
        final android.content.pm.SignedPackage pkg3 = new android.content.pm.SignedPackage(
                packageName3, HexFormat.of().parseHex(certificateDigest3));
        final AllowlistResponse allowlistResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, List.of(pkg1, pkg2, pkg3), /* isPreinstalledAgent= */ false);
        final AllowlistResponse denylistResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, List.of(pkg1, pkg2), /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(allowlistResponse);
            } else if (req.getAllowlistId()
                    == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS) {
                consumer.accept(denylistResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName1, USER_HANDLE.getIdentifier(), "com.some.owner1", mPackageManager));
        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName2, USER_HANDLE.getIdentifier(), "com.some.owner2", mPackageManager));
        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName3, USER_HANDLE.getIdentifier(), "com.some.owner3", mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_emptyResponseFromAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = "com.hello.good";
        preparePackage(packageName, generateSignature((byte) 1));
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            consumer.accept(emptyResponse);
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    public void isPackageAllowedToCreateSession_allowlistedInAllowlistManager_noMetadata_returnsFalse()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                AGENT_PACKAGE, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse agentResponse = createNonEmptyAllowlistSuccessResponse(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(agentResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_allowlistedInAllowlistManager_returnsTrue(
            String responseKey) throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                AGENT_PACKAGE, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse agentResponse = createNonEmptyAllowlistSuccessResponse(responseKey,
                pkg, /* isPreinstalledAgent= */ true);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(agentResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertTrue(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_allowlistedInAllowlistManager_differentUid_returnsFalse(
            String responseKey) throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // UID mismatch
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid() + 1);
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                AGENT_PACKAGE, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse agentResponse = createNonEmptyAllowlistSuccessResponse(responseKey,
                pkg, /* isPreinstalledAgent= */ true);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(agentResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER,
            Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5})
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_isNotAssistant_allowlistedInAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                AGENT_PACKAGE, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse agentResponse = createNonEmptyAllowlistSuccessResponse(responseKey,
                pkg, /* isPreinstalledAgent= */ true);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(agentResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of("com.another.app"));

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_emptyResponseFromAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final Signature signature = generateSignature((byte) 1);
        preparePackage(AGENT_PACKAGE, signature);
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            consumer.accept(emptyResponse);
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_allowlistedInAllowlistManager_differentSignature_returnsTrue(
            String responseKey) throws Exception {
        final String packageName = "com.hello.good";
        final Signature signatureInSystem = generateSignature((byte) 1);
        preparePackage(packageName, signatureInSystem);
        final Signature signatureInAllowlist = generateSignature((byte) 2);
        final String certificateDigestInAllowlist = PackageUtils.computeSha256Digest(
                signatureInAllowlist.toByteArray());
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigestInAllowlist));
        final AllowlistResponse automatableResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(automatableResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertTrue(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAllowedToCreateSession_allowlisted_differentSignature_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = AGENT_PACKAGE;
        final Signature signatureInSystem = generateSignature((byte) 1);
        preparePackage(packageName, signatureInSystem);
        when(mPackageManager.getPackageUidAsUser(eq(packageName), anyInt()))
                .thenReturn(Process.myUid());
        final Signature signatureInAllowlist = generateSignature((byte) 2);
        final String certificateDigestInAllowlist = PackageUtils.computeSha256Digest(
                signatureInAllowlist.toByteArray());
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigestInAllowlist));
        final AllowlistResponse agentResponse = createNonEmptyAllowlistSuccessResponse(responseKey,
                pkg, /* isPreinstalledAgent= */ true);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR) {
                consumer.accept(agentResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                packageName, Process.myUid(), mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_allowlistedInDeviceConfigButDenylistedInAllowlistManager_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = "com.hello.blocked";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist in DeviceConfig.
        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Denylist in AllowlistManager.
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse denylistResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId()
                    == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS) {
                consumer.accept(denylistResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ALLOWLIST_FROM_ALLOWLIST_MANAGER)
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    @Parameters(method = "getAllowlistManagerResponseKeys")
    public void isPackageAutomatable_allowlistedInAllowlistManagerButDenylistedInDeviceConfig_returnsFalse(
            String responseKey) throws Exception {
        final String packageName = "com.hello.blocked";
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(packageName, signature);

        // Denylist in DeviceConfig.
        mDeviceConfigWriter.denylistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        // Allowlist in AllowlistManager.
        final android.content.pm.SignedPackage pkg = new android.content.pm.SignedPackage(
                packageName, HexFormat.of().parseHex(certificateDigest));
        final AllowlistResponse automatableResponse = createNonEmptyAllowlistSuccessResponse(
                responseKey, pkg, /* isPreinstalledAgent= */ false);
        final AllowlistResponse emptyResponse = createEmptyAllowlistSuccessResponse(responseKey);
        doAnswer(invocation -> {
            AllowlistRequest req = invocation.getArgument(0);
            Consumer<AllowlistResponse> consumer = invocation.getArgument(2);
            if (req.getAllowlistId() == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL) {
                consumer.accept(automatableResponse);
            } else {
                consumer.accept(emptyResponse);
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), /* isTestSession= */ false,
                "com.some.owner", mPackageManager, mKeyguardManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAutomatable_allowlistsDisabled_deviceConfigIgnored() throws Exception {
        final String packageName = "com.hello.app4";
        final Signature signature = generateSignature((byte) 5);
        final String certificateDigest = preparePackage(packageName, signature);

        // Allowlist the package via DeviceConfig.
        mDeviceConfigWriter.allowlistAutomatableApp(packageName, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAutomatable(
                packageName, USER_HANDLE.getIdentifier(), "com.some.owner", mPackageManager));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_DISABLE_DEVICE_CONFIG)
    public void isPackageAllowedToCreateSession_allowlistsDisabled_deviceConfigIgnored()
            throws Exception {
        final Signature signature = generateSignature((byte) 1);
        final String certificateDigest = preparePackage(AGENT_PACKAGE, signature);
        // Make PackageManager infer that the given package is associated with the calling uid.
        when(mPackageManager.getPackageUidAsUser(eq(AGENT_PACKAGE), anyInt()))
                .thenReturn(Process.myUid());

        mDeviceConfigWriter.allowlistSessionOwner(AGENT_PACKAGE, certificateDigest);
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertFalse(mAllowlistController.isPackageAllowedToCreateSession(
                AGENT_PACKAGE, Process.myUid(), mPackageManager));
    }

    private void createAllowlistController(boolean buildIsDebuggable) {
        mAllowlistController = new ComputerControlAllowlistController(mSpyContext,
                MoreExecutors.directExecutor(), mAllowlistManager, mSessionOwnerAllowlistFile,
                mAutomatableAppAllowlistFile, mAutomatableAppDenylistFile, mPermissionManager,
                buildIsDebuggable);
        mAllowlistController.initialize();
    }

    private String preparePackage(@NonNull String packageName, @NonNull Signature signature)
            throws Exception {
        return preparePackage(packageName, signature, /* preinstalled= */ false,
                /* testOnly= */ false);
    }

    private String preparePackage(@NonNull String packageName, @NonNull Signature signature,
            boolean preinstalled, boolean testOnly) throws Exception {
        final String certificateDigest = PackageUtils.computeSha256Digest(signature.toByteArray());
        final PackageInfo packageInfo = generatePackageInfo(signature);
        when(mPackageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES))
                .thenReturn(packageInfo);
        final ApplicationInfo applicationInfo = new ApplicationInfo();
        if (preinstalled) {
            applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        }
        if (testOnly) {
            applicationInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        }
        when(mPackageManager.getApplicationInfo(eq(packageName), any()))
                .thenReturn(applicationInfo);
        return certificateDigest;
    }

    private static PackageInfo generatePackageInfo(@NonNull Signature signature) {
        final SigningInfo signingInfo = new SigningInfo(SigningInfo.VERSION_SIGNING_BLOCK_V4,
                List.of(signature), null, null);
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.signingInfo = signingInfo;
        return packageInfo;
    }

    private static Signature generateSignature(byte i) {
        byte[] signatureBytes = new byte[256];
        signatureBytes[0] = i;
        return new Signature(signatureBytes);
    }

    private static AllowlistResponse createNonEmptyAllowlistSuccessResponse(
            @NonNull String responseKey, @NonNull List<android.content.pm.SignedPackage> packages,
            boolean isPreinstalledAgent) {
        final Bundle responseData = new Bundle();
        if (AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA.equals(responseKey)) {
            final ArrayList<SignedPackageWithMetadata> packagesWithMetadata = new ArrayList<>();
            for (android.content.pm.SignedPackage pkg : packages) {
                Bundle metadata = new Bundle();
                if (isPreinstalledAgent) {
                    metadata.putBoolean(
                            AllowlistManager.METADATA_KEY_COMPUTER_CONTROL_TYPE_PREINSTALLED, true);
                }
                packagesWithMetadata.add(new SignedPackageWithMetadata(pkg, metadata));
            }
            responseData.putParcelableArrayList(
                    AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                    packagesWithMetadata);
        } else if (AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES.equals(responseKey)) {
            responseData.putParcelableArrayList(
                    AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES, new ArrayList<>(packages));
        } else {
            throw new IllegalArgumentException(
                    "Unknown AllowlistManager response key " + responseKey);
        }
        return new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, responseData);
    }

    private static AllowlistResponse createNonEmptyAllowlistSuccessResponse(
            @NonNull String responseKey, @NonNull android.content.pm.SignedPackage pkg,
            boolean isPreinstalledAgent) {
        return createNonEmptyAllowlistSuccessResponse(responseKey, List.of(pkg),
                isPreinstalledAgent);
    }

    private static AllowlistResponse createEmptyAllowlistSuccessResponse(
            @NonNull String responseKey) {
        final Bundle responseData = new Bundle();
        responseData.putParcelableArrayList(responseKey, new ArrayList<>());
        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, responseData);
    }

    private static AllowlistResponse createAllowlistErrorResponse() {
        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_UNKNOWN, new Bundle());
    }

    @SuppressWarnings("unused") // Parameter for parametrized tests
    private static Object[][] getDeviceConfigMalformedValues() {
        return new Object[][]{
                {null},
                {"garbage"},
                {"1234"},
                {"**"},
                {","},
                {",,,,,,"},
                {" , "},
                {"This is a sentence."},
                {"Hello,Goodbye"},
                {"com.android.app"},
                {"com.android.app:123456QWERTY,#"},
                {"@#$%^&*"}
        };
    }

    @SuppressWarnings("unused") // Parameter for parametrized tests
    private static Object[][] getDeviceConfigAllowlistStringsIncludingEverything() {
        return new Object[][]{
                {"*"},
                {"*,"},
                {"*,*,"},
                {"com.android.app:123456QWERTY,*,"},
                {"*,com.android.app:123456QWERTY,"},
                {"*,com.android.app:123456QWERTY,*,"},
                {"com.android.app1:98765QWERTY,*,com.android.app2:123456QWERTY,"}
        };
    }

    @SuppressWarnings("unused") // Parameter for parametrized tests
    private static String[] getAllowlistManagerResponseKeys() {
        return new String[]{
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES,
        };
    }

    private static final class DeviceConfigWriter {

        private final Object mLock = new Object();
        @GuardedBy("mLock")
        private final ArrayMap<String, String> mOriginalValues = new ArrayMap<>();

        void allowlistSessionOwner(@NonNull String packageName, @NonNull String certificateDigest) {
            final String value = packageName + ":" + certificateDigest;
            writeValue(COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY, value);
        }

        void allowlistSessionOwners(@NonNull List<SignedPackage> sessionOwners) {
            String value = "";
            for (SignedPackage sessionOwner : sessionOwners) {
                value += sessionOwner.getPackageName() + ":" + sessionOwner.getCertificateDigest()
                        + ",";
            }
            writeValue(COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY, value);
        }

        void allowlistAutomatableApp(@NonNull String packageName,
                @NonNull String certificateDigest) {
            final String value = packageName + ":" + certificateDigest;
            writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY, value);
        }

        void allowlistAutomatableApps(@NonNull List<SignedPackage> apps) {
            String value = "";
            for (SignedPackage app : apps) {
                value += app.getPackageName() + ":" + app.getCertificateDigest() + ",";
            }
            writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY, value);
        }

        void denylistAutomatableApp(@NonNull String packageName,
                @NonNull String certificateDigest) {
            final String value = packageName + ":" + certificateDigest;
            writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY, value);
        }

        void denylistAutomatableApps(@NonNull List<SignedPackage> apps) {
            StringBuilder value = new StringBuilder();
            for (SignedPackage app : apps) {
                value.append(app.getPackageName()).append(":").append(
                        app.getCertificateDigest()).append(",");
            }
            writeValue(COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY, value.toString());
        }

        void writeValue(@NonNull String key, @NonNull String value) {
            synchronized (mLock) {
                if (!mOriginalValues.containsKey(key)) {
                    final String originalValue = DeviceConfig.getProperty(
                            COMPUTER_CONTROL_NAMESPACE, key);
                    if (originalValue != null) {
                        mOriginalValues.put(key, originalValue);
                    }
                }
            }
            assertTrue(DeviceConfig.setProperty(COMPUTER_CONTROL_NAMESPACE, key, value,
                    /* makeDefault */ false));
        }

        void reset() {
            synchronized (mLock) {
                if (mOriginalValues.isEmpty()) {
                    // Write empty strings as ComputerControlAllowlistController ignores null
                    // values.
                    assertTrue(DeviceConfig.setProperty(COMPUTER_CONTROL_NAMESPACE,
                            COMPUTER_CONTROL_SESSION_OWNER_ALLOWLIST_KEY, /* value*/ "",
                            /* makeDefault */ false));
                    assertTrue(DeviceConfig.setProperty(COMPUTER_CONTROL_NAMESPACE,
                            COMPUTER_CONTROL_AUTOMATABLE_APP_ALLOWLIST_KEY, /* value*/ "",
                            /* makeDefault */ false));
                    assertTrue(DeviceConfig.setProperty(COMPUTER_CONTROL_NAMESPACE,
                            COMPUTER_CONTROL_AUTOMATABLE_APP_DENYLIST_KEY, /* value*/ "",
                            /* makeDefault */ false));
                } else {
                    for (int i = 0; i < mOriginalValues.size(); ++i) {
                        assertTrue(DeviceConfig.setProperty(COMPUTER_CONTROL_NAMESPACE,
                                mOriginalValues.keyAt(i), mOriginalValues.valueAt(i),
                                /* makeDefault */ false));
                    }
                    mOriginalValues.clear();
                }
                // Wait for changes to propagate.
                SystemClock.sleep(TIMEOUT_MILLIS);
            }
        }
    }
}
