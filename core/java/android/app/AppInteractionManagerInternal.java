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

package android.app;

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.IntentSender;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

@Hide
public interface AppInteractionManagerInternal {
    /**
     * App Interaction access state indicating that the access has already been granted for a
     * particular interactor and target.
     */
    int ACCESS_ALLOWED = 0;

    /**
     * App Interaction access state indicating that the access is requestable for a particular
     * interactor and target.
     */
    int ACCESS_REQUESTABLE = 1;

    /**
     * App Interaction access state indicating that the access has been permanently denied for a
     * particular interactor and target. To request access in this state, interactor needs to take
     * the user to Settings screen.
     */
    int ACCESS_DENIED = 2;

    @IntDef(
            prefix = {"ACCESS_"},
            value = {
                    ACCESS_ALLOWED,
                    ACCESS_REQUESTABLE,
                    ACCESS_DENIED
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface CheckAccessResult {}

    /**
     * Checks the App Interaction access state for the specified interactor and target packages for
     * a given user.
     *
     * @param interactorPackageName The package name of the interactor app
     * @param targetPackageName The package name of the target app
     * @param userId The user ID to check access for
     * @param allowCompatGranted Whether compat-granted access is allowed
     * @return The state of the access, one of {@link #ACCESS_ALLOWED}, {@link #ACCESS_REQUESTABLE},
     *     or {@link #ACCESS_DENIED}
     */
    @CheckAccessResult
    int checkAccess(@NonNull String interactorPackageName, @NonNull String targetPackageName,
            int userId, boolean allowCompatGranted);

    /**
     * Creates an {@link IntentSender} which can be launched to request App Interaction access for
     * the specified target applications.
     *
     * @param interactorPackageName The package name of the interactor requesting access
     * @param targetPackageNames An array of target package names for which access is requested
     * @param userId The user ID for the request
     * @param displayId The display ID for the request
     * @param executor The {@link Executor} on which to invoke the callback
     * @param callback A {@link Consumer} to receive the array of request access results
     * @return The created {@link IntentSender}, or {@code null} if the request could not be created
     */
    @Nullable
    IntentSender createRequestAccessIntentSender(@NonNull String interactorPackageName,
            @NonNull String[] targetPackageNames, @UserIdInt int userId, int displayId,
            @CallbackExecutor @NonNull Executor executor,
            @NonNull Consumer<@AppInteractionManager.RequestAccessResult int[]> callback);

    /**
     * Checks if App Interaction user control is supported on the device.
     *
     * @return {@code true} if App Interaction user control is supported, {@code false} otherwise.
     */
    boolean isAppInteractionUserControlSupported();
}
