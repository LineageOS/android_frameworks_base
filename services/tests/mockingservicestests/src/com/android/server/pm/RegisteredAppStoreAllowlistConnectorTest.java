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
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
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
import android.util.Pair;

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
    private Consumer<AllowlistResponse> mQueryCallback;

    @Before
    public void setup() {
        mMockitoSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(android.util.PackageUtils.class)
                .mockStatic(PackageManagerServiceUtils.class, CALLS_REAL_METHODS)
                .startMocking();

        ExtendedMockito.doAnswer(invocation -> invocation.getArgument(0))
                .when(() -> android.util.PackageUtils.computeSha256DigestBytes(any()));
        ExtendedMockito.doReturn(true)
                .when(() -> PackageManagerServiceUtils.isSystemOrRootOrShell());

        // Make handler run posted runnables synchronously.
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(mHandler).post(any(Runnable.class));

        doAnswer(invocation -> {
            mQueryCallback = invocation.getArgument(2);
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), any(), any());

        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(mAllowlistManager);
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
        connector.initialize();
        verify(mAllowlistManager, never()).addOnAllowlistChangedListener(any(), any(), any());

        connector.initialize();
        verify(mAllowlistManager).addOnAllowlistChangedListener(any(), any(), any());
    }

    @Test
    public void testInitialize_initialQuery_updatesAllowlistedStores() {
        mConnector.initialize();

        verify(mAllowlistManager).addOnAllowlistChangedListener(any(), any(), any());
        verify(mAllowlistManager).queryAllowlist(any(), any(), any());

        // Supply AllowlistResponse. Package A has metadata, but Package C does not.
        setAllowlistedStores(
                createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, TEST_STORE_URL_A),
                createPkgWithMetadata(mPackageC, null, null));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB))).isFalse();
        assertThat(mConnector.isAllowlisted(
                mPackageC.getPackageName(), mockSigningDetails(mPackageC))).isFalse();
    }

    @Test
    public void testInitialize_metadataMissingDeveloperName_ignored() {
        setAllowlistedStores(createPkgWithMetadata(mPackageA, null, TEST_STORE_URL_A));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
    }

    @Test
    public void testInitialize_metadataMissingStoreUrl_ignored() {
        setAllowlistedStores(createPkgWithMetadata(mPackageA, TEST_DEV_NAME_A, null));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
    }

    @Test
    public void testInitialize_queryException_caught() {
        doThrow(new RuntimeException("Test Exception"))
                .when(mAllowlistManager).queryAllowlist(any(), any(), any());

        mConnector.initialize();
    }

    @Test
    public void testInitialize_emptyAllowedPackagesOrMetadata() {
        setAllowlistedStores();

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
    }

    @Test
    public void testConstructor_nullAllowlistManager() {
        when(mContext.getSystemService(AllowlistManager.class)).thenReturn(null);
        RegisteredAppStoreAllowlistConnector connector =
                new RegisteredAppStoreAllowlistConnector(mContext, mHandler);
        connector.initialize();
        verify(mAllowlistManager, never()).addOnAllowlistChangedListener(any(), any(), any());
    }

    @Test
    public void testGetRegisteredAppStoreInfo_returnsCorrectMetadata() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isTrue();
        PackageInstaller.RegisteredAppStoreInfo retrieved =
                mConnector.getRegisteredAppStoreInfo(mPackageA.getPackageName());
        assertThat(retrieved).isNotNull();
        assertThat(retrieved.getDeveloperName()).isEqualTo(TEST_DEV_NAME_A);
        assertThat(retrieved.getDeveloperUri().toString()).isEqualTo(TEST_STORE_URL_A);

        // Disallowlists and verify metadata is cleaned up.
        setAllowlistedStores();
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
        assertThat(mConnector.getRegisteredAppStoreInfo(mPackageA.getPackageName())).isNull();
    }

    @Test
    public void testUpdateAllowlistedPackages_duplicateCall_notifiesOnce() {
        setAllowlistedStores();
        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));
        assertThat(listener.getNotificationCount()).isEqualTo(1);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));
        assertThat(listener.getNotificationCount()).isEqualTo(1);
    }

    @Test
    public void testListener_allowlistAndDisallowlist_notifiesStatusChanged() {
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();

        setAllowlistedStores();

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        // Allowlists package.
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isTrue();
        assertThat(listener.hasNotification(mPackageA, true)).isTrue();

        // Disallowlists package.
        setAllowlistedStores();
        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
    }

    @Test
    public void testListener_removeListener_stopsNotifications() {
        setAllowlistedStores();
        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        mConnector.removeListener(listener);

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));
        assertThat(listener.hasBeenInvoked()).isFalse();
    }

    @Test
    public void testListener_changeNotification_updatesAllowlistedStores() {
        ArgumentCaptor<Consumer<AllowlistRequest>> changeListenerCaptor =
                ArgumentCaptor.forClass(Consumer.class);

        mConnector.initialize();

        verify(mAllowlistManager).addOnAllowlistChangedListener(
                any(), any(), changeListenerCaptor.capture());
        verify(mAllowlistManager).queryAllowlist(
                any(), any(), any());

        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isTrue();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB))).isFalse();

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        changeListenerCaptor.getValue().accept(
                new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_REGISTERED_STORE, new Bundle()));
        verify(mAllowlistManager, times(2))
                .queryAllowlist(any(), any(), any());
        setAllowlistedStores(new RegisteredAppStoreRecord(
                mPackageB, new PackageInstaller.RegisteredAppStoreInfo(
                        TEST_DEV_NAME_B, Uri.parse(TEST_STORE_URL_B))));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isFalse();
        assertThat(mConnector.isAllowlisted(
                mPackageB.getPackageName(), mockSigningDetails(mPackageB))).isTrue();

        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
        assertThat(listener.hasNotification(mPackageB, true)).isTrue();
    }

    @Test
    public void testListener_certChanged_notifiesAddedAndRemoved() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        TestListener listener = new TestListener();
        mConnector.addListener(listener, mExecutor);

        SignedPackage packageANewCert =
                new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});
        setAllowlistedStores(new RegisteredAppStoreRecord(packageANewCert, mDefaultInfo));

        assertThat(listener.hasNotification(mPackageA, false)).isTrue();
        assertThat(listener.hasNotification(packageANewCert, true)).isTrue();
    }

    @Test
    public void testIsAllowlisted_nullCertificateDigest_matchesAnyCertificate() {
        SignedPackage nullCertPackage = new SignedPackage(mPackageA.getPackageName(), null);
        setAllowlistedStores(new RegisteredAppStoreRecord(nullCertPackage, mDefaultInfo));

        assertThat(mConnector.isAllowlisted(
                mPackageA.getPackageName(), mockSigningDetails(mPackageA))).isTrue();
        SignedPackage newPkg = new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});
        assertThat(mConnector.isAllowlisted(
                newPkg.getPackageName(), mockSigningDetails(newPkg))).isTrue();
    }

    @Test
    public void testIsAllowlisted_signatureMismatch_returnsFalse() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        SignedPackage packageMismatched =
                new SignedPackage(mPackageA.getPackageName(), new byte[]{9, 9, 9});

        assertThat(mConnector.isAllowlisted(
                packageMismatched.getPackageName(),
                mockSigningDetails(packageMismatched))).isFalse();
    }

    @Test
    public void testIsAllowlisted_signatureLineageHistoryMatch() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        Signature signatureActive = new Signature(new byte[]{9, 9, 9});
        // Past signature matches allowlisted signature (new byte[]{1, 2, 3})
        Signature signaturePast = new Signature(mPackageA.getCertificateDigest());

        SigningDetails signingDetails = new SigningDetails(
                new Signature[]{signatureActive},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                null,
                new Signature[]{signaturePast});

        assertThat(mConnector.isAllowlisted(mPackageA.getPackageName(), signingDetails)).isTrue();
    }

    @Test
    public void testIsAllowlisted_nullDigestFromUtils_returnsFalse() {
        setAllowlistedStores(new RegisteredAppStoreRecord(mPackageA, mDefaultInfo));

        ExtendedMockito.doReturn(null)
                .when(() -> android.util.PackageUtils.computeSha256DigestBytes(any()));

        SigningDetails signingDetails = mockSigningDetails(mPackageA);

        assertThat(mConnector.isAllowlisted(mPackageA.getPackageName(), signingDetails)).isFalse();
    }


    private void setAllowlistedStores() {
        setAllowlistedStores((SignedPackageWithMetadata[]) null);
    }

    private void setAllowlistedStores(SignedPackageWithMetadata... pkgs) {
        if (mQueryCallback == null) {
            mConnector.initialize();
        }
        ArrayList<SignedPackageWithMetadata> list = new ArrayList<>();
        if (pkgs != null) {
            list.addAll(Arrays.asList(pkgs));
        }
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA, list);
        mQueryCallback.accept(new AllowlistResponse(
                AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle));
    }

    private void setAllowlistedStores(RegisteredAppStoreRecord... records) {
        if (records == null || records.length == 0) {
            setAllowlistedStores((SignedPackageWithMetadata[]) null);
            return;
        }
        SignedPackageWithMetadata[] pkgs = new SignedPackageWithMetadata[records.length];
        for (int i = 0; i < records.length; i++) {
            RegisteredAppStoreRecord r = records[i];
            pkgs[i] = createPkgWithMetadata(r.getSignedPackage(),
                    r.getRegisteredAppStoreInfo().getDeveloperName(),
                    r.getRegisteredAppStoreInfo().getDeveloperUri() != null
                            ? r.getRegisteredAppStoreInfo().getDeveloperUri().toString() : null);
        }
        setAllowlistedStores(pkgs);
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
            String devName, String storeUrl) {
        Bundle meta = new Bundle();
        if (devName != null) {
            meta.putString(AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME, devName);
        }
        if (storeUrl != null) {
            meta.putString(AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL, storeUrl);
        }
        return new SignedPackageWithMetadata(pkg, meta);
    }

    private static class TestListener implements RegisteredAppStoreAllowlistConnector.Listener {
        private final List<Pair<SignedPackage, Boolean>> mNotifications = new ArrayList<>();

        @Override
        public synchronized void onAllowlistStatusChanged(
                @NonNull SignedPackage signedPackage, boolean allowlisted) {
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
