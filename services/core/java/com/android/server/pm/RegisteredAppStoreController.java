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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.AppOpsManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.RegisteredAppStoreTransitionStatus;
import android.content.pm.PackageManagerInternal;
import android.content.pm.SignedPackage;
import android.content.pm.SigningDetails;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteCallback;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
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

    @IntDef(prefix = {"REASON_"}, value = {
            REASON_UNKNOWN,
            REASON_ALLOWLIST_CHANGED,
            REASON_CAPABILITY_CHANGED,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface TransitionReason {}

    public static final int REASON_UNKNOWN =
            FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED__REASON__UNKNOWN;
    public static final int REASON_ALLOWLIST_CHANGED =
            FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED__REASON__ALLOWLIST_CHANGED;
    public static final int REASON_CAPABILITY_CHANGED =
            FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED__REASON__CAPABILITY_CHANGED;


    private final Context mContext;
    private final Handler mHandler;
    private final RegisteredAppStoreAllowlistConnector mAllowlistConnector;
    @Nullable
    private RoleManager mRoleManager;
    private final Supplier<Computer> mSnapshotSupplier;
    private RegisteredAppStoreAllowlistConnector.Listener mListener;

    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final ArraySet<Integer> mUnlockedUserIds = new ArraySet<>();
    @GuardedBy("mLock")
    private final ArraySet<Integer> mInitializedUserIds = new ArraySet<>();
    @GuardedBy("mLock")
    private boolean mDelayInitializeCompleted = false;
    @GuardedBy("mLock")
    private final SparseArray<List<RemoteCallback>> mPendingCallbacks = new SparseArray<>();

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

    private void setRegisteredAppStoreTransitionState(
            @NonNull String packageName, int[] userIds,
            @RegisteredAppStoreTransitionStatus int transitionState) {
        final PackageManagerInternal pmInt = LocalServices.getService(
                PackageManagerInternal.class);
        if (pmInt != null) {
            pmInt.commitPackageStateMutation(null, packageName, state -> {
                for (int i = 0; i < userIds.length; i++) {
                    state.userState(userIds[i])
                            .setRegisteredAppStoreTransitionState(transitionState);
                }
            });
            for (int i = 0; i < userIds.length; i++) {
                pmInt.scheduleWritePackageRestrictions(userIds[i]);
            }
        }
    }

    private void updateRegisteredAppStoreTransitionState(
            @NonNull String packageName, int userId, boolean isGain,
            @TransitionReason int reason) {
        final Computer snapshot = mSnapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        final PackageStateInternal pkgState = snapshot.getPackageStateInternal(packageName);
        final int currentState = pkgState != null
                ? pkgState.getUserStateOrDefault(userId)
                        .getRegisteredAppStoreTransitionState()
                : PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        final int newState;
        if (isGain) {
            // If the package had lost status previously but hasn't been consumed yet,
            // granting it back cancels out the loss (no net change). Otherwise,
            // sets status to GAIN.
            newState = (currentState == PackageManager.REGISTERED_APP_STORE_STATUS_LOSS)
                    ? PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE
                    : PackageManager.REGISTERED_APP_STORE_STATUS_GAIN;
        } else {
            // If the package had gained status previously but hasn't been consumed yet,
            // revoking it cancels out the gain (no net change). Otherwise, sets status to LOSS.
            newState = (currentState == PackageManager.REGISTERED_APP_STORE_STATUS_GAIN)
                    ? PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE
                    : PackageManager.REGISTERED_APP_STORE_STATUS_LOSS;
        }
        setRegisteredAppStoreTransitionState(packageName, new int[] { userId }, newState);
        logRegisteredAppStoreStateChanged(snapshot, packageName, userId, isGain, reason);
    }

    private void logRegisteredAppStoreStateChanged(
            @NonNull Computer snapshot,
            @NonNull String packageName,
            int userId,
            boolean isGain,
            @TransitionReason int reason) {
        final int uid = snapshot.getPackageUid(packageName, 0, userId);
        final boolean isGainedStatus = isGain;
        final boolean hasInstallOp = hasRequestInstallPackagesOp(snapshot, packageName, userId);
        final boolean isLostStatusWithInstalls = !isGain && hasInstallOp;
        final boolean isLostStatusWithoutInstalls = !isGain && !hasInstallOp;
        final boolean isRegionSupported = mAllowlistConnector.isRegionSupported(userId);

        FrameworkStatsLog.write(
                FrameworkStatsLog.REGISTERED_APP_STORE_STATE_CHANGED,
                uid,
                isGainedStatus,
                isLostStatusWithInstalls,
                isLostStatusWithoutInstalls,
                reason,
                hasInstallOp,
                isRegionSupported);
    }

    // Right after boot/SystemReady, AppBindingService connects to the allowlist provider
    // service on a best-effort basis and might not have established a connection yet.
    // Delaying initialization by 1 minute gives the provider service time to connect
    // before listener registration and initial query (b/537147402).
    private static final long INITIALIZE_DELAY_MS = 60_000L;

    /**
     * Initializes the controller and its connector, and performs allowlist
     * synchronization on system ready for the given users.
     */
    public void initialize(@NonNull int[] userIds) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            if (DEBUG) Slog.i(TAG, "registeredAppStore flag is disabled; skipping initialize");
            return;
        }
        final UserManager userManager = mContext.getSystemService(UserManager.class);
        synchronized (mLock) {
            for (int i = 0; i < userIds.length; i++) {
                int userId = userIds[i];
                if (userManager != null && userManager.isUserUnlocked(userId)) {
                    mUnlockedUserIds.add(userId);
                }
            }
        }
        if (DEBUG) {
            Slog.i(TAG, "Scheduling RegisteredAppStoreController initialization in "
                    + INITIALIZE_DELAY_MS + " ms for users: " + Arrays.toString(userIds));
        }
        mHandler.postDelayed(this::onDelayedInitialize, INITIALIZE_DELAY_MS);
    }

    private void onDelayedInitialize() {
        int[] unlockedUserIds;
        synchronized (mLock) {
            if (mDelayInitializeCompleted) {
                return;
            }
            mDelayInitializeCompleted = true;
            unlockedUserIds = new int[mUnlockedUserIds.size()];
            for (int i = 0; i < mUnlockedUserIds.size(); i++) {
                unlockedUserIds[i] = mUnlockedUserIds.valueAt(i);
            }
        }
        if (DEBUG) {
            Slog.i(TAG, "Delayed initialization triggered; initializing unlocked users: "
                    + Arrays.toString(unlockedUserIds));
        }
        if (mRoleManager == null) {
            mRoleManager = mContext.getSystemService(RoleManager.class);
            if (DEBUG) Slog.i(TAG, "RoleManager initialized: " + (mRoleManager != null));
        }

        // 1. Add our listener first to receive onInitialQueryComplete callback.
        if (mListener == null) {
            mListener = createListener();
            mAllowlistConnector.addListener(mListener, mHandler::post);
        }

        // 2. Initialize the connector to trigger the initial allowlist query.
        for (int i = 0; i < unlockedUserIds.length; i++) {
            initializeUser(unlockedUserIds[i]);
        }
    }

    /**
     * Notifies the controller that a user profile has been unlocked.
     */
    public void onUserUnlocked(int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        if (DEBUG) Slog.i(TAG, "onUserUnlocked: userId=" + userId);
        boolean delayInitializeCompleted;
        synchronized (mLock) {
            mUnlockedUserIds.add(userId);
            delayInitializeCompleted = mDelayInitializeCompleted;
        }
        // If the initial delay duration has elapsed, initialize the user immediately.
        // Otherwise, initialization will be triggered when the delay duration expires in
        // onDelayedInitialize().
        if (delayInitializeCompleted) {
            initializeUser(userId);
        }
    }

    private void initializeUser(int userId) {
        synchronized (mLock) {
            if (!mUnlockedUserIds.contains(userId)) {
                return;
            }
            if (mInitializedUserIds.contains(userId)) {
                return;
            }
            mInitializedUserIds.add(userId);
        }
        if (DEBUG) Slog.i(TAG, "Initializing RegisteredAppStore user state for user " + userId);
        mAllowlistConnector.onUserUnlocked(userId);
    }

    /**
     * Notifies the controller that a user has been removed.
     */
    public void onUserRemoved(int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        if (DEBUG) Slog.i(TAG, "onUserRemoved: userId=" + userId);
        boolean delayInitializeCompleted;
        synchronized (mLock) {
            mUnlockedUserIds.remove(userId);
            mInitializedUserIds.remove(userId);
            delayInitializeCompleted = mDelayInitializeCompleted;
        }
        if (delayInitializeCompleted) {
            mAllowlistConnector.onUserRemoved(userId);
            notifyPendingCallbacks(userId, false);
        }
    }

    private RegisteredAppStoreAllowlistConnector.Listener createListener() {
        return new RegisteredAppStoreAllowlistConnector.Listener() {
            @Override
            public void onAllowlistStatusChanged(@NonNull SignedPackage signedPackage,
                    int userId, boolean allowlisted) {
                Slog.i(TAG, "onAllowlistStatusChanged: package="
                        + signedPackage.getPackageName() + ", userId=" + userId
                        + ", allowlisted=" + allowlisted);
                if (allowlisted) {
                    mHandler.post(() -> handlePackageAllowlisted(signedPackage, userId));
                } else {
                    // If a package is disallowlisted dynamically, revoke its role.
                    mHandler.post(() -> handlePackageDisallowlisted(signedPackage, userId));
                }
            }

            @Override
            public void onInitialQueryComplete(int userId) {
                if (DEBUG) {
                    Slog.i(TAG, "onInitialQueryComplete: userId=" + userId
                            + ", triggering syncAllowlistWithRolesForUser");
                }
                mHandler.post(() -> syncAllowlistWithRolesForUser(userId));
            }

            @Override
            public void onQueryComplete(int userId, boolean success) {
                if (DEBUG) {
                    Slog.i(TAG, "onQueryComplete: userId=" + userId + ", success=" + success);
                }
                mHandler.post(() -> notifyPendingCallbacks(userId, success));
            }
        };
    }

    private void syncAllowlistWithRolesForUser(int userId) {
        if (mRoleManager == null) {
            Slog.w(TAG, "RoleManager is not available; skipping sync for user " + userId);
            return;
        }

        final Computer snapshot = mSnapshotSupplier.get();
        syncAllowlistWithRolesForUser(snapshot, UserHandle.of(userId));
    }

    private void syncAllowlistWithRolesForUser(Computer snapshot, UserHandle user) {
        List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, user);
        if (DEBUG) {
            Slog.i(TAG, "syncAllowlistWithRolesForUser: user=" + user
                    + ", current roleHolders=" + roleHolders);
        }

        final int userId = user.getIdentifier();

        // 1. Revoke role for any current role holder that is NO LONGER qualified.
        if (roleHolders != null && !roleHolders.isEmpty()) {
            final int size = roleHolders.size();
            for (int i = 0; i < size; i++) {
                final String packageName = roleHolders.get(i);
                boolean qualified = checkPackageQualified(snapshot, packageName, userId);
                if (!qualified) {
                    Slog.i(TAG, "Package " + packageName
                            + " holds ROLE_REGISTERED_APP_STORE but is not qualified for "
                            + user + "; revoking role");
                    revokeRole(packageName, user, mHandler::post, /* onComplete= */ null,
                            /* updateTransitionStatus= */ true, REASON_ALLOWLIST_CHANGED);
                } else {
                    if (DEBUG) {
                        Slog.i(TAG, "Package " + packageName
                                + " holds ROLE_REGISTERED_APP_STORE and is valid for "
                                + user);
                    }
                }
            }
        }

        // 2. Grant role to any allowlisted store that does not currently hold the role.
        List<RegisteredAppStoreRecord> allowlistedStores =
                mAllowlistConnector.getRegisteredAppStores(userId);
        for (int i = 0; i < allowlistedStores.size(); i++) {
            RegisteredAppStoreRecord record = allowlistedStores.get(i);
            String packageName = record.getSignedPackage().getPackageName();
            if (roleHolders == null || !roleHolders.contains(packageName)) {
                handlePackageAllowlisted(record.getSignedPackage(), userId);
            }
        }
    }

    private boolean checkPackageQualified(Computer snapshot, String packageName, int userId) {
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null || ps.getPkg() == null) {
            Slog.w(TAG, "checkPackageQualified: packageState or pkg is null for " + packageName
                    + " for user " + userId);
            return false;
        }
        if (!ps.getPkg().isRegisteredAppStoreCandidate()) {
            if (DEBUG) {
                Slog.i(TAG, "checkPackageQualified: package " + packageName
                        + " is not candidate for user " + userId);
            }
            return false;
        }
        final CachedDigests cached = getCachedDigests(ps);
        Boolean isAllowlisted = mAllowlistConnector.isAllowlisted(packageName,
                ps.getSigningDetails(), cached.mDigests, cached.mPastDigests, userId);
        if (DEBUG) {
            Slog.i(TAG, "checkPackageQualified: packageName=" + packageName + ", userId=" + userId
                    + ", isAllowlisted=" + isAllowlisted);
        }
        return Boolean.TRUE.equals(isAllowlisted);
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
            if (DEBUG) {
                Slog.i(TAG, "handlePackageAllowlisted: package " + packageName
                        + " is not installed for user " + userId + " (ps=" + ps + ")");
            }
            return;
        }

        final CachedDigests cached = getCachedDigests(ps);
        boolean isCandidate = ps.getPkg().isRegisteredAppStoreCandidate();
        Boolean allowlisted = isPackageAllowlisted(packageName, ps.getSigningDetails(),
                cached.mDigests, cached.mPastDigests, userId);
        if (DEBUG) {
            Slog.i(TAG, "handlePackageAllowlisted: packageName=" + packageName
                    + ", userId=" + userId + ", isCandidate=" + isCandidate
                    + ", isAllowlisted=" + allowlisted);
        }
        // Make sure the installed package matches the registered app store criteria and cert
        if (!isCandidate || !Boolean.TRUE.equals(allowlisted)) {
            Slog.w(TAG, "handlePackageAllowlisted: Skipping grant for " + packageName
                    + " (isCandidate=" + isCandidate + ", isAllowlisted=" + allowlisted + ")");
            return;
        }
        UserHandle user = UserHandle.of(userId);
        if (ps.getUserStateOrDefault(userId).isInstalled()) {
            grantRole(packageName, user, mHandler::post, /* onComplete= */ null,
                    /* updateTransitionStatus= */ true, REASON_ALLOWLIST_CHANGED);
        } else {
            if (DEBUG) {
                Slog.i(TAG, "handlePackageAllowlisted: package " + packageName
                        + " is not installed for user " + userId);
            }
        }
    }

    private void handlePackageDisallowlisted(SignedPackage signedPackage, int userId) {
        if (mRoleManager == null) {
            // RoleManager should always be non-null if the controller is initialized.
            Slog.e(TAG, "RoleManager is null in handlePackageDisallowlisted");
            return;
        }
        final String packageName = signedPackage.getPackageName();
        if (DEBUG) {
            Slog.i(TAG, "handlePackageDisallowlisted: package=" + packageName
                    + ", userId=" + userId);
        }
        final Computer snapshot = mSnapshotSupplier.get();
        PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps != null) {
            final CachedDigests cached = getCachedDigests(ps);
            boolean matchesSig = RegisteredAppStoreAllowlistConnector.matchesSignature(
                    signedPackage, ps.getSigningDetails(), cached.mDigests, cached.mPastDigests);
            if (!matchesSig) {
                Slog.w(TAG, "handlePackageDisallowlisted: Signature mismatch for " + packageName
                        + "; ignoring disallowlist event");
                return;
            }
        }
        UserHandle user = UserHandle.of(userId);
        List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                RoleManager.ROLE_REGISTERED_APP_STORE, user);
        if (roleHolders != null && roleHolders.contains(packageName)) {
            if (DEBUG) {
                Slog.i(TAG, "handlePackageDisallowlisted: Revoking role for " + packageName
                        + " for user " + user);
            }
            revokeRole(packageName, user, mHandler::post, /* onComplete= */ null,
                    /* updateTransitionStatus= */ true, REASON_ALLOWLIST_CHANGED);
        } else {
            if (DEBUG) {
                Slog.i(TAG, "handlePackageDisallowlisted: Package " + packageName
                        + " does not hold role for user " + user);
            }
        }
    }

    private void revokeRole(String packageName, UserHandle user,
            Executor executor, @Nullable Runnable onComplete, boolean updateTransitionStatus,
            @TransitionReason int reason) {
        try {
            if (DEBUG) {
                Slog.i(TAG, "Attempting to revoke ROLE_REGISTERED_APP_STORE from "
                        + packageName + " for user " + user);
            }
            mRoleManager.removeRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, packageName,
                    /* flags= */ 0, user, executor, result -> {
                        if (result) {
                            Slog.i(TAG, "Successfully revoked ROLE_REGISTERED_APP_STORE from "
                                    + packageName + " for user " + user);
                            if (updateTransitionStatus) {
                                final int userId = user.getIdentifier();
                                if (android.permission.flags.Flags.registeredAppStore()) {
                                    maybeGrantInstallPackagesAppOpOnStatusLoss(packageName, userId);
                                }
                                updateRegisteredAppStoreTransitionState(
                                        packageName, userId, /* isGain= */ false, reason);
                            }
                        } else {
                            Slog.w(TAG, "Failed to revoke ROLE_REGISTERED_APP_STORE from "
                                    + packageName + " for user " + user);
                        }
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    });
        } catch (Exception e) {
            Slog.w(TAG, "Error revoking ROLE_REGISTERED_APP_STORE from " + packageName
                    + " for user " + user, e);
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    /**
     * Checks if the given package currently has any active installs on the device for the
     * specified user where this package is the installer of record.
     */
    private boolean hasActiveInstalls(@NonNull String packageName, int userId) {
        final Computer snapshot = mSnapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        final ArrayMap<String, ? extends PackageStateInternal> packageStates =
                snapshot.getPackageStates();
        if (packageStates == null) {
            return false;
        }
        for (int i = 0; i < packageStates.size(); i++) {
            final PackageStateInternal ps = packageStates.valueAt(i);
            if (ps == null || packageName.equals(ps.getPackageName())) {
                continue;
            }
            if (ps.getUserStateOrDefault(userId).isInstalled()
                    && ps.getInstallSource() != null
                    && packageName.equals(ps.getInstallSource().mInstallerPackageName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * If the store currently has active installs for the given user, grant
     * {@link AppOpsManager#OP_REQUEST_INSTALL_PACKAGES} so that the store can continue
     * updating the applications it previously installed.
     */
    private void maybeGrantInstallPackagesAppOpOnStatusLoss(
            @NonNull String packageName, int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        final Computer snapshot = mSnapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        final PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null || ps.getPkg() == null) {
            return;
        }
        // Only grant the app op if the store actually declared REQUEST_INSTALL_PACKAGES in its
        // manifest.
        final Set<String> requestedPermissions = ps.getPkg().getRequestedPermissions();
        if (requestedPermissions == null
                || !requestedPermissions.contains(
                        android.Manifest.permission.REQUEST_INSTALL_PACKAGES)) {
            return;
        }
        final int uid = snapshot.getPackageUid(packageName, 0, userId);
        if (uid < 0) {
            return;
        }
        final AppOpsManager appOpsManager = mContext.getSystemService(AppOpsManager.class);
        if (appOpsManager == null) {
            Slog.w(TAG, "AppOpsManager is null, cannot grant OP_REQUEST_INSTALL_PACKAGES for "
                    + packageName);
            return;
        }
        // Fast path: if the app already has the install packages app op allowed, no need to
        // check active installs.
        if (appOpsManager.unsafeCheckOpRawNoThrow(
                AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES, uid, packageName)
                == AppOpsManager.MODE_ALLOWED) {
            return;
        }
        // Only grant the app op if there is at least one active installation installed by this
        // store on the target user.
        if (!hasActiveInstalls(packageName, userId)) {
            return;
        }
        try {
            Slog.i(TAG, "Granting OP_REQUEST_INSTALL_PACKAGES to " + packageName
                    + " for user " + userId + " (uid " + uid + ") due to active installs");
            appOpsManager.setMode(AppOpsManager.OP_REQUEST_INSTALL_PACKAGES, uid, packageName,
                    AppOpsManager.MODE_ALLOWED);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to grant OP_REQUEST_INSTALL_PACKAGES to " + packageName, e);
        }
    }

    private void grantRole(String packageName, UserHandle user,
            Executor executor, @Nullable Runnable onComplete, boolean updateTransitionStatus,
            @TransitionReason int reason) {
        try {
            if (DEBUG) {
                Slog.i(TAG, "Attempting to grant ROLE_REGISTERED_APP_STORE to "
                        + packageName + " for user " + user);
            }
            mRoleManager.addRoleHolderAsUser(RoleManager.ROLE_REGISTERED_APP_STORE, packageName,
                    /* flags= */ 0, user, executor, result -> {
                        if (result) {
                            Slog.i(TAG, "Successfully granted ROLE_REGISTERED_APP_STORE to "
                                    + packageName + " for user " + user);
                            if (updateTransitionStatus) {
                                final int userId = user.getIdentifier();
                                updateRegisteredAppStoreTransitionState(
                                        packageName, userId, /* isGain= */ true, reason);
                            }
                        } else {
                            Slog.w(TAG, "Failed to grant ROLE_REGISTERED_APP_STORE to "
                                    + packageName + " for user " + user);
                        }
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    });
        } catch (Exception e) {
            Slog.w(TAG, "Error granting ROLE_REGISTERED_APP_STORE to " + packageName
                    + " for user " + user, e);
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    private boolean hasRequestInstallPackagesOp(
            @NonNull Computer snapshot, @NonNull String packageName, int userId) {
        final int uid = snapshot.getPackageUid(packageName, 0, userId);
        if (uid < 0) {
            return false;
        }
        return !snapshot.isInstallDisabledByExternalSourcesPolicy(packageName, uid);
    }

    /**
     * Checks the transition status of a Registered App Store package for a user.
     */
    public @RegisteredAppStoreTransitionStatus int getRegisteredAppStoreTransitionState(
            @NonNull String packageName, int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
        // Suppress transition warning dialogs if the user is currently outside a supported
        // region. Any pending transition state is preserved in PackageUserState and will be
        // presented when returning to a supported region (unless cancelled out).
        if (!mAllowlistConnector.isRegionSupported(userId)) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
        final Computer snapshot = mSnapshotSupplier.get();
        if (snapshot == null) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
        final PackageStateInternal pkgState = snapshot.getPackageStateInternal(packageName);
        if (pkgState == null) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
        }
        final int transitionState = pkgState.getUserStateOrDefault(userId)
                .getRegisteredAppStoreTransitionState();
        if (transitionState == PackageManager.REGISTERED_APP_STORE_STATUS_GAIN) {
            return PackageManager.REGISTERED_APP_STORE_STATUS_GAIN;
        }
        if (transitionState == PackageManager.REGISTERED_APP_STORE_STATUS_LOSS) {
            return hasRequestInstallPackagesOp(snapshot, packageName, userId)
                    ? PackageManager.REGISTERED_APP_STORE_STATUS_LOSS
                    : PackageManager.REGISTERED_APP_STORE_STATUS_LOSS_NO_PERMISSION;
        }
        return PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE;
    }

    /**
     * Checks if the package (represented by its package name and its {@link SigningDetails})
     * is allowlisted in the allowlist for the given user.
     *
     * @return {@code Boolean.TRUE} if allowlisted and signature matches,
     *         {@code Boolean.FALSE} if not allowlisted or signature mismatch,
     *         or {@code null} if the user state is not yet initialized or the initial query
     *         is pending.
     */
    @Nullable
    public Boolean isPackageAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, int userId) {
        return isPackageAllowlisted(packageName, signingDetails,
                /* cachedDigests= */ null, /* cachedPastDigests= */ null, userId);
    }

    /**
     * Checks if the package (represented by its package name and its {@link SigningDetails})
     * is allowlisted in the allowlist for the given user, using cached digests if available.
     *
     * @return {@code Boolean.TRUE} if allowlisted and signature matches,
     *         {@code Boolean.FALSE} if not allowlisted or signature mismatch,
     *         or {@code null} if the user state is not yet initialized or the initial query
     *         is pending.
     */
    @Nullable
    public Boolean isPackageAllowlisted(@NonNull String packageName,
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
     * Checks if the allowlisted registered app store is restricted for the given user.
     */
    public boolean isRestricted(@NonNull String packageName, int userId) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return false;
        }
        return mAllowlistConnector.isRestricted(packageName, userId);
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

    @VisibleForTesting
    static final String EXTRA_INITIALIZATION_PENDING = "initialization_pending";

    private static void sendResultToCallback(@Nullable RemoteCallback callback, boolean success) {
        sendResultToCallback(callback, success, /* initPending= */ false);
    }

    private static void sendResultToCallback(@Nullable RemoteCallback callback, boolean success,
            boolean initPending) {
        if (callback != null) {
            Bundle b = new Bundle();
            b.putBoolean(Intent.EXTRA_RETURN_RESULT, success);
            if (initPending) {
                b.putBoolean(EXTRA_INITIALIZATION_PENDING, true);
            }
            callback.sendResult(b);
        }
    }

    /**
     * Retries querying the allowlist for the given user (or all users if UserHandle.USER_ALL).
     */
    public void retryQueryAllowlist(int userId, @Nullable RemoteCallback callback) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            sendResultToCallback(callback, false);
            return;
        }
        int[] targetUserIds;
        synchronized (mLock) {
            if (!mDelayInitializeCompleted) {
                Slog.w(TAG, "Ignoring retryQueryAllowlist as controller is not initialized yet");
                sendResultToCallback(callback, /* success= */ false, /* initPending= */ true);
                return;
            }
            if (userId == UserHandle.USER_ALL) {
                final int count = mUnlockedUserIds.size();
                if (count == 0) {
                    sendResultToCallback(callback, true);
                    return;
                }
                targetUserIds = new int[count];
                for (int i = 0; i < count; i++) {
                    targetUserIds[i] = mUnlockedUserIds.valueAt(i);
                }
                if (callback != null) {
                    AggregatingCallback aggregator =
                            new AggregatingCallback(count, callback);
                    for (int i = 0; i < count; i++) {
                        int uId = targetUserIds[i];
                        List<RemoteCallback> list = mPendingCallbacks.get(uId);
                        if (list == null) {
                            list = new ArrayList<>();
                            mPendingCallbacks.put(uId, list);
                        }
                        RemoteCallback userCb = new RemoteCallback(res -> {
                            boolean succ = res != null
                                    && res.getBoolean(Intent.EXTRA_RETURN_RESULT, false);
                            aggregator.onUserComplete(succ);
                        });
                        list.add(userCb);
                    }
                }
            } else {
                targetUserIds = new int[]{userId};
                if (callback != null) {
                    List<RemoteCallback> list = mPendingCallbacks.get(userId);
                    if (list == null) {
                        list = new ArrayList<>();
                        mPendingCallbacks.put(userId, list);
                    }
                    list.add(callback);
                }
            }
        }
        for (int i = 0; i < targetUserIds.length; i++) {
            mAllowlistConnector.retryQueryAllowlist(targetUserIds[i]);
        }
    }

    private static class AggregatingCallback {
        private int mRemaining;
        private boolean mSuccess = true;
        private final RemoteCallback mClientCallback;

        AggregatingCallback(int total, RemoteCallback clientCallback) {
            mRemaining = total;
            mClientCallback = clientCallback;
        }

        synchronized void onUserComplete(boolean success) {
            if (!success) {
                mSuccess = false;
            }
            mRemaining--;
            if (mRemaining == 0) {
                sendResultToCallback(mClientCallback, mSuccess);
            }
        }
    }

    private void notifyPendingCallbacks(int userId, boolean success) {
        List<RemoteCallback> callbacks;
        synchronized (mLock) {
            callbacks = mPendingCallbacks.get(userId);
            if (callbacks != null) {
                mPendingCallbacks.remove(userId);
            }
        }
        if (callbacks != null) {
            for (int i = 0; i < callbacks.size(); i++) {
                try {
                    sendResultToCallback(callbacks.get(i), success);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to send result to callback for user " + userId, e);
                }
            }
        }
    }

    /**
     * Checks if the package being installed is a registered app store candidate and allowlisted,
     * and updates the REGISTERED_APP_STORE role and transition state accordingly for all newly
     * installed users.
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
        if (pkg == null) {
            executor.execute(callback);
            return;
        }

        final String packageName = pkg.getPackageName();
        final boolean isFreshInstall = !installRequest.isInstallReplace();
        final boolean isCandidate = pkg.isRegisteredAppStoreCandidate();

        if (DEBUG) {
            Slog.i(TAG, "maybeUpdateRegisteredAppStoreRole: package=" + packageName
                    + ", isFreshInstall=" + isFreshInstall + ", isCandidate=" + isCandidate
                    + ", users=" + Arrays.toString(userIds));
        }

        // Fast path for fresh installs:
        // A brand new install cannot already hold the role.
        if (isFreshInstall && !isCandidate) {
            executor.execute(callback);
            return;
        }

        final PackageStateInternal ps;
        if (installRequest.isInstallExistingForUser() || installRequest.isInstallForUsers()) {
            final Computer snapshot = mSnapshotSupplier.get();
            ps = snapshot != null ? snapshot.getPackageStateInternal(packageName) : null;
        } else {
            ps = installRequest.getScannedPackageSetting();
        }
        final CachedDigests cached = getCachedDigests(ps);
        final List<Consumer<Runnable>> actions = new ArrayList<>();

        for (int i = 0; i < userIds.length; i++) {
            final int userId = userIds[i];
            final UserHandle user = UserHandle.of(userId);

            if (isFreshInstall) {
                // Fresh install: only grant role if qualified; do not query existing holders
                Boolean isAllowlisted = isPackageAllowlisted(packageName,
                        pkg.getSigningDetails(), cached.mDigests, cached.mPastDigests, userId);
                boolean isQualified = Boolean.TRUE.equals(isAllowlisted);
                if (isQualified) {
                    actions.add((onComplete) -> grantRole(packageName, user, executor,
                            onComplete, /* updateTransitionStatus= */ false,
                            REASON_UNKNOWN));
                }
            } else {
                // Update of existing package:
                List<String> roleHolders = mRoleManager.getRoleHoldersAsUser(
                        RoleManager.ROLE_REGISTERED_APP_STORE, user);
                boolean currentlyHoldsRole = roleHolders != null
                        && roleHolders.contains(packageName);
                Boolean isAllowlisted = isPackageAllowlisted(packageName,
                        pkg.getSigningDetails(), cached.mDigests, cached.mPastDigests, userId);

                // Only accept an uninitialized (null) allowlist state if the existing package
                // already holds the role, to avoid prematurely revoking on update while the
                // initial query is pending. If it does not hold the role, null is not accepted.
                boolean allowlisted = isAllowlisted != null ? isAllowlisted : currentlyHoldsRole;
                boolean isQualified = isCandidate && allowlisted;

                if (!currentlyHoldsRole && isQualified) {
                    // Update gained status
                    actions.add((onComplete) -> grantRole(packageName, user, executor,
                            onComplete, /* updateTransitionStatus= */ true,
                            REASON_CAPABILITY_CHANGED));
                } else if (currentlyHoldsRole && !isQualified) {
                    // Update lost status
                    actions.add((onComplete) -> revokeRole(packageName, user, executor,
                            onComplete, /* updateTransitionStatus= */ true,
                            REASON_CAPABILITY_CHANGED));
                }
            }
        }

        if (actions.isEmpty()) {
            executor.execute(callback);
            return;
        }

        final AtomicInteger remaining = new AtomicInteger(actions.size());
        final Runnable onActionComplete = () -> {
            if (remaining.decrementAndGet() == 0) {
                executor.execute(callback);
            }
        };

        for (int i = 0; i < actions.size(); i++) {
            actions.get(i).accept(onActionComplete);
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
    public void clearRegisteredAppStoreTransitionState(
            @NonNull String packageName, int[] userIds) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return;
        }
        setRegisteredAppStoreTransitionState(packageName, userIds,
                PackageManager.REGISTERED_APP_STORE_STATUS_NO_CHANGE);
    }

    /**
     * Verifies whether the current installer requesting the update (identified by
     * {@code installerPackageName} and {@code installerPackageUid}) matches the existing
     * {@code registeredAppStore} that originally installed the app.
     *
     * @param registeredAppStore The {@link SignedPackage} of the registered app store that
     *                           originally installed the package, containing its recorded package
     *                           name and signing certificate lineage.
     * @param installerPackageName The package name of the current installer performing the update.
     * @param installerPackageUid The UID of the current installer performing the update.
     * @return {@code true} if the current installer is the same registered app store with valid
     *         permissions and matching signing certificates.
     */
    public boolean isSameRegisteredAppStore(@NonNull SignedPackage registeredAppStore,
            @Nullable String installerPackageName, int installerPackageUid) {
        if (!android.permission.flags.Flags.registeredAppStore()) {
            return false;
        }
        if (installerPackageName == null
                || !registeredAppStore.getPackageName().equals(installerPackageName)) {
            return false;
        }
        final Computer snapshot = mSnapshotSupplier.get();
        final PackageStateInternal installerPackageState =
                snapshot.getPackageStateInternal(installerPackageName);
        if (installerPackageState == null) {
            return false;
        }
        if (UserHandle.getAppId(installerPackageUid) != installerPackageState.getAppId()) {
            return false;
        }
        // 1. Verify that the current installer holds the registered app store permission.
        final boolean isInstalledByRegisteredAppStore =
                snapshot.checkUidPermission(
                        android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE,
                        installerPackageUid) == PackageManager.PERMISSION_GRANTED;
        // 2. Verify that its current signing certificates match the original registered app
        // store's signing certificate lineage.
        return isInstalledByRegisteredAppStore
                && RegisteredAppStoreAllowlistConnector.matchesSignature(
                        registeredAppStore, installerPackageState.getSigningDetails());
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
