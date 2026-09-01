/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.appfunctions.allowlist;

import static android.os.allowlist.AllowlistManager.RESPONSE_STATUS_ERROR_INVALID_REQUEST;
import static android.os.allowlist.AllowlistManager.RESPONSE_STATUS_ERROR_NETWORK;
import static android.os.allowlist.AllowlistManager.RESPONSE_STATUS_ERROR_PROVIDER;
import static android.permission.flags.Flags.allowlistV2ChangesEnabled;
import static com.android.server.appfunctions.AppFunctionExecutors.THREAD_POOL_EXECUTOR;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.appfunctions.flags.Flags;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistManager.ResponseStatus;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.os.allowlist.SignedPackageMultiMap;
import android.os.allowlist.SignedPackageWithMetadataMultiMap;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.infra.AndroidFuture;
import com.android.server.appfunctions.NamedThreadFactory;
import com.android.server.appfunctions.PackageUtils;
import com.android.server.appfunctions.PackageUtilsImpl;
import com.android.server.appfunctions.ServiceConfig;
import com.android.server.appfunctions.ServiceConfigImpl;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Implementation of {@link AppFunctionAllowlistReader} to read allowlist from the system service.
 *
 * <p>This reader supports two formats of the allowlist provided by the system:
 *
 * <ul>
 *   <li><b>V1:</b> A standard mapping of agent packages to target packages.
 *   <li><b>V2:</b> An enhanced mapping that includes metadata, which explicitly defines whether an
 *       agent requires a preinstalled or known-signer check.
 * </ul>
 *
 * <p>When resolving the allowlist, the reader prioritizes the V2 format if the V2 feature flag is
 * enabled. If the parsed V2 allowlist is empty (e.g., the provider has not been updated) or the
 * flag is disabled, it falls back to the V1 format.
 */
public class SystemAppFunctionAllowlistReader implements AppFunctionAllowlistReader {
    private static final String TAG = "AppFunctionAllowlistReader";
    private static final boolean DEBUG = Build.TYPE.equals("eng");

    private static SystemAppFunctionAllowlistReader sInstance = null;

    private final Object mCacheLock = new Object();

    /**
     * The local cache of the allowlist.
     *
     * <p>When using the cache, check {@link #mIsFullyCached} to determine if the cache is complete.
     */
    @GuardedBy("mCacheLock")
    @Nullable
    private ArrayMap<SignedPackage, AllowlistEntry> mCache = null;

    /**
     * Indicates whether mCache stores the complete allowlist from the remote source.
     *
     * <p>It is guaranteed that there is no partial agent entry in the cache, i.e. an entry must
     * contain all its targets. In other words, a remote query is only needed the cache is not
     * complete and the agent entry is not in the cache.
     */
    @GuardedBy("mCacheLock")
    private boolean mIsFullyCached = false;

    @GuardedBy("mCacheLock")
    @Nullable
    private AndroidFuture<Void> mCachePopulationFuture = null;

    /**
     * Current future for notifying allowlist changes to clients. Only used by the shell command to
     * wait for the notification to complete.
     */
    @Nullable private volatile CompletableFuture<Void> mNotifyAllowlistChangedFuture = null;

    private volatile long mLastUpdatedTimestamp = 0;

    private final Object mListenerLock = new Object();

    @GuardedBy("mListenerLock")
    private OnAllowlistChangedListener mOnAllowlistChangedListener = null;

    /** Listener for dispatching allowlist change notifications to clients. */
    @Nullable private AllowlistChangeListener mAllowlistListener;

    private final PackageManager mPackageManager;

    private final AllowlistManager mAllowlistManager;

    private final ServiceConfig mServiceConfig;

    private final Executor mBackgroundExecutor;

    @NonNull private final Context mContext;
    @Nullable private final PackageUtils mPackageUtils;

    private volatile String mAllowedTestCaller = null;

    @VisibleForTesting
    public SystemAppFunctionAllowlistReader(
            @NonNull Context context,
            @NonNull PackageManager packageManager,
            @NonNull AllowlistManager allowlistManager,
            @NonNull ServiceConfig serviceConfig,
            @NonNull Executor backgroundExecutor,
            @Nullable PackageUtils packageUtils) {
        mContext = Objects.requireNonNull(context);
        mPackageManager = Objects.requireNonNull(packageManager);
        mAllowlistManager = Objects.requireNonNull(allowlistManager);
        mServiceConfig = Objects.requireNonNull(serviceConfig);
        mBackgroundExecutor = Objects.requireNonNull(backgroundExecutor);
        mPackageUtils = packageUtils;
    }

    /**
     * Ensures local cache is populated from the remote source.
     *
     * <p>If the cache is already populated or a population query is currently in flight, this
     * method returns immediately.
     */
    @NonNull
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private AndroidFuture<Void> ensureCachePopulated() {
        AndroidFuture<Void> futureToFetch = null;
        synchronized (mCacheLock) {
            if (mCache != null) {
                return AndroidFuture.completedFuture(null);
            }
            if (mCachePopulationFuture != null) {
                return mCachePopulationFuture;
            }
            futureToFetch = new AndroidFuture<>();
            mCachePopulationFuture = futureToFetch;
        }
        var unused = fetchRemoteAndPopulateCache(futureToFetch);
        return futureToFetch;
    }

    /**
     * Fetches the allowlist from the remote source and populates the local cache.
     *
     * <p>The caller must set {@code mCachePopulationFuture} to the provided future while holding
     * {@code mCacheLock} before invoking this method.
     *
     * @param cachePopulationFuture A future to be completed when the cache population is complete.
     */
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private AndroidFuture<Map<SignedPackage, AllowlistEntry>> fetchRemoteAndPopulateCache(
            @NonNull AndroidFuture<Void> cachePopulationFuture) {
        AllowlistRequest request = buildAllowlistRequest(new ArrayList<>());
        AndroidFuture<Map<SignedPackage, AllowlistEntry>> resultFuture =
                queryAllowlistFuture(request);

        resultFuture =
                resultFuture.whenComplete(
                        (parsedEntries, ex) -> {
                            if (ex == null) {
                                populateCacheFromResult(parsedEntries, cachePopulationFuture);
                                cachePopulationFuture.complete(null);
                            } else {
                                Slog.e(TAG, "Failed to fetch the remote allowlist.", ex);
                                synchronized (mCacheLock) {
                                    if (cachePopulationFuture == mCachePopulationFuture) {
                                        // Clear the cache to allow for a retry next time.
                                        mCache = null;
                                        mIsFullyCached = false;
                                        mLastUpdatedTimestamp = SystemClock.elapsedRealtime();
                                    }
                                }
                                cachePopulationFuture.completeExceptionally(ex);
                            }
                        });

        var unused =
                cachePopulationFuture.whenComplete(
                        (unusedEx, ex) -> {
                            synchronized (mCacheLock) {
                                if (mCachePopulationFuture == cachePopulationFuture) {
                                    mCachePopulationFuture = null;
                                }
                            }
                        });

        return resultFuture;
    }

    /** Populates the local cache with the parsed entries from the remote source. */
    private void populateCacheFromResult(
            @Nullable Map<SignedPackage, AllowlistEntry> parsedEntries,
            @NonNull AndroidFuture<Void> cachePopulationFuture) {
        if (parsedEntries == null) {
            return;
        }
        int limit = mServiceConfig.getAppFunctionAllowlistCacheSize();
        ArrayMap<SignedPackage, AllowlistEntry> newCache = new ArrayMap<>();

        boolean isFullyCached = true;
        int totalWeight = 0;
        for (Map.Entry<SignedPackage, AllowlistEntry> entry : parsedEntries.entrySet()) {
            AllowlistEntry allowlistEntry = entry.getValue();
            int entryWeight = 1 + allowlistEntry.getTargets().size();
            if (totalWeight + entryWeight <= limit) {
                newCache.put(entry.getKey(), allowlistEntry);
                totalWeight += entryWeight;
            } else {
                isFullyCached = false;
                break;
            }
        }

        synchronized (mCacheLock) {
            if (mCachePopulationFuture == cachePopulationFuture) {
                mCache = newCache;
                mIsFullyCached = isFullyCached;
                mLastUpdatedTimestamp = SystemClock.elapsedRealtime();
                return;
            }
        }
    }

    /**
     * Sets the temporary caller package.
     *
     * <p>This should only be used by shell command for testing.
     */
    public void setTemporaryCaller(@Nullable String packageName) {
        mAllowedTestCaller = packageName;
    }

    @Override
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    public void startObservingAllowlistChanges(@Nullable AllowlistChangeListener listener) {
        if (listener != null) {
            mAllowlistListener = listener;
        }
        maybeStartAlowlistListener();
    }

    @NonNull
    private CompletableFuture<Void> notifyAllowlistChanged(@NonNull String callingPackage) {
        if (mAllowlistListener != null) {
            return mAllowlistListener.onAllowlistChanged(callingPackage);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    public CompletableFuture<Boolean> isAllowlisted(
            @NonNull String agentPackageName, @NonNull String targetPackageName, int userId) {
        if (agentPackageName.equals(targetPackageName)) {
            // Interaction with the app's own AppFunction is implicitly allowed.
            return AndroidFuture.completedFuture(true);
        }

        return getAllowlistedTargetPackages(agentPackageName, userId)
                .thenApply(
                        (allowlistTargets) -> {
                            boolean isAllowlisted = allowlistTargets != null
                                    && (allowlistTargets.contains(WILDCARD_PACKAGE_NAME)
                                            || allowlistTargets.contains(targetPackageName));
                            if (!isAllowlisted) {
                                Slog.i(TAG, "Access denied. Agent " + agentPackageName
                                        + " is not allowlisted to call " + targetPackageName
                                        + ". Allowed targets: " + allowlistTargets);
                            }
                            return isAllowlisted;
                        });
    }

    @Override
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    public CompletableFuture<Set<String>> getAllowlistedTargetPackages(
            @NonNull String agentPackageName, int userId) {
        PackageInfo agentPackageInfo = getPackageInfo(agentPackageName, userId);
        if (agentPackageInfo == null) {
            Slog.w(TAG, "Access denied. Package info not found for agent: "
                    + agentPackageName);
            return AndroidFuture.completedFuture(null);
        }

        SignedPackage agentSignedPackage = createSignedPackage(agentPackageInfo);
        if (agentSignedPackage == null) {
            return AndroidFuture.completedFuture(null);
        }

        maybeStartAlowlistListener();
        return fetchAllowlistEntry(agentSignedPackage)
                .thenApply(
                        (allowlistEntry) -> {
                            if (allowlistEntry == null) {
                                Slog.i(TAG, "Access denied. Agent is not in the allowlist: "
                                        + agentPackageName);
                                return null;
                            }
                            if (allowlistEntry.isRequirePreinstalledCheck()) {
                                if (allowlistV2ChangesEnabled()) {
                                    Objects.requireNonNull(mPackageUtils);
                                    if (!isPreinstalledOrTestCaller(agentPackageName)) {
                                        Slog.i(TAG, "Access denied. Agent failed "
                                                + "privileged/known signer check: "
                                                + agentPackageName);
                                        return null;
                                    }
                                }
                            }
                            return (Set<String>) allowlistEntry.getTargets();
                        })
                .exceptionally(
                        (exception) -> {
                            Slog.w(
                                    TAG,
                                    "Fail to get allowlist targets for "
                                            + agentPackageName
                                            + " in user "
                                            + userId,
                                    exception);
                            Throwable cause = exception;
                            if (exception instanceof java.util.concurrent.CompletionException
                                    && exception.getCause() != null) {
                                cause = exception.getCause();
                            }
                            if (cause instanceof AllowlistResponseException) {
                                int status = ((AllowlistResponseException) cause).getStatus();
                                if (status == RESPONSE_STATUS_ERROR_PROVIDER
                                        || status == RESPONSE_STATUS_ERROR_INVALID_REQUEST
                                        || status == RESPONSE_STATUS_ERROR_NETWORK) {
                                    // In V2, EXECUTE_APP_FUNCTIONS is a normal permission, so
                                    // we should at least check if the agent is preinstalled before
                                    // failing open.
                                    if (allowlistV2ChangesEnabled()
                                            && !isPreinstalledOrTestCaller(agentPackageName)) {
                                        Slog.w(TAG, "Access denied. Failed to retrieve "
                                                + "allowlist for " + agentPackageName
                                                + " (status " + status + ") and agent is "
                                                + "not privileged/known signer.");
                                        return null;
                                    }
                                    Slog.i(TAG, "Access fallback. Failed to retrieve "
                                            + "allowlist for " + agentPackageName
                                            + " (status " + status + "), failing open "
                                            + "because agent is privileged/known signer.");
                                    return Set.of(WILDCARD_PACKAGE_NAME);
                                }
                            }
                            return null;
                        });
    }

    private boolean isPreinstalledOrTestCaller(String packageName) {
        boolean isPrivOrKnownSigner = mPackageUtils.isPrivilegedOrKnownSigner(packageName);
        boolean isAllowedTestCaller = packageName.equals(mAllowedTestCaller);
        return isPrivOrKnownSigner || isAllowedTestCaller;
    }

    @Override
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    public CompletableFuture<Boolean> isAllowlistedAgent(
            @NonNull String agentPackageName, int userId) {
        return getAllowlistedTargetPackages(agentPackageName, userId)
                .thenApply((allowlistTargets) -> allowlistTargets != null);
    }

    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private void maybeStartAlowlistListener() {
        synchronized (mListenerLock) {
            if (mOnAllowlistChangedListener != null) {
                return;
            }
            mOnAllowlistChangedListener = new OnAllowlistChangedListener();
        }
        Bundle requestData = new Bundle();
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        AllowlistRequest request =
                new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_APP_FUNCTION, requestData);

        if (DEBUG) {
            Slog.d(TAG, "Start allowlist listener");
        }
        mAllowlistManager.addOnAllowlistChangedListener(
                request, mBackgroundExecutor, mOnAllowlistChangedListener);
    }

    /**
     * Gets an {@link AllowlistEntry} for {@code agentSignedPackage} from AllowlistManager or cache.
     *
     * <p>Lazily retrieve from the remote source if unavailable in local cache.
     *
     * @return CompletableFuture completing with the {@link AllowlistEntry}, or with {@code null} if
     *     the agent is not in the allowlist.
     */
    @NonNull
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private AndroidFuture<AllowlistEntry> fetchAllowlistEntry(
            @NonNull SignedPackage agentSignedPackage) {
        return ensureCachePopulated()
                .thenCompose(
                        (unused) -> {
                            synchronized (mCacheLock) {
                                if (mCache != null) {
                                    AllowlistEntry entry =
                                            findAllowlistEntry(mCache, agentSignedPackage);
                                    if (entry != null) {
                                        return AndroidFuture.completedFuture(entry);
                                    }
                                }
                                if (mIsFullyCached) {
                                    return AndroidFuture.completedFuture(null);
                                }
                            }
                            // mIsFullyCached is false. We need to query the remote source
                            // because we didn't cache the full allowlist.
                            ArrayList<SignedPackage> agentSignedPackages = new ArrayList<>();
                            agentSignedPackages.add(agentSignedPackage);
                            AllowlistRequest request = buildAllowlistRequest(agentSignedPackages);
                            return queryAllowlistFuture(request)
                                    .thenApply(
                                            (parsedEntries) ->
                                                    findAllowlistEntry(
                                                            parsedEntries, agentSignedPackage));
                        });
    }

    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private AndroidFuture<Map<SignedPackage, AllowlistEntry>> queryAllowlistFuture(
            @NonNull AllowlistRequest request) {
        AndroidFuture<Map<SignedPackage, AllowlistEntry>> future = new AndroidFuture<>();
        try {
            mAllowlistManager.queryAllowlist(
                    request,
                    THREAD_POOL_EXECUTOR,
                    new Consumer<>() {
                        @Override
                        public void accept(@NonNull AllowlistResponse response) {
                            if (response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                                future.completeExceptionally(
                                        new AllowlistResponseException(
                                                "Unable to resolve allowlist from remote source.",
                                                response.getStatus()));
                                return;
                            }
                            future.complete(parseAllowlistMap(response));
                        }
                    });
        } catch (Throwable t) {
            Slog.e(TAG, "Synchronous exception during queryAllowlist", t);
            future.completeExceptionally(t);
        }
        return future;
    }

    private static Map<SignedPackage, AllowlistEntry> parseAllowlistMap(
            @NonNull AllowlistResponse response) {
        Map<SignedPackage, AllowlistEntry> result = new ArrayMap<>();
        Bundle responseData = response.getData();
        if (responseData == null) {
            return result;
        }

        if (allowlistV2ChangesEnabled()) {
            result.putAll(parseAllowlistMapV2(responseData));
        }

        // If the allowlist provider is not updated to v2 or the v2 flag is disabled, we will use
        // the v1 allowlist.
        if (result.isEmpty()) {
            result.putAll(parseAllowlistMapV1(responseData));
        }

        return result;
    }

    @NonNull
    private static Map<SignedPackage, AllowlistEntry> parseAllowlistMapV2(
            @NonNull Bundle responseData) {
        Map<SignedPackage, AllowlistEntry> result = new ArrayMap<>();
        SignedPackageWithMetadataMultiMap allowlistMultiMap =
                responseData.getParcelable(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP,
                        SignedPackageWithMetadataMultiMap.class);
        if (allowlistMultiMap == null || allowlistMultiMap.getMap() == null) {
            return result;
        }
        for (SignedPackageWithMetadata key : allowlistMultiMap.getMap().keySet()) {
            SignedPackage signedPackage = key.getSignedPackage();
            Bundle metadata = key.getMetadata();
            boolean requirePreinstalledCheck = true;
            if (metadata != null) {
                if (metadata.getBoolean(
                        AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, false)) {
                    requirePreinstalledCheck = false;
                } else if (metadata.getBoolean(
                        AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_PREINSTALLED, false)) {
                    requirePreinstalledCheck = true;
                } else {
                    Slog.w(
                            TAG,
                            "No app function type metadata found for "
                                    + signedPackage.getPackageName()
                                    + ". Defaulting to preinstalled check.");
                }
            } else {
                Slog.w(
                        TAG,
                        "No metadata bundle found for "
                                + signedPackage.getPackageName()
                                + ". Defaulting to preinstalled check.");
            }

            List<SignedPackageWithMetadata> targetSignedPackages =
                    allowlistMultiMap.getMap().get(key);
            ArraySet<String> allowlistTargets = new ArraySet<>();
            if (targetSignedPackages != null) {
                for (SignedPackageWithMetadata target : targetSignedPackages) {
                    allowlistTargets.add(getPackageNameOrWildcard(target.getSignedPackage()));
                }
            }
            result.put(
                    signedPackage, new AllowlistEntry(allowlistTargets, requirePreinstalledCheck));
        }
        return result;
    }

    @NonNull
    private static Map<SignedPackage, AllowlistEntry> parseAllowlistMapV1(
            @NonNull Bundle responseData) {
        Map<SignedPackage, AllowlistEntry> result = new ArrayMap<>();
        SignedPackageMultiMap allowlistV1MultiMap =
                responseData.getParcelable(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                        SignedPackageMultiMap.class);
        if (allowlistV1MultiMap != null && allowlistV1MultiMap.getMap() != null) {
            // When the V2 flag is disabled, EXECUTE_APP_FUNCTIONS is already a
            // privileged|knownSigner permission, so the explicit preinstalled/known-signer
            // check is not needed.
            boolean requirePreinstalledCheck = allowlistV2ChangesEnabled();
            for (Map.Entry<SignedPackage, List<SignedPackage>> entry :
                    allowlistV1MultiMap.getMap().entrySet()) {
                ArraySet<String> allowlistTargets = new ArraySet<>();
                List<SignedPackage> targets = entry.getValue();
                if (targets != null) {
                    for (SignedPackage targetSignedPackage : targets) {
                        allowlistTargets.add(getPackageNameOrWildcard(targetSignedPackage));
                    }
                }
                result.put(
                        entry.getKey(),
                        new AllowlistEntry(allowlistTargets, requirePreinstalledCheck));
            }
        }
        return result;
    }

    @Nullable
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
    private PackageInfo getPackageInfo(@NonNull String packageName, int userId) {
        try {
            return mPackageManager.getPackageInfoAsUser(
                    packageName, /* flags= */ PackageManager.GET_SIGNING_CERTIFICATES, userId);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Unable to resolve PackageInfo for " + packageName + " in user " + userId);
            return null;
        }
    }

    private final class OnAllowlistChangedListener implements Consumer<AllowlistRequest> {
        @Override
        @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
        public void accept(AllowlistRequest request) {
            ArrayMap<SignedPackage, AllowlistEntry> oldCache;
            AndroidFuture<Void> forceRefreshFuture = new AndroidFuture<>();
            synchronized (mCacheLock) {
                oldCache = mCache != null ? new ArrayMap<>(mCache) : new ArrayMap<>();
                mCachePopulationFuture = forceRefreshFuture;
            }
            if (DEBUG) {
                Slog.i(TAG, "OnAllowlistChangedListener.accept called");
            }
            // Fetch the remote allowlist and update the cache.
            fetchRemoteAndPopulateCache(forceRefreshFuture)
                    .thenAcceptAsync(
                            (parsedEntries) -> handleNotifications(parsedEntries, oldCache),
                            mBackgroundExecutor)
                    .exceptionally(
                            (ex) -> {
                                Slog.w(TAG, "OnAllowlistChangedListener failed", ex);
                                return null;
                            });
        }

        private void handleNotifications(
                @NonNull Map<SignedPackage, AllowlistEntry> parsedEntries,
                @NonNull ArrayMap<SignedPackage, AllowlistEntry> oldCache) {
            if (!Flags.enableAllowlistInGetStateApi()) {
                return;
            }
            List<CompletableFuture<Void>> notifyFutures = new ArrayList<>();
            // If the cache is incomplete, it causes these two issues:
            // 1. Over-notify: Triggers alerts for allowed items omitted from the cache.
            // 2. Under-notify: Misses alerts for omitted items that are later deleted remotely.
            // These are acceptable trade-offs to keep the cache size bounded.
            for (Map.Entry<SignedPackage, AllowlistEntry> entry : parsedEntries.entrySet()) {
                SignedPackage agent = entry.getKey();
                AllowlistEntry newEntry = entry.getValue();
                AllowlistEntry oldEntry = oldCache.get(agent);
                if (oldEntry == null || !oldEntry.equals(newEntry)) {
                    notifyFutures.add(notifyAllowlistChanged(agent.getPackageName()));
                }
            }
            for (SignedPackage oldAgent : oldCache.keySet()) {
                if (!parsedEntries.containsKey(oldAgent)) {
                    notifyFutures.add(notifyAllowlistChanged(oldAgent.getPackageName()));
                }
            }
            mNotifyAllowlistChangedFuture =
                    CompletableFuture.allOf(notifyFutures.toArray(new CompletableFuture[0]));
        }
    }

    /** Synchronously flushes pending allowlist change processing and notifications. */
    public void flushAllowlistChanges() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        mBackgroundExecutor.execute(() -> future.complete(null));
        try {
            future.get(5, TimeUnit.SECONDS);
            if (mNotifyAllowlistChangedFuture != null) {
                mNotifyAllowlistChangedFuture.get(5, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            Slog.w(TAG, "Timed out waiting for allowlist changes flush", e);
        }
    }

    private static String getPackageNameOrWildcard(@NonNull SignedPackage signedPackage) {
        return signedPackage.isWildcardPackageName()
                ? WILDCARD_PACKAGE_NAME
                : signedPackage.getPackageName();
    }

    /**
     * Finds an {@link AllowlistEntry} matching {@code agentSignedPackage}, checking exact
     * match first and falling back to certificate history matching.
     */
    @Nullable
    private static AllowlistEntry findAllowlistEntry(
            @Nullable Map<SignedPackage, AllowlistEntry> entries,
            @NonNull SignedPackage agentSignedPackage) {
        if (entries == null) {
            return null;
        }
        AllowlistEntry exactMatch = entries.get(agentSignedPackage);
        if (exactMatch != null) {
            return exactMatch;
        }
        if (!allowlistV2ChangesEnabled()) {
            return null;
        }
        for (Map.Entry<SignedPackage, AllowlistEntry> entry : entries.entrySet()) {
            if (packageSignatureMatches(agentSignedPackage, entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Checks if {@code agentSignedPackage} matches {@code allowlistedPackage}, verifying
     * package name and ensuring the allowlisted certificate is present in the agent's history.
     */
    @VisibleForTesting
    static boolean packageSignatureMatches(
            @NonNull SignedPackage agentSignedPackage,
            @NonNull SignedPackage allowlistedPackage) {
        // Wildcard package names are not supported for agents.
        if (allowlistedPackage.isWildcardPackageName()) {
            return false;
        }
        if (!Objects.equals(
                agentSignedPackage.getPackageName(),
                allowlistedPackage.getPackageName())) {
            return false;
        }
        if (!allowlistedPackage.hasCertificateDigest()) {
            return false;
        }
        List<byte[]> agentHistory = agentSignedPackage.getCertificateDigestHistory();
        if (agentHistory == null) {
            return false;
        }
        byte[] allowlistDigest = allowlistedPackage.getCertificateDigest();
        for (byte[] agentDigest : agentHistory) {
            if (Arrays.equals(allowlistDigest, agentDigest)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds an {@link AllowlistRequest} for the given filter agent packages.
     *
     * <p>If the filter agent packages list is empty, the request will match all agent packages.
     *
     * @param filterAgentPackages The filter agent packages.
     * @return The {@link AllowlistRequest}.
     */
    @NonNull
    private AllowlistRequest buildAllowlistRequest(
            @NonNull ArrayList<SignedPackage> filterAgentPackages) {
        Bundle requestData = new Bundle();
        // Empty filter means match all
        requestData.putParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, filterAgentPackages);
        requestData.putParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_TARGETS, new ArrayList<>());
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        return new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_APP_FUNCTION, requestData);
    }

    @Nullable
    private SignedPackage createSignedPackage(@NonNull PackageInfo packageInfo) {
        if (allowlistV2ChangesEnabled()) {
            List<byte[]> certDigestHistory = getCertificateDigestHistory(packageInfo);
            if (certDigestHistory == null) {
                return null;
            }
            return SignedPackage.createWithCertificateDigestHistory(
                    packageInfo.packageName, certDigestHistory);
        } else {
            byte[] agentLatestCertificate = getLatestCertificateDigest(packageInfo);
            if (agentLatestCertificate == null) {
                return null;
            }
            return new SignedPackage(
                    packageInfo.packageName,
                    android.util.PackageUtils.computeSha256DigestBytes(agentLatestCertificate));
        }
    }

    @Nullable
    private List<byte[]> getCertificateDigestHistory(@NonNull PackageInfo packageInfo) {
        SigningInfo signingInfo = packageInfo.signingInfo;
        if (signingInfo == null) {
            if (DEBUG) {
                Slog.d(TAG, "Unable to resolve SigningInfo from " + packageInfo.packageName);
            }
            return null;
        }
        // Multi-signer packages are not supported.
        Signature[] histories = signingInfo.getSigningCertificateHistory();
        if (histories == null || histories.length == 0) {
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "Unable to resolve certificate history from " + packageInfo.packageName);
            }
            return null;
        }
        List<byte[]> digests = new ArrayList<>(histories.length);
        for (Signature signature : histories) {
            digests.add(
                    android.util.PackageUtils.computeSha256DigestBytes(signature.toByteArray()));
        }
        return digests;
    }

    @Nullable
    private byte[] getLatestCertificateDigest(@NonNull PackageInfo packageInfo) {
        SigningInfo signingInfo = packageInfo.signingInfo;
        if (signingInfo == null) {
            if (DEBUG) {
                Slog.d(TAG, "Unable to resolve SigningInfo from " + packageInfo.packageName);
            }
            return null;
        }
        // Multi-signer packages are not supported.
        Signature[] histories = signingInfo.getSigningCertificateHistory();
        if (histories == null || histories.length == 0) {
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "Unable to resolve certificate history from " + packageInfo.packageName);
            }
            return null;
        }
        return histories[histories.length - 1].toByteArray();
    }

    private static final class AllowlistResponseException extends Exception {
        private final int mStatus;

        public AllowlistResponseException(String message, int status) {
            super(message);
            mStatus = status;
        }

        @ResponseStatus
        public int getStatus() {
            return mStatus;
        }

        @Override
        public String toString() {
            return super.toString() + " (status: " + mStatus + ")";
        }
    }

    @Override
    public void dump(@NonNull PrintWriter pw) {
        pw.println("SystemAppFunctionAllowlistReader:");
        pw.println("  Allowed Test Caller: " + mAllowedTestCaller);

        synchronized (mCacheLock) {
            pw.println("  Cache Fully Cached: " + mIsFullyCached);
            pw.println("  Cache:");
            if (mCache == null) {
                pw.println("    null");
            } else {
                int size = mCache.size();
                for (int i = 0; i < size; i++) {
                    pw.println("    " + mCache.keyAt(i).toString() + ": " + mCache.valueAt(i));
                }
            }
        }
    }

    private static final class AllowlistEntry {
        @NonNull private final ArraySet<String> mTargets;
        private final boolean mRequirePreinstalledCheck;

        AllowlistEntry(@NonNull ArraySet<String> targets, boolean requirePreinstalledCheck) {
            mTargets = Objects.requireNonNull(targets);
            mRequirePreinstalledCheck = requirePreinstalledCheck;
        }

        @NonNull
        ArraySet<String> getTargets() {
            return mTargets;
        }

        boolean isRequirePreinstalledCheck() {
            return mRequirePreinstalledCheck;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AllowlistEntry)) return false;
            AllowlistEntry that = (AllowlistEntry) o;
            return mRequirePreinstalledCheck == that.mRequirePreinstalledCheck
                    && Objects.equals(mTargets, that.mTargets);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mTargets, mRequirePreinstalledCheck);
        }

        @Override
        public String toString() {
            return "AllowlistEntry{targets="
                    + mTargets
                    + ", requirePreinstalledCheck="
                    + mRequirePreinstalledCheck
                    + "}";
        }
    }

    /** Dumps the current cache state for testing as a JSON string. */
    public void dumpCache(@NonNull java.io.PrintWriter pw) {
        synchronized (mCacheLock) {
            try {
                org.json.JSONObject result = new org.json.JSONObject();
                result.put("last_updated_timestamp", mLastUpdatedTimestamp);

                if (mCache == null) {
                    result.put("entries", org.json.JSONObject.NULL);
                } else {
                    org.json.JSONArray jsonArray = new org.json.JSONArray();
                    for (Map.Entry<SignedPackage, AllowlistEntry> entry : mCache.entrySet()) {
                        org.json.JSONObject jsonEntry = new org.json.JSONObject();
                        jsonEntry.put("agent", entry.getKey().getPackageName());

                        org.json.JSONArray jsonTargets = new org.json.JSONArray();
                        for (String target : entry.getValue().getTargets()) {
                            jsonTargets.put(target);
                        }
                        jsonEntry.put("targets", jsonTargets);
                        jsonEntry.put(
                                "requirePreinstalled",
                                entry.getValue().isRequirePreinstalledCheck());

                        jsonArray.put(jsonEntry);
                    }
                    result.put("entries", jsonArray);
                }
                pw.println(result.toString());
            } catch (org.json.JSONException e) {
                pw.println("Failed to dump cache as JSON: " + e.getMessage());
            }
        }
    }

    /** Gets the singleton instance. */
    public static synchronized SystemAppFunctionAllowlistReader getInstance(
            @NonNull Context context) {
        Objects.requireNonNull(context);
        if (sInstance == null) {
            sInstance =
                    new SystemAppFunctionAllowlistReader(
                            context,
                            context.getPackageManager(),
                            context.getSystemService(AllowlistManager.class),
                            new ServiceConfigImpl(),
                            Executors.newSingleThreadExecutor(
                                    new NamedThreadFactory("AppFunctionAllowlistReader-Thread")),
                            allowlistV2ChangesEnabled() ? new PackageUtilsImpl(context) : null);
        }
        return sInstance;
    }
}
