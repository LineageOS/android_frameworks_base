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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.WorkerThread;

import java.util.List;

/**
 * AppFunctions local system service interface.
 */
public abstract class AppFunctionManagerInternal {

    /**
     * Returns package names of agents holding EXECUTE_APP_FUNCTIONS permission that are
     * allowlisted.
     *
     * @param userId The user ID for which to query.
     * @return List of agent package names holding EXECUTE_APP_FUNCTIONS permission.
     */
    @NonNull
    @WorkerThread
    public abstract List<String> getAgentPackageNames(int userId);

    /**
     * Returns installed target application package names with AppFunctions accessible by the
     * specified agent.
     *
     * <p>It is the caller's responsibility to obtain an allowlisted agent package name that holds
     * the {@link android.Manifest.permission#EXECUTE_APP_FUNCTIONS} permission. This function does
     * not assert that the provided package is a valid holder.
     *
     * @param packageName The package name of the {@code EXECUTE_APP_FUNCTIONS} holder.
     * @param userId The user ID for which to query.
     * @param shouldExcludeSelfTarget Whether to exclude the agent's own package name from the
     *     returned target list.
     * @return List of installed target application package names that have AppFunctions accessible
     *     by the agent, or {@code null} if the agent is not allowlisted.
     */
    @Nullable
    @WorkerThread
    public abstract List<String> getTargetPackageNamesForAgent(
            @NonNull String packageName, int userId, boolean shouldExcludeSelfTarget);

    /**
     * Returns package names of agents that are allowlisted to access the specified target package.
     *
     * @param targetPackageName The package name of the target application.
     * @param userId The user ID for which to query.
     * @param shouldExcludeSelfAgent Whether to exclude the target application itself from the
     *     returned agent list.
     * @return List of agent package names that can access the target package, or {@code null}
     *         if the target package is not a valid target app (i.e. has no AppFunctions).
     */
    @Nullable
    @WorkerThread
    public abstract List<String> getAgentPackageNamesForTarget(
            @NonNull String targetPackageName, int userId, boolean shouldExcludeSelfAgent);
}

