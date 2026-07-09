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

import static android.os.allowlist.AllowlistManager.ALLOWLIST_ID_REGISTERED_STORE;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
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
import android.util.ArrayMap;
import android.util.PackageUtils;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * A helper class that wraps interactions with {@link AllowlistManager} to check
 * if an app is allowlisted as a registered app store and retrieve its associated metadata.
 */
@Hide
public class RegisteredAppStoreAllowlistConnector {
    private static final String TAG = "RegisteredAppStoreAllowlistConnector";

    public interface Listener {
        /**
         * Called when the allowlist status of a package changes.
         */
        void onAllowlistStatusChanged(@NonNull SignedPackage signedPackage, boolean allowlisted);

        /**
         * Called when the initial query to AllowlistManager is complete.
         */
        default void onInitialQueryComplete() {}
    }

    private final Object mLock = new Object();

    private final Context mContext;
    private final Handler mHandler;

    @Nullable
    private AllowlistManager mAllowlistManager;

    @GuardedBy("mLock")
    private final ArrayMap<Listener, Executor> mListeners = new ArrayMap<>();

    @GuardedBy("mLock")
    private final ArrayMap<String, RegisteredAppStoreRecord> mRegisteredAppStores =
            new ArrayMap<>();

    @GuardedBy("mLock")
    private boolean mInitialQueryProcessed = false;

    private final Consumer<AllowlistRequest> mAllowlistListener = request -> queryAllowlistAsync();

    private final Consumer<AllowlistResponse> mResponseConsumer = response -> {
        if (response == null
                || response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
            Slog.w(TAG, "Failed to query AllowlistManager: "
                    + (response != null ? response.getStatus() : "null response"));
            return;
        }
        updateAllowlistedPackages(response.getData());
    };

    public RegisteredAppStoreAllowlistConnector(@NonNull Context context,
            @NonNull Handler handler) {
        mContext = Objects.requireNonNull(context);
        mHandler = Objects.requireNonNull(handler);
    }

    /**
     * Initializes the connector by adding allowlist listeners and warming up the cache.
     * Note: This must be called after the system is ready as it depends on the AllowlistManager.
     */
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public void initialize() {
        if (mAllowlistManager == null) {
            mAllowlistManager = mContext.getSystemService(AllowlistManager.class);
        }
        if (mAllowlistManager == null) {
            Slog.i(TAG, "AllowlistManager is not available; operating in mock/test mode");
            return;
        }

        // Add listener for changes.
        Bundle requestData = new Bundle();
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        AllowlistRequest request = new AllowlistRequest(ALLOWLIST_ID_REGISTERED_STORE, requestData);
        try {
            mAllowlistManager.addOnAllowlistChangedListener(
                    request, mHandler::post, mAllowlistListener);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to initialize AllowlistManager interactions", e);
        }
        // Trigger initial query.
        queryAllowlistAsync();
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void queryAllowlistAsync() {
        if (mAllowlistManager == null) {
            return;
        }
        Bundle requestData = new Bundle();
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        AllowlistRequest request = new AllowlistRequest(ALLOWLIST_ID_REGISTERED_STORE, requestData);
        try {
            mAllowlistManager.queryAllowlist(request, mHandler::post, mResponseConsumer);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to query allowlist asynchronously", e);
        }
    }

    private void updateAllowlistedPackages(Bundle responseData) {
        ArrayMap<String, RegisteredAppStoreRecord> newRegisteredAppStores =
                getNewRecordsFromResponse(responseData);
        ArrayMap<Listener, Executor> listenersCopy;
        ArrayList<SignedPackage> added = new ArrayList<>();
        ArrayList<SignedPackage> removed = new ArrayList<>();
        boolean firstTimeProcessed;

        synchronized (mLock) {
            // Process existing cached records to find removed and updated/changed packages.
            for (int i = mRegisteredAppStores.size() - 1; i >= 0; i--) {
                String pkgName = mRegisteredAppStores.keyAt(i);
                RegisteredAppStoreRecord existingRecord = mRegisteredAppStores.valueAt(i);
                RegisteredAppStoreRecord newRecord = newRegisteredAppStores.remove(pkgName);
                if (newRecord == null) {
                    // A package in the existing record isn't included in the latest allowlist.
                    removed.add(existingRecord.getSignedPackage());
                    mRegisteredAppStores.removeAt(i);
                } else if (!existingRecord.getSignedPackage().equals(
                        newRecord.getSignedPackage())) {
                    // The package is in the existing record but the cert in the
                    // allowlist has changed.
                    added.add(newRecord.getSignedPackage());
                    removed.add(existingRecord.getSignedPackage());
                    mRegisteredAppStores.setValueAt(i, newRecord);
                }
            }

            // Whatever is left in newRegisteredAppStores are completely new additions.
            for (int i = 0; i < newRegisteredAppStores.size(); i++) {
                RegisteredAppStoreRecord newRecord = newRegisteredAppStores.valueAt(i);
                added.add(newRecord.getSignedPackage());
                mRegisteredAppStores.put(newRecord.getSignedPackage().getPackageName(), newRecord);
            }

            firstTimeProcessed = !mInitialQueryProcessed;
            mInitialQueryProcessed = true;

            listenersCopy = new ArrayMap<>(mListeners);
        }

        // Notify listeners outside of the lock
        for (int i = 0; i < listenersCopy.size(); i++) {
            Listener listener = listenersCopy.keyAt(i);
            Executor executor = listenersCopy.valueAt(i);

            if (firstTimeProcessed) {
                executor.execute(() -> listener.onInitialQueryComplete());
            } else {
                for (int j = 0; j < added.size(); j++) {
                    final SignedPackage p = added.get(j);
                    executor.execute(() -> listener.onAllowlistStatusChanged(p, true));
                }
                for (int j = 0; j < removed.size(); j++) {
                    final SignedPackage p = removed.get(j);
                    executor.execute(() -> listener.onAllowlistStatusChanged(p, false));
                }
            }
        }
    }

    @NonNull
    private static ArrayMap<String, RegisteredAppStoreRecord> getNewRecordsFromResponse(
            @NonNull Bundle responseData) {
        List<SignedPackageWithMetadata> allowedPackagesWithMetadata =
                responseData.getParcelableArrayList(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                        SignedPackageWithMetadata.class);

        ArrayMap<String, RegisteredAppStoreRecord> newRegisteredAppStores = new ArrayMap<>();

        if (allowedPackagesWithMetadata != null) {
            for (int i = 0; i < allowedPackagesWithMetadata.size(); i++) {
                SignedPackageWithMetadata pMeta = allowedPackagesWithMetadata.get(i);
                SignedPackage p = pMeta.getSignedPackage();
                Bundle pkgMeta = pMeta.getMetadata();
                if (p == null || pkgMeta == null) {
                    continue;
                }
                String devName = pkgMeta.getString(
                        AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME);
                String storeUrl = pkgMeta.getString(
                        AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL);
                if (devName == null || storeUrl == null) {
                    // Ignore allowlisted packages that do not provide developer name or store URL.
                    continue;
                }
                PackageInstaller.RegisteredAppStoreInfo info =
                        new PackageInstaller.RegisteredAppStoreInfo(devName, Uri.parse(storeUrl));
                newRegisteredAppStores.put(
                        p.getPackageName(), new RegisteredAppStoreRecord(p, info));
            }
        }
        return newRegisteredAppStores;
    }

    /**
     * Checks if the given package name and {@link SigningDetails} are allowlisted
     * as a registered app store.
     */
    public boolean isAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(signingDetails);

        SignedPackage allowlistedPkg;
        synchronized (mLock) {
            RegisteredAppStoreRecord record = mRegisteredAppStores.get(packageName);
            if (record == null) {
                return false;
            }
            allowlistedPkg = record.getSignedPackage();
        }

        return matchesSignature(allowlistedPkg, signingDetails);
    }

    static boolean matchesSignature(@NonNull SignedPackage signedPackage,
            @NonNull SigningDetails signingDetails) {
        // In a testing environment, the cert digest can be null. Treat it as a match.
        if (!signedPackage.hasCertificateDigest()) {
            return true;
        }
        byte[] expectedDigest = signedPackage.getCertificateDigest();

        // 1. Check mSignatures (active signatures)
        Signature[] signatures = signingDetails.getSignatures();
        if (signatures != null) {
            for (Signature signature : signatures) {
                byte[] cert = signature.toByteArray();
                byte[] digest = PackageUtils.computeSha256DigestBytes(cert);
                if (digest != null && Arrays.equals(digest, expectedDigest)) {
                    return true;
                }
            }
        }

        // 2. Check mPastSigningCertificates (signing history lineage)
        Signature[] pastSignatures = signingDetails.getPastSigningCertificates();
        if (pastSignatures != null) {
            for (Signature signature : pastSignatures) {
                byte[] cert = signature.toByteArray();
                byte[] digest = PackageUtils.computeSha256DigestBytes(cert);
                if (digest != null && Arrays.equals(digest, expectedDigest)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Returns the {@link PackageInstaller.RegisteredAppStoreInfo} for a given allowlisted
     * package name, or {@code null} if not allowlisted or has no metadata.
     */
    @Nullable
    public PackageInstaller.RegisteredAppStoreInfo getRegisteredAppStoreInfo(
            @NonNull String packageName) {
        Objects.requireNonNull(packageName);
        synchronized (mLock) {
            RegisteredAppStoreRecord record = mRegisteredAppStores.get(packageName);
            return record != null ? record.getRegisteredAppStoreInfo() : null;
        }
    }

    /**
     * Adds a listener to be notified when the allowlist status of any package changes.
     */
    public void addListener(@NonNull Listener listener, @NonNull Executor executor) {
        Objects.requireNonNull(listener);
        Objects.requireNonNull(executor);
        synchronized (mLock) {
            mListeners.put(listener, executor);
        }
    }

    /**
     * Removes a previously added listener.
     */
    public void removeListener(@NonNull Listener listener) {
        Objects.requireNonNull(listener);
        synchronized (mLock) {
            mListeners.remove(listener);
        }
    }
}
