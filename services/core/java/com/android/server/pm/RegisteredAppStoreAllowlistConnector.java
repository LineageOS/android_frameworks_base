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
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningDetails;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.util.ArrayMap;
import android.util.PackageUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * A helper class that wraps interactions with {@link AllowlistManager} to check
 * if an app is allowlisted as a registered app store and retrieve its associated metadata.
 */
@Hide
@SuppressWarnings("GuardedBy")
public class RegisteredAppStoreAllowlistConnector {
    private static final String TAG = "RegisteredAppStoreAllowlistConnector";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE;

    private static final long INITIAL_RETRY_DELAY_MS = 60_000L; // 1 minute initial delay on error
    private static final long MAX_RETRY_DELAY_MS = 3_600_000L; // 1 hour max delay

    public interface Listener {
        /**
         * Called when the allowlist status of a package changes.
         */
        void onAllowlistStatusChanged(@NonNull SignedPackage signedPackage, int userId,
                boolean allowlisted);

        /**
         * Called when the initial query to AllowlistManager is complete.
         */
        default void onInitialQueryComplete(int userId) {}

        /**
         * Called when any query to AllowlistManager is complete.
         */
        default void onQueryComplete(int userId, boolean success) {}
    }

    private final Object mLock = new Object();

    private final Context mContext;
    private final Handler mHandler;

    @GuardedBy("mLock")
    private final ArrayMap<Listener, Executor> mListeners = new ArrayMap<>();

    @GuardedBy("mLock")
    private final SparseArray<UserState> mUserStates = new SparseArray<>();

    private final class UserState {
        final int mUserId;
        final AllowlistManager mAllowlistManager;
        final Consumer<AllowlistRequest> mAllowlistListener;
        final Consumer<AllowlistResponse> mResponseConsumer;
        @GuardedBy("mLock")
        final ArrayMap<String, RegisteredAppStoreRecord> mRegisteredAppStores = new ArrayMap<>();
        @GuardedBy("mLock")
        boolean mInitialQueryProcessed = false;
        @GuardedBy("mLock")
        Runnable mPendingRetryRunnable = null;
        @GuardedBy("mLock")
        int mRetryAttempt = 0;
        @GuardedBy("mLock")
        boolean mIsRegionSupported = false;

        private UserState(int userId, AllowlistManager allowlistManager) {
            mUserId = userId;
            mAllowlistManager = allowlistManager;
            mAllowlistListener = createAllowlistListener();
            mResponseConsumer = createResponseConsumer();
        }

        @Nullable
        static UserState create(RegisteredAppStoreAllowlistConnector connector, int userId) {
            AllowlistManager allowlistManager = connector.getAllowlistManager();
            if (allowlistManager == null) {
                Slog.i(TAG, "AllowlistManager is not available for user " + userId
                        + "; operating in mock/test mode");
                return null;
            }
            return connector.new UserState(userId, allowlistManager);
        }

        private Consumer<AllowlistRequest> createAllowlistListener() {
            return request -> queryAllowlistAsync(mUserId);
        }

        private Consumer<AllowlistResponse> createResponseConsumer() {
            return response -> {
                if (response == null) {
                    Slog.w(TAG, "Failed to query AllowlistManager for user " + mUserId
                            + ": response is null. Scheduling retry with exponential backoff.");
                    scheduleRetry(mUserId);
                    notifyQueryComplete(mUserId, false);
                    return;
                }
                final int status = response.getStatus();
                if (DEBUG) {
                    Slog.i(TAG, "AllowlistManager response received for user " + mUserId
                            + ": status=" + status + " (" + responseStatusToString(status)
                            + ")");
                }
                if (status != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                    Slog.w(TAG, "Failed to query AllowlistManager for user " + mUserId
                            + ": response status is " + responseStatusToString(status)
                            + ". Scheduling retry with exponential backoff.");
                    scheduleRetry(mUserId);
                    notifyQueryComplete(mUserId, false);
                    return;
                }
                cancelPendingRetry(mUserId);
                updateAllowlistedPackages(mUserId, response.getData());
                notifyQueryComplete(mUserId, true);
            };
        }
    }

    private static String responseStatusToString(int status) {
        return switch (status) {
            case AllowlistManager.RESPONSE_STATUS_SUCCESS -> "RESPONSE_STATUS_SUCCESS";
            case AllowlistManager.RESPONSE_STATUS_ERROR_UNKNOWN ->
                    "RESPONSE_STATUS_ERROR_UNKNOWN";
            case AllowlistManager.RESPONSE_STATUS_ERROR_PROVIDER ->
                    "RESPONSE_STATUS_ERROR_PROVIDER";
            case AllowlistManager.RESPONSE_STATUS_ERROR_INVALID_REQUEST ->
                    "RESPONSE_STATUS_ERROR_INVALID_REQUEST";
            case AllowlistManager.RESPONSE_STATUS_ERROR_NETWORK ->
                    "RESPONSE_STATUS_ERROR_NETWORK";
            default -> "UNKNOWN_STATUS_" + status;
        };
    }


    private AllowlistManager getAllowlistManager() {
        try {
            return mContext.getSystemService(AllowlistManager.class);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to get AllowlistManager", e);
            return null;
        }
    }

    public RegisteredAppStoreAllowlistConnector(@NonNull Context context,
            @NonNull Handler handler) {
        mContext = Objects.requireNonNull(context);
        mHandler = Objects.requireNonNull(handler);
    }

    /**
     * Initializes the connector by adding allowlist listeners and warming up the cache for the
     * initial users.
     */
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public void initialize(@NonNull int[] userIds) {
        for (int i = 0; i < userIds.length; i++) {
            initializeUserState(userIds[i]);
        }
    }

    /**
     * Notifies the connector that a user profile has been unlocked.
     */
    public void onUserUnlocked(int userId) {
        initializeUserState(userId);
    }

    /**
     * Notifies the connector that a user has been removed.
     */
    public void onUserRemoved(int userId) {
        UserState userState;
        synchronized (mLock) {
            userState = mUserStates.get(userId);
            if (userState == null) {
                return;
            }
            mUserStates.remove(userId);
            if (userState.mPendingRetryRunnable != null) {
                mHandler.removeCallbacks(userState.mPendingRetryRunnable);
                userState.mPendingRetryRunnable = null;
            }
        }
        try {
            userState.mAllowlistManager.removeOnAllowlistChangedListener(
                    userState.mAllowlistListener);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to remove allowlist changed listener for user "
                    + userId, e);
        }
    }

    private void scheduleRetry(int userId) {
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null) {
                return;
            }
            if (userState.mPendingRetryRunnable != null) {
                mHandler.removeCallbacks(userState.mPendingRetryRunnable);
            }
            long delayMs = calculateRetryDelayLocked(userState.mRetryAttempt);
            userState.mRetryAttempt++;
            Runnable retryTask = new Runnable() {
                @Override
                public void run() {
                    if (DEBUG) {
                        Slog.i(TAG, "Executing scheduled retry of AllowlistManager query for user "
                                + userId);
                    }
                    synchronized (mLock) {
                        if (userState.mPendingRetryRunnable != this) {
                            return;
                        }
                        userState.mPendingRetryRunnable = null;
                    }
                    queryAllowlistAsync(userId);
                }
            };
            userState.mPendingRetryRunnable = retryTask;
            if (DEBUG) {
                Slog.i(TAG, "Scheduling retry #" + userState.mRetryAttempt
                        + " of AllowlistManager query for user " + userId + " in " + delayMs
                        + " ms");
            }
            mHandler.postDelayed(userState.mPendingRetryRunnable, delayMs);
        }
    }

    private static long calculateRetryDelayLocked(int retryAttempt) {
        if (retryAttempt <= 0) {
            return INITIAL_RETRY_DELAY_MS;
        }
        int exponent = Math.min(retryAttempt, 30);
        long delay = INITIAL_RETRY_DELAY_MS * (1L << exponent);
        if (delay < 0 || delay > MAX_RETRY_DELAY_MS) {
            return MAX_RETRY_DELAY_MS;
        }
        return delay;
    }

    private void cancelPendingRetry(int userId) {
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState != null) {
                if (userState.mPendingRetryRunnable != null) {
                    mHandler.removeCallbacks(userState.mPendingRetryRunnable);
                    userState.mPendingRetryRunnable = null;
                    if (DEBUG) Slog.i(TAG, "Cancelled pending retry for user " + userId);
                }
                userState.mRetryAttempt = 0;
            }
        }
    }

    /**
     * Triggers a retry of the allowlist query for the specified user.
     */
    public void retryQueryAllowlist(int userId) {
        boolean needsInitialization;
        synchronized (mLock) {
            needsInitialization = !mUserStates.contains(userId);
        }

        if (needsInitialization) {
            initializeUserState(userId);
            synchronized (mLock) {
                if (mUserStates.contains(userId)) {
                    return;
                }
            }
        }

        cancelPendingRetry(userId);
        mHandler.post(() -> queryAllowlistAsync(userId));
    }

    private void initializeUserState(int userId) {
        synchronized (mLock) {
            if (mUserStates.contains(userId)) {
                return;
            }
        }

        UserState userState = UserState.create(this, userId);
        if (userState == null) {
            return;
        }

        synchronized (mLock) {
            if (mUserStates.contains(userId)) {
                return;
            }
            mUserStates.put(userId, userState);
        }

        // Add listener for changes.
        AllowlistRequest request = createAllowlistRequest(userId);
        try {
            userState.mAllowlistManager.addOnAllowlistChangedListener(
                    request, mHandler::post, userState.mAllowlistListener);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to initialize AllowlistManager interactions for user " + userId, e);
        }
        // Trigger initial query.
        queryAllowlistAsync(userState);
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void queryAllowlistAsync(int userId) {
        UserState userState;
        synchronized (mLock) {
            userState = mUserStates.get(userId);
        }
        if (userState != null) {
            queryAllowlistAsync(userState);
        } else {
            notifyQueryComplete(userId, false);
        }
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void queryAllowlistAsync(@NonNull UserState userState) {
        AllowlistRequest request = createAllowlistRequest(userState.mUserId);
        try {
            userState.mAllowlistManager.queryAllowlist(request, mHandler::post,
                    userState.mResponseConsumer);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to query allowlist asynchronously for user "
                    + userState.mUserId, e);
            scheduleRetry(userState.mUserId);
            notifyQueryComplete(userState.mUserId, false);
        }
    }

    private void notifyQueryComplete(int userId, boolean success) {
        ArrayMap<Listener, Executor> listenersCopy;
        synchronized (mLock) {
            listenersCopy = new ArrayMap<>(mListeners);
        }
        for (int i = 0; i < listenersCopy.size(); i++) {
            Listener listener = listenersCopy.keyAt(i);
            Executor executor = listenersCopy.valueAt(i);
            executor.execute(() -> listener.onQueryComplete(userId, success));
        }
    }

    @NonNull
    private static AllowlistRequest createAllowlistRequest(int userId) {
        Bundle requestData = new Bundle();
        // We need the whole list, not just installed apps
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, false);
        requestData.putParcelable(AllowlistManager.REQUEST_KEY_USER, UserHandle.of(userId));
        return new AllowlistRequest(ALLOWLIST_ID_REGISTERED_STORE, requestData);
    }

    private void updateAllowlistedPackages(int userId, Bundle responseData) {
        final boolean isRegionSupported = responseData != null && responseData.getBoolean(
                AllowlistManager.RESPONSE_KEY_REGISTERED_STORE_REGION_SUPPORTED, false);
        ArrayMap<String, RegisteredAppStoreRecord> newRegisteredAppStores =
                getNewRecordsFromResponse(userId, responseData);
        ArrayMap<Listener, Executor> listenersCopy;
        ArrayList<SignedPackage> added = new ArrayList<>();
        ArrayList<SignedPackage> removed = new ArrayList<>();
        boolean firstTimeProcessed;

        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null) {
                return;
            }

            userState.mIsRegionSupported = isRegionSupported;
            if (DEBUG) {
                Slog.i(TAG, "updateAllowlistedPackages: mIsRegionSupported set to "
                        + isRegionSupported + " for user " + userId);
            }

            ArrayMap<String, RegisteredAppStoreRecord> cachedStores =
                    userState.mRegisteredAppStores;

            // Process existing cached records to find removed and updated/changed packages.
            for (int i = cachedStores.size() - 1; i >= 0; i--) {
                String pkgName = cachedStores.keyAt(i);
                RegisteredAppStoreRecord existingRecord = cachedStores.valueAt(i);
                RegisteredAppStoreRecord newRecord = newRegisteredAppStores.remove(pkgName);
                if (newRecord == null) {
                    // A package in the existing record isn't included in the latest allowlist.
                    removed.add(existingRecord.getSignedPackage());
                    cachedStores.removeAt(i);
                } else {
                    if (!existingRecord.getSignedPackage().equals(
                            newRecord.getSignedPackage())) {
                        // The package is in the existing record but the cert in the
                        // allowlist has changed.
                        added.add(newRecord.getSignedPackage());
                        removed.add(existingRecord.getSignedPackage());
                    }
                    cachedStores.setValueAt(i, newRecord);
                }
            }

            // Whatever is left in newRegisteredAppStores are completely new additions.
            for (int i = 0; i < newRegisteredAppStores.size(); i++) {
                RegisteredAppStoreRecord newRecord = newRegisteredAppStores.valueAt(i);
                added.add(newRecord.getSignedPackage());
                cachedStores.put(newRecord.getSignedPackage().getPackageName(), newRecord);
            }

            firstTimeProcessed = !userState.mInitialQueryProcessed;
            userState.mInitialQueryProcessed = true;

            listenersCopy = new ArrayMap<>(mListeners);
        }

        // Notify listeners outside of the lock
        for (int i = 0; i < listenersCopy.size(); i++) {
            Listener listener = listenersCopy.keyAt(i);
            Executor executor = listenersCopy.valueAt(i);

            if (firstTimeProcessed) {
                executor.execute(() -> listener.onInitialQueryComplete(userId));
            } else {
                for (int j = 0; j < added.size(); j++) {
                    final SignedPackage p = added.get(j);
                    executor.execute(() -> listener.onAllowlistStatusChanged(p, userId, true));
                }
                for (int j = 0; j < removed.size(); j++) {
                    final SignedPackage p = removed.get(j);
                    executor.execute(() -> listener.onAllowlistStatusChanged(p, userId, false));
                }
            }
        }
    }

    @NonNull
    private static ArrayMap<String, RegisteredAppStoreRecord> getNewRecordsFromResponse(
            int userId, @NonNull Bundle responseData) {
        List<SignedPackageWithMetadata> allowedPackagesWithMetadata =
                responseData.getParcelableArrayList(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                        SignedPackageWithMetadata.class);

        ArrayMap<String, RegisteredAppStoreRecord> newRegisteredAppStores = new ArrayMap<>();

        if (allowedPackagesWithMetadata == null) {
            Slog.w(TAG, "getNewRecordsFromResponse: RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA "
                    + "is null in responseData for user " + userId);
            return newRegisteredAppStores;
        }

        if (DEBUG) {
            Slog.i(TAG, "getNewRecordsFromResponse: Received " + allowedPackagesWithMetadata.size()
                    + " package(s) with metadata from AllowlistManager for user " + userId);
        }

        for (int i = 0; i < allowedPackagesWithMetadata.size(); i++) {
            SignedPackageWithMetadata pMeta = allowedPackagesWithMetadata.get(i);
            if (pMeta == null) {
                Slog.w(TAG, "getNewRecordsFromResponse: SignedPackageWithMetadata is null at index "
                        + i + " for user " + userId);
                continue;
            }
            SignedPackage p = pMeta.getSignedPackage();
            Bundle pkgMeta = pMeta.getMetadata();
            if (p == null || pkgMeta == null) {
                Slog.w(TAG, "getNewRecordsFromResponse: SignedPackage or metadata is null at index "
                        + i + " for user " + userId + " (SignedPackage=" + p + ", metadata="
                        + pkgMeta + ")");
                continue;
            }
            String devName = pkgMeta.getString(
                    AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME);
            String storeUrl = pkgMeta.getString(
                    AllowlistManager.METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL);
            if (devName == null || storeUrl == null) {
                // Ignore allowlisted packages that do not provide developer name or store URL.
                Slog.w(TAG, "getNewRecordsFromResponse: Ignoring allowlisted package "
                        + p.getPackageName() + " for user " + userId
                        + " due to missing metadata: developerName=" + devName + ", storeUrl="
                        + storeUrl);
                continue;
            }
            boolean isRestricted = pkgMeta.getBoolean(
                    AllowlistManager.METADATA_KEY_REGISTERED_STORE_IS_RESTRICTED, false);
            PackageInstaller.RegisteredAppStoreInfo info =
                    new PackageInstaller.RegisteredAppStoreInfo(devName, Uri.parse(storeUrl));
            if (DEBUG) {
                String certDigestStr = p.hasCertificateDigest()
                        ? PackageUtils.toHexString(p.getCertificateDigest()) : "none";
                Slog.i(TAG, "getNewRecordsFromResponse: Valid allowlisted record added for user "
                        + userId + ": " + p.getPackageName() + " [devName=" + devName
                        + ", storeUrl=" + storeUrl + ", isRestricted=" + isRestricted
                        + ", certDigest=" + certDigestStr + "]");
            }
            newRegisteredAppStores.put(
                    p.getPackageName(), new RegisteredAppStoreRecord(p, info, isRestricted));
        }
        return newRegisteredAppStores;
    }

    /**
     * Checks if the given package name and {@link SigningDetails} are allowlisted
     * as a registered app store for the given user.
     *
     * @return {@code Boolean.TRUE} if allowlisted and signature matches,
     *         {@code Boolean.FALSE} if not allowlisted or signature mismatch,
     *         or {@code null} if the user state is not yet initialized or the initial query
     *         is pending.
     */
    @Nullable
    public Boolean isAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, int userId) {
        return isAllowlisted(packageName, signingDetails, null, null, userId);
    }

    /**
     * Checks if the given package name and {@link SigningDetails} are allowlisted
     * as a registered app store for the given user, using cached digests if available.
     *
     * @return {@code Boolean.TRUE} if allowlisted and signature matches,
     *         {@code Boolean.FALSE} if not allowlisted or signature mismatch,
     *         or {@code null} if the user state is not yet initialized or the initial query
     *         is pending.
     */
    @Nullable
    public Boolean isAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails,
            @Nullable byte[][] cachedDigests,
            @Nullable byte[][] cachedPastDigests,
            int userId) {
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(signingDetails);

        SignedPackage allowlistedPkg;
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null || !userState.mInitialQueryProcessed) {
                // If user state is not yet initialized or the initial query is pending, return
                // null to indicate an indeterminate state.
                if (DEBUG) {
                    Slog.i(TAG, "isAllowlisted: Package " + packageName
                            + " returned null for user " + userId
                            + ": UserState not initialized or initial query pending");
                }
                return null;
            }
            RegisteredAppStoreRecord record = userState.mRegisteredAppStores.get(packageName);
            if (record == null) {
                if (DEBUG) {
                    Slog.i(TAG, "isAllowlisted: Package " + packageName
                            + " is NOT in allowlist for user " + userId
                            + ". Known allowlisted packages for user " + userId + ": "
                            + userState.mRegisteredAppStores.keySet());
                }
                return false;
            }
            allowlistedPkg = record.getSignedPackage();
        }

        final boolean signatureMatch = matchesSignature(allowlistedPkg, signingDetails,
                cachedDigests, cachedPastDigests);
        if (!signatureMatch) {
            Slog.w(TAG, "isAllowlisted: Package " + packageName
                    + " is in allowlist for user " + userId + ", but SIGNATURE MISMATCH!");
        } else {
            if (DEBUG) {
                Slog.i(TAG, "isAllowlisted: Package " + packageName
                        + " IS allowlisted for user " + userId + " with matching signature");
            }
        }
        return signatureMatch;
    }

    static boolean matchesSignature(@NonNull SignedPackage signedPackage,
            @NonNull SigningDetails signingDetails) {
        return matchesSignature(signedPackage, signingDetails, null, null);
    }

    static boolean matchesSignature(@NonNull SignedPackage signedPackage,
            @NonNull SigningDetails signingDetails,
            @Nullable byte[][] cachedDigests,
            @Nullable byte[][] cachedPastDigests) {
        // In a testing environment, the cert digest can be null. Treat it as a match.
        final List<byte[]> expectedDigests = signedPackage.getCertificateDigestHistory();
        if (expectedDigests == null || expectedDigests.isEmpty()) {
            if (DEBUG) {
                Slog.i(TAG, "matchesSignature: SignedPackage " + signedPackage.getPackageName()
                        + " has no certificate digest; treating as match");
            }
            return true;
        }

        // 1. Check mSignatures (active signatures)
        final byte[][] certDigests = cachedDigests != null ? cachedDigests :
                (signingDetails.getSignatures() != null
                        ? PackageUtils.computeSignaturesSha256DigestsBytes(
                                signingDetails.getSignatures())
                        : null);
        if (certDigests != null) {
            for (int i = 0; i < certDigests.length; i++) {
                for (int j = 0; j < expectedDigests.size(); j++) {
                    if (Arrays.equals(certDigests[i], expectedDigests.get(j))) {
                        return true;
                    }
                }
            }
        }

        // 2. Check mPastSigningCertificates (signing history lineage)
        final byte[][] pastCertDigests = cachedPastDigests != null ? cachedPastDigests :
                (signingDetails.getPastSigningCertificates() != null
                        ? PackageUtils.computeSignaturesSha256DigestsBytes(
                                signingDetails.getPastSigningCertificates())
                        : null);
        if (pastCertDigests != null) {
            for (int i = 0; i < pastCertDigests.length; i++) {
                for (int j = 0; j < expectedDigests.size(); j++) {
                    if (Arrays.equals(pastCertDigests[i], expectedDigests.get(j))) {
                        return true;
                    }
                }
            }
        }

        StringJoiner expectedDigestsJoiner = new StringJoiner(", ");
        for (int i = 0; i < expectedDigests.size(); i++) {
            expectedDigestsJoiner.add(PackageUtils.toHexString(expectedDigests.get(i)));
        }
        Slog.w(TAG, "matchesSignature: Signature mismatch for " + signedPackage.getPackageName()
                + "! Expected digests: [" + expectedDigestsJoiner + "]"
                + ", active digests count: " + (certDigests != null ? certDigests.length : 0)
                + ", past digests count: "
                + (pastCertDigests != null ? pastCertDigests.length : 0));
        return false;
    }

    /**
     * Returns the {@link PackageInstaller.RegisteredAppStoreInfo} for a given allowlisted
     * package name and user, or {@code null} if not allowlisted or has no metadata.
     */
    @Nullable
    public PackageInstaller.RegisteredAppStoreInfo getRegisteredAppStoreInfo(
            @NonNull String packageName, int userId) {
        Objects.requireNonNull(packageName);
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null) {
                return null;
            }
            RegisteredAppStoreRecord record = userState.mRegisteredAppStores.get(packageName);
            return record != null ? record.getRegisteredAppStoreInfo() : null;
        }
    }

    /**
     * Returns whether the allowlisted registered app store is restricted for the given user,
     * or {@code false} if not allowlisted.
     */
    public boolean isRestricted(@NonNull String packageName, int userId) {
        Objects.requireNonNull(packageName);
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null) {
                return false;
            }
            RegisteredAppStoreRecord record = userState.mRegisteredAppStores.get(packageName);
            return record != null && record.isRestricted();
        }
    }

    /**
     * Returns whether the registered app store allowlist is supported in the current region
     * for the given user, or {@code false} if not initialized or unsupported.
     */
    public boolean isRegionSupported(int userId) {
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            return userState != null && userState.mIsRegionSupported;
        }
    }

    /**
     * Returns the list of {@link RegisteredAppStoreRecord} for all currently
     * allowlisted registered app stores for the given user.
     */
    @NonNull
    public List<RegisteredAppStoreRecord> getRegisteredAppStores(int userId) {
        synchronized (mLock) {
            UserState userState = mUserStates.get(userId);
            if (userState == null || userState.mRegisteredAppStores.isEmpty()) {
                return Collections.emptyList();
            }
            return new ArrayList<>(userState.mRegisteredAppStores.values());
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
