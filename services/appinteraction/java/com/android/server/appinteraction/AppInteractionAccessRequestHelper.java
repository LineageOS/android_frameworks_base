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

package com.android.server.appinteraction;

import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ALLOWED;
import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED;
import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ONE_TIME;

import android.annotation.NonNull;
import android.app.AppInteractionException;
import android.app.AppInteractionManagerInternal;
import android.content.IntentSender;
import android.util.ArraySet;
import android.util.Slog;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

final class AppInteractionAccessRequestHelper {
    private static final String TAG = "AppInteractionAccessRequestHelper";

    private AppInteractionAccessRequestHelper() {}

    static void checkAccessAndRequestIfNeeded(
            @NonNull AppInteractionManagerInternal internalService,
            @NonNull String callingPackageName,
            @NonNull List<String> targetPackageNames,
            int targetUserId,
            int displayId,
            @NonNull Executor executor,
            @NonNull AccessRequestCallback callback) {
        if (!internalService.isAppInteractionUserControlSupported()) {
            // Default to allow if app interaction user control is not supported.
            executor.execute(
                    () ->
                            callback.onSuccess(new ArrayList<String>()));
            return;
        }

        ArraySet<String> uniqueTargetPackageNames = new ArraySet<>(targetPackageNames);

        ArrayList<String> requestablePackageNames = new ArrayList<>();
        ArrayList<String> autoDeniedPackageNames = new ArrayList<>();

        for (String targetPackageName : uniqueTargetPackageNames) {
            if (targetPackageName.equals(callingPackageName)) {
                // Skip checks for self-interaction because it is always allowed.
                continue;
            }
            int accessState =
                    internalService.checkAccess(
                            callingPackageName, targetPackageName, targetUserId,
                            /* allowCompatGranted= */ true);
            if (accessState == AppInteractionManagerInternal.ACCESS_ALLOWED) {
                // Do nothing, always allowed.
            } else if (accessState == AppInteractionManagerInternal.ACCESS_REQUESTABLE) {
                requestablePackageNames.add(targetPackageName);
            } else if (accessState == AppInteractionManagerInternal.ACCESS_DENIED) {
                autoDeniedPackageNames.add(targetPackageName);
            } else {
                Slog.w(TAG, "Unknown access state from AppInteractionManager: " + accessState);
            }
        }

        if (!autoDeniedPackageNames.isEmpty()) {
            executor.execute(
                    () ->
                            callback.onError(
                                    AppInteractionException.ERROR_ACCESS_DENIED_AUTO_DENIED,
                                    "User had already denied access to " + autoDeniedPackageNames));
            return;
        }

        if (requestablePackageNames.isEmpty()) {
            executor.execute(() -> callback.onSuccess(new ArrayList<String>()));
            return;
        }

        IntentSender intentSender =
                internalService.createRequestAccessIntentSender(
                        callingPackageName,
                        requestablePackageNames.toArray(new String[0]),
                        targetUserId,
                        displayId,
                        executor,
                        result ->
                                handleRequestAccessResult(
                                        result, requestablePackageNames, executor, callback));

        if (intentSender == null) {
            executor.execute(
                    () ->
                            callback.onError(
                                    AppInteractionException.ERROR_UNKNOWN,
                                    "Failed to create intent sender"));
            return;
        }
        executor.execute(() -> callback.onPending(intentSender));
    }

    private static void handleRequestAccessResult(
            @NonNull int[] result,
            @NonNull List<String> requestablePackageNames,
            @NonNull Executor executor,
            @NonNull AccessRequestCallback callback) {
        ArrayList<String> allowThisTimePackageNames = new ArrayList<>();
        ArrayList<String> deniedPackageNames = new ArrayList<>();

        for (int i = 0; i < requestablePackageNames.size(); i++) {
            String requestablePackageName = requestablePackageNames.get(i);
            int resultFlag = result[i];
            if (resultFlag == REQUEST_ACCESS_RESULT_ALLOWED) {
                // Do nothing, always allowed.
            } else if (resultFlag == REQUEST_ACCESS_RESULT_ONE_TIME) {
                allowThisTimePackageNames.add(requestablePackageName);
            } else if (resultFlag == REQUEST_ACCESS_RESULT_DENIED) {
                deniedPackageNames.add(requestablePackageName);
            } else {
                Slog.w(TAG, "Unknown result flag from AppInteractionManager: " + resultFlag);
            }
        }

        if (!deniedPackageNames.isEmpty()) {
            executor.execute(
                    () ->
                            callback.onError(
                                    AppInteractionException.ERROR_ACCESS_DENIED_USER_DENIED,
                                    "User denied access to " + deniedPackageNames));
            return;
        }
        executor.execute(() -> callback.onSuccess(allowThisTimePackageNames));
    }

    interface AccessRequestCallback {
        void onSuccess(@NonNull List<String> allowThisTimePackageNames);

        void onPending(@NonNull IntentSender intentSender);

        void onError(int errorCode, @NonNull String errorMessage);
    }
}
