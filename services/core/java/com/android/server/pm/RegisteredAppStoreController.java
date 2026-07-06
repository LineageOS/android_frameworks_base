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

package com.android.server.pm;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.pm.PackageInstaller;
import android.content.pm.SignedPackage;
import android.content.pm.SigningDetails;
import android.os.Handler;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A controller class that manages registered app stores and coordinates between
 * {@link RegisteredAppStoreAllowlistConnector} and {@link RoleManager} to ensure that
 * only allowlisted packages hold the REGISTERED_APP_STORE role.
 */
@Hide
public class RegisteredAppStoreController {
    private static final String TAG = "RegisteredAppStoreController";

    private final Context mContext;
    private final Handler mHandler;
    private final RegisteredAppStoreAllowlistConnector mAllowlistConnector;
    @Nullable
    private RoleManager mRoleManager;
    @Nullable
    private UserManager mUserManager;
    private final Supplier<Computer> mSnapshotSupplier;
    private RegisteredAppStoreAllowlistConnector.Listener mListener;

    public RegisteredAppStoreController(@NonNull Context context, @NonNull Handler handler,
            @NonNull Supplier<Computer> snapshotSupplier) {
        this(context, handler, new RegisteredAppStoreAllowlistConnector(context, handler),
                snapshotSupplier);
    }

    @VisibleForTesting
    RegisteredAppStoreController(@NonNull Context context, @NonNull Handler handler,
            @NonNull RegisteredAppStoreAllowlistConnector connector,
            @NonNull Supplier<Computer> snapshotSupplier) {
        mContext = Objects.requireNonNull(context);
        mHandler = Objects.requireNonNull(handler);
        mAllowlistConnector = Objects.requireNonNull(connector);
        mRoleManager = context.getSystemService(RoleManager.class);
        mUserManager = context.getSystemService(UserManager.class);
        mSnapshotSupplier = Objects.requireNonNull(snapshotSupplier);
    }

    /**
     * Initializes the controller and its connector, and performs allowlist
     * synchronization on system ready.
     */
    public void initialize() {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        if (mRoleManager == null) {
            mRoleManager = mContext.getSystemService(RoleManager.class);
        }
        if (mUserManager == null) {
            mUserManager = mContext.getSystemService(UserManager.class);
        }

        if (mListener == null) {
            mListener = createListener();
        }

        // 1. Add our listener first to receive onInitialQueryComplete callback.
        mAllowlistConnector.addListener(mListener, mHandler::post);

        // 2. Initialize the connector to trigger the initial allowlist query.
        mAllowlistConnector.initialize();
    }

    private RegisteredAppStoreAllowlistConnector.Listener createListener() {
        return new RegisteredAppStoreAllowlistConnector.Listener() {
            @Override
            public void onAllowlistStatusChanged(
                    @NonNull SignedPackage signedPackage, boolean allowlisted) {
                if (allowlisted) {
                    mHandler.post(() -> handlePackageAllowlisted(signedPackage));
                } else {
                    // If a package is disallowlisted dynamically, revoke its role.
                    mHandler.post(
                            () -> handlePackageDisallowlisted(signedPackage));
                }
            }

            @Override
            public void onInitialQueryComplete() {
                mHandler.post(() -> syncAllowlistWithRoles());
            }
        };
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void syncAllowlistWithRoles() {
        if (mRoleManager == null || mUserManager == null) {
            Slog.w(TAG, "RoleManager or UserManager is not available; skipping sync");
            return;
        }

        final Computer snapshot = mSnapshotSupplier.get();
        List<UserHandle> users = mUserManager.getUserHandles(/* excludeDying= */ true);
        // Cache the allowlist status of packages across users to avoid redundantly resolving
        // and recomputing SHA-256 digests for the same app installed on different users.
        ArrayMap<String, Boolean> packageAllowlistCache = new ArrayMap<>();
        final int userCount = users != null ? users.size() : 0;
        for (int i = 0; i < userCount; i++) {
            syncAllowlistWithRolesForUser(snapshot, users.get(i), packageAllowlistCache);
        }
    }

    private void syncAllowlistWithRolesForUser(Computer snapshot, UserHandle user,
            ArrayMap<String, Boolean> packageAllowlistCache) {
        List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, user);
        if (roleHolders == null || roleHolders.isEmpty()) {
            return;
        }

        final int size = roleHolders.size();
        for (int i = 0; i < size; i++) {
            final String packageName = roleHolders.get(i);
            Boolean isAllowlisted = packageAllowlistCache.get(packageName);
            if (isAllowlisted == null) {
                isAllowlisted = checkPackageAllowlisted(snapshot, packageName);
                packageAllowlistCache.put(packageName, isAllowlisted);
            }

            if (!isAllowlisted) {
                Slog.i(TAG, "Package " + packageName
                        + " is not in allowlist; revoking role for user " + user);
                revokeRole(packageName, user);
            }
        }
    }

    private boolean checkPackageAllowlisted(Computer snapshot, String packageName) {
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null) {
            return false;
        }
        return mAllowlistConnector.isAllowlisted(packageName, ps.getSigningDetails());
    }

    private void handlePackageAllowlisted(SignedPackage signedPackage) {
        // TODO(b/452944332): Implement dynamic role granting logic here when a package
        // becomes dynamically allowlisted in the system allowlist.
    }

    private void handlePackageDisallowlisted(SignedPackage signedPackage) {
        // TODO(b/452944332): Implement dynamic role revoking logic here when a package
        // becomes dynamically disallowlisted in the system allowlist.
    }

    private void revokeRole(String packageName, UserHandle user) {
        try {
            mRoleManager.removeRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, packageName,
                    /* flags= */ 0, user, mHandler::post, result -> {
                        if (result) {
                            Slog.i(TAG, "Successfully revoked ROLE_REGISTERED_APP_STORE from "
                                    + packageName + " for user " + user);
                        } else {
                            Slog.w(TAG, "Failed to revoke ROLE_REGISTERED_APP_STORE from "
                                    + packageName + " for user " + user);
                        }
                    });
        } catch (Exception e) {
            Slog.w(TAG, "Error revoking ROLE_REGISTERED_APP_STORE from " + packageName
                    + " for user " + user, e);
        }
    }

    /**
     * Checks if the package (represented by its package name and its {@link SigningDetails})
     * is allowlisted in the allowlist.
     */
    public boolean isPackageAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(signingDetails);
        return mAllowlistConnector.isAllowlisted(packageName, signingDetails);
    }

    /**
     * Returns the {@link PackageInstaller.RegisteredAppStoreInfo}
     * for a given allowlisted package name, or {@code null} if not allowlisted
     * or has no metadata.
     */
    @Nullable
    public PackageInstaller.RegisteredAppStoreInfo getRegisteredAppStoreInfo(
            @NonNull String packageName) {
        return mAllowlistConnector.getRegisteredAppStoreInfo(packageName);
    }

    /**
     * Checks if the package being installed is a registered app store candidate and allowlisted,
     * and grants the REGISTERED_APP_STORE role to it for all newly installed users if so.
     */
    @SuppressLint("MissingPermission") // This can only be called by system server
    public void maybeUpdateRegisteredAppStoreRole(
            InstallRequest installRequest, Executor executor, Runnable callback) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            executor.execute(callback);
            return;
        }

        final int[] userIds = installRequest.getNewUsers();

        boolean shouldGrant = mRoleManager != null
                && !ArrayUtils.isEmpty(userIds)
                && isAllowlistedCandidate(installRequest);

        if (!shouldGrant) {
            executor.execute(callback);
            return;
        }

        final AtomicInteger remainingUsers = new AtomicInteger(userIds.length);
        for (int i = 0; i < userIds.length; i++) {
            final int userId = userIds[i];
            Consumer<Boolean> consumer = (result) -> {
                if (remainingUsers.decrementAndGet() == 0) {
                    executor.execute(callback);
                }
            };
            mRoleManager.addRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE,
                    installRequest.getPkg().getPackageName(), /* flags= */ 0, UserHandle.of(userId),
                    executor, consumer);
        }
    }

    private boolean isAllowlistedCandidate(@NonNull InstallRequest installRequest) {
        // installRequest.getPkg() is non-null for both install-existing
        // and standard installs when successful.
        final AndroidPackage pkg = installRequest.getPkg();
        if (pkg == null || !pkg.isRegisteredAppStoreCandidate()) {
            return false;
        }
        return isPackageAllowlisted(pkg.getPackageName(), pkg.getSigningDetails());
    }
}
