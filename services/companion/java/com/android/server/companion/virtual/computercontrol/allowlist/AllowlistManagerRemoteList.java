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

import static com.android.server.companion.virtual.computercontrol.allowlist.SignedPackages.INCLUDE_EVERYTHING_WILDCARD;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningDetails;
import android.os.Binder;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.os.allowlist.SignedPackageMultiMap;
import android.util.Slog;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Represents a remote allowlist/denylist supplied by {@link AllowlistManager}.
 */
final class AllowlistManagerRemoteList extends SignedPackageList {
    private static final String TAG = "ComputerControlAllowlistManagerRemoteList";
    private static final long INITIAL_FETCH_TIMEOUT_MS = 2000;

    private final AtomicBoolean mIsFirstTimeCalled = new AtomicBoolean(false);
    private final CountDownLatch mFirstFetchLatch = new CountDownLatch(1);
    private final AllowlistManager mAllowlistManager;
    private final int mAllowlistId;
    private final Executor mExecutor;
    private final AllowlistRequest mRequest;
    private final boolean mSkipCertificateChecks;
    private final boolean mSupportWildcards;
    @Nullable
    private final Runnable mOnAllowlistChanged;

    AllowlistManagerRemoteList(@NonNull AllowlistManager allowlistManager,
            @AllowlistManager.AllowlistId int allowlistId, @NonNull Executor executor,
            @Nullable Runnable onAllowlistChanged) {
        this(allowlistManager, allowlistId, executor, false /* skipCertificateChecks */,
                false /* supportWildcards */, onAllowlistChanged);
    }

    AllowlistManagerRemoteList(@NonNull AllowlistManager allowlistManager,
            @AllowlistManager.AllowlistId int allowlistId, @NonNull Executor executor,
            boolean skipCertificateChecks, boolean supportWildcards,
            @Nullable Runnable onAllowlistChanged) {
        mAllowlistManager = allowlistManager;
        mAllowlistId = allowlistId;
        mExecutor = executor;
        mSkipCertificateChecks = skipCertificateChecks;
        mSupportWildcards = supportWildcards;
        mOnAllowlistChanged = onAllowlistChanged;

        final Bundle requestData = new Bundle();
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        requestData.putParcelable(AllowlistManager.REQUEST_KEY_USER, UserHandle.ALL);
        requestData.putParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_TARGETS, new ArrayList<>());
        mRequest = new AllowlistRequest(mAllowlistId, requestData);
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    @Override
    boolean anyMatch(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, boolean preinstalled) {
        if (mIsFirstTimeCalled.compareAndSet(false, true)) {
            fetchAllowlist();
            Binder.withCleanCallingIdentity(
                    () -> mAllowlistManager.addOnAllowlistChangedListener(mRequest, mExecutor,
                            this::onAllowlistChanged));
            Slog.v(TAG, "Added listener for allowlist id " + mAllowlistId);
        }
        try {
            Slog.v(TAG, "Waiting for mFirstFetchLatch for allowlist id " + mAllowlistId);
            if (!mFirstFetchLatch.await(INITIAL_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Slog.w(TAG, "Timeout waiting for initial allowlist fetch for id "
                        + mAllowlistId);
            }
            Slog.v(TAG, "mFirstFetchLatch open for allowlist id " + mAllowlistId);
        } catch (InterruptedException e) {
            Slog.e(TAG, "Interrupted waiting for initial allowlist fetch for id "
                    + mAllowlistId, e);
            Thread.currentThread().interrupt();
        }
        return super.anyMatch(packageName, signingDetails, preinstalled);
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private void fetchAllowlist() {
        Slog.v(TAG, "Calling queryAllowlist for allowlist id " + mAllowlistId);
        Binder.withCleanCallingIdentity(() ->
                mAllowlistManager.queryAllowlist(mRequest, mExecutor, this::processResponse));
    }

    private void onAllowlistChanged(@NonNull AllowlistRequest request) {
        Slog.v(TAG, "Allowlist changed for id " + mAllowlistId);
        fetchAllowlist();
    }

    private void processResponse(@Nullable AllowlistResponse response) {
        Slog.v(TAG, "processResponse called for allowlist " + mAllowlistId +
                ", response is " + response);
        try {
            if (response == null
                    || response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                Slog.e(
                        TAG,
                        "Query allowlist "
                                + mAllowlistId
                                + " failed with status "
                                + (response == null ? "null" : response.getStatus()));
                return;
            }

            final List<android.content.pm.SignedPackage> allowedPackages =
                    response.getData().getParcelableArrayList(
                            AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES,
                            android.content.pm.SignedPackage.class);

            final SignedPackageMultiMap allowedPackageMultiMap =
                    response.getData().getParcelable(
                            AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                            SignedPackageMultiMap.class);

            final List<SignedPackageWithMetadata> allowedPackagesWithMetadata =
                    response.getData().getParcelableArrayList(
                            AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                            SignedPackageWithMetadata.class);

            final List<SignedPackage> internalSignedPackages = new ArrayList<>();

            if (allowedPackages != null) {
                for (android.content.pm.SignedPackage pkg : allowedPackages) {
                    SignedPackage internalSignedPackage = toInternalSignedPackage(pkg,
                            mSkipCertificateChecks);
                    if (mSupportWildcards && Objects.equals(INCLUDE_EVERYTHING_WILDCARD,
                            internalSignedPackage.getPackageName())) {
                        setSignedPackages(new SignedPackages(true /* includeEverything */));
                        Slog.v(TAG, "Allowlist " + mAllowlistId + " was updated with "
                                + " wildcard");
                        notifyListener();
                        return;
                    }
                    Slog.v(TAG, "RESPONSE_KEY_ALLOWED_PACKAGES: from allowlist id " + mAllowlistId
                            + ", adding signedPackage " + internalSignedPackage);
                    internalSignedPackages.add(internalSignedPackage);
                }
            }

            if (allowedPackageMultiMap != null) {
                for (List<android.content.pm.SignedPackage> pkgList :
                        allowedPackageMultiMap.getMap().values()) {
                    for (android.content.pm.SignedPackage pkg : pkgList) {
                        final SignedPackage internalSignedPackage =
                                toInternalSignedPackage(pkg, mSkipCertificateChecks);
                        if (mSupportWildcards && Objects.equals(INCLUDE_EVERYTHING_WILDCARD,
                                internalSignedPackage.getPackageName())) {
                            setSignedPackages(new SignedPackages(true /* includeEverything */));
                            Slog.v(TAG, "Allowlist " + mAllowlistId + " was updated with "
                                    + " wildcard");
                            notifyListener();
                            return;
                        }
                        if (!internalSignedPackages.contains(internalSignedPackage)) {
                            Slog.v(TAG, "RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP: from allowlist id "
                                    + mAllowlistId + ", adding signedPackage "
                                    + internalSignedPackage);
                            internalSignedPackages.add(internalSignedPackage);
                        }
                    }
                }
            }

            if (allowedPackagesWithMetadata != null) {
                for (SignedPackageWithMetadata pkg : allowedPackagesWithMetadata) {
                    final SignedPackage internalSignedPackage =
                            toInternalSignedPackage(pkg, mSkipCertificateChecks);
                    if (internalSignedPackage == null) {
                        continue;
                    }

                    if (mSupportWildcards && Objects.equals(INCLUDE_EVERYTHING_WILDCARD,
                            internalSignedPackage.getPackageName())) {
                        setSignedPackages(new SignedPackages(true /* includeEverything */));
                        Slog.v(TAG, "Allowlist " + mAllowlistId + " was updated with "
                                + " wildcard");
                        notifyListener();
                        return;
                    }
                    if (!internalSignedPackages.contains(internalSignedPackage)) {
                        Slog.v(TAG,
                                "RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA: from allowlist id "
                                        + mAllowlistId + ", adding signedPackage "
                                        + internalSignedPackage);
                        internalSignedPackages.add(internalSignedPackage);
                    }
                }
            }

            Slog.v(TAG, "Allowlist " + mAllowlistId + " was updated with "
                    + internalSignedPackages.size() + " packages");
            setSignedPackages(new SignedPackages(internalSignedPackages));
            notifyListener();
        } finally {
            mFirstFetchLatch.countDown();
        }
    }

    private void notifyListener() {
        if (mOnAllowlistChanged != null) {
            mOnAllowlistChanged.run();
        }
    }

    @Nullable
    private SignedPackage toInternalSignedPackage(
            @NonNull SignedPackageWithMetadata pkg, boolean skipCertificateCheck) {
        Slog.v(TAG, "toInternalSignedPackage: got signedPackage with metadata " + pkg);
        final Bundle metadata = pkg.getMetadata();
        if (mAllowlistId == AllowlistManager.ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR
                && !metadata.getBoolean(
                AllowlistManager.METADATA_KEY_COMPUTER_CONTROL_TYPE_PREINSTALLED, false)) {
            return null;
        }
        return toInternalSignedPackage(pkg.getSignedPackage(), skipCertificateCheck);
    }

    @NonNull
    private static SignedPackage toInternalSignedPackage(
            @NonNull android.content.pm.SignedPackage pkg, boolean skipCertificateCheck) {
        return new SignedPackage(pkg.isWildcardPackageName() ? "*" : pkg.getPackageName(),
                skipCertificateCheck ? null
                        : HexFormat.of().withUpperCase().formatHex(pkg.getCertificateDigest()),
                skipCertificateCheck);
    }
}
