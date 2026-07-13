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
import android.app.appfunctions.flags.Flags;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.util.ArraySet;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Helper for handling AppFunction visibility. */
public abstract class VisibilityHelper {
    @NonNull protected final Context mContext;
    @NonNull protected final PackageManagerInternal mPmInternal;

    protected VisibilityHelper(
            @NonNull Context context, @NonNull PackageManagerInternal packageManagerInternal) {
        mContext = Objects.requireNonNull(context);
        mPmInternal = Objects.requireNonNull(packageManagerInternal);
    }

    /**
     * Filters the {@code packagesToFilter} to only return the visible ones.
     *
     * @param packagesToFilter The list of {@link AppFunctionName}.
     * @param callerIdentity The caller's identifier.
     * @return The list of package names that the caller has visibility with.
     */
    @NonNull
    public abstract CompletableFuture<Set<String>> filterVisiblePackages(
            @NonNull Set<String> packagesToFilter, @NonNull CallerIdentity callerIdentity);

    /**
     * Checks if {@code targetPackage} is visible from {@code callingPackage}.
     *
     * @param targetPackage The target package name.
     * @param callingPackage The calling package name.
     * @param callingUid The calling uid.
     * @param callingPid The calling pid.
     * @return True if visible. False otherwise.
     */
    @NonNull
    public abstract CompletableFuture<Boolean> isPackageVisible(
            @NonNull String targetPackage,
            @NonNull String callingPackage,
            int callingUid,
            int callingPid);

    /**
     * Filters the {@code functionNames} to only return the visible ones.
     *
     * @param functionNames The list of {@link AppFunctionName}.
     * @param callerIdentity The caller's identifier.
     * @return The list of {@link AppFunctionName} that the caller has visibility with.
     */
    @NonNull
    public abstract CompletableFuture<Set<AppFunctionName>> filterVisibleAppFunctions(
            @NonNull Set<AppFunctionName> functionNames, @NonNull CallerIdentity callerIdentity);

    /**
     * Filters the {@code appFunctionActivityStates} to only return the visible ones.
     *
     * @param appFunctionActivityStates The list of {@link AppFunctionActivityState}.
     * @param callingPackageName The calling package name.
     * @param callingUid The calling uid.
     * @param callingPid The calling pid.
     * @return The list of {@link AppFunctionActivityState} that the caller has visibility with.
     */
    @NonNull
    public abstract CompletableFuture<List<AppFunctionActivityState>>
            filterVisibleAppFunctionActivityStates(
                    @NonNull List<AppFunctionActivityState> appFunctionActivityStates,
                    @NonNull String callingPackageName,
                    int callingUid,
                    int callingPid);

    protected boolean hasPermissionsToQueryRuntimeMetadata(int callingUid, int callingPid) {
        if (mContext.checkPermission(
                        Manifest.permission.DISCOVER_APP_FUNCTIONS, callingPid, callingUid)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        if (mContext.checkPermission(
                        Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
                        callingPid,
                        callingUid)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        return mContext.checkPermission(
                        Manifest.permission.EXECUTE_APP_FUNCTIONS, callingPid, callingUid)
                == PackageManager.PERMISSION_GRANTED;
    }

    protected boolean shouldEnforceAllowlist(int callingUid, int callingPid) {
        return mContext.checkPermission(
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
                callingPid,
                callingUid) != PackageManager.PERMISSION_GRANTED
                && mContext.checkPermission(
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                callingPid,
                callingUid) != PackageManager.PERMISSION_GRANTED;
    }

    @NonNull
    protected Set<String> getVisiblePackages(@NonNull CallerIdentity callerIdentity) {
        return getVisiblePackages(
                callerIdentity.getCallingUid(), callerIdentity.getUserHandle().getIdentifier());
    }

    @NonNull
    protected Set<String> getVisiblePackages(int callingUid, int userId) {
        final long token = Binder.clearCallingIdentity();
        try {
            ArraySet<String> visiblePackages = new ArraySet<>();
            List<ApplicationInfo> allApps =
                    mPmInternal.getInstalledApplications(/* flags= */ 0, userId, callingUid);
            for (ApplicationInfo appInfo : allApps) {
                visiblePackages.add(appInfo.packageName);
            }
            return visiblePackages;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @NonNull
    protected Set<String> getFilteredPackages(
            @NonNull Set<String> visiblePackages, @Nullable Set<String> originalPackages) {
        Objects.requireNonNull(visiblePackages);
        ArraySet<String> updatedPackages = new ArraySet<>();
        if (originalPackages == null) {
            updatedPackages.addAll(visiblePackages);
        } else {
            for (String originalPackage : originalPackages) {
                if (visiblePackages.contains(originalPackage)) {
                    updatedPackages.add(originalPackage);
                }
            }
        }
        return updatedPackages;
    }
}
