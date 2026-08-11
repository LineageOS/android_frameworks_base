/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.companion.virtual;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import android.util.Slog;

import java.util.Objects;

/**
 * Utility methods for checking permissions required for VirtualDeviceManager operations.
 */
final class PermissionUtils {

    private static final String LOG_TAG = "VDM.PermissionUtils";

    private PermissionUtils() {
    }

    /**
     * Verifies whether the calling package name matches the calling app uid, throws
     * {@link SecurityException} otherwise.
     *
     * @param context        the context
     * @param callingPackage the calling application package name
     */
    static void validateCallingPackageName(@NonNull Context context,
            @Nullable String callingPackage) {
        final int callingUid = Binder.getCallingUid();
        if (callingUid == Process.SYSTEM_UID) {
            return;
        }
        Objects.requireNonNull(callingPackage);
        final long token = Binder.clearCallingIdentity();
        try {
            int packageUid = context.getPackageManager()
                    .getPackageUidAsUser(callingPackage, UserHandle.getUserId(callingUid));
            if (packageUid != callingUid) {
                Slog.e(LOG_TAG, "validatePackageName: App with package name " + callingPackage
                        + " is UID " + packageUid + " but caller is " + callingUid);
                throw new SecurityException(
                        "Package uid for calling package " + callingPackage
                                + " is different from the calling uid " + callingUid);
            }
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(LOG_TAG, "validatePackageName: App with package name " + callingPackage
                    + " does not exist");
            throw new SecurityException(
                    "Calling package " + callingPackage + " does not exist");
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
