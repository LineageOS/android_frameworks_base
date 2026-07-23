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

package com.android.server.security.applock;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.AppLockInternal;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;
import android.security.applock.IAppLockManager;
import android.security.applock.IPackageLockedStateListener;
import android.util.Log;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Implementation of the {@link IAppLockManager} binder interface.
 *
 * <p>This class delegates all calls to {@link AppLockInternal}.
 */
public final class AppLockService extends IAppLockManager.Stub {
    private static final String TAG = "AppLockService";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    @NonNull
    private final Context mContext;
    @NonNull
    private final AppLockInternal mLocalService;

    @Nullable
    private static volatile Injector sInjector;

    @NonNull
    private final Injector mInjector = sInjector == null ? new Injector() : sInjector;

    public AppLockService(@NonNull Context context, @NonNull AppLockInternal localService) {
        Objects.requireNonNull(context, "context is null");
        Objects.requireNonNull(localService, "AppLockInternal is null");
        mContext = context;
        mLocalService = localService;
    }

    @PermissionManuallyEnforced
    @Override
    public boolean isPackageLocked(@NonNull String packageName, int userId) {
        enforceSystemOrRootUid("isPackageLocked");
        logDebug("isPackageLocked: packageName=" + packageName + ", userId=" + userId);
        return mLocalService.isPackageLocked(packageName, userId);
    }

    @PermissionManuallyEnforced
    @Override
    public void setAppLockEnabledPackageSuccessfullyAuthenticated(
            @NonNull String packageName, int userId) {
        enforceSystemOrRootUid("setAppLockEnabledPackageSuccessfullyAuthenticated");
        logDebug("setAppLockEnabledPackageSuccessfullyAuthenticated: packageName="
                + packageName + ", userId=" + userId);
        mLocalService.setAppLockEnabledPackageSuccessfullyAuthenticated(packageName, userId);
    }

    @PermissionManuallyEnforced
    @Override
    public void registerPackageLockedStateListener(
            @NonNull IPackageLockedStateListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        enforceSystemOrRootUid("registerPackageLockedStateListener");
        logDebug("registerPackageLockedStateListener");
        mLocalService.registerPackageLockedStateListener(listener);
    }

    @PermissionManuallyEnforced
    @Override
    public void unregisterPackageLockedStateListener(
            @NonNull IPackageLockedStateListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        enforceSystemOrRootUid("unregisterPackageLockedStateListener");
        logDebug("unregisterPackageLockedStateListener");
        mLocalService.unregisterPackageLockedStateListener(listener);
    }

    @RequiresNoPermission
    @Override
    public boolean isAppLockSupportedForDevice() {
        logDebug("isAppLockSupportedForDevice");
        return mLocalService.isAppLockSupportedForDevice();
    }

    @PermissionManuallyEnforced
    @Override
    public boolean isAppLockSupportedForUser(int userId) {
        final int callingUid = mInjector.getCallingUid();
        final int callingUserId = UserHandle.getUserId(callingUid);
        if (userId != callingUserId) {
            mContext.enforceCallingOrSelfPermission(
                    Manifest.permission.INTERACT_ACROSS_USERS,
                    "isAppLockSupportedForUser: Cross-user queries require INTERACT_ACROSS_USERS");
        }
        logDebug("isAppLockSupportedForUser: userId=" + userId);
        return mLocalService.isAppLockSupportedForUser(userId);
    }

    @PermissionManuallyEnforced
    @Override
    public List<String> getPackagesWithVisibleAppLockOverlay(int userId) {
        enforceSystemOrRootUid("getPackagesWithVisibleAppLockOverlay");
        logDebug("getPackagesWithVisibleAppLockOverlay: userId=" + userId);
        final ActivityTaskManagerInternal atmInternal = LocalServices.getService(
                ActivityTaskManagerInternal.class);
        if (atmInternal == null) {
            Slog.e(TAG, "ActivityTaskManagerInternal is null");
            return Collections.emptyList();
        }
        final Set<String> packages = atmInternal.getPackagesWithVisibleAppLockOverlay(userId);
        return packages != null ? new ArrayList<>(packages) : Collections.emptyList();
    }

    private void enforceSystemOrRootUid(String methodName) {
        final int callingUid = mInjector.getCallingUid();
        if (!UserHandle.isSameApp(callingUid, Process.SYSTEM_UID)
                && !UserHandle.isSameApp(callingUid, Process.ROOT_UID)) {
            throw new SecurityException(methodName + " can only be called by the system");
        }
    }

    private void logDebug(String message) {
        if (DEBUG) {
            Slog.d(TAG, message);
        }
    }

    public static class Lifecycle extends SystemService {

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            final AppLockInternal localService = LocalServices.getService(AppLockInternal.class);
            final AppLockService service = new AppLockService(getContext(), localService);
            publishBinderService(Context.APP_LOCK_SERVICE, service);
        }
    }

    /**
     * Sets the {@link Injector} for testing purposes.
     *
     * <p>This method allows replacing the default injector with a mock implementation to facilitate
     * testing of this class. This should only be used in debuggable builds.
     *
     * @param injector the {@link Injector} to use for testing, or {@code null} to reset to the
     *                 default.
     * @throws SecurityException if called in a non-debuggable build.
     */
    @VisibleForTesting
    static void setInjectorForTesting(Injector injector) {
        if (!Build.IS_DEBUGGABLE) {
            throw new SecurityException("Injector should only be set in debuggable builds.");
        }
        sInjector = injector;
    }

    /**
     * An injector class for dependency injection, allowing for easier testing of AppLockService.
     */
    @VisibleForTesting
    static class Injector {
        @VisibleForTesting
        Injector() {
            // For testing only.
        }

        int getCallingUid() {
            return Binder.getCallingUid();
        }
    }
}
