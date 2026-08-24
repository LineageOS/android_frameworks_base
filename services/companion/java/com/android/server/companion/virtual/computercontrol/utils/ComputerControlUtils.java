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

package com.android.server.companion.virtual.computercontrol.utils;

import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;

import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

/**
 * Utility methods for Computer Control.
 */
@Hide
public final class ComputerControlUtils {

    private static final String TAG = "ComputerControlUtils";

    private ComputerControlUtils() {}

    /** Returns whether the given package is a test agent. */
    public static boolean isTestAgent(@Nullable String packageName, @UserIdInt int userId,
            @NonNull PackageManager packageManager,
            @NonNull PermissionManagerServiceInterface permissionManager) {
        if (packageName == null) {
            return false;
        }
        final int packageUid = getPackageUid(packageName, packageManager, userId);
        return isTestAgent(packageUid, packageName, packageManager, permissionManager);
    }

    /** Returns whether the given package is a test agent. */
    public static boolean isTestAgent(int packageUid, @Nullable String packageName,
            @NonNull PackageManager packageManager,
            @NonNull PermissionManagerServiceInterface permissionManager) {
        if (hasComputerControlAccessPermission(packageUid, permissionManager)
                && packageUid != Process.SHELL_UID) {
            return false;
        }
        final ApplicationInfo appInfo = getApplicationInfo(packageName, packageManager);
        return appInfo != null && isPackageTestOnly(appInfo);
    }

    /** Returns the UID for the given package name and user ID. */
    public static int getPackageUid(@NonNull String packageName,
            @NonNull PackageManager packageManager, @UserIdInt int userId) {
        try {
            return packageManager.getPackageUidAsUser(packageName, userId);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Failed to get uid for " + packageName, e);
            return Process.INVALID_UID;
        }
    }

    /** Returns whether the given UID has the {@code ACCESS_COMPUTER_CONTROL} permission. */
    public static boolean hasComputerControlAccessPermission(int packageUid,
            @NonNull PermissionManagerServiceInterface permissionManager) {
        final int permissionState = permissionManager.checkUidPermission(packageUid,
                ACCESS_COMPUTER_CONTROL, VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT);
        return permissionState == PackageManager.PERMISSION_GRANTED;
    }

    /** Returns the {@link ApplicationInfo} for the given package name. */
    @Nullable
    public static ApplicationInfo getApplicationInfo(@Nullable String packageName,
            @NonNull PackageManager packageManager) {
        if (packageName == null) {
            return null;
        }
        try {
            return packageManager.getApplicationInfo(packageName,
                    PackageManager.ApplicationInfoFlags.of(0));
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "getApplicationInfo: Failed to fetch application info for "
                    + packageName);
            return null;
        }
    }

    /** Returns whether the given package is marked as test-only. */
    public static boolean isPackageTestOnly(@NonNull ApplicationInfo applicationInfo) {
        return (applicationInfo.flags & ApplicationInfo.FLAG_TEST_ONLY) != 0;
    }

    /** Returns whether Computer Control is available for the given user. */
    public static boolean isComputerControlAvailableForUser(@UserIdInt int userId,
            @NonNull DevicePolicyManagerInternal devicePolicyManagerInternal,
            @NonNull DevicePolicyManager devicePolicyManager,
            @NonNull UserManager userManager) {
        final long token = Binder.clearCallingIdentity();
        try {
            // On fully managed devices, follow nearbyAppStreamingPolicy.
            if (devicePolicyManagerInternal.getDeviceOwnerComponent(/* callingUser= */ false)
                    != null) {
                return devicePolicyManager.getNearbyAppStreamingPolicy(userId)
                        != DevicePolicyManager.NEARBY_STREAMING_DISABLED;
            }

            // TODO: b/445856399 - Support managed profiles. For now they are blocked.
            if (userManager.isManagedProfile(userId)) {
                return false;
            }

            // Organization-owned devices with managed profiles are allowed to use Computer Control
            // on personal profile if nearby app streaming policy allows it.
            if (devicePolicyManager.isOrganizationOwnedDeviceWithManagedProfile()) {
                return devicePolicyManager.getNearbyAppStreamingPolicy(userId)
                        != DevicePolicyManager.NEARBY_STREAMING_DISABLED;
            }
            return true;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /** Returns the {@link PackageManager} for the specified user ID. */
    @NonNull
    public static PackageManager getPackageManagerForUser(@NonNull Context context,
            @UserIdInt int userId) {
        final UserHandle user = UserHandle.of(userId);
        final long token = Binder.clearCallingIdentity();
        try {
            return context.createContextAsUser(user, /* flags = */ 0).getPackageManager();
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Returns whether a caller has a notification channel for the given
     * {@link ComputerControlNotificationParams}.
     */
    public static boolean callerHasNotificationChannel(
            @NonNull String packageName, int uid,
            @NonNull ComputerControlNotificationParams notificationParams,
            @Nullable NotificationManagerInternal notificationManagerInternal) {
        final String channelId = notificationParams.getNotification().getChannelId();
        return notificationManagerInternal != null
                && notificationManagerInternal.getNotificationChannel(
                        packageName, uid, channelId) != null;
    }
}
