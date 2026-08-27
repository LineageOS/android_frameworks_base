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

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.IntentSender;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

@Hide
public interface AppInteractionAccessServiceInterface {

    /**
     * Checks the App Interaction access state for the specified interactor and target packages for
     * a given user.
     */
    int checkAccess(@NonNull String interactorPackageName, @NonNull String targetPackageName,
            int userId, boolean allowCompatGranted);

    /**
     * Creates an {@link IntentSender} which can be launched to request App Interaction access for
     * the specified target applications.
     */
    @Nullable
    IntentSender createRequestAccessIntentSender(@NonNull String interactorPackageName,
            @NonNull String[] targetPackageNames, @UserIdInt int userId, int displayId,
            @CallbackExecutor @NonNull Executor executor,
            @NonNull Consumer<@AppInteractionManager.RequestAccessResult int[]> callback);

    /** @see AppInteractionManager#getAccessFlags(String, String)  */
    @AppInteractionManager.AppInteractionAccessFlags
    int getAccessFlags(@NonNull String interactorPackageName, int interactorUserId,
            @NonNull String targetPackageName, int targetUserId);

    /** @see AppInteractionManager#updateAccessFlags(String, String, int, int)  */
    boolean updateAccessFlags(@NonNull String interactorPackageName, int interactorUserId,
            @NonNull String targetPackageName, int targetUserId,
            @AppInteractionManager.AppInteractionAccessFlags int flagMask,
            @AppInteractionManager.AppInteractionAccessFlags int flags)
            throws IllegalArgumentException;

    /** @see AppInteractionManager#getInteractorPackageNames() */
    @NonNull
    List<String> getInteractorPackageNames(int userId);

    /** @see AppInteractionManager#getInteractorAccessFlags(String) */
    @Nullable
    Map<String, Integer> getInteractorAccessFlags(@NonNull String packageName, int userId);

    /** @see AppInteractionManager#getTargetAccessFlags(String) */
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

    /**
     * Dumps the state of the service.
     *
     * @see android.os.Binder#dump(FileDescriptor, PrintWriter, String[])
     */
    void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter pw, @Nullable String[] args);
}
