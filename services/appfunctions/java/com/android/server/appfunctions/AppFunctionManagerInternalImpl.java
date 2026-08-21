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

package com.android.server.appfunctions;

import static com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader.WILDCARD_PACKAGE_NAME;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.WorkerThread;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.os.Binder;
import android.util.Slog;

import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader;
import com.android.server.appfunctions.reader.AppFunctionMetadataReader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Implementation of {@link AppFunctionManagerInternal}.
 */
public class AppFunctionManagerInternalImpl extends AppFunctionManagerInternal {
    private static final String TAG = AppFunctionManagerInternalImpl.class.getSimpleName();
    private static final String SHELL_PACKAGE_NAME = "com.android.shell";

    private final Context mContext;
    private final AppFunctionAllowlistReader mAllowlistReader;
    private final AppFunctionMetadataReader mMetadataReader;
    private final PackageUtils mPackageUtils;

    public AppFunctionManagerInternalImpl(
            @NonNull Context context,
            @NonNull AppFunctionAllowlistReader allowlistReader,
            @NonNull AppFunctionMetadataReader metadataReader,
            @NonNull PackageUtils packageUtils) {
        mContext = Objects.requireNonNull(context);
        mAllowlistReader = Objects.requireNonNull(allowlistReader);
        mMetadataReader = Objects.requireNonNull(metadataReader);
        mPackageUtils = Objects.requireNonNull(packageUtils);
    }

    @Override
    @NonNull
    @WorkerThread
    public List<String> getAgentPackageNames(int userId) {
        final long identity = Binder.clearCallingIdentity();
        try {
            Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
            PackageManager pm = userContext.getPackageManager();
            List<PackageInfo> packages = pm.getPackagesHoldingPermissions(
                    new String[]{Manifest.permission.EXECUTE_APP_FUNCTIONS}, 0);
            if (packages == null || packages.isEmpty()) {
                return new ArrayList<>();
            }
            List<String> validHolders = new ArrayList<>();
            for (PackageInfo packageInfo : packages) {
                String packageName = packageInfo.packageName;
                if (SHELL_PACKAGE_NAME.equals(packageName)) {
                    continue;
                }
                try {
                    boolean isAllowlisted = mAllowlistReader
                            .isAllowlistedAgent(packageName, userId)
                            .get();
                    if (isAllowlisted) {
                        validHolders.add(packageName);
                    }
                } catch (InterruptedException e) {
                    Slog.w(TAG, "Interrupted while checking allowlist for package "
                            + packageName, e);
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Slog.w(TAG, "Failed to check allowlist for package " + packageName, e);
                }
            }
            return validHolders;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getTargetPackageNamesForAgent(
            @NonNull String packageName, int userId, boolean shouldExcludeSelfTarget) {
        Objects.requireNonNull(packageName);

        if (SHELL_PACKAGE_NAME.equals(packageName)) {
            return null;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
            if (userContext.getPackageManager().checkPermission(
                    Manifest.permission.EXECUTE_APP_FUNCTIONS, packageName)
                    != PackageManager.PERMISSION_GRANTED) {
                return null;
            }

            Set<String> allowlistedTargets;
            try {
                allowlistedTargets = mAllowlistReader
                        .getAllowlistedTargetPackages(packageName, userId)
                        .get();
            } catch (InterruptedException e) {
                Slog.w(TAG, "Interrupted while getting allowlisted target packages for "
                        + packageName, e);
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException e) {
                Slog.w(TAG, "Failed to get allowlisted target packages for " + packageName, e);
                return null;
            }
            if (allowlistedTargets == null) {
                return null;
            }
            if (allowlistedTargets.isEmpty()) {
                return new ArrayList<>();
            }

            Set<String> appsWithAppFunctions = mPackageUtils.getPackagesWithAppFunctions(userId);
            if (appsWithAppFunctions.isEmpty()) {
                return new ArrayList<>();
            }

            List<String> filteredTargetApps;
            if (allowlistedTargets.contains(WILDCARD_PACKAGE_NAME)) {
                filteredTargetApps = new ArrayList<>(appsWithAppFunctions);
            } else {
                filteredTargetApps = new ArrayList<>(allowlistedTargets);
                filteredTargetApps.retainAll(appsWithAppFunctions);
            }
            if (shouldExcludeSelfTarget) {
                filteredTargetApps.remove(packageName);
            }

            return filteredTargetApps;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getAgentPackageNamesForTarget(
            @NonNull String targetPackageName, int userId, boolean shouldExcludeSelfAgent) {
        Objects.requireNonNull(targetPackageName);

        final long identity = Binder.clearCallingIdentity();
        try {
            // 1. Verify target has app functions
            if (!mPackageUtils.hasAppFunctions(targetPackageName, userId)) {
                return null;
            }

            // 2. Get allowlisted agents
            List<String> allowlistedAgents = getAgentPackageNames(userId);
            if (allowlistedAgents.isEmpty()) {
                return new ArrayList<>();
            }

            // 3. Filter agents that can access the target
            List<String> validAgents = new ArrayList<>();
            for (String agentPackageName : allowlistedAgents) {
                if (shouldExcludeSelfAgent && agentPackageName.equals(targetPackageName)) {
                    continue;
                }
                try {
                    boolean isAllowlisted = mAllowlistReader
                            .isAllowlisted(agentPackageName, targetPackageName, userId)
                            .get();
                    if (isAllowlisted) {
                        validAgents.add(agentPackageName);
                    }
                } catch (InterruptedException e) {
                    Slog.w(TAG, "Interrupted while checking allowlist for agent "
                            + agentPackageName + " and target " + targetPackageName, e);
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Slog.w(TAG, "Failed to check allowlist for agent "
                            + agentPackageName + " and target " + targetPackageName, e);
                }
            }
            return validAgents;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}

