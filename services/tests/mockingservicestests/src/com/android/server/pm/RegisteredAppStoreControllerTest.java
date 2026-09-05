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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AppOpsManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningDetails;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteCallback;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistResponse;
import android.permission.flags.Flags;
import android.platform.test.annotations.Presubmit;
import android.util.ArrayMap;
import android.util.PackageUtils;
import android.util.Pair;
import android.util.SparseArray;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.pm.parsing.pkg.AndroidPackageInternal;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;
import com.android.server.pm.pkg.PackageUserStateInternal;
import com.android.server.pm.pkg.mutate.PackageStateMutator;
import com.android.server.pm.pkg.mutate.PackageStateWrite;
import com.android.server.pm.pkg.mutate.PackageUserStateWrite;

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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private RegisteredAppStoreAllowlistConnector mConnector;

    @Mock
    private AppOpsManager mAppOpsManager;

    @Mock
    private Computer mComputer;

    private final Supplier<Computer> mSnapshotSupplier = () -> mComputer;

    // Spied/Mocked Handler for synchronous execution of posted runnables.
    private final Handler mHandler = mock(Handler.class);

    private static final String ALLOWED_PACKAGE_NAME = "com.allowed.store";
    private static final String DISALLOWED_PACKAGE_NAME = "com.disallowed.store";
    private static final byte[] ALLOWLISTED_CERT_DIGEST = new byte[]{1, 2, 3};
    private static final byte[] DISALLOWLISTED_CERT_DIGEST = new byte[]{4, 5, 6};
    private static final byte[] MISMATCHED_CERT_DIGEST = new byte[]{9, 9, 9};

    private final UserHandle mUserHandle0 = UserHandle.of(0);
    private final UserHandle mUserHandle10 = UserHandle.of(10);

    private final SignedPackage mAllowedPackage =
            new SignedPackage(ALLOWED_PACKAGE_NAME, ALLOWLISTED_CERT_DIGEST);
    private final SignedPackage mDisallowedPackage =
            new SignedPackage(DISALLOWED_PACKAGE_NAME, DISALLOWLISTED_CERT_DIGEST);
    private final PackageInstaller.RegisteredAppStoreInfo mDefaultInfo =
            new PackageInstaller.RegisteredAppStoreInfo("Awesome Dev", Uri.parse("https://awesome.store"));

    private MockitoSession mMockitoSession;

    private RegisteredAppStoreAllowlistConnector.Listener mListener;
    private RegisteredAppStoreController mController;
    private final ArrayMap<String, PackageStateInternal> mCurrentPackageStates = new ArrayMap<>();
    private final Map<Pair<String, Integer>, Integer> mPackageUserTransitionStates =
            new HashMap<>();

    @Before
    public void setup() throws Exception {
        mMockitoSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(PackageUtils.class, CALLS_REAL_METHODS)
                .mockStatic(Flags.class)
                .mockStatic(PackageManagerServiceUtils.class, CALLS_REAL_METHODS)
                .mockStatic(FrameworkStatsLog.class)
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
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(mHandler).postDelayed(any(Runnable.class), anyLong());

        when(mContext.getSystemService(RoleManager.class)).thenReturn(mRoleManager);
        when(mContext.getSystemService(AppOpsManager.class)).thenReturn(mAppOpsManager);
        UserManager userManager = mock(UserManager.class);
        when(mContext.getSystemService(UserManager.class)).thenReturn(userManager);
        when(userManager.isUserUnlocked(anyInt())).thenReturn(true);
        when(mAppOpsManager.unsafeCheckOpRawNoThrow(anyString(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_DEFAULT);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(anyString(), anyInt()))
                .thenReturn(false);
        when(mComputer.getPackageUid(anyString(), anyLong(), anyInt())).thenReturn(1000);

        AllowlistManager allowlistManager = mock(AllowlistManager.class);
        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(allowlistManager);
        Context userContext = mock(Context.class);
        when(mContext.createContextAsUser(any(), anyInt())).thenReturn(userContext);
        when(userContext.getSystemService(AllowlistManager.class)).thenReturn(allowlistManager);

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
        responseBundle.putBoolean(
                AllowlistManager.RESPONSE_KEY_REGISTERED_STORE_REGION_SUPPORTED, true);

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(new AllowlistResponse(
                    AllowlistManager.RESPONSE_STATUS_SUCCESS, responseBundle));
            return null;
        }).when(allowlistManager).queryAllowlist(any(), any(), any());

        mConnector = spy(new RegisteredAppStoreAllowlistConnector(mContext, mHandler));

        mCurrentPackageStates.clear();
        mPackageUserTransitionStates.clear();
        when(mComputer.getPackageStates()).thenAnswer(inv -> mCurrentPackageStates);

        // Mock PackageManagerInternal to record package state mutations in
        // mPackageUserTransitionStates, which are then reflected in mock snapshot queries.
        PackageManagerInternal pmInt = mock(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, pmInt);
        when(pmInt.commitPackageStateMutation(nullable(PackageStateMutator.InitialState.class),
                anyString(), any()))
                .thenAnswer(inv -> {
                    String pkgName = inv.getArgument(1);
                    Consumer<PackageStateWrite> consumer = inv.getArgument(2);
                    PackageStateWrite packageStateWrite = mock(PackageStateWrite.class);
                    when(packageStateWrite.userState(anyInt())).thenAnswer(inv2 -> {
                        int userId = inv2.getArgument(0);
                        PackageUserStateWrite userStateWrite = mock(PackageUserStateWrite.class);
                        when(userStateWrite.setRegisteredAppStoreTransitionState(anyInt()))
                                .thenAnswer(inv3 -> {
                                    int state = inv3.getArgument(0);
                                    mPackageUserTransitionStates.put(
                                            Pair.create(pkgName, userId), state);
                                    return userStateWrite;
                                });
                        return userStateWrite;
                    });
                    consumer.accept(packageStateWrite);
                    return null;
                });

        // Setup Computer snapshot to return valid SignedPackage information for mock packages.
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, ALLOWLISTED_CERT_DIGEST);
        setupMockPackageInfo(DISALLOWED_PACKAGE_NAME, DISALLOWLISTED_CERT_DIGEST);

        when(mComputer.getPackageUid(eq(ALLOWED_PACKAGE_NAME), anyLong(), eq(0)))
                .thenReturn(10001);
        when(mComputer.getPackageUid(eq(ALLOWED_PACKAGE_NAME), anyLong(), eq(10)))
                .thenReturn(1010001);
        when(mComputer.getPackageUid(eq(DISALLOWED_PACKAGE_NAME), anyLong(), eq(0)))
                .thenReturn(10002);
        when(mComputer.getPackageUid(eq(DISALLOWED_PACKAGE_NAME), anyLong(), eq(10)))
                .thenReturn(1010002);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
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
        when(packageState.getPackageName()).thenReturn(packageName);
        AndroidPackageInternal pkg = mock(AndroidPackageInternal.class);
        doReturn(true).when(pkg).isRegisteredAppStoreCandidate();
        doReturn(Collections.singleton(android.Manifest.permission.REQUEST_INSTALL_PACKAGES))
                .when(pkg).getRequestedPermissions();
        doReturn(pkg).when(packageState).getPkg();
        SigningDetails signingDetails = mockSigningDetails(certDigest);
        doReturn(signingDetails).when(packageState).getSigningDetails();
        InstallSource installSource = InstallSource.create(
                null, null, null, -1, -1, null, null, null, 0);
        doReturn(installSource).when(packageState).getInstallSource();

        // Mock user state installed status and transition state
        com.android.server.pm.pkg.PackageUserStateInternal userState =
                mock(com.android.server.pm.pkg.PackageUserStateInternal.class);
        doReturn(true).when(userState).isInstalled();
        doAnswer(inv -> {
            int userId = inv.getArgument(0);
            int state = mPackageUserTransitionStates.getOrDefault(
                    Pair.create(packageName, userId),
                    PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
            doReturn(state).when(userState).getRegisteredAppStoreTransitionState();
            return userState;
        }).when(packageState).getUserStateOrDefault(anyInt());

        doReturn(packageState).when(mComputer).getPackageStateInternal(eq(packageName));
        mCurrentPackageStates.put(packageName, packageState);
    }

    @Test
    public void testPublicConstructor() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
    }

    @Test
    public void testInitialize_addsListenerAndInitializesConnector() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        verify(mConnector).addListener(any(), any());
        verify(mConnector).onUserUnlocked(0);
        verify(mConnector).onUserUnlocked(10);
    }

    @Test
    public void testInitialize_flagDisabled_doesNothing() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        verify(mConnector, never()).addListener(any(), any());
        verify(mConnector, never()).onUserUnlocked(anyInt());
    }

    @Test
    public void testGetRegisteredAppStoreInfo() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize(new int[]{0, 10});

        PackageInstaller.RegisteredAppStoreInfo info =
                controller.getRegisteredAppStoreInfo(ALLOWED_PACKAGE_NAME, 0);
        assertThat(info).isNotNull();
        assertThat(info.getDeveloperName()).isEqualTo(mDefaultInfo.getDeveloperName());
        assertThat(info.getDeveloperUri()).isEqualTo(mDefaultInfo.getDeveloperUri());

        assertThat(controller.getRegisteredAppStoreInfo(DISALLOWED_PACKAGE_NAME, 0)).isNull();
    }

    @Test
    public void testIsRestricted() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize(new int[]{0, 10});

        assertThat(controller.isRestricted(ALLOWED_PACKAGE_NAME, 0)).isFalse();
        assertThat(controller.isRestricted(DISALLOWED_PACKAGE_NAME, 0)).isFalse();
    }

    @Test
    public void testGetRegisteredAppStores() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize(new int[]{0, 10});

        List<RegisteredAppStoreRecord> stores = controller.getRegisteredAppStores(0);
        assertThat(stores).isNotEmpty();
        assertThat(stores.get(0).getSignedPackage().getPackageName())
                .isEqualTo(ALLOWED_PACKAGE_NAME);
    }

    @Test
    public void testIsPackageAllowlisted_validLineage_returnsTrue() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize(new int[]{0, 10});

        // Verify that the package is allowlisted!
        assertThat(controller.isPackageAllowlisted(
                ALLOWED_PACKAGE_NAME, mockSigningDetails(mAllowedPackage), 0)).isTrue();
    }

    @Test
    public void testIsPackageAllowlisted_invalidLineage_returnsFalse() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mConnector.initialize(new int[]{0, 10});

        assertThat(controller.isPackageAllowlisted(
                ALLOWED_PACKAGE_NAME, mockSigningDetails(mDisallowedPackage), 0)).isFalse();
    }

    @Test
    public void testIsPackageAllowlisted_uninitialized_returnsNull() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        // Do not initialize connector, so UserState is null.
        assertThat(controller.isPackageAllowlisted(
                ALLOWED_PACKAGE_NAME, mockSigningDetails(mAllowedPackage), 0)).isNull();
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
        controller.initialize(new int[]{0, 10});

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
        Signature signatureOld = new Signature(ALLOWLISTED_CERT_DIGEST);
        Signature signatureNew = new Signature(MISMATCHED_CERT_DIGEST);
        Signature[] history = new Signature[]{signatureOld, signatureNew};
        when(packageInfo.signingInfo.getSigningCertificateHistory()).thenReturn(history);

        when(mComputer.getPackageInfo(eq(ALLOWED_PACKAGE_NAME), anyInt(), anyInt()))
                .thenReturn(packageInfo);

        PackageStateInternal packageState = mock(PackageStateInternal.class);
        AndroidPackageInternal pkg = mock(AndroidPackageInternal.class);
        doReturn(true).when(pkg).isRegisteredAppStoreCandidate();
        doReturn(pkg).when(packageState).getPkg();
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
        controller.initialize(new int[]{0, 10});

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
    public void testSyncAllowlistWithRoles_nullRoleManager_skipsSync() {
        when(mContext.getSystemService(RoleManager.class)).thenReturn(null);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        verify(mConnector).addListener(any(), any());

        verify(mRoleManager, never()).getRoleHoldersAsUser(any(), any());
    }

    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_freshInstall_grantsRoleWithoutGainedStatus()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(false);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
        // Fresh install should NOT record gained status
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testMaybeUpdateRole_installExistingApp_obtainsPackageSettingFromComputer()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(false);
        when(request.isInstallExistingForUser()).thenReturn(true);
        when(request.isInstallForUsers()).thenReturn(true);
        when(request.getScannedPackageSetting()).thenThrow(
                new IllegalStateException("ScanResult cannot be null."));
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        doReturn(new SparseArray<>()).when(packageState).getUserStates();
        when(mComputer.getPackageStateInternal(eq(ALLOWED_PACKAGE_NAME))).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{10});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(10));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(10)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
        // Fresh install (e.g. install-existing for user) should NOT record gained status
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testMaybeUpdateRole_updateGainsCandidate_grantsRoleAndRecordsGainedStatus()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(Collections.emptyList());

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
        // Update gaining candidate should record gained status
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testMaybeUpdateRole_updateLosesCandidate_revokesRoleAndRecordsLostStatus()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(false);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).removeRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
        // Update losing candidate should record lost status
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testMaybeUpdateRole_updateLosesAllowlist_revokesRoleAndRecordsLostStatus()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(false).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).removeRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
        // Update losing allowlist match should record lost status
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testMaybeUpdateRole_updateNoChange_maintainsRoleWithoutTransition()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        assertThat(callbackRun.get()).isTrue();
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testMaybeUpdateRole_update_nullAllowlistExistingHolder_keepsRole()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(null).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        assertThat(callbackRun.get()).isTrue();
    }

    @Test
    public void testMaybeUpdateRole_update_nullAllowlistNonHolder_doesNotGrant()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(null).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(Collections.emptyList());

        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        verify(mRoleManager, never()).removeRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
        assertThat(callbackRun.get()).isTrue();
    }

    @Test
    public void testMaybeUpdateRole_update_nullAllowlistExistingHolderNotCandidate_revokesRole()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(false);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(null).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor =
                ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        verify(mRoleManager).removeRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();
    }

    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_multiUser_independentTransitions()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0, 10});

        // User 0: allowlisted, was NOT role holder -> GAINS role
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(Collections.emptyList());

        // User 10: allowlisted, WAS role holder -> NO CHANGE
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(10));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(10)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));

        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor.forClass(Consumer.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);
        Runnable callback = () -> callbackRun.set(true);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, callback);

        // Verify role grant only for user 0
        verify(mRoleManager).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), eq(0), eq(UserHandle.of(0)), any(),
                consumerCaptor.capture());
        verify(mRoleManager, never()).addRoleHolderAsUser(eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME), anyInt(), eq(UserHandle.of(10)), any(),
                any());

        consumerCaptor.getValue().accept(true);
        assertThat(callbackRun.get()).isTrue();

        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testOnAllowlistStatusChanged_allowlisted_isCandidate_installed_grantsRole() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        clearInvocations(mRoleManager);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, true);

        verify(mRoleManager).addRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                eq(0),
                eq(mUserHandle0),
                any(),
                any());

        verify(mRoleManager).addRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                eq(0),
                eq(mUserHandle10),
                any(),
                any());

        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testOnAllowlistStatusChanged_allowlisted_signatureMismatch_doesNotGrantRole()
            throws Exception {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup currently installed package with signature MISMATCHED_CERT_DIGEST (different from
        // mAllowedPackage signature ALLOWLISTED_CERT_DIGEST) to mimic signature mismatch.
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, MISMATCHED_CERT_DIGEST);

        clearInvocations(mRoleManager);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);

        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    public void testOnAllowlistStatusChanged_allowlisted_isNotCandidate_doesNotGrantRole()
            throws Exception {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        AndroidPackageInternal pkg = mock(AndroidPackageInternal.class);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(false);
        PackageStateInternal packageState = mock(PackageStateInternal.class);
        when(packageState.getPkg()).thenReturn(pkg);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(mComputer.getPackageStateInternal(eq(ALLOWED_PACKAGE_NAME))).thenReturn(packageState);

        clearInvocations(mRoleManager);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);

        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    public void testOnAllowlistStatusChanged_allowlisted_isCandidate_grantsOnlyInstalledUser()
            throws Exception {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        PackageStateInternal packageState = mComputer.getPackageStateInternal(
                ALLOWED_PACKAGE_NAME);
        PackageUserStateInternal userState0 = mock(PackageUserStateInternal.class);
        doReturn(true).when(userState0).isInstalled();
        doReturn(userState0).when(packageState).getUserStateOrDefault(0);

        PackageUserStateInternal userState10 = mock(PackageUserStateInternal.class);
        doReturn(false).when(userState10).isInstalled();
        doReturn(userState10).when(packageState).getUserStateOrDefault(10);

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        clearInvocations(mRoleManager);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, true);

        verify(mRoleManager).addRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                eq(0),
                eq(mUserHandle0),
                any(),
                any());

        verify(mRoleManager, never()).addRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                anyInt(),
                eq(mUserHandle10),
                any(),
                any());
    }

    @Test
    public void testOnAllowlistStatusChanged_disallowlisted_holdsRole_revokesRole() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        List<String> holders0 = new ArrayList<>();
        holders0.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders0);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle10))
                .thenReturn(new ArrayList<>());

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);

        verify(mRoleManager).removeRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                eq(0),
                eq(mUserHandle0),
                any(),
                any());

        verify(mRoleManager, never()).removeRoleHolderAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE),
                eq(ALLOWED_PACKAGE_NAME),
                anyInt(),
                eq(mUserHandle10),
                any(),
                any());

        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testOnAllowlistStatusChanged_disallowlisted_signatureMismatch_doesNotRevokeRole()
            throws Exception {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup currently installed package with signature MISMATCHED_CERT_DIGEST (different from
        // mAllowedPackage signature ALLOWLISTED_CERT_DIGEST) to mimic signature mismatch.
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, MISMATCHED_CERT_DIGEST);

        List<String> holders0 = new ArrayList<>();
        holders0.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders0);

        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);

        verify(mRoleManager, never()).removeRoleHolderAsUser(
                any(),
                any(),
                anyInt(),
                any(),
                any(),
                any());
    }

    @Test
    public void testStatusGetters_initialState_returnsFalse() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        // Before any allowlist updates or role changes occur, status getters must report false.
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testStatusGetters_grantRoleFailure_doesNotChangeGainedStatus() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Simulate a role grant failure from RoleManager.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(false);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // When allowlist update triggers a role grant attempt that fails, status should
        // remain false.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testStatusGetters_grantRoleSuccess_updatesGainedStatus() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Simulate a successful role grant from RoleManager.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // When a package successfully gains the role due to allowlist update, gained status
        // becomes true.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testStatusGetters_gainedThenLost_returnsFalse() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // First, grant the role successfully so the package is tracked in gained status.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        // Simulate that the package now holds the role after being granted.
        List<String> holders = new ArrayList<>();
        holders.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders);

        // Simulate a successful role revocation when the package is disallowlisted.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // When revocation succeeds, gained status is cleared, and since it was previously gained,
        // lost status is not added (no net change).
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testStatusGetters_lostWithoutGaining_updatesLostStatus() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Simulate that the package holds the role initially (without gaining it in this session).
        List<String> holders = new ArrayList<>();
        holders.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders);

        // Simulate a successful role revocation.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // When a package holding the role loses it, lost status becomes true.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testStatusGetters_loss_withoutInstallPackagesOp_returnsLossNoPermission()
            throws Exception {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        when(mRoleManager.getRoleHoldersAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(Collections.singletonList(ALLOWED_PACKAGE_NAME));

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // Disallowlist triggers role revocation and marks package as lost
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);

        // When install is disabled by external sources policy (e.g. no permission)
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(true);

        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS_NO_PERMISSION);

        // When install is allowed by external sources policy (has permission)
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testStatusGetters_lostThenGained_returnsFalse() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Simulate that the package holds the role initially.
        List<String> holders = new ArrayList<>();
        holders.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders);

        // Simulate successful revocation and grant.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // 1. Package loses role -> lost status is true.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // Simulate that the package no longer holds the role.
        holders.clear();
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders);

        // 2. Package gains role back -> no net change, both statuses become false.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testStatusGetters_multiUser_correctTracking() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup: Package holds role on User 0 but NOT User 10.
        List<String> holders0 = new ArrayList<>();
        holders0.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle0))
                .thenReturn(holders0);

        List<String> holders10 = new ArrayList<>();
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle10))
                .thenReturn(holders10);

        // Simulate successful revocation and grant for all users.
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());

        // 1. Package loses role -> lost status is true for User 0, false for User 10.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, false);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, false);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle10.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);

        // Simulate that the package no longer holds the role on User 0.
        holders0.clear();

        // 2. Package gains role back on both users.
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, true);

        // For User 0: gained status cancels out with lost status -> both false.
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);

        // For User 10: new gain -> gained status is true.
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle10.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testOnUserUnlocked_flagDisabled_returnsEarly() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.onUserUnlocked(10);
        verify(mConnector, never()).onUserUnlocked(anyInt());
    }

    @Test
    public void testOnUserUnlocked_beforeDelayInitializeCompleted_waitsUntilDelay() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // User 0 unlocks before delayed initialization has completed: recorded as unlocked,
        // but connector is not yet notified.
        controller.onUserUnlocked(0);
        verify(mConnector, never()).onUserUnlocked(anyInt());

        // Delayed initialization completes: controller initializes unlocked users by notifying
        // connector.
        runnableCaptor.getValue().run();
        verify(mConnector).onUserUnlocked(0);
    }

    @Test
    public void testOnUserUnlocked_afterDelayInitializeCompleted_initializesImmediately() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());

        UserManager userManager = mContext.getSystemService(UserManager.class);
        when(userManager.isUserUnlocked(10)).thenReturn(false);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{10});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // Delayed initialization completes while user 10 is still locked: connector is not
        // notified.
        runnableCaptor.getValue().run();
        verify(mConnector, never()).onUserUnlocked(anyInt());

        // User 10 unlocks after delayed initialization has completed: connector is notified
        // immediately.
        controller.onUserUnlocked(10);
        verify(mConnector).onUserUnlocked(10);
    }

    @Test
    public void testMultiUser_mixedUnlockTiming() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());

        UserManager userManager = mContext.getSystemService(UserManager.class);
        when(userManager.isUserUnlocked(0)).thenReturn(true);
        when(userManager.isUserUnlocked(10)).thenReturn(false);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // Delay duration elapses: User 0 is unlocked, User 10 is still locked
        runnableCaptor.getValue().run();
        verify(mConnector).onUserUnlocked(0);
        verify(mConnector, never()).onUserUnlocked(10);

        // Later, User 10 unlocks
        controller.onUserUnlocked(10);
        verify(mConnector).onUserUnlocked(10);
    }

    @Test
    public void testInitialize_nullUserManager_handledSafely() {
        when(mContext.getSystemService(UserManager.class)).thenReturn(null);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // When delay runnable executes, nothing crashes and mListener is registered
        runnableCaptor.getValue().run();
        verify(mConnector).addListener(any(), any());
    }

    @Test
    public void testOnDelayedInitialize_duplicateTrigger_returnsEarly() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // First trigger initializes user
        runnableCaptor.getValue().run();
        verify(mConnector, times(1)).onUserUnlocked(0);

        // Second trigger should return early without re-initializing
        runnableCaptor.getValue().run();
        verify(mConnector, times(1)).onUserUnlocked(0);
    }

    @Test
    public void testOnUserUnlocked_duplicateUnlock_doesNotReinitializeUser() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());
        UserManager userManager = mContext.getSystemService(UserManager.class);
        when(userManager.isUserUnlocked(10)).thenReturn(false);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{10});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());
        runnableCaptor.getValue().run();

        // First unlock initializes user 10
        controller.onUserUnlocked(10);
        verify(mConnector, times(1)).onUserUnlocked(10);

        // Duplicate unlock does not re-initialize user 10
        controller.onUserUnlocked(10);
        verify(mConnector, times(1)).onUserUnlocked(10);
    }

    @Test
    public void testOnUserRemoved_beforeDelayInitCompleted_cleansUpWithoutNotifyingConnector() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // User removed before delayed initialization has completed
        controller.onUserRemoved(0);
        verify(mConnector, never()).onUserRemoved(anyInt());

        // Delayed initialization later completes: user 0 was removed so
        // connector.onUserUnlocked(0) is not called
        runnableCaptor.getValue().run();
        verify(mConnector, never()).onUserUnlocked(0);
    }

    @Test
    public void testOnDelayedInitialize_userRemovedDuringLoop_skipsInitializeUser() {
        doReturn(true).when(mHandler).postDelayed(any(Runnable.class), anyLong());
        UserManager userManager = mContext.getSystemService(UserManager.class);
        when(userManager.isUserUnlocked(0)).thenReturn(true);
        when(userManager.isUserUnlocked(10)).thenReturn(true);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());

        // When user 0 is being initialized, simulate concurrent removal of user 10
        doAnswer(invocation -> {
            controller.onUserRemoved(10);
            return null;
        }).when(mConnector).onUserUnlocked(0);

        // Run delayed initialization: processes user 0, then tries user 10
        runnableCaptor.getValue().run();

        // User 0 was initialized
        verify(mConnector).onUserUnlocked(0);
        // User 10 was removed concurrently, so it should not be initialized
        verify(mConnector, never()).onUserUnlocked(10);
        // User 10 removal was forwarded to connector
        verify(mConnector).onUserRemoved(10);
    }

    @Test
    public void testOnUserRemoved_flagDisabled_returnsEarly() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.onUserRemoved(10);
        verify(mConnector, never()).onUserRemoved(anyInt());
    }

    @Test
    public void testOnUserRemoved_flagEnabled_notifiesConnectorAndClearsState() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        controller.onUserRemoved(0);
        verify(mConnector).onUserRemoved(0);
    }

    @Test
    public void testOnUserRemoved_notifiesPendingCallbacksWithFailure() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), eq(60000L));
        runnableCaptor.getValue().run();

        RemoteCallback callback = mock(RemoteCallback.class);
        doNothing().when(mConnector).retryQueryAllowlist(anyInt());
        controller.retryQueryAllowlist(0, callback);

        controller.onUserRemoved(0);
        verify(mConnector).onUserRemoved(0);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT)).isFalse();
    }

    @Test
    public void testClearRegisteredAppStoreTransitionState() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup gained status for User 0
        mockAddRoleHolderSuccess();

        // Trigger allowlist gain
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        // Clear the state
        controller.clearRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier());

        // Verify it is cleared
        assertThat(controller.getRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, mUserHandle0.getIdentifier()))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testClearRegisteredAppStoreTransitionState_multiUser_doesNotClearOtherUser() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        mockAddRoleHolderSuccess();

        // Trigger allowlist gain for both user 0 and user 10
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, true);

        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        // Clear the state for User 0
        controller.clearRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0);

        // Verify it is cleared for User 0 but NOT for User 10
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    /**
     * Verifies that clearRegisteredAppStoreTransitionState with an array of user IDs
     * clears the cached transition status for all specified users (both gained and lost status).
     */
    @Test
    public void testClearRegisteredAppStoreTransitionState_multipleUserIds_clearsAllSpecifiedUsers(
            ) {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup:
        // User 0: Package gains role
        mockAddRoleHolderSuccess();
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);

        // User 10: Package loses role (setup initial holder then revoke)
        List<String> holders10 = new ArrayList<>();
        holders10.add(ALLOWED_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, mUserHandle10))
                .thenReturn(holders10);
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 10, false);

        // Verify initial transition states prior to clearing
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // Action: Clear transition state for both User 0 and User 10 simultaneously
        controller.clearRegisteredAppStoreTransitionState(
                ALLOWED_PACKAGE_NAME, new int[]{0, 10});

        // Assertion: State is cleared for both users
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    /**
     * Verifies that when the registeredAppStore flag is disabled,
     * clearRegisteredAppStoreTransitionState returns early and does not mutate internal state.
     */
    @Test
    public void testClearRegisteredAppStoreTransitionState_flagDisabled_doesNotClearState() {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        verify(mConnector).addListener(listenerCaptor.capture(), any());

        // Setup: Package gains transition status for User 0
        mockAddRoleHolderSuccess();
        listenerCaptor.getValue().onAllowlistStatusChanged(mAllowedPackage, 0, true);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        // Action: Disable feature flag and attempt to clear transition state
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        controller.clearRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0);

        // Assertion: Re-enable flag and verify status was NOT cleared
        ExtendedMockito.doReturn(true).when(Flags::registeredAppStore);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testRetryQueryAllowlist_delegatesToConnector() {
        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);
        RemoteCallback callback = mock(RemoteCallback.class);

        controller.initialize(new int[]{0});
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), eq(60000L));
        runnableCaptor.getValue().run();

        controller.retryQueryAllowlist(0, callback);
        verify(connector).retryQueryAllowlist(0);
    }

    @Test
    public void testRetryQueryAllowlist_notInitialized_returnsSuccessFalse() {
        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);
        RemoteCallback callback = mock(RemoteCallback.class);

        controller.retryQueryAllowlist(0, callback);
        verify(connector, never()).retryQueryAllowlist(anyInt());

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT))
                .isFalse();
        assertThat(bundleCaptor.getValue().getBoolean(
                RegisteredAppStoreController.EXTRA_INITIALIZATION_PENDING))
                .isTrue();
    }

    @Test
    public void testRetryQueryAllowlist_onQueryComplete_notifiesRemoteCallback() {
        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);

        controller.initialize(new int[]{0});
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), eq(60000L));
        runnableCaptor.getValue().run();

        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        verify(connector).addListener(listenerCaptor.capture(), any());
        RegisteredAppStoreAllowlistConnector.Listener listener = listenerCaptor.getValue();

        RemoteCallback callback = mock(RemoteCallback.class);
        controller.retryQueryAllowlist(0, callback);

        listener.onQueryComplete(0, true);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT))
                .isTrue();
        assertThat(bundleCaptor.getValue().getBoolean(
                RegisteredAppStoreController.EXTRA_INITIALIZATION_PENDING, false))
                .isFalse();
    }

    @Test
    public void testRetryQueryAllowlist_userAll_aggregatesCallbacks() {
        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);

        controller.initialize(new int[]{0, 10});
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), eq(60000L));
        runnableCaptor.getValue().run();

        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        verify(connector).addListener(listenerCaptor.capture(), any());
        RegisteredAppStoreAllowlistConnector.Listener listener = listenerCaptor.getValue();

        RemoteCallback callback = mock(RemoteCallback.class);
        controller.retryQueryAllowlist(UserHandle.USER_ALL, callback);

        verify(connector).retryQueryAllowlist(0);
        verify(connector).retryQueryAllowlist(10);

        // First user query completes - callback should NOT be notified yet.
        listener.onQueryComplete(0, true);
        verify(callback, never()).sendResult(any());

        // Second user query completes - callback should now be notified once.
        listener.onQueryComplete(10, true);
        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT))
                .isTrue();
    }

    @Test
    public void testRetryQueryAllowlist_userAll_whenNoUnlockedUsers_succeedsImmediately() {
        UserManager userManager = mContext.getSystemService(UserManager.class);
        when(userManager.isUserUnlocked(anyInt())).thenReturn(false);

        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), anyLong());
        runnableCaptor.getValue().run();

        RemoteCallback callback = mock(RemoteCallback.class);
        controller.retryQueryAllowlist(UserHandle.USER_ALL, callback);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT)).isTrue();
        verify(connector, never()).retryQueryAllowlist(anyInt());
    }

    /**
     * Verifies that getter methods return null, empty list, or NO_CHANGE status when the
     * registeredAppStore flag is disabled.
     */
    @Test
    public void testGetters_flagDisabled_returnsDefaultValues() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);

        // Expect null info when flag is disabled
        assertThat(controller.getRegisteredAppStoreInfo(ALLOWED_PACKAGE_NAME, 0)).isNull();

        // Expect empty list when flag is disabled
        assertThat(controller.getRegisteredAppStores(0)).isEmpty();

        // Expect NO_CHANGE state when flag is disabled
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    /**
     * Verifies that maybeUpdateRegisteredAppStoreRole executes the callback immediately
     * without calling RoleManager when the registeredAppStore flag is disabled.
     */
    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_flagDisabled_executesCallback() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);

        InstallRequest request = mock(InstallRequest.class);
        AtomicBoolean callbackRun = new AtomicBoolean(false);

        controller.maybeUpdateRegisteredAppStoreRole(
                request, Runnable::run, () -> callbackRun.set(true));

        assertThat(callbackRun.get()).isTrue();
        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
    }

    /**
     * Verifies that maybeUpdateRegisteredAppStoreRole executes the callback immediately
     * without granting roles when the package is candidate but not allowlisted for any new user.
     */
    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_notAllowlisted_executesCallback()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(DISALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mDisallowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        when(request.getNewUsers()).thenReturn(new int[]{0});

        doReturn(false).when(mConnector).isAllowlisted(
                eq(DISALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));

        AtomicBoolean callbackRun = new AtomicBoolean(false);
        controller.maybeUpdateRegisteredAppStoreRole(
                request, Runnable::run, () -> callbackRun.set(true));

        assertThat(callbackRun.get()).isTrue();
        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
    }

    /**
     * Verifies that maybeUpdateRegisteredAppStoreRole executes the callback immediately
     * without granting roles on fresh install when the allowlist state is uninitialized (null).
     */
    @Test
    public void testMaybeUpdateRegisteredAppStoreRole_freshInstall_nullAllowlist_doesNotGrant()
            throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(false);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});

        doReturn(null).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));

        AtomicBoolean callbackRun = new AtomicBoolean(false);
        controller.maybeUpdateRegisteredAppStoreRole(
                request, Runnable::run, () -> callbackRun.set(true));

        assertThat(callbackRun.get()).isTrue();
        verify(mRoleManager, never()).addRoleHolderAsUser(
                any(), any(), anyInt(), any(), any(), any());
    }

    /**
     * Verifies that retryQueryAllowlist sends a result of false to the callback when the
     * feature flag is disabled.
     */
    @Test
    public void testRetryQueryAllowlist_flagDisabled_returnsFalse() {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        RemoteCallback callback = mock(RemoteCallback.class);

        controller.retryQueryAllowlist(0, callback);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT)).isFalse();
    }

    /**
     * Verifies that when querying allowlist for USER_ALL, if any user's query fails,
     * the aggregated callback sends a false result.
     */
    @Test
    public void testRetryQueryAllowlist_userAll_oneUserFails_returnsFalse() {
        RegisteredAppStoreAllowlistConnector connector =
                mock(RegisteredAppStoreAllowlistConnector.class);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, connector, mSnapshotSupplier);

        controller.initialize(new int[]{0, 10});
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandler).postDelayed(runnableCaptor.capture(), eq(60000L));
        runnableCaptor.getValue().run();

        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> listenerCaptor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        verify(connector).addListener(listenerCaptor.capture(), any());
        RegisteredAppStoreAllowlistConnector.Listener listener = listenerCaptor.getValue();

        RemoteCallback callback = mock(RemoteCallback.class);
        controller.retryQueryAllowlist(UserHandle.USER_ALL, callback);

        // User 0 succeeds, User 10 fails
        listener.onQueryComplete(0, true);
        listener.onQueryComplete(10, false);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).sendResult(bundleCaptor.capture());
        assertThat(bundleCaptor.getValue().getBoolean(Intent.EXTRA_RETURN_RESULT)).isFalse();
    }

    @Test
    public void testStatusLoss_withActiveInstalls_grantsRequestInstallPackagesAppOp() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();
        setupInstalledApp("com.example.app", ALLOWED_PACKAGE_NAME, 0);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        verify(mAppOpsManager).setMode(
                AppOpsManager.OP_REQUEST_INSTALL_PACKAGES,
                10001,
                ALLOWED_PACKAGE_NAME,
                AppOpsManager.MODE_ALLOWED);
    }

    @Test
    public void testStatusLoss_withoutActiveInstalls_doesNotGrantAppOp() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        triggerAllowlistChange(mAllowedPackage, 0, false);

        verify(mAppOpsManager, never()).setMode(
                eq(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES),
                anyInt(),
                any(),
                anyInt());
    }

    @Test
    public void testStatusLoss_multiUser_grantsOnlyForUserWithActiveInstalls() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRoleHolders(10, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // "com.example.app" is installed on User 0 by ALLOWED_PACKAGE_NAME, but NOT on User 10
        PackageStateInternal appState = setupMockInstalledApp(
                "com.example.app", ALLOWED_PACKAGE_NAME, 0, true);
        PackageUserStateInternal userState10 = mock(PackageUserStateInternal.class);
        when(userState10.isInstalled()).thenReturn(false);
        when(appState.getUserStateOrDefault(10)).thenReturn(userState10);
        mCurrentPackageStates.put("com.example.app", appState);

        triggerAllowlistChange(mAllowedPackage, 0, false);
        triggerAllowlistChange(mAllowedPackage, 10, false);

        // User 0 gets granted
        verify(mAppOpsManager).setMode(
                AppOpsManager.OP_REQUEST_INSTALL_PACKAGES,
                10001,
                ALLOWED_PACKAGE_NAME,
                AppOpsManager.MODE_ALLOWED);

        // User 10 does NOT get granted
        verify(mAppOpsManager, never()).setMode(
                eq(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES),
                eq(1010001),
                eq(ALLOWED_PACKAGE_NAME),
                anyInt());
    }

    @Test
    public void testStatusLoss_withOnlySelfInstalled_doesNotCountAsActiveInstall() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // The store is its own installer (e.g. self-update), but no other apps installed
        PackageStateInternal rasState = mCurrentPackageStates.get(ALLOWED_PACKAGE_NAME);
        InstallSource selfInstallSource = InstallSource.create(
                null, null, ALLOWED_PACKAGE_NAME, -1, -1, null, null, null, 0);
        doReturn(selfInstallSource).when(rasState).getInstallSource();

        triggerAllowlistChange(mAllowedPackage, 0, false);

        verify(mAppOpsManager, never()).setMode(
                eq(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES),
                anyInt(),
                any(),
                anyInt());
    }

    @Test
    public void testStatusLoss_withActiveInstalls_manifestMissingPermission_doesNotGrant() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // Store did NOT request REQUEST_INSTALL_PACKAGES in manifest
        PackageStateInternal rasState = mCurrentPackageStates.get(ALLOWED_PACKAGE_NAME);
        AndroidPackage pkg = rasState.getPkg();
        doReturn(Collections.emptySet()).when(pkg).getRequestedPermissions();

        setupInstalledApp("com.example.app", ALLOWED_PACKAGE_NAME, 0);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        verify(mAppOpsManager, never()).setMode(
                eq(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES),
                anyInt(),
                any(),
                anyInt());
    }

    @Test
    public void testStatusLoss_withActiveInstalls_alreadyAllowed_doesNotSetModeAgain() {
        createAndInitController(0, 10);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // Store already has OP_REQUEST_INSTALL_PACKAGES as MODE_ALLOWED
        when(mAppOpsManager.unsafeCheckOpRawNoThrow(
                eq(AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES),
                anyInt(),
                eq(ALLOWED_PACKAGE_NAME))).thenReturn(AppOpsManager.MODE_ALLOWED);

        setupInstalledApp("com.example.app", ALLOWED_PACKAGE_NAME, 0);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        verify(mAppOpsManager, never()).setMode(
                eq(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES),
                anyInt(),
                any(),
                anyInt());
    }

    private PackageStateInternal setupMockInstalledApp(
            String packageName, String installerPackageName, int userId, boolean isInstalled) {
        PackageStateInternal packageState = mock(PackageStateInternal.class);
        when(packageState.getPackageName()).thenReturn(packageName);
        InstallSource installSource = InstallSource.create(
                null, null, installerPackageName, -1, -1, null, null, null, 0);
        when(packageState.getInstallSource()).thenReturn(installSource);

        PackageUserStateInternal userState = mock(PackageUserStateInternal.class);
        when(userState.isInstalled()).thenReturn(isInstalled);
        when(packageState.getUserStateOrDefault(eq(userId))).thenReturn(userState);

        when(mComputer.getPackageStateInternal(eq(packageName))).thenReturn(packageState);
        return packageState;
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

    private void mockAddRoleHolderSuccess() {
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    public void testIsSameRegisteredAppStore_matchingStoreAndSignature_returnsTrue()
            throws Exception {
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, ALLOWLISTED_CERT_DIGEST);
        PackageStateInternal ps = mComputer.getPackageStateInternal(ALLOWED_PACKAGE_NAME);
        doReturn(10100).when(ps).getAppId();
        final int uid = UserHandle.getUid(10, 10100);
        when(mComputer.checkUidPermission(
                eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                eq(uid))).thenReturn(PackageManager.PERMISSION_GRANTED);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME, uid))
                .isTrue();
    }

    @Test
    public void testIsSameRegisteredAppStore_signatureMismatch_returnsFalse() throws Exception {
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, MISMATCHED_CERT_DIGEST);
        PackageStateInternal ps = mComputer.getPackageStateInternal(ALLOWED_PACKAGE_NAME);
        doReturn(10100).when(ps).getAppId();
        final int uid = UserHandle.getUid(10, 10100);
        when(mComputer.checkUidPermission(
                eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                eq(uid))).thenReturn(PackageManager.PERMISSION_GRANTED);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME, uid))
                .isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_permissionNotGranted_returnsFalse() throws Exception {
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, ALLOWLISTED_CERT_DIGEST);
        PackageStateInternal ps = mComputer.getPackageStateInternal(ALLOWED_PACKAGE_NAME);
        doReturn(10100).when(ps).getAppId();
        final int uid = UserHandle.getUid(10, 10100);
        when(mComputer.checkUidPermission(
                eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                eq(uid))).thenReturn(PackageManager.PERMISSION_DENIED);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME, uid))
                .isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_uidMismatch_returnsFalse() throws Exception {
        setupMockPackageInfo(ALLOWED_PACKAGE_NAME, ALLOWLISTED_CERT_DIGEST);
        PackageStateInternal ps = mComputer.getPackageStateInternal(ALLOWED_PACKAGE_NAME);
        doReturn(10100).when(ps).getAppId();
        final int differentUid = UserHandle.getUid(0, 10200);

        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME,
                differentUid)).isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_packageNameMismatch_returnsFalse() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, DISALLOWED_PACKAGE_NAME,
                10100)).isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_nullPackageName_returnsFalse() {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, null, 10100)).isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_packageNotInstalled_returnsFalse() {
        when(mComputer.getPackageStateInternal(eq(ALLOWED_PACKAGE_NAME))).thenReturn(null);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME,
                10100)).isFalse();
    }

    @Test
    public void testIsSameRegisteredAppStore_flagDisabled_returnsFalse() throws Exception {
        ExtendedMockito.doReturn(false).when(Flags::registeredAppStore);
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        assertThat(controller.isSameRegisteredAppStore(mAllowedPackage, ALLOWED_PACKAGE_NAME,
                10100)).isFalse();
    }

    @Test
    public void testTransitionStatus_statusLoss_persistsAcrossReboot() {
        RegisteredAppStoreController controller = createAndInitController(0);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // 1. Package loses status on allowlist removal
        triggerAllowlistChange(mAllowedPackage, 0, false);

        // Verify status loss before reboot
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // 2. Simulate REBOOT: create a new controller instance without re-triggering the event
        RegisteredAppStoreController rebootedController = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        rebootedController.initialize(new int[]{0});

        // 3. Status loss MUST persist across reboot
        assertThat(rebootedController.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testTransitionStatus_clear_persistsAcrossReboot() {
        RegisteredAppStoreController controller = createAndInitController(0);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();

        // 1. Package loses status
        triggerAllowlistChange(mAllowedPackage, 0, false);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // 2. User dismisses the dialog (clearing transition status)
        controller.clearRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);

        // 3. Simulate REBOOT
        RegisteredAppStoreController rebootedController = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        rebootedController.initialize(new int[]{0});

        // 4. Status must remain cleared (NO_CHANGE) after reboot
        assertThat(rebootedController.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    @Test
    public void testGetTransitionState_regionNotSupported_returnsNoChangeForGain() {
        RegisteredAppStoreController controller = createAndInitController(0);

        mPackageUserTransitionStates.put(
                Pair.create(ALLOWED_PACKAGE_NAME, 0),
                PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        // When region is not supported, getRegisteredAppStoreTransitionState must return NO_CHANGE
        doReturn(false).when(mConnector).isRegionSupported(0);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);

        // When region is supported, it returns the recorded GAIN status
        doReturn(true).when(mConnector).isRegionSupported(0);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
    }

    @Test
    public void testGetTransitionState_regionNotSupported_returnsNoChangeForLoss() {
        RegisteredAppStoreController controller = createAndInitController(0);

        mPackageUserTransitionStates.put(
                Pair.create(ALLOWED_PACKAGE_NAME, 0),
                PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // When region is not supported, getRegisteredAppStoreTransitionState must return NO_CHANGE
        doReturn(false).when(mConnector).isRegionSupported(0);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);

        // When region is supported, it returns the recorded LOSS status
        doReturn(true).when(mConnector).isRegionSupported(0);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testGetTransitionState_multiUser_independentRegionSupport() {
        RegisteredAppStoreController controller = createAndInitController(0, 10);

        mPackageUserTransitionStates.put(
                Pair.create(ALLOWED_PACKAGE_NAME, 0),
                PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);
        mPackageUserTransitionStates.put(
                Pair.create(ALLOWED_PACKAGE_NAME, 10),
                PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);

        // User 0: region unsupported -> NO_CHANGE
        doReturn(false).when(mConnector).isRegionSupported(0);
        // User 10: region supported -> LOSS
        doReturn(true).when(mConnector).isRegionSupported(10);

        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 0))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
        assertThat(controller.getRegisteredAppStoreTransitionState(ALLOWED_PACKAGE_NAME, 10))
                .isEqualTo(PackageManager.REGISTERED_APP_STORE_STATUS_LOSS);
    }

    @Test
    public void testMetricsLogging_gainStatus() {
        createAndInitController(0);
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
        doReturn(true).when(mConnector).isRegionSupported(0);

        triggerAllowlistChange(mAllowedPackage, 0, true);

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(true),  // is_gained_status
                eq(false), // is_lost_status_with_installs
                eq(false), // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__ALLOWLIST_CHANGED),
                eq(true),  // has_installed_apps (hasInstallOp)
                eq(true)   // is_region_supported
        ));
    }

    @Test
    public void testMetricsLogging_lossStatus_withInstalls() {
        createAndInitController(0);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();
        setupInstalledApp("com.example.app", ALLOWED_PACKAGE_NAME, 0);
        doReturn(true).when(mConnector).isRegionSupported(0);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(false), // is_gained_status
                eq(true),  // is_lost_status_with_installs
                eq(false), // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__ALLOWLIST_CHANGED),
                eq(true),  // has_installed_apps (hasInstallOp)
                eq(true)   // is_region_supported
        ));
    }

    @Test
    public void testMetricsLogging_lossStatus_withoutInstalls_regionUnsupported() {
        createAndInitController(0);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();
        doReturn(false).when(mConnector).isRegionSupported(0);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(true);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(false), // is_gained_status
                eq(false), // is_lost_status_with_installs
                eq(true),  // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__ALLOWLIST_CHANGED),
                eq(false), // has_installed_apps (hasInstallOp)
                eq(false)  // is_region_supported
        ));
    }

    @Test
    public void testMetricsLogging_lossStatus_capabilityChanged() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(false);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(List.of(ALLOWED_PACKAGE_NAME));
        mockRemoveRoleHolderSuccess();
        doReturn(true).when(mConnector).isRegionSupported(0);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, () -> {});

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(false), // is_gained_status
                eq(true),  // is_lost_status_with_installs
                eq(false), // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__CAPABILITY_CHANGED),
                eq(true),  // has_installed_apps (hasInstallOp)
                eq(true)   // is_region_supported
        ));
    }

    @Test
    public void testMetricsLogging_gainStatus_capabilityChanged() throws Exception {
        RegisteredAppStoreController controller = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        controller.initialize(new int[]{0, 10});
        clearInvocations(mRoleManager);

        InstallRequest request = mock(InstallRequest.class);
        AndroidPackage pkg = mock(AndroidPackage.class);
        when(request.getPkg()).thenReturn(pkg);
        when(request.isInstallReplace()).thenReturn(true);
        when(pkg.isRegisteredAppStoreCandidate()).thenReturn(true);
        when(pkg.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        SigningDetails signingDetails = mockSigningDetails(mAllowedPackage);
        when(pkg.getSigningDetails()).thenReturn(signingDetails);
        PackageSetting packageState = mock(PackageSetting.class);
        when(packageState.getPackageName()).thenReturn(ALLOWED_PACKAGE_NAME);
        when(packageState.getSigningDetails()).thenReturn(signingDetails);
        when(request.getScannedPackageSetting()).thenReturn(packageState);
        when(request.getNewUsers()).thenReturn(new int[]{0});
        doReturn(true).when(mConnector).isAllowlisted(
                eq(ALLOWED_PACKAGE_NAME), any(), any(), any(), eq(0));
        when(mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, UserHandle.of(0)))
                .thenReturn(Collections.emptyList());
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).addRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
        doReturn(true).when(mConnector).isRegionSupported(0);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        controller.maybeUpdateRegisteredAppStoreRole(request, Runnable::run, () -> {});

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(true),  // is_gained_status
                eq(false), // is_lost_status_with_installs
                eq(false), // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__CAPABILITY_CHANGED),
                eq(true),  // has_installed_apps (hasInstallOp)
                eq(true)   // is_region_supported
        ));
    }

    @Test
    public void testMetricsLogging_cancelsOut_noChangeStatus() {
        createAndInitController(0);
        mockRoleHolders(0, ALLOWED_PACKAGE_NAME);
        mockRemoveRoleHolderSuccess();
        doReturn(true).when(mConnector).isRegionSupported(0);
        when(mComputer.isInstallDisabledByExternalSourcesPolicy(eq(ALLOWED_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        // Pre-set transition state to GAIN
        mPackageUserTransitionStates.put(
                Pair.create(ALLOWED_PACKAGE_NAME, 0),
                PackageManager.REGISTERED_APP_STORE_STATUS_GAIN);

        triggerAllowlistChange(mAllowedPackage, 0, false);

        // State change event logs loss even if net stored transition state is NO_CHANGE
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED),
                eq(10001),
                eq(false), // is_gained_status
                eq(true),  // is_lost_status_with_installs
                eq(false), // is_lost_status_without_installs
                eq(FrameworkStatsLog
                        .REGISTERED_APP_STORE_STATE_CHANGED__REASON__ALLOWLIST_CHANGED),
                eq(true),  // has_installed_apps (hasInstallOp)
                eq(true)   // is_region_supported
        ));
    }

    private RegisteredAppStoreController createAndInitController(int... userIds) {
        ArgumentCaptor<RegisteredAppStoreAllowlistConnector.Listener> captor =
                ArgumentCaptor.forClass(RegisteredAppStoreAllowlistConnector.Listener.class);
        mController = new RegisteredAppStoreController(
                mContext, mHandler, mConnector, mSnapshotSupplier);
        mController.initialize(userIds.length == 0 ? new int[]{0, 10} : userIds);
        verify(mConnector).addListener(captor.capture(), any());
        mListener = captor.getValue();
        return mController;
    }

    private void triggerAllowlistChange(SignedPackage pkg, int userId, boolean allowlisted) {
        mListener.onAllowlistStatusChanged(pkg, userId, allowlisted);
    }

    private void mockRoleHolders(int userId, String... packageNames) {
        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_REGISTERED_APP_STORE), eq(UserHandle.of(userId))))
                .thenReturn(new ArrayList<>(Arrays.asList(packageNames)));
    }

    private void mockRemoveRoleHolderSuccess() {
        doAnswer(invocation -> {
            Consumer<Boolean> consumer = invocation.getArgument(5);
            consumer.accept(true);
            return null;
        }).when(mRoleManager).removeRoleHolderAsUser(any(), any(), anyInt(), any(), any(), any());
    }

    private void setupInstalledApp(String appPackage, String installerPackage, int userId) {
        PackageStateInternal appState = setupMockInstalledApp(
                appPackage, installerPackage, userId, true);
        mCurrentPackageStates.put(appPackage, appState);
    }
}

