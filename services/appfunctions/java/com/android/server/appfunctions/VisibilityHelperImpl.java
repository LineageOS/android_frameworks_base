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

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.appfunctions.AppFunctionActivityState;
import android.app.appfunctions.AppFunctionName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Process;
import android.util.ArraySet;

import com.android.internal.infra.AndroidFuture;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class VisibilityHelperImpl extends VisibilityHelper {

    public VisibilityHelperImpl(
            @NonNull Context context, @NonNull PackageManagerInternal packageManagerInternal) {
        super(context, packageManagerInternal);
    }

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
            if (!hasPermissionsToQueryRuntimeMetadata(callingUid, callingPid)) {
                return AndroidFuture.completedFuture(false);
            }
            return AndroidFuture.completedFuture(
                    mPmInternal.canQueryPackage(callingUid, targetPackage));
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
            if (hasPermissionsToQueryRuntimeMetadata(
                    callerIdentity.getCallingUid(), callerIdentity.getCallingPid())) {
                if (mContext.checkPermission(
                                Manifest.permission.QUERY_ALL_PACKAGES,
                                callerIdentity.getCallingPid(),
                                callerIdentity.getCallingUid())
                        == PackageManager.PERMISSION_GRANTED) {
                    return AndroidFuture.completedFuture(new ArraySet<>(packagesToFilter));
                } else {
                    Set<String> allVisiblePackages = getVisiblePackages(callerIdentity);
                    Set<String> filteredPackages = new ArraySet<>();
                    for (String pkg : packagesToFilter) {
                        if (allVisiblePackages.contains(pkg)) {
                            filteredPackages.add(pkg);
                        }
                    }
                    return AndroidFuture.completedFuture(filteredPackages);
                }
            }
            if (packagesToFilter.contains(callerIdentity.getCallingPackageName())) {
                return AndroidFuture.completedFuture(
                        Set.of(callerIdentity.getCallingPackageName()));
            }
            return AndroidFuture.completedFuture(Set.of());
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @NonNull
    @Override
    public CompletableFuture<Set<AppFunctionName>> filterVisibleAppFunctions(
            @NonNull Set<AppFunctionName> functionNames, @NonNull CallerIdentity callerIdentity) {
        Objects.requireNonNull(functionNames);
        Objects.requireNonNull(callerIdentity);

        final long token = Binder.clearCallingIdentity();
        try {
            if (hasPermissionsToQueryRuntimeMetadata(
                    callerIdentity.getCallingUid(), callerIdentity.getCallingPid())) {
                if (mContext.checkPermission(
                                Manifest.permission.QUERY_ALL_PACKAGES,
                                callerIdentity.getCallingPid(),
                                callerIdentity.getCallingUid())
                        == PackageManager.PERMISSION_GRANTED) {
                    return AndroidFuture.completedFuture(new ArraySet<>(functionNames));
                } else {
                    Set<String> allVisiblePackages = getVisiblePackages(callerIdentity);
                    Set<AppFunctionName> filteredFunctions = new ArraySet<>();
                    for (AppFunctionName functionName : functionNames) {
                        if (allVisiblePackages.contains(functionName.getPackageName())) {
                            filteredFunctions.add(functionName);
                        }
                    }
                    return AndroidFuture.completedFuture(filteredFunctions);
                }
            }

            Set<AppFunctionName> selfFunctionNames = new ArraySet<>();
            for (AppFunctionName functionName : functionNames) {
                if (functionName.getPackageName().equals(callerIdentity.getCallingPackageName())) {
                    selfFunctionNames.add(functionName);
                }
            }
            return AndroidFuture.completedFuture(selfFunctionNames);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @Override
    @NonNull
    public CompletableFuture<List<AppFunctionActivityState>> filterVisibleAppFunctionActivityStates(
            @NonNull List<AppFunctionActivityState> appFunctionActivityStates,
            @NonNull String callingPackageName,
            int callingUid,
            int callingPid) {
        Objects.requireNonNull(appFunctionActivityStates);
        Objects.requireNonNull(callingPackageName);

        if (hasPermissionsToQueryRuntimeMetadata(callingUid, callingPid)) {
            return AndroidFuture.completedFuture(appFunctionActivityStates);
        }
        // Otherwise, only return the function names from the calling package, if any.
        List<AppFunctionActivityState> visibleAppFunctionActivityStates = new ArrayList<>();
        for (AppFunctionActivityState appFunctionActivityState : appFunctionActivityStates) {
            if (appFunctionActivityState.getFunctionNames().isEmpty()) {
                continue;
            }
            // All the function names from the same activity must come from the same package.
            if (appFunctionActivityState
                    .getFunctionNames()
                    .valueAt(0)
                    .getPackageName()
                    .equals(callingPackageName)) {
                visibleAppFunctionActivityStates.add(appFunctionActivityState);
            }
        }
        return AndroidFuture.completedFuture(visibleAppFunctionActivityStates);
    }

    @Nullable
    private Set<AppFunctionName> getFilteredFunctionNames(
            @NonNull Set<String> visiblePackages,
            @Nullable Set<AppFunctionName> originalFunctionNames) {
        ArraySet<AppFunctionName> updatedFunctionNames = null;
        if (originalFunctionNames != null) {
            updatedFunctionNames = new ArraySet<>();
            for (AppFunctionName functionName : originalFunctionNames) {
                if (visiblePackages.contains(functionName.getPackageName())) {
                    updatedFunctionNames.add(functionName);
                }
            }
        }
        return updatedFunctionNames;
    }

    /**
     * Checks if searching with {@code packageNames} and {@code functionNames} is an invalid search.
     *
     * <p>It is an invalid search when attempting to search empty package or empty function names,
     * since it would always return empty search result.
     */
    private boolean isInvalidSearch(
            @NonNull Set<String> packageNames, @Nullable Set<AppFunctionName> functionNames) {
        return packageNames.isEmpty() || (functionNames != null && functionNames.isEmpty());
    }
}
