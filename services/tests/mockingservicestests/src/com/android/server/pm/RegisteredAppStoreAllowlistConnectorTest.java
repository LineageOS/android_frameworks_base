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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.content.Context;
import android.content.pm.PackageInstaller;
import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningDetails;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.platform.test.annotations.Presubmit;
import android.util.PackageUtils;
import android.util.Pair;
import android.util.SparseArray;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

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
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Unit tests for {@link RegisteredAppStoreAllowlistConnector}.
 *
 * Run as:
 * atest FrameworksMockingServicesTests:com.android.server.pm.\
 *         RegisteredAppStoreAllowlistConnectorTest
 */
@Presubmit
@RunWith(JUnit4.class)
public class RegisteredAppStoreAllowlistConnectorTest {

    private static final String TEST_DEV_NAME_A = "Awesome Dev";
    private static final String TEST_STORE_URL_A = "https://awesome.store";
    private static final String TEST_DEV_NAME_B = "Awesome Dev B";
    private static final String TEST_STORE_URL_B = "https://awesome-b.store";

    @Mock
    private Context mContext;

    @Mock
    private AllowlistManager mAllowlistManager;

    // Spied/Mocked Handler for synchronous execution of posted runnables.
    private final Handler mHandler = mock(Handler.class);
    private final Executor mExecutor = Runnable::run;

    private final SignedPackage mPackageA =
            new SignedPackage("com.test.app.a", new byte[]{1, 2, 3});
    private final SignedPackage mPackageB =
            new SignedPackage("com.test.app.b", new byte[]{4, 5, 6});
    private final SignedPackage mPackageC =
            new SignedPackage("com.test.app.c", new byte[]{7, 8, 9});
    private final PackageInstaller.RegisteredAppStoreInfo mDefaultInfo =
            new PackageInstaller.RegisteredAppStoreInfo(
                    TEST_DEV_NAME_A, Uri.parse(TEST_STORE_URL_A));

    private MockitoSession mMockitoSession;
    private RegisteredAppStoreAllowlistConnector mConnector;
    private final SparseArray<AllowlistManager> mAllowlistManagersForUsers = new SparseArray<>();
    private final SparseArray<Consumer<AllowlistResponse>> mQueryCallbacksForUsers =
            new SparseArray<>();

    @Before
    public void setup() {
        mMockitoSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(PackageUtils.class, CALLS_REAL_METHODS)
                .mockStatic(PackageManagerServiceUtils.class, CALLS_REAL_METHODS)
                .startMocking();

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

        mAllowlistManagersForUsers.clear();
        mQueryCallbacksForUsers.clear();

        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(mAllowlistManager);

        doAnswer(queryInvocation -> {
            AllowlistRequest request = queryInvocation.getArgument(0);
            Consumer<AllowlistResponse> callback = queryInvocation.getArgument(2);
            int userId = 0;
            if (request != null && request.getData() != null) {
                android.os.UserHandle user = request.getData().getParcelable(
                        AllowlistManager.REQUEST_KEY_USER, android.os.UserHandle.class);
                if (user != null) {
                    userId = user.getIdentifier();
                }
            }
            mQueryCallbacksForUsers.put(userId, callback);
            mAllowlistManagersForUsers.put(userId, mAllowlistManager);
            if (callback != null) {
                callback.accept(new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS,
                        new Bundle()));
            }
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        doAnswer(listenerInvocation -> {
            AllowlistRequest request = listenerInvocation.getArgument(0);
            int userId = 0;
            if (request != null && request.getData() != null) {
                android.os.UserHandle user = request.getData().getParcelable(
                        AllowlistManager.REQUEST_KEY_USER, android.os.UserHandle.class);
                if (user != null) {
                    userId = user.getIdentifier();
                }
            }
            mAllowlistManagersForUsers.put(userId, mAllowlistManager);
            return null;
        }).when(mAllowlistManager).addOnAllowlistChangedListener(any(), any(), any());

        mConnector = new RegisteredAppStoreAllowlistConnector(mContext, mHandler);
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testInitialize_allowlistManagerBecomesAvailable() {
        when(mContext.getSystemService(AllowlistManager.class))
                .thenReturn(null)
                .thenReturn(mAllowlistManager);

        RegisteredAppStoreAllowlistConnector connector =
                new RegisteredAppStoreAllowlistConnector(mContext, mHandler);
        connector.initialize(new int[]{0});
        verify(mAllowlistManager, never()).addOnAllowlistChangedListener(any(), any(), any());

        connector.initialize(new int[]{0});
        verify(mAllowlistManager).addOnAllowlistChangedListener(any(), any(), any());
    }

    @Test
    public void testInitialize_initialQuery_updatesAllowlistedStores() {
        mConnector.initialize(new int[]{0});

        AllowlistManager manager = mAllowlistManagersForUsers.get(0);
        verify(manager).addOnAllowlistChangedListener(any(), any(), any());
        verify(manager).queryAllowlist(any(), any(), any());

        // Supply AllowlistResponse. Package A has metadata, but Package C does not.
        setAllowlistedStores(
                createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, TEST_STORE_URL_A, false),
                createPkgWithMetadata(mPackageC, null, null, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB), 0)).isFalse();
        assertThat(mConnector.isAllowlisted(
                mPackageC.getPackageName(), mockSigningDetails(mPackageC), 0)).isFalse();
    }

    @Test
    public void testInitialize_metadataMissingDeveloperName_ignored() {
        setAllowlistedStores(createPkgWithMetadata(mPackageA, null, TEST_STORE_URL_A, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
    }

    @Test
    public void testInitialize_metadataMissingStoreUrl_ignored() {
        setAllowlistedStores(createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, null, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
    }

    @Test
    public void testInitialize_queryException_caught() {
        // Initialize first to create the UserState and trigger the mock
        mConnector.initialize(new int[]{0});
        AllowlistManager manager = mAllowlistManagersForUsers.get(0);

        doThrow(new RuntimeException("Test Exception"))
                .when(manager).queryAllowlist(any(), any(), any());

        // Re-query (mock callback won't be saved, but exception will be thrown and caught)
        mConnector.onUserUnlocked(0);
    }

    @Test
    public void testInitialize_emptyAllowedPackagesOrMetadata() {
        setAllowlistedStores();

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
    }

    @Test
    public void testConstructor_nullAllowlistManager() {
        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(null);
        RegisteredAppStoreAllowlistConnector connector =
                new RegisteredAppStoreAllowlistConnector(mContext, mHandler);
        connector.initialize(new int[]{0});
        verify(mAllowlistManager, never()).addOnAllowlistChangedListener(any(), any(), any());
    }

    @Test
    public void testGetRegisteredAppStoreInfo_returnsCorrectMetadata() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();
        PackageInstaller.RegisteredAppStoreInfo retrieved =
                mConnector.getRegisteredAppStoreInfo(mPackageA.getPackageName(), 0);
        assertThat(retrieved).isNotNull();
        assertThat(retrieved.getDeveloperName()).isEqualTo(TEST_DEV_NAME_A);
        assertThat(retrieved.getDeveloperUri().toString()).isEqualTo(TEST_STORE_URL_A);

        // Disallowlists and verify metadata is cleaned up.
        setAllowlistedStores();
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
        assertThat(mConnector.getRegisteredAppStoreInfo(mPackageA.getPackageName(), 0)).isNull();
    }

    @Test
    public void testIsRestricted_notAllowlisted_returnsFalse() {
        setAllowlistedStores();

        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isFalse();
    }

    @Test
    public void testIsRestricted_unrestrictedStore_returnsFalse() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isFalse();
    }

    @Test
    public void testIsRestricted_restrictedStore_returnsTrue() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, true));

        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isTrue();
    }

    @Test
    public void testIsRestricted_userNotInitialized_returnsFalse() {
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 99)).isFalse();
    }

    @Test
    public void testUpdateAllowlistedPackages_isRestrictedChanged_updatesCachedRecord() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isFalse();

        // Update with isRestricted = true
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, true));
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isTrue();

        // Update back to isRestricted = false
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isFalse();
    }

    @Test
    public void testGetRegisteredAppStores_returnsAllowlistedStores() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        List<RegisteredAppStoreRecord> stores = mConnector.getRegisteredAppStores(0);
        assertThat(stores).hasSize(1);
        assertThat(stores.get(0).getSignedPackage().getPackageName())
                .isEqualTo(mPackageA.getPackageName());

        setAllowlistedStores();
        assertThat(mConnector.getRegisteredAppStores(0)).isEmpty();
    }

    @Test
    public void testUpdateAllowlistedPackages_duplicateCall_notifiesOnce() {
        setAllowlistedStores();
        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(listener.getNotificationCount()).isEqualTo(1);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(listener.getNotificationCount()).isEqualTo(1);
    }

    @Test
    public void testListener_allowlistAndDisallowlist_notifiesStatusChanged() {
        // Uninitialized state treats package as allowlisted to prevent premature role revocation
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();

        setAllowlistedStores();
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        // Allowlists package.
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();
        assertThat(listener.hasNotification(mPackageA, true)).isTrue();

        // Disallowlists package.
        setAllowlistedStores();
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
    }

    @Test
    public void testListener_removeListener_stopsNotifications() {
        setAllowlistedStores();
        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        mConnector.removeListener(listener);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(listener.hasBeenInvoked()).isFalse();
    }

    @Test
    public void testListener_changeNotification_updatesAllowlistedStores() {
        ArgumentCaptor<Consumer<AllowlistRequest>> changeListenerCaptor =
                ArgumentCaptor.forClass(Consumer.class);

        mConnector.initialize(new int[]{0});
        AllowlistManager manager = mAllowlistManagersForUsers.get(0);

        verify(manager).addOnAllowlistChangedListener(
                any(), any(), changeListenerCaptor.capture());
        verify(manager).queryAllowlist(
                any(), any(), any());

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB), 0)).isFalse();

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        changeListenerCaptor.getValue().accept(
                new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_REGISTERED_STORE, new Bundle()));
        verify(manager, times(2))
                .queryAllowlist(any(), any(), any());
        setAllowlistedStores(new RegisteredAppStoreRecord(
                mPackageB, new PackageInstaller.RegisteredAppStoreInfo(
                        TEST_DEV_NAME_B, Uri.parse(TEST_STORE_URL_B)), false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB), 0)).isTrue();

        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
        assertThat(listener.hasNotification(mPackageB, true)).isTrue();
    }

    @Test
    public void testListener_changeNotification_isRestrictedChanged_updatesRestrictedStatus() {
        ArgumentCaptor<Consumer<AllowlistRequest>> changeListenerCaptor =
                ArgumentCaptor.forClass(Consumer.class);

        mConnector.initialize(new int[]{0});
        AllowlistManager manager = mAllowlistManagersForUsers.get(0);

        verify(manager).addOnAllowlistChangedListener(
                any(), any(), changeListenerCaptor.capture());
        verify(manager).queryAllowlist(any(), any(), any());

        // Initially not restricted
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isFalse();

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        // When re-queried, return the same store with isRestricted = true
        doAnswer(queryInvocation -> {
            Consumer<AllowlistResponse> callback = queryInvocation.getArgument(2);
            ArrayList<SignedPackageWithMetadata> list = new ArrayList<>();
            list.add(createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, TEST_STORE_URL_A, true));
            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(
                    AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA, list);
            callback.accept(new AllowlistResponse(
                    AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle));
            return null;
        }).when(manager).queryAllowlist(any(), any(), any());

        // Trigger change listener callback from AllowlistManager
        changeListenerCaptor.getValue().accept(
                new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_REGISTERED_STORE, new Bundle()));
        verify(manager, times(2)).queryAllowlist(any(), any(), any());

        // Restriction status should be updated
        assertThat(mConnector.isRestricted(mPackageA.getPackageName(), 0)).isTrue();
        // Allowlist membership did not change, so no add/remove notifications to listeners
        assertThat(listener.hasBeenInvoked()).isFalse();
    }

    @Test
    public void testListener_certChanged_notifiesAddedAndRemoved() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        SignedPackage packageANewCert =
                new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});
        setAllowlistedStores(new RegisteredAppStoreRecord(packageANewCert, mDefaultInfo, false));

        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
        assertThat(listener.hasNotification(packageANewCert, true)).isTrue();
    }

    @Test
    public void testIsAllowlisted_nullCertificateDigest_matchesAnyCertificate() {
        SignedPackage nullCertPackage = new SignedPackage(mPackageA.getPackageName(), null);
        setAllowlistedStores(new RegisteredAppStoreRecord(nullCertPackage, mDefaultInfo, false));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isTrue();
        SignedPackage newPkg = new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});
        assertThat(mConnector.isAllowlisted(
                newPkg.getPackageName(), mockSigningDetails(newPkg), 0)).isTrue();
    }

    @Test
    public void testIsAllowlisted_signatureMismatch_returnsFalse() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        SignedPackage packageMismatched =
                new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});

        assertThat(mConnector.isAllowlisted(
                packageMismatched.getPackageName(),
                mockSigningDetails(packageMismatched), 0)).isFalse();
    }

    @Test
    public void testIsAllowlisted_signatureLineageHistoryMatch() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        Signature signatureActive = new Signature(new byte[]{9, 9, 9});
        // Past signature matches allowlisted signature (new byte[]{1, 2, 3})
        Signature signaturePast = new Signature(mPackageA.getCertificateDigest());

        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureActive},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                new Signature[]{signaturePast});

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), signingDetails, 0)).isTrue();
    }

    @Test
    public void testIsAllowlisted_signedPackageLineage_matchesActiveSignature() {
        SignedPackage signedPackageLineage = SignedPackage.createWithCertificateDigestHistory(
                mPackageA.getPackageName(), List.of(new byte[]{1, 2, 3}, new byte[]{4, 5, 6}));
        setAllowlistedStores(new RegisteredAppStoreRecord(
                signedPackageLineage, mDefaultInfo, false));

        Signature signatureActive = new Signature(new byte[]{1, 2, 3});
        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureActive},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                null);

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), signingDetails, 0)).isTrue();
    }

    @Test
    public void testIsAllowlisted_signedPackageLineage_matchesPastSigningCertificate() {
        SignedPackage signedPackageLineage = SignedPackage.createWithCertificateDigestHistory(
                mPackageA.getPackageName(), List.of(new byte[]{1, 2, 3}, new byte[]{4, 5, 6}));
        setAllowlistedStores(new RegisteredAppStoreRecord(
                signedPackageLineage, mDefaultInfo, false));

        Signature signatureActive = new Signature(new byte[]{9, 9, 9});
        Signature signaturePast = new Signature(new byte[]{4, 5, 6});
        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureActive},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                new Signature[]{signaturePast});

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), signingDetails, 0)).isTrue();
    }

    @Test
    public void testIsAllowlisted_signedPackageLineage_mismatch() {
        SignedPackage signedPackageLineage = SignedPackage.createWithCertificateDigestHistory(
                mPackageA.getPackageName(), List.of(new byte[]{1, 2, 3}, new byte[]{4, 5, 6}));
        setAllowlistedStores(new RegisteredAppStoreRecord(
                signedPackageLineage, mDefaultInfo, false));

        Signature signatureActive = new Signature(new byte[]{9, 9, 9});
        Signature signaturePast = new Signature(new byte[]{8, 8, 8});
        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureActive},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                new Signature[]{signaturePast});

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), signingDetails, 0)).isFalse();
    }

    @Test
    public void testIsAllowlisted_nullDigestFromUtils_returnsFalse() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        ExtendedMockito.doReturn(null)
                .when(() -> PackageUtils.computeSha256DigestBytes(any()));

        SigningDetails signingDetails = mockSigningDetails(mPackageA);

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), signingDetails, 0)).isFalse();
    }

    @Test
    public void testMultiUser_allowlistsIndependent() {
        mConnector.initialize(new int[]{0, 10});

        // Set Package A for User 0
        setAllowlistedStoresForUser(0,
                new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));
        // Set Package B for User 10
        setAllowlistedStoresForUser(10,
                new RegisteredAppStoreRecord(mPackageB, mDefaultInfo, false));

        // Verify User 0 has Package A, but not Package B
        assertThat(mConnector.isAllowlisted(mPackageA.getPackageName(),
                mockSigningDetails(mPackageA), 0)).isTrue();
        assertThat(mConnector.isAllowlisted(mPackageB.getPackageName(),
                mockSigningDetails(mPackageB), 0)).isFalse();

        // Verify User 10 has Package B, but not Package A
        assertThat(mConnector.isAllowlisted(mPackageA.getPackageName(),
                mockSigningDetails(mPackageA), 10)).isFalse();
        assertThat(mConnector.isAllowlisted(mPackageB.getPackageName(),
                mockSigningDetails(mPackageB), 10)).isTrue();
    }

    @Test
    public void testIsAllowlisted_withCachedDigests() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo, false));

        byte[][] matchingCache = new byte[][]{mPackageA.getCertificateDigest()};
        byte[][] nonMatchingCache = new byte[][]{new byte[]{9, 9, 9}};

        // 1. Cached digests match
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA),
                matchingCache, null, 0)).isTrue();

        // 2. Cached digests do not match
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA),
                nonMatchingCache, null, 0)).isFalse();

        // 3. Cached past digests match (active signatures don't match)
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageB),
                null, matchingCache, 0)).isTrue();

        // 4. Cached past digests do not match (active signatures don't match)
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageB),
                null, nonMatchingCache, 0)).isFalse();
    }

    @Test
    public void testIsAllowlisted_userStateNull_returnsTrue() {
        // UserState is not initialized for user 999
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 999)).isTrue();
    }

    @Test
    public void testIsAllowlisted_initialQueryNotProcessed_returnsTrue() {
        // UserState created but query response has not been received yet
        doNothing().when(mAllowlistManager).queryAllowlist(any(), any(), any());
        mConnector.onUserUnlocked(10);

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();
    }

    @Test
    public void testOnUserUnlocked_initializesUserState_registersListenerAndQueries() {
        mConnector.onUserUnlocked(10);

        ArgumentCaptor<AllowlistRequest> requestCaptor =
                ArgumentCaptor.forClass(AllowlistRequest.class);
        verify(mAllowlistManager).addOnAllowlistChangedListener(
                requestCaptor.capture(), any(), any());
        assertThat(requestCaptor.getValue().getData().getParcelable(
                AllowlistManager.REQUEST_KEY_USER, android.os.UserHandle.class))
                .isEqualTo(android.os.UserHandle.of(10));
        verify(mAllowlistManager).queryAllowlist(any(), any(), any());
    }

    @Test
    public void testOnUserUnlocked_duplicateCall_isIdempotent() {
        mConnector.onUserUnlocked(10);
        mConnector.onUserUnlocked(10);

        verify(mAllowlistManager, times(1)).addOnAllowlistChangedListener(any(), any(), any());
    }

    @Test
    public void testOnUserUnlocked_pendingQuery_returnsTrue_thenTransitionsToActualAllowlist() {
        // Capture query callback without immediate invocation
        doNothing().when(mAllowlistManager).queryAllowlist(any(), any(), any());

        // 1. Before unlock: userState is null -> returns true
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();

        // 2. User unlocks: initial query is pending -> still returns true
        mConnector.onUserUnlocked(10);
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();

        ArgumentCaptor<Consumer<AllowlistResponse>> callbackCaptor =
                ArgumentCaptor.forClass(Consumer.class);
        verify(mAllowlistManager).queryAllowlist(any(), any(), callbackCaptor.capture());
        mQueryCallbacksForUsers.put(10, callbackCaptor.getValue());

        // 3. Response arrives with empty allowlist -> returns false
        setAllowlistedStoresForUser(10);
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isFalse();

        // 4. Response arrives with Package A -> returns true
        setAllowlistedStoresForUser(10,
                createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, TEST_STORE_URL_A, false));
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB), 10)).isFalse();
    }

    @Test
    public void testOnUserUnlocked_queryErrorResponse_staysAllowlistedWhileRetrying() {
        doNothing().when(mAllowlistManager).queryAllowlist(any(), any(), any());
        mConnector.onUserUnlocked(10);

        ArgumentCaptor<Consumer<AllowlistResponse>> callbackCaptor =
                ArgumentCaptor.forClass(Consumer.class);
        verify(mAllowlistManager).queryAllowlist(any(), any(), callbackCaptor.capture());

        // Simulate error response from AllowlistManager
        callbackCaptor.getValue().accept(new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_ERROR_NETWORK, new Bundle()));

        // Since query failed, initialQueryProcessed is still false -> remains allowlisted
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();
    }

    @Test
    public void testMultiUser_independentLockAndQueryStates() {
        // User 0 is initialized with empty allowlist
        setAllowlistedStoresForUser(0);
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();

        // User 10 is locked (uninitialized) -> returns true to prevent premature role revocation
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();

        // User 10 unlocks and query completes with Package A
        setAllowlistedStoresForUser(10,
                createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, TEST_STORE_URL_A, false));
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB), 10)).isFalse();

        // User 0 allowlist status remains unchanged
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 0)).isFalse();
    }

    @Test
    public void testOnUserRemoved_cleansUpUserState_subsequentQueryReturnsTrue() {
        setAllowlistedStoresForUser(10);
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isFalse();

        mConnector.onUserRemoved(10);
        verify(mAllowlistManager).removeOnAllowlistChangedListener(any());

        // After removal, UserState is null so isAllowlisted returns true (the uninitialized
        // state). This is safe because when a user is removed, the package is no longer installed
        // for that user and all roles are revoked by the system.
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA), 10)).isTrue();
    }

    @Test
    public void testQueryAllowlist_errorResponse_exponentialBackoff() {
        mConnector.initialize(new int[]{0});
        Consumer<AllowlistResponse> callback = mQueryCallbacksForUsers.get(0);
        assertThat(callback).isNotNull();

        AllowlistResponse errorResponse = new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_ERROR_PROVIDER, new Bundle());

        // Attempt 1: 60,000 ms (1 min)
        callback.accept(errorResponse);
        verify(mHandler).postDelayed(any(Runnable.class), eq(60000L));

        // Attempt 2: 120,000 ms (2 min)
        callback.accept(errorResponse);
        verify(mHandler).postDelayed(any(Runnable.class), eq(120000L));

        // Attempt 3: 240,000 ms (4 min)
        callback.accept(errorResponse);
        verify(mHandler).postDelayed(any(Runnable.class), eq(240000L));

        // Success resets backoff
        AllowlistResponse successResponse = new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, new Bundle());
        callback.accept(successResponse);

        // Next error starts at 60,000 ms again
        callback.accept(errorResponse);
        verify(mHandler, times(2)).postDelayed(any(Runnable.class), eq(60000L));
    }

    @Test
    public void testQueryAllowlist_synchronousException_schedulesRetry() {
        doThrow(new RuntimeException("IPC Error")).when(mAllowlistManager)
                .queryAllowlist(any(), any(), any());
        mConnector.initialize(new int[]{0});

        verify(mHandler).postDelayed(any(Runnable.class), eq(60000L));
    }

    @Test
    public void testRetryQueryAllowlist_manualTrigger_queriesAllowlist() {
        mConnector.initialize(new int[]{0});
        AllowlistManager manager = mAllowlistManagersForUsers.get(0);
        assertThat(manager).isNotNull();

        RegisteredAppStoreAllowlistConnector.Listener listener =
                mock(RegisteredAppStoreAllowlistConnector.Listener.class);
        mConnector.addListener(listener, mHandler::post);

        // Clear invocations from initialize
        clearInvocations(manager);

        // Manually trigger retry
        mConnector.retryQueryAllowlist(0);

        // Verify queryAllowlist was called again and listener received onQueryComplete
        verify(manager).queryAllowlist(any(), any(), any());
        verify(listener).onQueryComplete(0, true);
    }

    @Test
    public void testRetryQueryAllowlist_initFails_notifiesQueryCompleteFalse() {
        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(null);

        RegisteredAppStoreAllowlistConnector.Listener listener =
                mock(RegisteredAppStoreAllowlistConnector.Listener.class);
        mConnector.addListener(listener, mHandler::post);

        // Retry for user 99 without initializing user 99 (AllowlistManager is null for user 99)
        mConnector.retryQueryAllowlist(99);

        // Verify listener receives onQueryComplete with false
        verify(listener).onQueryComplete(99, false);
    }

    @Test
    public void testIsRegionSupported_userNotInitialized_returnsFalse() {
        assertThat(mConnector.isRegionSupported(99)).isFalse();
    }

    @Test
    public void testIsRegionSupported_notSpecified_defaultsToFalse() {
        setAllowlistedStores();
        assertThat(mConnector.isRegionSupported(0)).isFalse();
    }

    @Test
    public void testIsRegionSupported_regionSupportedTrue_returnsTrue() {
        setAllowlistedStoresWithRegionSupported(true);
        assertThat(mConnector.isRegionSupported(0)).isTrue();
    }

    @Test
    public void testIsRegionSupported_regionSupportedFalse_returnsFalse() {
        setAllowlistedStoresWithRegionSupported(false);
        assertThat(mConnector.isRegionSupported(0)).isFalse();
    }

    @Test
    public void testIsRegionSupported_multiUser_independentValues() {
        mConnector.initialize(new int[]{0, 10});

        setAllowlistedStoresForUserWithRegionSupported(0, true);
        setAllowlistedStoresForUserWithRegionSupported(10, false);

        assertThat(mConnector.isRegionSupported(0)).isTrue();
        assertThat(mConnector.isRegionSupported(10)).isFalse();
    }

    private void setAllowlistedStores() {
        setAllowlistedStores((SignedPackageWithMetadata[]) null);
    }

    private void setAllowlistedStoresForUser(int userId) {
        setAllowlistedStoresForUser(userId, (SignedPackageWithMetadata[]) null);
    }

    private void setAllowlistedStores(SignedPackageWithMetadata... pkgs) {
        setAllowlistedStoresForUser(0, pkgs);
    }

    private void setAllowlistedStoresWithRegionSupported(
            boolean isRegionSupported, SignedPackageWithMetadata... pkgs) {
        setAllowlistedStoresForUserWithRegionSupported(0, isRegionSupported, pkgs);
    }

    private void setAllowlistedStoresForUserWithRegionSupported(
            int userId, boolean isRegionSupported, SignedPackageWithMetadata... pkgs) {
        Consumer<AllowlistResponse> callback = mQueryCallbacksForUsers.get(userId);
        if (callback == null) {
            mConnector.initialize(new int[]{userId});
            callback = mQueryCallbacksForUsers.get(userId);
        }
        ArrayList<SignedPackageWithMetadata> list = new ArrayList<>();
        if (pkgs != null) {
            list.addAll(Arrays.asList(pkgs));
        }
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA, list);
        bundle.putBoolean(
                AllowlistManager.RESPONSE_KEY_REGISTERED_STORE_REGION_SUPPORTED, isRegionSupported);
        callback.accept(new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle));
    }

    private void setAllowlistedStoresForUser(
            int userId, SignedPackageWithMetadata... pkgs) {
        Consumer<AllowlistResponse> callback = mQueryCallbacksForUsers.get(userId);
        if (callback == null) {
            mConnector.initialize(new int[]{userId});
            callback = mQueryCallbacksForUsers.get(userId);
        }
        ArrayList<SignedPackageWithMetadata> list = new ArrayList<>();
        if (pkgs != null) {
            list.addAll(Arrays.asList(pkgs));
        }
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA, list);
        callback.accept(new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle));
    }

    private void setAllowlistedStoresForUser(int userId, RegisteredAppStoreRecord... records) {
        Consumer<AllowlistResponse> callback = mQueryCallbacksForUsers.get(userId);
        if (callback == null) {
            mConnector.initialize(new int[]{userId});
            callback = mQueryCallbacksForUsers.get(userId);
        }
        ArrayList<SignedPackageWithMetadata> list = new ArrayList<>();
        if (records != null) {
            for (RegisteredAppStoreRecord r : records) {
                Uri devUri = r.getRegisteredAppStoreInfo().getDeveloperUri();
                list.add(createPkgWithMetadata(r.getSignedPackage(),
                        r.getRegisteredAppStoreInfo().getDeveloperName(),
                        devUri != null ? devUri.toString() : null,
                        r.isRestricted()));
            }
        }
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA, list);
        callback.accept(new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle));
    }

    private void setAllowlistedStores(RegisteredAppStoreRecord... records) {
        setAllowlistedStoresForUser(0, records);
    }

    private SigningDetails mockSigningDetails(SignedPackage pkg) {
        SigningDetails signingDetails = mock(SigningDetails.class);
        if (pkg.getCertificateDigest() != null) {
            // In test setup, PackageUtils.computeSha256DigestBytes is mocked as an identity
            // function. Passing getCertificateDigest() directly to Signature ensures its computed
            // SHA-256 digest matches the expected digest exactly.
            Signature signature = new Signature(pkg.getCertificateDigest());
            when(signingDetails.getSignatures()).thenReturn(new Signature[]{signature});
        }
        return signingDetails;
    }

    private static SignedPackageWithMetadata createPkgWithMetadata(SignedPackage pkg,
            String devName, String storeUrl, boolean isRestricted) {
        Bundle meta = new Bundle();
        if (devName != null) {
            meta.putString(AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME, devName);
        }
        if (storeUrl != null) {
            meta.putString(AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL, storeUrl);
        }
        meta.putBoolean(AllowlistManager.METADATA_KEY_REGISTERED_STORE_IS_RESTRICTED, isRestricted);
        return new SignedPackageWithMetadata(pkg, meta);
    }

    private static class TestListener implements RegisteredAppStoreAllowlistConnector.Listener {
        private final List<Pair<SignedPackage, Boolean>> mNotifications = new ArrayList<>();

        @Override
        public synchronized void onAllowlistStatusChanged(
                @NonNull SignedPackage signedPackage, int userId, boolean allowlisted) {
            mNotifications.add(new Pair<>(signedPackage, allowlisted));
        }

        synchronized boolean hasBeenInvoked() {
            return !mNotifications.isEmpty();
        }

        synchronized int getNotificationCount() {
            return mNotifications.size();
        }

        synchronized boolean hasNotification(
                @NonNull SignedPackage signedPackage, boolean allowlisted) {
            for (Pair<SignedPackage, Boolean> pair : mNotifications) {
                if (pair.second == allowlisted
                        && Objects.equals(
                                pair.first.getPackageName(), signedPackage.getPackageName())
                        && Arrays.equals(
                                pair.first.getCertificateDigest(),
                                signedPackage.getCertificateDigest())) {
                    return true;
                }
            }
            return false;
        }
    }
}
