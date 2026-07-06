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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.role.RoleManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningDetails;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistResponse;
import android.permission.flags.Flags;
import android.platform.test.annotations.Presubmit;
import android.util.PackageUtils;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;
import com.android.server.pm.pkg.PackageUserStateInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Unit tests for {@link RegisteredAppStoreController}.
 *
 * Run as:
 * atest FrameworksMockingServicesTests:com.android.server.pm.RegisteredAppStoreControllerTest
 */
@Presubmit
@RunWith(JUnit4.class)
public class RegisteredAppStoreControllerTest {

    @Mock
    private Context mContext;

    @Mock
    private RoleManager mRoleManager;

    @Mock
    private UserManager mUserManager;

    private RegisteredAppStoreAllowlistConnector mConnector;

    @Mock
    private Computer mComputer;

    private final Supplier<Computer> mSnapshotSupplier = () -> mComputer;

    // Spied/Mocked Handler for synchronous execution of posted runnables.
    private final Handler mHandler = mock(Handler.class);

    private static final String ALLOWED_PACKAGE_NAME = "com.allowed.store";
    private static final String DISALLOWED_PACKAGE_NAME = "com.disallowed.store";

    private final UserHandle mUserHandle0 = UserHandle.of(0);
    private final UserHandle mUserHandle10 = UserHandle.of(10);

    private final SignedPackage mAllowedPackage =
            new SignedPackage(ALLOWED_PACKAGE_NAME, new byte[]{1, 2, 3});
    private final SignedPackage mDisallowedPackage =
            new SignedPackage(DISALLOWED_PACKAGE_NAME, new byte[]{4, 5, 6});
    private final PackageInstaller.RegisteredAppStoreInfo mDefaultInfo =
            new PackageInstaller.RegisteredAppStoreInfo("Awesome Dev", Uri.parse("https://awesome.store"));

    private MockitoSession mMockitoSession;

    @Before
    public void setup() throws Exception {
        mMockitoSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(PackageUtils.class)
                .mockStatic(Flags.class)
                .mockStatic(PackageManagerServiceUtils.class, CALLS_REAL_METHODS)
                .startMocking();

        ExtendedMockito.doReturn(true).when(Flags::registeredAppStore);
        ExtendedMockito.doAnswer(invocation -> invocation.getArgument(0))
                .when(() -> PackageUtils.computeSha256DigestBytes(any()));
        ExtendedMockito.doReturn(true)
                .when(() -> PackageManagerServiceUtils.isSystemOrRootOrShell());

        // Make handler run posted runnables synchronously.
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(mHandler).post(any(Runnable.class));

        when(mContext.getSystemService(RoleManager.class)).thenReturn(mRoleManager);
        when(mContext.getSystemService(UserManager.class)).thenReturn(mUserManager);

        AllowlistManager allowlistManager = mock(AllowlistManager.class);
        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(allowlistManager);

        Bundle metadataBundle = new Bundle();
        metadataBundle.putString(
                AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME,
                mDefaultInfo.getDeveloperName());
        metadataBundle.putString(
                AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL,
                mDefaultInfo.getDeveloperUri().toString());
        SignedPackageWithMetadata pMeta =
                new SignedPackageWithMetadata(mAllowedPackage, metadataBundle);

        Bundle responseBundle = new Bundle();
        responseBundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                new ArrayList<>(Arrays.asList(pMeta)));

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(new AllowlistResponse(
                    AllowlistManager.RESPONSE_STATUS_SUCCESS, responseBundle));
            return null;
        }).when(allowlistManager).queryAllowlist(any(), any(), any());

        mConnector = spy(new RegisteredAppStoreAllowlistConnector(mContext, mHandler));

        // Mock users on device.
        List<UserHandle> users = new ArrayList<>();
        users.add(mUserHandle0);
        users.add(mUserHandle10);
        when(mUserManager.getUserHandles(anyBoolean())).thenReturn(users);

        // Setup Computer snapshot to return valid SignedPackage information for mock packages.
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, new byte[]{1, 2, 3});
        setupMockPackageInfo(DISALLOWED_PACKAGE_NAME, new byte[]{4, 5, 6});
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    private void setupMockPackageInfo(String packageName, byte[] certDigest) throws Exception {
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = packageName;
        packageInfo.signingInfo = mock(SigningInfo.class);
        Signature signature = new Signature(certDigest);
        Signature[] history = new Signature[]{signature};
        when(packageInfo.signingInfo.getSigningCertificateHistory()).thenReturn(history);

        when(mComputer.getPackageInfo(eq(packageName), anyInt(), anyInt()))
                .thenReturn(packageInfo);

        // Mock PackageStateInternal
        PackageStateInternal packageState = mock(PackageStateInternal.class);
        SigningDetails signingDetails = mockSigningDetails(certDigest);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);

        // Mock user state installed status
        com.android.server.pm.pkg.PackageUserStateInternal userState =
                mock(com.android.server.pm.pkg.PackageUserStateInternal.class);
        when(userState.isInstalled()).thenReturn(true);
        when(packageState.getUserStateOrDefault(anyInt())).thenReturn(userState);

        when(mComputer.getPackageStateInternal(eq(packageName))).thenReturn(packageState);
    }

    @Test
    public void testPublicConstructor() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mSnapshotSupplier);
        controller.initialize();
    }

    @Test
    public void testInitialize_addsListenerAndInitializesConnector() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        verify(mConnector).addListener(any(), any());
        verify(mConnector).initialize();
    }

    @Test
    public void testInitialize_flagDisabled_doesNothing() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        verify(mConnector, never()).addListener(any(), any());
        verify(mConnector, never()).initialize();
    }

    @Test
    public void testGetRegisteredAppStoreInfo() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize();

        PackageInstaller.RegisteredAppStoreInfo info =
                controller.getRegisteredAppStoreInfo(ALLOWED_PACKAGE_NAME);
        assertThat(info).isNotNull();
        assertThat(info.getDeveloperName()).isEqualTo(mDefaultInfo.getDeveloperName());
        assertThat(info.getDeveloperUri()).isEqualTo(mDefaultInfo.getDeveloperUri());

        assertThat(controller.getRegisteredAppStoreInfo(DISALLOWED_PACKAGE_NAME)).isNull();
    }

    @Test
    public void testIsPackageAllowlisted_validLineage_returnsTrue() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize();

        // Verify that the package is allowlisted!
        assertThat(controller.isPackageAllowlisted(
                ALLOWED_PACKAGE_NAME, mockSigningDetails(mAllowedPackage))).isTrue();
    }

    @Test
    public void testIsPackageAllowlisted_invalidLineage_returnsFalse() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize();

        assertThat(controller.isPackageAllowlisted(
                ALLOWED_PACKAGE_NAME, mockSigningDetails(mDisallowedPackage))).isFalse();
    }

    @Test
    public void testOnInitialQueryComplete_syncsRolesAndRevokesDisallowed() {
        // Setup currently active role holders for both users.
        // User 0 holds both the allowed and disallowed stores.
        List<String> holders0 = new ArrayList<>();
        holders0.add(ALLOWED_PACKAGE_NAME);
        holders0.add(DISALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders0);

        // User 10 holds only the allowed store.
        List<String> holders10 = new ArrayList<>();
        holders10.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle10))
                .thenReturn(holders10);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        verify(mConnector).addListener(any(), any());

        // Verify that com.disallowed.store is revoked for User 0.
        verify(mRoleManager).removeRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(DISALLOWED_PACKAGE_NAME),
                eq(0),
                eq(mUserHandle0),
                any(),
                any());

        // Verify that com.allowed.store is NOT revoked for User 0.
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                anyInt(),
                eq(mUserHandle0),
                any(),
                any());

        // Verify no revocation was sent for User 10.
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                any(),
                anyInt(),
                eq(mUserHandle10),
                any(),
                any());
    }

    @Test
    public void testOnInitialQueryComplete_rotatedSignatureMatches_doesNotRevokeRole()
            throws Exception {
        // Setup mAllowedPackage to have a history of TWO signatures:
        // History index 0: matches expected cert [1, 2, 3] (which is allowlisted in setup)
        // History index 1: different cert [9, 9, 9] (current active key)
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = ALLOWED_PACKAGE_NAME;
        packageInfo.signingInfo = mock(SigningInfo.class);
        Signature signatureOld = new Signature(new byte[]{1, 2, 3});
        Signature signatureNew = new Signature(new byte[]{9, 9, 9});
        Signature[] history = new Signature[]{signatureOld, signatureNew};
        when(packageInfo.signingInfo.getSigningCertificateHistory()).thenReturn(history);

        when(mComputer.getPackageInfo(eq(ALLOWED_PACKAGE_NAME), anyInt(), anyInt()))
                .thenReturn(packageInfo);

        PackageStateInternal packageState = mock(PackageStateInternal.class);
        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureNew},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                new Signature[]{signatureOld, signatureNew});
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        PackageUserStateInternal userState =
                mock(PackageUserStateInternal.class);
        when(userState.isInstalled()).thenReturn(true);
        when(packageState.getUserStateOrDefault(anyInt())).thenReturn(userState);
        when(mComputer.getPackageStateInternal(eq(ALLOWED_PACKAGE_NAME)))
                .thenReturn(packageState);

        // Setup User 0 holding the role for ALLOWED_PACKAGE_NAME.
        List<String> holders = new ArrayList<>();
        holders.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        verify(mConnector).addListener(any(), any());

        // Verify that RoleManager is NEVER called because it is successfully
        // allowlisted via history matching!
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                any(),
                any(),
                anyInt(),
                any(),
                any(),
                any());
    }

    @Test
    public void testSyncAllowlistWithRoles_nullManagers_skipsSync() {
        when(mContext.getSystemService(UserManager.class)).thenReturn(null);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        verify(mConnector).addListener(any(), any());

        verify(mRoleManager, never()).getRoleHoldersAsUser(any(), any());
    }

    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_allowlistedCandidate_grantsRole()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize();

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallExistingForUser()).thenReturn(false);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(eq(ALLOWED_PACKAGE_NAME), any());

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
    }

    private SigningDetails mockSigningDetails(SignedPackage pkg) {
        return mockSigningDetails(pkg.getCertificateDigest());
    }

    private SigningDetails mockSigningDetails(byte[] certDigest) {
        SigningDetails signingDetails = mock(SigningDetails.class);
        if (certDigest != null) {
            Signature signature = new Signature(certDigest);
            when(signingDetails.getSignatures()).thenReturn(new Signature[]{signature});
            when(signingDetails.getPastSigningCertificates())
                    .thenReturn(new Signature[]{signature});
        }
        return signingDetails;
    }
}
