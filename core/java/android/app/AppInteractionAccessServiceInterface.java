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

package android.app;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.pm.SignedPackage;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Hide
public interface AppInteractionAccessServiceInterface {

    /** @see AppInteractionManager#getAccessRequestState(String, String)  */
    @AppInteractionManager.AppInteractionAccessState
    int getAccessRequestState(@NonNull String agentPackageName, int agentUserId,
            @NonNull String targetPackageName, int targetUserId);

    /** @see AppInteractionManager#getAccessFlags(String, String)  */
    @AppInteractionManager.AppInteractionAccessFlags
    int getAccessFlags(@NonNull String agentPackageName, int agentUserId,
            @NonNull String targetPackageName, int targetUserId);

    /** @see AppInteractionManager#updateAccessFlags(String, String, int, int)  */
    boolean updateAccessFlags(@NonNull String agentPackageName, int agentUserId,
            @NonNull String targetPackageName, int targetUserId,
            @AppInteractionManager.AppInteractionAccessFlags int flagMask,
            @AppInteractionManager.AppInteractionAccessFlags int flags)
            throws IllegalArgumentException;

    /** Set the agent allowlist */
    void setAgentAllowlist(@Nullable Set<SignedPackage> agentAllowlist);

    /** @see AppInteractionManager#getAgents() */
    @NonNull
    List<String> getAgentPackageNames(int userId);

    /** @see AppInteractionManager#getAgentAccessFlags() */
    @Nullable
    Map<String, Integer> getAgentAccessFlags(@NonNull String packageName, int userId);

    /** @see AppInteractionManager#getTargetAccessFlags() */
    @Nullable
    Map<String, Integer> getTargetAccessFlags(@NonNull String packageName, int userId);

    /** @see AppInteractionManager#getAccessInfo(String, String) */
    @Nullable
    AppInteractionAccessInfo getAccessInfo(@NonNull String interactorPackageName,
            @NonNull String targetPackageName, int userId);

    /** Should be called whenever a user starts */
    void onUserStarting(int userId);

    /** Add a change listener */
    void addOnAccessChangedListener(@NonNull IOnAppInteractionAccessChangeListener listener,
            int userId);

    /** Remove a change listener */
    void removeOnAccessChangedListener(@NonNull IOnAppInteractionAccessChangeListener listener,
            int userId);
}
