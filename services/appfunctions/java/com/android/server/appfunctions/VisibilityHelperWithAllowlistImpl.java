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

package com.android.server.appfunctions;

import static com.android.server.appfunctions.AppFunctionExecutors.THREAD_POOL_EXECUTOR;

import android.Manifest;
import android.annotation.NonNull;
import android.app.appfunctions.AppFunctionActivityState;
import android.app.appfunctions.AppFunctionName;
import android.app.appfunctions.AppFunctionMetadata;
import android.app.appfunctions.AppFunctionStaticMetadataHelper;
import android.app.appfunctions.flags.Flags;
import android.app.appsearch.AppSearchManager;
import android.app.appsearch.AppSearchManager.SearchContext;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.infra.AndroidFuture;
import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader;
import com.android.server.appfunctions.reader.AppFunctionMetadataReader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implementation of {@link VisibilityHelper} that filters package visibility using {@link
 * AppFunctionAllowlistReader} asynchronously and non-blocking.
 */
public final class VisibilityHelperWithAllowlistImpl extends VisibilityHelper {
    private static final String TAG = "VisibilityHelperWithAllowlistImpl";

    @NonNull private final AppFunctionAllowlistReader mAllowlistReader;
    @NonNull private final AppFunctionMetadataReader mMetadataReader;

    public VisibilityHelperWithAllowlistImpl(
            @NonNull Context context,
            @NonNull PackageManagerInternal packageManagerInternal,
            @NonNull AppFunctionAllowlistReader allowlistReader,
            @NonNull AppFunctionMetadataReader metadataReader) {
        super(context, packageManagerInternal);
        mAllowlistReader = Objects.requireNonNull(allowlistReader);
        mMetadataReader = Objects.requireNonNull(metadataReader);
    }

    @NonNull
    @Override
    public CompletableFuture<Boolean> isPackageVisible(
            @NonNull String targetPackage,
            @NonNull String callingPackage,
            int callingUid,
            int callingPid) {
        if (callingUid == Process.SHELL_UID || callingUid == Process.ROOT_UID) {
            return AndroidFuture.completedFuture(true);
        }

        if (callingPackage.equals(targetPackage)) {
            return AndroidFuture.completedFuture(true);
        }

        final long token = Binder.clearCallingIdentity();
        try {
            if (!mPmInternal.canQueryPackage(callingUid, targetPackage)) {
                return AndroidFuture.completedFuture(false);
            }
            if (!hasPermissionsToQueryRuntimeMetadata(callingUid, callingPid)) {
                return AndroidFuture.completedFuture(false);
            }
            if (!shouldEnforceAllowlist(callingUid, callingPid)) {
                return AndroidFuture.completedFuture(true);
            }

            int userId = UserHandle.getUserHandleForUid(callingUid).getIdentifier();
            return mAllowlistReader.isAllowlisted(callingPackage, targetPackage, userId);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @NonNull
    @Override
    public CompletableFuture<Set<String>> filterVisiblePackages(
            @NonNull Set<String> packagesToFilter, @NonNull CallerIdentity callerIdentity) {
        Objects.requireNonNull(callerIdentity);
        Objects.requireNonNull(packagesToFilter);

        final long token = Binder.clearCallingIdentity();
        try {
            if (!hasPermissionsToQueryRuntimeMetadata(
                    callerIdentity.getCallingUid(), callerIdentity.getCallingPid())) {
                Set<String> selfPackages = new ArraySet<>();
                if (packagesToFilter.contains(callerIdentity.getCallingPackageName())) {
                    selfPackages.add(callerIdentity.getCallingPackageName());
                }
                return AndroidFuture.completedFuture(selfPackages);
            }
            Set<String> visiblePackages = ConcurrentHashMap.newKeySet();
            if (packagesToFilter.contains(callerIdentity.getCallingPackageName())) {
                visiblePackages.add(callerIdentity.getCallingPackageName());
            }
            int userId = callerIdentity.getUserHandle().getIdentifier();
            boolean enforceAllowlist = shouldEnforceAllowlist(
                    callerIdentity.getCallingUid(), callerIdentity.getCallingPid());
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (String pkg : packagesToFilter) {
                if (pkg.equals(callerIdentity.getCallingPackageName())) {
                    continue;
                }
                if (!mPmInternal.canQueryPackage(callerIdentity.getCallingUid(), pkg)) {
                    continue;
                }
                if (!enforceAllowlist) {
                    visiblePackages.add(pkg);
                    continue;
                }
                CompletableFuture<Void> checkFuture =
                        mAllowlistReader
                                .isAllowlisted(callerIdentity.getCallingPackageName(), pkg, userId)
                                .thenAccept(
                                        isAllowlisted -> {
                                            if (isAllowlisted) {
                                                visiblePackages.add(pkg);
                                            }
                                        })
                                .exceptionally(
                                        ex -> {
                                            Slog.w(TAG, "Failed to check allowlist", ex);
                                            return null;
                                        });
                futures.add(checkFuture);
            }
            AndroidFuture<Set<String>> resultFuture = new AndroidFuture<>();
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .thenAccept(unused -> resultFuture.complete(visiblePackages))
                    .exceptionally(
                            ex -> {
                                resultFuture.completeExceptionally(ex);
                                return null;
                            });
            return resultFuture;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Filters the {@code functionNames} to only return the visible ones.
     *
     * @param functionNames The list of {@link AppFunctionName}.
     * @param callerIdentity The caller's identifier.
     * @return The list of {@link AppFunctionName} that the caller has visibility with.
     */
    @Override
    @NonNull
    public CompletableFuture<Set<AppFunctionName>> filterVisibleAppFunctions(
            @NonNull Set<AppFunctionName> functionNames, @NonNull CallerIdentity callerIdentity) {
        Objects.requireNonNull(functionNames);
        Objects.requireNonNull(callerIdentity);

        if (functionNames.isEmpty()) {
            return CompletableFuture.completedFuture(Set.of());
        }

        Set<String> packagesToFilter = new ArraySet<>();
        for (AppFunctionName functionName : functionNames) {
            packagesToFilter.add(functionName.getPackageName());
        }

        return filterVisiblePackages(packagesToFilter, callerIdentity)
                .thenCompose(visiblePackages -> {
                    if (Flags.enableRestrictingFunctionCallers()) {
                        return filterVisibleAppFunctionsWithRestrictedCallers(
                                functionNames, visiblePackages, callerIdentity);
                    } else {
                        return filterVisibleAppFunctionsLegacy(functionNames, visiblePackages);
                    }
                });
    }

    private CompletableFuture<Set<AppFunctionName>> filterVisibleAppFunctionsLegacy(
            Set<AppFunctionName> functionNames, Set<String> visiblePackages) {
        Set<AppFunctionName> filteredFunctions = new ArraySet<>();
        for (AppFunctionName functionName : functionNames) {
            if (visiblePackages.contains(functionName.getPackageName())) {
                filteredFunctions.add(functionName);
            }
        }
        return CompletableFuture.completedFuture(filteredFunctions);
    }

    private CompletableFuture<Set<AppFunctionName>> filterVisibleAppFunctionsWithRestrictedCallers(
            Set<AppFunctionName> functionNames,
            Set<String> visiblePackages,
            CallerIdentity callerIdentity) {
        Set<AppFunctionName> candidateFunctions = new ArraySet<>();
        for (AppFunctionName functionName : functionNames) {
            if (visiblePackages.contains(functionName.getPackageName())) {
                candidateFunctions.add(functionName);
            }
        }

        if (candidateFunctions.isEmpty()) {
            return CompletableFuture.completedFuture(Set.of());
        }

        return filterFunctionsByAccessLevel(candidateFunctions, callerIdentity);
    }

    private CompletableFuture<Set<AppFunctionName>> filterFunctionsByAccessLevel(
            Set<AppFunctionName> candidateFunctions, CallerIdentity callerIdentity) {
        AppSearchManager appSearchManager =
                mContext.createContextAsUser(callerIdentity.getUserHandle(), /* flags= */ 0)
                        .getSystemService(AppSearchManager.class);

        SearchContext staticMetadataSearchContext =
                new SearchContext.Builder(
                                AppFunctionStaticMetadataHelper.APP_FUNCTION_STATIC_METADATA_DB)
                        .build();
        FutureAppSearchSession futureSession =
                new FutureAppSearchSessionImpl(
                        appSearchManager, THREAD_POOL_EXECUTOR, staticMetadataSearchContext);

        final boolean hasSystemPermission = mContext.checkPermission(
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
                callerIdentity.getCallingPid(),
                callerIdentity.getCallingUid()) == PackageManager.PERMISSION_GRANTED
                || mContext.checkPermission(
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                callerIdentity.getCallingPid(),
                callerIdentity.getCallingUid()) == PackageManager.PERMISSION_GRANTED;

        return mMetadataReader.getAppFunctionAccessLevels(futureSession, candidateFunctions)
                .thenApply(accessLevels -> {
                    Set<AppFunctionName> visibleFunctions = new ArraySet<>();
                    for (AppFunctionName appFunctionName : candidateFunctions) {
                        int accessLevel =
                                accessLevels.getOrDefault(
                                        appFunctionName,
                                        AppFunctionMetadata.ACCESS_LEVEL_ANDROID_TRUSTED);
                        if (isFunctionVisible(
                                appFunctionName,
                                accessLevel,
                                callerIdentity,
                                hasSystemPermission)) {
                            visibleFunctions.add(appFunctionName);
                        }
                    }
                    return visibleFunctions;
                })
                .whenComplete((unused, throwable) -> futureSession.close());
    }

    private boolean isFunctionVisible(
            AppFunctionName appFunctionName,
            int accessLevel,
            CallerIdentity callerIdentity,
            boolean hasSystemPermission) {
        String callerPackage = callerIdentity.getCallingPackageName();
        String targetPackage = appFunctionName.getPackageName();
        if (callerPackage.equals(targetPackage)) {
            return true;
        }

        // System caller can see SYSTEM or less restrictive levels
        if (hasSystemPermission && accessLevel >= AppFunctionMetadata.ACCESS_LEVEL_SYSTEM) {
            return true;
        }

        // Any valid caller can see TRUSTED or less restrictive levels
        if (accessLevel >= AppFunctionMetadata.ACCESS_LEVEL_ANDROID_TRUSTED) {
            return true;
        }

        // Hide if no tier checks passed
        return false;
    }

    /**
     * Filters the {@code appFunctionActivityStates} to only return the visible ones.
     *
     * @param appFunctionActivityStates The list of {@link AppFunctionActivityState}.
     * @param callingPackageName The calling package name.
     * @param callingUid The calling uid.
     * @param callingPid The calling pid.
     * @return The list of {@link AppFunctionActivityState} that the caller has visibility with.
     */
    @Override
    @NonNull
    public CompletableFuture<List<AppFunctionActivityState>> filterVisibleAppFunctionActivityStates(
            @NonNull List<AppFunctionActivityState> appFunctionActivityStates,
            @NonNull String callingPackageName,
            int callingUid,
            int callingPid) {
        Objects.requireNonNull(appFunctionActivityStates);
        Objects.requireNonNull(callingPackageName);

        CallerIdentity callerIdentity =
                new CallerIdentity(
                        callingPackageName,
                        UserHandle.getUserHandleForUid(callingUid),
                        callingUid,
                        callingPid);

        Set<String> packagesToFilter = new ArraySet<>();
        for (AppFunctionActivityState state : appFunctionActivityStates) {
            if (!state.getFunctionNames().isEmpty()) {
                packagesToFilter.add(state.getFunctionNames().valueAt(0).getPackageName());
            }
        }

        AndroidFuture<List<AppFunctionActivityState>> result = new AndroidFuture<>();
        filterVisiblePackages(packagesToFilter, callerIdentity)
                .thenAccept(
                        visiblePackages -> {
                            List<AppFunctionActivityState> filteredStates = new ArrayList<>();
                            for (AppFunctionActivityState state : appFunctionActivityStates) {
                                if (state.getFunctionNames().isEmpty()) {
                                    continue;
                                }
                                // All the function names from the same activity must come from the
                                // same package.
                                String pkg = state.getFunctionNames().valueAt(0).getPackageName();
                                if (visiblePackages.contains(pkg)) {
                                    filteredStates.add(state);
                                }
                            }
                            result.complete(filteredStates);
                        })
                .exceptionally(
                        ex -> {
                            result.completeExceptionally(ex);
                            return null;
                        });
        return result;
    }
}
