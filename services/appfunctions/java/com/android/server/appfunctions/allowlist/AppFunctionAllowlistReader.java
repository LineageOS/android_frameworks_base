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

import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import java.io.PrintWriter;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Reads the AppFunction allowlist data. */
public interface AppFunctionAllowlistReader {
    /** Package name wildcard matching any target package. */
    String WILDCARD_PACKAGE_NAME = "*";

    /**
     * Checks if execution from {@code agentPackageName} to {@code targetPackageName} is
     * allowlisted.
     *
     * @param agentPackageName The agent package name.
     * @param targetPackageName The target package name.
     * @param userId The target user id.
     * @return The {@link AndroidFuture} for the result.
     */
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    CompletableFuture<Boolean> isAllowlisted(
            @NonNull String agentPackageName, @NonNull String targetPackageName, int userId);

    /**
     * Gets the set of allowlisted target package names for the given agent package.
     *
     * <p>Note: Only target packages that are currently installed on the device are considered.
     *
     * @param agentPackageName The agent package name.
     * @param userId The target user id.
     * @return CompletableFuture containing the set of installed target package names, or
     *     containing "*" for wildcard, or {@code null} if the agent is not allowlisted.
     */
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    CompletableFuture<Set<String>> getAllowlistedTargetPackages(
            @NonNull String agentPackageName, int userId);

    /**
     * Checks if the given package name is allowlisted as an agent.
     *
     * @param agentPackageName The agent package name.
     * @param userId The target user id.
     * @return CompletableFuture containing true if the agent is allowlisted.
     */
    @NonNull
    @RequiresPermission(
            allOf = {
                android.Manifest.permission.QUERY_ALLOWLIST,
                android.Manifest.permission.INTERACT_ACROSS_USERS
            })
    CompletableFuture<Boolean> isAllowlistedAgent(@NonNull String agentPackageName, int userId);

    /** Dumps the state of this allowlist reader. */
    void dump(@NonNull PrintWriter pw);

    /** Listener to be notified when allowlist changes. */
    interface AllowlistChangeListener {
        /** Called when allowlist changes for a agent package. */
        CompletableFuture<Void> onAllowlistChanged(@NonNull String agentPackage);
    }

    /**
     * Starts observing allowlist changes.
     *
     * <p>Only one observer is supported, subsequent calls will be ignored.
     */
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    void startObservingAllowlistChanges(@NonNull AllowlistChangeListener listener);
}
