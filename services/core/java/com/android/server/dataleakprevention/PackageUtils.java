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

package com.android.server.dataleakprevention;

import android.annotation.Nullable;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Process;
import android.os.UserHandle;

import com.android.internal.util.ArrayUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Utility methods for packages in Data Leak Prevention. */
final class PackageUtils {

    /**
     * Checks whether the given UID belongs to a system component or a system application.
     *
     * <p>A UID is considered a system component or system application if either of the following
     * conditions is met:
     *
     * <ul>
     *   <li><strong>System UID:</strong> The UID is less than {@link Process#FIRST_APPLICATION_UID}
     *       (e.g., {@code Process.SYSTEM_UID}, {@code Process.ROOT_UID}, or {@code
     *       Process.SHELL_UID}).
     *   <li><strong>System Application:</strong> Any package associated with the UID is installed
     *       on a system partition (matching {@link ApplicationInfo#isSystemApp()}). This
     *       encompasses pre-installed system apps, privileged apps, and mainline modules.
     * </ul>
     *
     * @param pm the package manager to use for checking system applications
     * @param uid the UID to check
     * @param packages the package names associated with the UID
     * @return {@code true} if the UID belongs to a system component or system application; {@code
     *     false} otherwise.
     */
    static boolean isSystemUidOrSystemApp(PackageManager pm, int uid, String[] packages) {
        if (UserHandle.getAppId(uid) < Process.FIRST_APPLICATION_UID) {
            return true;
        }

        if (ArrayUtils.isEmpty(packages)) return false;

        for (String pkg : packages) {
            try {
                // Use flag 0 to get all application info and check isSystemApp() explicitly instead
                // of flag MATCH_SYSTEM_ONLY which would cause NameNotFoundException if the package
                // is not a system app.
                ApplicationInfo appInfo = pm.getApplicationInfo(pkg, 0);
                if (appInfo != null && (appInfo.isSystemApp() || appInfo.isUpdatedSystemApp())) {
                    return true;
                }
            } catch (NameNotFoundException ignored) {
            }
        }
        return false;
    }

    /**
     * Returns all package names associated with the given list of UIDs.
     *
     * @param pm the package manager to use for querying packages
     * @param uids the list of UIDs to query packages for
     * @return the list of package names associated with the UIDs
     */
    static List<String> getPackagesForUids(PackageManager pm, @Nullable List<Integer> uids) {
        if (ArrayUtils.isEmpty(uids)) {
            return Collections.emptyList();
        }
        List<String> packages = new ArrayList<>();
        for (int uid : uids) {
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs != null) {
                Collections.addAll(packages, pkgs);
            }
        }
        return packages;
    }

    private PackageUtils() {
        // Private constructor to prevent instantiation of utility class.
    }
}
