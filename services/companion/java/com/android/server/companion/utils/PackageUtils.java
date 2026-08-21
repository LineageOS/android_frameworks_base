/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.companion.utils;

import static android.content.pm.PackageManager.FEATURE_COMPANION_DEVICE_SETUP;
import static android.content.pm.PackageManager.GET_CONFIGURATIONS;
import static android.content.pm.PackageManager.GET_PERMISSIONS;
import static android.os.Binder.getCallingUid;

import static com.android.internal.R.array.config_companionDeviceCerts;
import static com.android.internal.R.array.config_companionDevicePackages;
import static com.android.internal.R.array.config_companionPermSyncEnabledCerts;
import static com.android.internal.R.array.config_companionPermSyncEnabledPackages;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.AppOpsManager;
import android.app.ecm.EnhancedConfirmationManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.PackageInfoFlags;
import android.content.pm.PackageManagerInternal;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import android.permission.flags.Flags;
import android.util.Slog;

import com.android.internal.util.ArrayUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * Utility methods for working with {@link PackageInfo}.
 */
public final class PackageUtils {

    public static final int PACKAGE_NOT_FOUND = -1;
    private static final String TAG = "CDM_PackageUtils";

    /**
     * Get package info
     */
    @Nullable
    public static PackageInfo getPackageInfo(@NonNull Context context,
            @UserIdInt int userId, @NonNull String packageName) {
        final PackageManager pm = context.getPackageManager();
        final PackageInfoFlags flags = PackageInfoFlags.of(GET_PERMISSIONS | GET_CONFIGURATIONS);
        return Binder.withCleanCallingIdentity(() -> {
            try {
                return pm.getPackageInfoAsUser(packageName, flags, userId);
            } catch (PackageManager.NameNotFoundException e) {
                Slog.e(TAG, "Package [" + packageName + "] is not found.");
                return null;
            }
        });
    }

    /**
     * Require the app to declare the companion device feature.
     */
    public static void enforceUsesCompanionDeviceFeature(@NonNull Context context,
            @UserIdInt int userId, @NonNull String packageName) {
        // Allow system server to create CDM associations without FEATURE_COMPANION_DEVICE_SETUP
        if (getCallingUid() == Process.SYSTEM_UID) {
            return;
        }

        PackageInfo packageInfo = getPackageInfo(context, userId, packageName);
        if (packageInfo == null) {
            throw new IllegalArgumentException("Package " + packageName + " doesn't exist.");
        }

        FeatureInfo[] requestedFeatures = packageInfo.reqFeatures;
        if (requestedFeatures != null) {
            for (FeatureInfo requestedFeature : requestedFeatures) {
                if (FEATURE_COMPANION_DEVICE_SETUP.equals(requestedFeature.name)) {
                    return;
                }
            }
        }

        throw new IllegalStateException("Must declare uses-feature "
                + FEATURE_COMPANION_DEVICE_SETUP
                + " in manifest to use this API");
    }

    /**
     * Check if the package is allowlisted in the overlay config.
     * For this we'll check to config arrays:
     *   - com.android.internal.R.array.config_companionDevicePackages
     * and
     *   - com.android.internal.R.array.config_companionDeviceCerts.
     * Both arrays are expected to contain similar number of entries.
     * config_companionDevicePackages contains package names of the allowlisted packages.
     * config_companionDeviceCerts contains SHA256 digests of the signatures of the
     * corresponding packages.
     * If a package is signed with one of several certificates, its package name would
     * appear multiple times in the config_companionDevicePackages, with different entries
     * (one for each of the valid signing certificates) at the corresponding positions in
     * config_companionDeviceCerts.
     */
    public static boolean isPackageAllowlisted(Context context,
            PackageManagerInternal packageManagerInternal, @NonNull String packageName) {
        boolean isAllowListed = isPackageAllowlisted(context, packageManagerInternal, packageName,
                config_companionDevicePackages, config_companionDeviceCerts);
        if (!isAllowListed) {
            Slog.i(TAG, "Package: " + packageName
                    + " is not allowlisted to bypass association dialog");
        }

        return isAllowListed;
    }

    /**
     * Check if perm sync is allowlisted and auto-enabled for the package.
     */
    public static boolean isPermSyncAutoEnabled(Context context,
            PackageManagerInternal packageManagerInternal, String packageName) {
        boolean isAllowListed = isPackageAllowlisted(context, packageManagerInternal, packageName,
                config_companionPermSyncEnabledPackages, config_companionPermSyncEnabledCerts);
        if (!isAllowListed) {
            Slog.i(TAG, "Package: " + packageName
                    + " is not allowlisted to bypass perm sync dialog");
        }

        return isAllowListed;
    }

    private static boolean isPackageAllowlisted(Context context,
            PackageManagerInternal packageManagerInternal, String packageName,
            int packagesConfig, int certsConfig) {
        final String[] allowlistedPackages = context.getResources().getStringArray(packagesConfig);
        if (!ArrayUtils.contains(allowlistedPackages, packageName)) {
            Slog.d(TAG, packageName + " is not allowlisted.");
            return false;
        }

        final String[] allowlistedPackagesSignatureDigests = context.getResources()
                .getStringArray(certsConfig);
        final Set<String> allowlistedSignatureDigestsForRequestingPackage = new HashSet<>();
        for (int i = 0; i < allowlistedPackages.length; i++) {
            if (allowlistedPackages[i].equals(packageName)) {
                final String digest = allowlistedPackagesSignatureDigests[i].replaceAll(":", "");
                allowlistedSignatureDigestsForRequestingPackage.add(digest);
            }
        }

        final Signature[] requestingPackageSignatures = packageManagerInternal.getPackage(
                        packageName)
                .getSigningDetails().getSignatures();
        final String[] requestingPackageSignatureDigests =
                android.util.PackageUtils.computeSignaturesSha256Digests(
                        requestingPackageSignatures);

        boolean requestingPackageSignatureAllowlisted = false;
        for (String signatureDigest : requestingPackageSignatureDigests) {
            if (allowlistedSignatureDigestsForRequestingPackage.contains(signatureDigest)) {
                requestingPackageSignatureAllowlisted = true;
                break;
            }
        }

        if (!requestingPackageSignatureAllowlisted) {
            Slog.w(TAG, "Certificate mismatch for allowlisted package " + packageName);
        }

        return requestingPackageSignatureAllowlisted;
    }

    /**
     * Check if restricted settings is enabled for a side-loaded app.
     */
    public static boolean isRestrictedSettingsAllowed(
            Context context, String packageName, int uid) {
        if (Flags.enhancedConfirmationModeApisEnabled()) {
            final UserHandle user = UserHandle.getUserHandleForUid(uid);
            final EnhancedConfirmationManager ecm = context
                    .createContextAsUser(user, 0)
                    .getSystemService(EnhancedConfirmationManager.class);
            try {
                return !ecm.isRestricted(packageName, AppOpsManager.OPSTR_ACCESS_NOTIFICATIONS);
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        } else {
            final int mode = context.getSystemService(AppOpsManager.class).noteOpNoThrow(
                    AppOpsManager.OP_ACCESS_RESTRICTED_SETTINGS, uid,
                    packageName, /* attributionTag= */ null, /* message= */ null);
            return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT;
        }
    }

    /**
     * Get UID from a packageName. Return -1 if the package is not found.
     */
    public static int getUidFromPackageName(int userId, Context context, String packageName) {
        PackageManager packageManager = context.getPackageManager();
        if (packageManager == null) {
            return PACKAGE_NOT_FOUND;
        }
        try {
            ApplicationInfo applicationInfo = packageManager.getApplicationInfoAsUser(
                    packageName, 0, userId);
            if (applicationInfo == null) {
                return PACKAGE_NOT_FOUND;
            }
            return applicationInfo.uid;
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, packageName + " is not found");
            return PACKAGE_NOT_FOUND;
        }
    }
}
