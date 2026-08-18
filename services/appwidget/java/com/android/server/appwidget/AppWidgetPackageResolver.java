/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppGlobals;
import android.appwidget.AppWidgetManager;
import android.appwidget.flags.Flags;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.server.appwidget.AppWidgetServiceImpl.ProviderId;

import java.util.List;
import java.util.Objects;

/** Resolves packages, receiver metadata, and UIDs for the AppWidget subsystem. */
class AppWidgetPackageResolver {
    private static final String TAG = "AppWidgetPackageResolver";

    private final Context mContext;
    private final IPackageManager mPackageManager;

    AppWidgetPackageResolver(@NonNull Context context) {
        this(context, AppGlobals.getPackageManager());
    }

    @VisibleForTesting
    AppWidgetPackageResolver(@NonNull Context context, @NonNull IPackageManager packageManager) {
        mContext = Objects.requireNonNull(context);
        mPackageManager = Objects.requireNonNull(packageManager);
    }

    /** Resolves the UID for a given package name and user ID. */
    int getUidForPackage(@Nullable String packageName, int userId) {
        if (packageName == null) {
            return -1;
        }
        PackageInfo pkgInfo = null;

        final long identity = Binder.clearCallingIdentity();
        try {
            pkgInfo = mPackageManager.getPackageInfo(packageName, 0L, userId);
        } catch (RemoteException re) {
            // Shouldn't happen, local call
        } finally {
            Binder.restoreCallingIdentity(identity);
        }

        if (pkgInfo == null || pkgInfo.applicationInfo == null) {
            return -1;
        }

        return pkgInfo.applicationInfo.uid;
    }

    /** Resolves the canonical package name for a component, handling renamed packages. */
    @Nullable
    String getCanonicalPackageName(
            @Nullable String packageName, @Nullable String className, int userId) {
        if (packageName == null || className == null) {
            return null;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            try {
                mPackageManager.getReceiverInfo(
                        new ComponentName(packageName, className), 0L, userId);
                return packageName;
            } catch (RemoteException re) {
                String[] packageNames =
                        mContext.getPackageManager()
                                .currentToCanonicalPackageNames(new String[] {packageName});
                if (packageNames != null && packageNames.length > 0) {
                    return packageNames[0];
                }
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return null;
    }

    /** Retrieves the {@link ActivityInfo} for a given provider component in a specific user. */
    @Nullable
    ActivityInfo getProviderInfo(@NonNull ComponentName componentName, int userId) {
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        intent.setComponent(componentName);

        List<ResolveInfo> receivers = queryIntentReceivers(intent, userId);
        // We are setting component, so there is only one or none.
        if (receivers != null && !receivers.isEmpty()) {
            return receivers.get(0).activityInfo;
        }

        return null;
    }

    /** Queries intent receivers matching the given intent and user ID. */
    @Nullable
    List<ResolveInfo> queryIntentReceivers(@NonNull Intent intent, int userId) {
        final long identity = Binder.clearCallingIdentity();
        try {
            int flags = PackageManager.GET_META_DATA;

            // We really need packages to be around and parsed to know if they
            // provide widgets.
            flags |= PackageManager.MATCH_DEBUG_TRIAGED_MISSING;

            // Let's see all the apps, both boot-aware and boot-unaware in case we initialize before
            // boot is complete.
            flags |=
                    PackageManager.MATCH_DIRECT_BOOT_AWARE
                            | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

            // Widgets referencing shared libraries need to have their
            // dependencies loaded.
            flags |= PackageManager.GET_SHARED_LIBRARY_FILES;

            ParceledListSlice<ResolveInfo> slice =
                    mPackageManager.queryIntentReceivers(
                            intent,
                            intent.resolveTypeIfNeeded(mContext.getContentResolver()),
                            flags,
                            userId);
            List<ResolveInfo> receivers = slice != null ? slice.getList() : null;
            Slog.i(
                    TAG,
                    "queryIntentReceivers for user "
                            + userId
                            + " found: "
                            + (receivers != null ? receivers.size() : 0)
                            + " receivers.");
            return receivers;
        } catch (RemoteException re) {
            Slog.w(TAG, "Failed to query intent receivers for user " + userId, re);
            return null;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Returns whether the given package is stopped for the specified user. */
    boolean isPackageStoppedForUser(@Nullable String packageName, int userId) {
        if (packageName == null) {
            return false;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            return mPackageManager.isPackageStoppedForUser(packageName, userId);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query package stopped state for " + packageName, e);
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Returns whether the given package is suspended for the specified user. */
    boolean isPackageSuspendedForUser(@Nullable String packageName, int userId) {
        if (packageName == null) {
            return false;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            return mPackageManager.isPackageSuspendedForUser(packageName, userId);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query package suspended state for " + packageName, e);
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Returns whether app lock is enabled for the specified provider ID. */
    boolean isPackageAppLockEnabled(@Nullable ProviderId providerId) {
        if (!Flags.appLockWidgetRemoval()
                || providerId == null
                || providerId.componentName() == null) {
            return false;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            return mPackageManager.isPackageAppLockEnabled(
                    providerId.componentName().getPackageName(),
                    UserHandle.getUserId(providerId.uid()));
        } catch (RemoteException re) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Returns whether the caller UID represents an instant app. */
    boolean isCallerInstantApp(int callingUid) {
        final long identity = Binder.clearCallingIdentity();
        try {
            final String[] uidPackages = mPackageManager.getPackagesForUid(callingUid);
            if (!ArrayUtils.isEmpty(uidPackages)) {
                return mPackageManager.isInstantApp(
                        uidPackages[0], UserHandle.getUserId(callingUid));
            }
        } catch (RemoteException e) {
            /* ignore - same process */
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return false;
    }

    /** Returns whether the given package is an instant app for the specified user. */
    boolean isInstantApp(@Nullable String packageName, int userId) {
        if (packageName == null) {
            return false;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            return mPackageManager.isInstantApp(packageName, userId);
        } catch (RemoteException e) {
            /* ignore - same process */
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Returns the {@link ApplicationInfo} for the given package and flags. */
    @Nullable
    ApplicationInfo getApplicationInfo(@Nullable String packageName, int flags, int userId) {
        if (packageName == null) {
            return null;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            return mPackageManager.getApplicationInfo(packageName, flags, userId);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to retrieve app info for " + packageName + " userId=" + userId, e);
            return null;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
