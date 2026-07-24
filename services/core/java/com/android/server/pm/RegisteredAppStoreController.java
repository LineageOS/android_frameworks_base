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
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.RegisteredAppStoreTransitionStatus;
import android.content.pm.SignedPackage;
import android.content.pm.SigningDetails;
import android.os.Build;
import android.os.Handler;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A controller class that manages registered app stores. It coordinates between
 * {@link RegisteredAppStoreAllowlistConnector} and {@link RoleManager} to ensure that
 * only allowlisted packages hold the REGISTERED_APP_STORE role, and coordinates with
 * PackageInstaller to show transition UI when any status change occurs with the role.
 */
@Hide
public class RegisteredAppStoreController {
    private static final String TAG = "RegisteredAppStoreController";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE;

    private final Context mContext;
    private final Handler mHandler;
    private final RegisteredAppStoreAllowlistConnector mAllowlistConnector;
    @Nullable
    private RoleManager mRoleManager;
    private final Supplier<Computer> mSnapshotSupplier;
    private RegisteredAppStoreAllowlistConnector.Listener mListener;

    private final Object mLock = new Object();
    // TODO(b/452944332): Implement cleanup of packages from these sets once the transition dialog
    //  has been successfully displayed to the user on app launch. Additionally, implement
    //  serialization and deserialization so that these sets are preserved across reboots.
    //
    // These maps track net changes since the last user consumption. If a package transiently
    // toggles status (e.g. gained -> lost -> gained) before being consumed, it is removed
    // from both maps to reflect no net change.
    @GuardedBy("mLock")
    private final SparseArray<Set<String>> mGainedStatusPackages = new SparseArray<>();
    @GuardedBy("mLock")
    private final SparseArray<Set<String>> mLostStatusPackages = new SparseArray<>();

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
        mSnapshotSupplier = Objects.requireNonNull(snapshotSupplier);
    }

    /**
     * Initializes the controller and its connector, and performs allowlist
     * synchronization on system ready for the given users.
     */
    public void initialize(@NonNull int[] userIds) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        if (mRoleManager == null) {
            mRoleManager = mContext.getSystemService(RoleManager.class);
        }

        if (mListener == null) {
            mListener = createListener();
        }

        // 1. Add our listener first to receive onInitialQueryComplete callback.
        mAllowlistConnector.addListener(mListener, mHandler::post);

        // 2. Initialize the connector to trigger the initial allowlist query.
        mAllowlistConnector.initialize(userIds);
    }

    /**
     * Notifies the controller that a new user has been added.
     */
    public void onUserAdded(int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        mAllowlistConnector.onUserAdded(userId);
    }

    /**
     * Notifies the controller that a user has been removed.
     */
    public void onUserRemoved(int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        mAllowlistConnector.onUserRemoved(userId);
        synchronized (mLock) {
            mGainedStatusPackages.remove(userId);
            mLostStatusPackages.remove(userId);
        }
    }

    private RegisteredAppStoreAllowlistConnector.Listener createListener() {
        return new RegisteredAppStoreAllowlistConnector.Listener() {
            @Override
            public void onAllowlistStatusChanged(@NonNull SignedPackage signedPackage,
                    int userId, boolean allowlisted) {
                if (allowlisted) {
                    mHandler.post(() -> handlePackageAllowlisted(signedPackage, userId));
                } else {
                    // If a package is disallowlisted dynamically, revoke its role.
                    mHandler.post(
                            () -> handlePackageDisallowlisted(signedPackage, userId));
                }
            }

            @Override
            public void onInitialQueryComplete(int userId) {
                mHandler.post(() -> syncAllowlistWithRolesForUser(userId));
            }
        };
    }

    private void syncAllowlistWithRolesForUser(int userId) {
        if (mRoleManager == null) {
            Slog.w(TAG, "RoleManager is not available; skipping sync");
            return;
        }

        final Computer snapshot = mSnapshotSupplier.get();
        syncAllowlistWithRolesForUser(snapshot, UserHandle.of(userId));
    }

    private void syncAllowlistWithRolesForUser(Computer snapshot, UserHandle user) {
        List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, user);
        if (roleHolders == null || roleHolders.isEmpty()) {
            return;
        }

        final int userId = user.getIdentifier();
        final int size = roleHolders.size();
        for (int i = 0; i < size; i++) {
            final String packageName = roleHolders.get(i);
            if (!checkPackageAllowlisted(snapshot, packageName, userId)) {
                Slog.i(TAG, "Package " + packageName
                        + " is not in allowlist; revoking role for user " + user);
                revokeRole(packageName, user);
            }
        }
    }

    private boolean checkPackageAllowlisted(Computer snapshot, String packageName, int userId) {
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null) {
            return false;
        }
        final CachedDigests cached = getCachedDigests(ps);
        return mAllowlistConnector.isAllowlisted(packageName, ps.getSigningDetails(),
                cached.mDigests, cached.mPastDigests, userId);
    }

    private void handlePackageAllowlisted(SignedPackage signedPackage, int userId) {
        if (mRoleManager == null) {
            // RoleManager should always be non-null if the controller is initialized.
            Slog.e(TAG, "RoleManager is null in handlePackageAllowlisted");
            return;
        }

        final Computer snapshot = mSnapshotSupplier.get();
        final String packageName = signedPackage.getPackageName();
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null || ps.getPkg() == null) {
            // Newly allowlisted package is not installed. No need to do anything.
            return;
        }

        final CachedDigests cached = getCachedDigests(ps);
        // Make sure the installed package matches the registered app store criteria and cert
        if (!ps.getPkg().isRegisteredAppStoreCandidate()
                || !isPackageAllowlisted(packageName, ps.getSigningDetails(),
                        cached.mDigests, cached.mPastDigests, userId)) {
            return;
        }
        UserHandle user = UserHandle.of(userId);
        if (ps.getUserStateOrDefault(userId).isInstalled()) {
            grantRole(packageName, user);
        }
    }

    private void handlePackageDisallowlisted(SignedPackage signedPackage, int userId) {
        if (mRoleManager == null) {
            // RoleManager should always be non-null if the controller is initialized.
            Slog.e(TAG, "RoleManager is null in handlePackageDisallowlisted");
            return;
        }
        final String packageName = signedPackage.getPackageName();
        final Computer snapshot = mSnapshotSupplier.get();
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps != null) {
            final CachedDigests cached = getCachedDigests(ps);
            if (!RegisteredAppStoreAllowlistConnector.matchesSignature(
                    signedPackage, ps.getSigningDetails(), cached.mDigests, cached.mPastDigests)) {
                return;
            }
        }
        UserHandle user = UserHandle.of(userId);
        List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, user);
        if (roleHolders != null && roleHolders.contains(packageName)) {
            revokeRole(packageName, user);
        }
    }

    private void revokeRole(String packageName, UserHandle user) {
        try {
            Slog.i(TAG, "Attempting to revoke ROLE_REGISTERED_APP_STORE from "
                    + packageName + " for user " + user);
            mRoleManager.removeRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, packageName,
                    /* flags= */ 0, user, mHandler::post, result -> {
                        if (result) {
                            Slog.i(TAG, "Successfully revoked ROLE_REGISTERED_APP_STORE from "
                                    + packageName + " for user " + user);
                            synchronized (mLock) {
                                int userId = user.getIdentifier();
                                Set<String> gained = mGainedStatusPackages.get(userId);
                                // If the package had gained status in this session but hasn't been
                                // consumed yet, revoking it cancels out the gain
                                // (no net change).
                                if (gained == null || !gained.remove(packageName)) {
                                    Set<String> lost = mLostStatusPackages.get(userId);
                                    if (lost == null) {
                                        lost = new ArraySet<>();
                                        mLostStatusPackages.put(userId, lost);
                                    }
                                    lost.add(packageName);
                                }
                            }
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

    private void grantRole(String packageName, UserHandle user) {
        try {
            Slog.i(TAG, "Attempting to grant ROLE_REGISTERED_APP_STORE to "
                    + packageName + " for user " + user);
            mRoleManager.addRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, packageName,
                    /* flags= */ 0, user, mHandler::post, result -> {
                        if (result) {
                            Slog.i(TAG, "Successfully granted ROLE_REGISTERED_APP_STORE to "
                                    + packageName + " for user " + user);
                            synchronized (mLock) {
                                int userId = user.getIdentifier();
                                Set<String> lost = mLostStatusPackages.get(userId);
                                // If the package had lost status in this session but hasn't been
                                // consumed yet, granting it back cancels out the loss
                                // (no net change).
                                if (lost == null || !lost.remove(packageName)) {
                                    Set<String> gained = mGainedStatusPackages.get(userId);
                                    if (gained == null) {
                                        gained = new ArraySet<>();
                                        mGainedStatusPackages.put(userId, gained);
                                    }
                                    gained.add(packageName);
                                }
                            }
                        } else {
                            Slog.w(TAG, "Failed to grant ROLE_REGISTERED_APP_STORE to "
                                    + packageName + " for user " + user);
                        }
                    });
        } catch (Exception e) {
            Slog.w(TAG, "Error granting ROLE_REGISTERED_APP_STORE to " + packageName
                    + " for user " + user, e);
        }
    }

    /**
     * Checks the transition status of a Registered App Store package for a user.
     */
    public @RegisteredAppStoreTransitionStatus int getRegisteredAppStoreTransitionState(
            @NonNull String packageName, int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
        synchronized (mLock) {
            Set<String> gained = mGainedStatusPackages.get(userId);
            if (gained != null && gained.contains(packageName)) {
                return PackageManager.REGISTERED_APP_STORE_STATUS_GAIN;
            }
            Set<String> lost = mLostStatusPackages.get(userId);
            if (lost != null && lost.contains(packageName)) {
                return PackageManager.REGISTERED_APP_STORE_STATUS_LOSS;
            }
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
    }

    /**
     * Checks if the package (represented by its package name and its {@link SigningDetails})
     * is allowlisted in the allowlist for the given user.
     */
    public boolean isPackageAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, int userId) {
        return isPackageAllowlisted(packageName, signingDetails,
                /* cachedDigests= */ null, /* cachedPastDigests= */ null, userId);
    }

    /**
     * Checks if the package (represented by its package name and its {@link SigningDetails})
     * is allowlisted in the allowlist for the given user, using cached digests if available.
     */
    public boolean isPackageAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails,
            @Nullable byte[][] cachedDigests,
            @Nullable byte[][] cachedPastDigests,
            int userId) {
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(signingDetails);
        return mAllowlistConnector.isAllowlisted(packageName, signingDetails,
                cachedDigests, cachedPastDigests, userId);
    }

    /**
     * Returns the {@link PackageInstaller.RegisteredAppStoreInfo}
     * for a given allowlisted package name and user, or {@code null} if not allowlisted
     * or has no metadata.
     */
    @Nullable
    public PackageInstaller.RegisteredAppStoreInfo getRegisteredAppStoreInfo(
            @NonNull String packageName, int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return null;
        }
        return mAllowlistConnector.getRegisteredAppStoreInfo(packageName, userId);
    }

    /**
     * Returns the list of allowlisted registered app store records for the given user.
     */
    @NonNull
    public List<RegisteredAppStoreRecord> getRegisteredAppStores(int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return Collections.emptyList();
        }
        return mAllowlistConnector.getRegisteredAppStores(userId);
    }

    /**
     * Checks if the package being installed is a registered app store candidate and allowlisted,
     * and grants the REGISTERED_APP_STORE role to it for all newly installed users if so.
     */
    @SuppressLint("MissingPermission") // This can only be called by system server
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public void maybeUpdateRegisteredAppStoreRole(
            InstallRequest installRequest, Executor executor, Runnable callback) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            executor.execute(callback);
            return;
        }

        final int[] userIds = installRequest.getNewUsers();
        if (mRoleManager == null || ArrayUtils.isEmpty(userIds)) {
            executor.execute(callback);
            return;
        }

        final AndroidPackage pkg = installRequest.getPkg();
        if (pkg == null || !pkg.isRegisteredAppStoreCandidate()) {
            executor.execute(callback);
            return;
        }

        if (DEBUG) {
            Slog.i(TAG, "Candidate package installed: " + pkg.getPackageName()
                    + " for users: " + Arrays.toString(userIds));
        }

        // Filter user IDs to only those where the package is allowlisted.
        final ArrayList<Integer> allowlistedUserIds = new ArrayList<>();
        for (int i = 0; i < userIds.length; i++) {
            final int userId = userIds[i];
            if (isPackageAllowlisted(pkg.getPackageName(), pkg.getSigningDetails(), userId)) {
                allowlistedUserIds.add(userId);
            }
        }

        if (allowlistedUserIds.isEmpty()) {
            if (DEBUG) {
                Slog.i(TAG, "Candidate package " + pkg.getPackageName()
                        + " is not in allowlist for any newly installed users: "
                        + Arrays.toString(userIds));
            }
            executor.execute(callback);
            return;
        }

        final AtomicInteger remainingUsers = new AtomicInteger(allowlistedUserIds.size());
        for (int i = 0; i < allowlistedUserIds.size(); i++) {
            final int userId = allowlistedUserIds.get(i);
            Slog.i(TAG, "Attempting to grant ROLE_REGISTERED_APP_STORE on install to "
                    + pkg.getPackageName() + " for user " + userId);
            Consumer<Boolean> consumer = (result) -> {
                if (result) {
                    Slog.i(TAG, "Successfully granted ROLE_REGISTERED_APP_STORE on install to "
                            + pkg.getPackageName() + " for user " + userId);
                } else {
                    Slog.w(TAG, "Failed to grant ROLE_REGISTERED_APP_STORE on install to "
                            + pkg.getPackageName() + " for user " + userId);
                }
                if (remainingUsers.decrementAndGet() == 0) {
                    executor.execute(callback);
                }
            };
            mRoleManager.addRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE,
                    pkg.getPackageName(), /* flags= */ 0, UserHandle.of(userId),
                    executor, consumer);
        }
    }

    /**
     * Clears the cached transition status for a package and user.
     */
    public void clearRegisteredAppStoreTransitionState(@NonNull String packageName, int userId) {
        clearRegisteredAppStoreTransitionState(packageName, new int[] { userId });
    }

    /**
     * Clears the cached transition status for a package and users.
     */
    public void clearRegisteredAppStoreTransitionState(@NonNull String packageName, int[] userIds) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        synchronized (mLock) {
            for (int i = 0; i < userIds.length; i++) {
                int userId = userIds[i];
                Set<String> gained = mGainedStatusPackages.get(userId);
                if (gained != null) {
                    gained.remove(packageName);
                }
                Set<String> lost = mLostStatusPackages.get(userId);
                if (lost != null) {
                    lost.remove(packageName);
                }
            }
        }
    }

    private static class CachedDigests {
        final byte[][] mDigests;
        final byte[][] mPastDigests;

        CachedDigests(final byte[][] digests, final byte[][] pastDigests) {
            mDigests = digests;
            mPastDigests = pastDigests;
        }
    }

    private static CachedDigests getCachedDigests(final PackageStateInternal ps) {
        if (ps instanceof PackageSetting) {
            final PackageSetting pkgSetting = (PackageSetting) ps;
            if (pkgSetting.getSignatures() != null) {
                return new CachedDigests(
                        pkgSetting.getSignatures().getSignaturesSha256Digests(),
                        pkgSetting.getSignatures().getPastSigningCertificatesSha256Digests());
            }
        }
        return new CachedDigests(null, null);
    }
}
