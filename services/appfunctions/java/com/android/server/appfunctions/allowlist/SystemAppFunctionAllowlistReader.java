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
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistManager.ResponseStatus;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.os.allowlist.SignedPackageMultiMap;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Implementation of {@link AppFunctionAllowlistReader} to read allowlist from system service. */
public class SystemAppFunctionAllowlistReader implements AppFunctionAllowlistReader {
    private static final String TAG = "AppFunctionAllowlistReader";
    private static final boolean DEBUG = Build.TYPE.equals("eng");

    private static SystemAppFunctionAllowlistReader sInstance = null;

    private final Object mCacheLock = new Object();

    // TODO: b/517479980 - Use a LRU cache at least for target packages if it's not removed soon.
    @GuardedBy("mCacheLock")
    private final ArrayMap<SignedPackage, ArraySet<String>> mCache;

    private final Object mListenerLock = new Object();

    @GuardedBy("mListenerLock")
    private OnAllowlistChangedListener mOnAllowlistChangedListener = null;

    /** Listener for dispatching allowlist change notifications to clients. */
    @Nullable private AllowlistChangeListener mAllowlistListener;

    private final PackageManager mPackageManager;

    private final AllowlistManager mAllowlistManager;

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
        mBackgroundExecutor = Objects.requireNonNull(backgroundExecutor);
        mPackageUtils = packageUtils;
        mCache = new ArrayMap<>();
    }

    /**
     * Purge the cache.
     *
     * <p>This should only be used by shell command for testing.
     */
    public void purgeCache() {
        synchronized (mCacheLock) {
            mCache.clear();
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
    public void startObservingAllowlistChanges(@NonNull AllowlistChangeListener listener) {
        if (!Flags.enableAllowlistInGetStateApi() || mAllowlistListener != null) {
            return;
        }
        mAllowlistListener = Objects.requireNonNull(listener);
        maybeStartAlowlistListener();
    }

    private void notifyAllowlistChanged(@NonNull String callingPackage) {
        if (mAllowlistListener != null) {
            mAllowlistListener.onAllowlistChanged(callingPackage);
        }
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
                        (allowlistTargets) ->
                                allowlistTargets != null && (
                                allowlistTargets.contains(WILDCARD_PACKAGE_NAME)
                                        || allowlistTargets.contains(targetPackageName)));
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
        if (android.permission.flags.Flags.allowlistV2ChangesEnabled()) {
            Objects.requireNonNull(mPackageUtils);
            // TODO(524158227): Only check isPrivilegedOrKnownSigner when the allowlist metadata
            // says it's required.
            boolean isPrivOrKnownSigner = mPackageUtils.isPrivilegedOrKnownSigner(agentPackageName);
            boolean isAllowedTestCaller = agentPackageName.equals(mAllowedTestCaller);
            if (!isPrivOrKnownSigner && !isAllowedTestCaller) {
                return AndroidFuture.completedFuture(null);
            }
        }

        PackageInfo agentPackageInfo = getPackageInfo(agentPackageName, userId);
        if (agentPackageInfo == null) {
            return AndroidFuture.completedFuture(null);
        }

        byte[] agentLatestCertificate = getLatestCertificateDigest(agentPackageInfo);
        if (agentLatestCertificate == null) {
            return AndroidFuture.completedFuture(null);
        }
        SignedPackage agentSignedPackage =
                new SignedPackage(
                        agentPackageName,
                        android.util.PackageUtils.computeSha256DigestBytes(agentLatestCertificate));

        maybeStartAlowlistListener();
        return fetchTargetsFromAllowlistManager(agentSignedPackage)
                .thenApply((allowlistTargets) -> {
                    if (allowlistTargets == null) {
                        return null;
                    }
                    return (Set<String>) allowlistTargets;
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
                            if (exception instanceof AllowlistResponseException) {
                                int status = ((AllowlistResponseException) exception).getStatus();
                                if (status == RESPONSE_STATUS_ERROR_PROVIDER
                                        || status == RESPONSE_STATUS_ERROR_INVALID_REQUEST
                                        || status == RESPONSE_STATUS_ERROR_NETWORK) {
                                    return Set.of(WILDCARD_PACKAGE_NAME);
                                }
                            }
                            return null;
                        });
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
                .thenApply(
                        (allowlistTargets) ->
                                allowlistTargets != null);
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
     * Gets a list of targets for {@code agentSignedPackage} from AllowlistManager or cache.
     *
     * <p>Lazily retrieve from the remote source if unavailable in local cache. In most cases, the
     * caller of AppFunction is very limited. Therefore, the cache miss for follow up query should
     * be less common. This can reduce the IPC latency for each request.
     *
     * @return CompletableFuture completing with the set of allowlisted target package names, or
     *     with {@code null} if the agent is not in the allowlist.
     */
    @NonNull
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private CompletableFuture<ArraySet<String>> fetchTargetsFromAllowlistManager(
            @NonNull SignedPackage agentSignedPackage) {
        synchronized (mCacheLock) {
            if (mCache.containsKey(agentSignedPackage)) {
                return AndroidFuture.completedFuture(mCache.get(agentSignedPackage));
            }
        }
        ArrayList<SignedPackage> agentSignedPackages = new ArrayList<>();
        agentSignedPackages.add(agentSignedPackage);
        AllowlistRequest request = buildAllowlistRequest(agentSignedPackages);
        return queryAllowlistFuture(request)
                .thenCompose(
                        (response) -> {
                            return processAllowlistResponse(agentSignedPackage, response);
                        })
                .thenApply(
                        (allowlistTargets) -> {
                            synchronized (mCacheLock) {
                                mCache.put(agentSignedPackage, allowlistTargets);
                            }
                            return allowlistTargets;
                        });
    }

    /**
     * Processes the AllowlistResponse and extracts the allowlisted target packages for the agent.
     *
     * @param agentSignedPackage The agent package.
     * @param response The AllowlistResponse.
     * @return CompletableFuture completing with the set of allowlisted target package names, or
     *     with {@code null} if the agent is not in the allowlist map.
     */
    private CompletableFuture<ArraySet<String>> processAllowlistResponse(
            @NonNull SignedPackage agentSignedPackage, @NonNull AllowlistResponse response) {
        Objects.requireNonNull(agentSignedPackage);
        Objects.requireNonNull(response);

        if (response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
            return AndroidFuture.failedFuture(
                    new AllowlistResponseException(
                            "Unable to resolve allowlist from remote source.",
                            response.getStatus()));
        }

        SignedPackageMultiMap allowlistMultiMap =
                response.getData()
                        .getParcelable(
                                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                                SignedPackageMultiMap.class);
        if (allowlistMultiMap == null) {
            return AndroidFuture.completedFuture(null);
        }
        if (!allowlistMultiMap.getMap().containsKey(agentSignedPackage)) {
            return AndroidFuture.completedFuture(null);
        }
        List<SignedPackage> allowlistSignedPackages =
                allowlistMultiMap.getMap().get(agentSignedPackage);
        ArraySet<String> allowlistTargets = new ArraySet<>();
        if (allowlistSignedPackages != null) {
            for (SignedPackage allowlistSignedPackage : allowlistSignedPackages) {
                allowlistTargets.add(getPackageNameOrWildcard(allowlistSignedPackage));
            }
        }

        return AndroidFuture.completedFuture(allowlistTargets);
    }

    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    private AndroidFuture<AllowlistResponse> queryAllowlistFuture(
            @NonNull AllowlistRequest request) {
        AndroidFuture<AllowlistResponse> future = new AndroidFuture<>();
        mAllowlistManager.queryAllowlist(
                request,
                THREAD_POOL_EXECUTOR,
                new Consumer<>() {
                    @Override
                    public void accept(@NonNull AllowlistResponse response) {
                        future.complete(response);
                    }
                });
        return future;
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
        public void accept(AllowlistRequest request) {
            Set<SignedPackage> cachedAgentPackages;
            synchronized (mCacheLock) {
                cachedAgentPackages = new ArraySet<>(mCache.keySet());
            }

            if (!Flags.enableAllowlistInGetStateApi() && cachedAgentPackages.isEmpty()) {
                return;
            }

            AllowlistRequest updatedRequest =
                    buildAllowlistRequest(new ArrayList<>(cachedAgentPackages));
            if (DEBUG) {
                Slog.d(TAG, "OnAllowlistChangedListener: " + updatedRequest);
            }
            queryAllowlistFuture(updatedRequest)
                    .thenApplyAsync(
                            (response) -> {
                                if (DEBUG) {
                                    Slog.d(TAG, "OnAllowlistChangedListener response: " + response);
                                }
                                if (response.getStatus()
                                        != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                                    Slog.w(
                                            TAG,
                                            "OnAllowlistChangedListener#queryAllowlist failed with "
                                                    + "status: "
                                                    + response.getStatus());
                                    return false;
                                }
                                Bundle responseData = response.getData();
                                SignedPackageMultiMap allowlistMultiMap =
                                        responseData.getParcelable(
                                                AllowlistManager
                                                        .RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                                                SignedPackageMultiMap.class);
                                if (allowlistMultiMap == null) return false;
                                Map<SignedPackage, List<SignedPackage>> allowlistMap =
                                        allowlistMultiMap.getMap();
                                if (DEBUG) {
                                    Slog.d(
                                            TAG,
                                            "OnAllowlistChangedListener allowlistMap: "
                                                    + allowlistMap);
                                }

                                ArraySet<SignedPackage> deletedAgents =
                                        new ArraySet<>(cachedAgentPackages);
                                deletedAgents.removeAll(allowlistMap.keySet());
                                synchronized (mCacheLock) {
                                    for (SignedPackage deletedAgent : deletedAgents) {
                                        mCache.remove(deletedAgent);
                                    }
                                }
                                for (SignedPackage signedPackage : allowlistMap.keySet()) {
                                    ArraySet<String> allowlistTargets = new ArraySet<>();
                                    List<SignedPackage> allowlistTargetSignedPackages =
                                            allowlistMap.getOrDefault(signedPackage, List.of());
                                    for (SignedPackage allowlistTargetSignedPackage :
                                            allowlistTargetSignedPackages) {
                                        allowlistTargets.add(
                                                getPackageNameOrWildcard(
                                                        allowlistTargetSignedPackage));
                                    }
                                    ArraySet<String> oldTargets;
                                    synchronized (mCacheLock) {
                                        oldTargets = mCache.get(signedPackage);
                                        mCache.put(signedPackage, allowlistTargets);
                                    }
                                    if (Flags.enableAllowlistInGetStateApi()) {
                                        if (oldTargets == null
                                                || !oldTargets.equals(allowlistTargets)) {
                                            notifyAllowlistChanged(signedPackage.getPackageName());
                                        }
                                    }
                                }
                                if (Flags.enableAllowlistInGetStateApi()) {
                                    // Notify agents removed from the allowlist.
                                    for (SignedPackage signedPackage : deletedAgents) {
                                        notifyAllowlistChanged(signedPackage.getPackageName());
                                    }
                                }

                                return true;
                            },
                            mBackgroundExecutor)
                    .whenComplete(
                            (unused, exception) -> {
                                if (exception != null) {
                                    Slog.w(
                                            TAG,
                                            "OnAllowlistChangedListener failed with exception: "
                                                    + exception);
                                }
                            });
        }
    }

    private static String getPackageNameOrWildcard(@NonNull SignedPackage signedPackage) {
        return signedPackage.isWildcardPackageName()
                ? WILDCARD_PACKAGE_NAME
                : signedPackage.getPackageName();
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
            pw.println("  Cache:");
            int size = mCache.size();
            for (int i = 0; i < size; i++) {
                pw.println("    " + mCache.keyAt(i).toString() + ": " + mCache.valueAt(i));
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
                            android.permission.flags.Flags.allowlistV2ChangesEnabled()
                                    ? new PackageUtilsImpl(context)
                                    : null);
        }
        return sInstance;
    }
}
