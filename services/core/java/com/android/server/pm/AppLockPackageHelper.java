/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED;
import static com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_DEVICE_UPDATES;
import static com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_LOCKED_APP_REINSTALLED;
import static com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_UNKNOWN;
import static com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_USER_SETTINGS;

import android.Manifest;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.StatsManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.supervision.SupervisionManagerInternal;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.PackageUtils;
import android.util.Slog;
import android.util.SparseArray;
import android.util.StatsEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.AppLockActivity;
import com.android.internal.pm.pkg.component.ParsedActivity;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.SystemConfig;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.PackageStateInternal;
import com.android.server.pm.pkg.PackageUserStateInternal;
import com.android.server.pm.pkg.mutate.PackageStateMutator;
import com.android.server.pm.pkg.mutate.PackageUserStateWrite;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Helper class for PackageManager to handle logic related to App Lock */
public final class AppLockPackageHelper {

    private static final String TAG = "AppLockPackageHelper";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    private final Context mContext;
    private final PackageManagerService mPms;
    private final BroadcastHelper mBroadcastHelper;
    private final Injector mInjector;
    private final AppLockFrameworkStatsLogger mFrameworkStatsLogger;

    private static Boolean sIsSupportedDeviceForAppLock = null;
    private static ArraySet<String> sAppLockExemptPackages = null;
    // Array where indices are userId and values are (map of package name -> SHA-256 primary
    // signing certificate digest bytes)
    @GuardedBy("mUninstalledPackagesWithAppLockEnabled")
    private final SparseArray<ArrayMap<String, byte[]>> mUninstalledPackagesWithAppLockEnabled =
            new SparseArray<>();

    private static final int APP_LOCK_ENABLED_STATE_CHANGE_REASON_UNKNOWN =
            APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_UNKNOWN;
    private static final int APP_LOCK_ENABLED_STATE_CHANGE_REASON_USER_SETTINGS =
            APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_USER_SETTINGS;
    private static final int APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_UPDATES =
            APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_DEVICE_UPDATES;
    private static final int APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED =
            APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED;
    private static final int APP_LOCK_ENABLED_STATE_CHANGE_REASON_LOCKED_APP_REINSTALLED =
            APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_LOCKED_APP_REINSTALLED;

    @IntDef(prefix = {"APP_LOCK_ENABLED_STATE_CHANGE_REASON_"}, value = {
            APP_LOCK_ENABLED_STATE_CHANGE_REASON_UNKNOWN,
            APP_LOCK_ENABLED_STATE_CHANGE_REASON_USER_SETTINGS,
            APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_UPDATES,
            APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED,
            APP_LOCK_ENABLED_STATE_CHANGE_REASON_LOCKED_APP_REINSTALLED,
    })
    @Retention(RetentionPolicy.SOURCE)
    private @interface AppLockEnabledStateChangeReason {}

    @VisibleForTesting
    @SuppressWarnings("StaticAssignmentInConstructor") // Test constructor only
    AppLockPackageHelper(Context context, PackageManagerService packageManagerService,
            BroadcastHelper broadcastHelper, Injector injector) {
        mContext = context;
        mPms = packageManagerService;
        mBroadcastHelper = broadcastHelper;
        mInjector = injector;
        mFrameworkStatsLogger = injector.getAppLockFrameworkStatsLogger();
        // Reset the static cached value to ensure that each test starts with a clean slate.
        sIsSupportedDeviceForAppLock = null;
    }

    /**
     * Initializes the device-level support state for App Lock. This must be called early during
     * PackageManagerService construction to ensure the state is available for static package
     * parsing.
     */
    @VisibleForTesting
    static void initializeAppLockSupportedState(
            @NonNull Context context, @NonNull PackageManagerService pms) {
        if (sIsSupportedDeviceForAppLock != null) {
            return;
        }
        boolean isAppLockEnabledByConfig = false;
        try {
            isAppLockEnabledByConfig =
                    context.getResources()
                            .getBoolean(com.android.internal.R.bool.config_enableAppLock);
        } catch (Resources.NotFoundException e) {
            // Fallback to false if the resource is missing
        }

        sIsSupportedDeviceForAppLock =
                isAppLockEnabledByConfig
                        && !pms.hasSystemFeature(PackageManager.FEATURE_WATCH, 0)
                        && !pms.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE, 0)
                        && !pms.hasSystemFeature(PackageManager.FEATURE_LEANBACK, 0);
    }

    public AppLockPackageHelper(Context context, PackageManagerService packageManagerService,
            BroadcastHelper broadcastHelper) {
        this(context, packageManagerService, broadcastHelper, new InjectorImpl());
    }

    /**
     * Called when the system is ready to perform late initialization.
     */
    public void systemReady() {
        registerStatsCallback();
    }

    // Use the static version to set the ApplicationInfo field
    private boolean isAppLockSupported(String packageName, int userId, Computer snapshot) {
        final PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
        if (ps == null) {
            return false;
        }
        final AndroidPackage pkg = ps.getPkg();
        if (pkg == null) {
            return false;
        }

        return isAppLockSupported(packageName, userId, pkg.getActivities());
    }

    /**
     * Checks if a package has been explicitly prohibited by the system from enabling App Lock.
     *
     * @param pkgName    Name of the package to check the App Lock supported state
     * @param userId     User Id to check for the package's App Lock supported state
     * @param activities A list of activities associated with the package
     * @return {@code true} if App Lock is supported for this package, {@code false} otherwise
     */
    public static boolean isAppLockSupported(String pkgName, int userId,
            List<ParsedActivity> activities) {
        // App Lock is not supported on certain form factors (e.g. watches, cars, TVs).
        if (!isSupportedDeviceForAppLock()) {
            return false;
        }

        // App Lock is not supported for packages explicitly exempted in the system configuration.
        if (isPackageExemptInSystemConfig(pkgName)) {
            return false;
        }

        // App Lock is not supported for profile users.
        if (!isFullUser(userId)) {
            return false;
        }

        // App Lock is not supported on enterprise devices
        if (isEnterpriseDevice(userId)) {
            return false;
        }

        // App Lock is not supported for supervised users.
        if (isSupervisedUser(userId)) {
            return false;
        }

        // App Lock is not supported for headless apps.
        return InstallPackageHelper.hasLauncherEntry(activities);
    }

    private static boolean isSupportedDeviceForAppLock() {
        if (sIsSupportedDeviceForAppLock == null) {
            Slog.w(TAG, "isSupportedDeviceForAppLock accessed before initialization, defaulting to "
                        + "false.");
            return false;
        }
        return sIsSupportedDeviceForAppLock;
    }

    private static boolean isPackageExemptInSystemConfig(String packageName) {
        if (sAppLockExemptPackages == null) {
            sAppLockExemptPackages = SystemConfig.getInstance().getAppLockExemptPackages();
        }
        return sAppLockExemptPackages.contains(packageName);
    }

    private static boolean isFullUser(int userId) {
        final UserManagerInternal umInternal = LocalServices.getService(UserManagerInternal.class);
        if (umInternal == null) {
            return false;
        }
        UserInfo userInfo = umInternal.getUserInfo(userId);
        return userInfo != null && userInfo.isFull();
    }

    private static boolean isEnterpriseDevice(int userId) {
        DevicePolicyManagerInternal dpmi = LocalServices.getService(
                DevicePolicyManagerInternal.class);
        return (dpmi != null && dpmi.isUserOrganizationManaged(userId));
    }

    private static boolean isSupervisedUser(int userId) {
        final SupervisionManagerInternal smInternal = LocalServices.getService(
                SupervisionManagerInternal.class);
        final long token = Binder.clearCallingIdentity();
        try {
            return smInternal != null && smInternal.isSupervisionEnabledForUser(userId);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Returns a {@link PendingIntent} to launch an activity that allows the caller to set App Lock
     * for the specified package. Returns null if the App Lock state of the package cannot be set,
     * either because App Lock is not supported for that package, or because it is already set to
     * that value.
     *
     * <p> Before calling this API to avoid getting a null PendingIntent, callers should first
     * verify that App Lock is supported for the specified package by first checking
     * {@link ApplicationInfo#isAppLockSupported}, or if it's already at the target state for that
     * package by checking {@link ApplicationInfo#isAppLockEnabled}. The PendingIntent resolves to
     * an activity, which allows the user to enroll a device credential if one isn't enrolled, and
     * then requires authentication before setting the App Lock enablement state as enabled or
     * disabled.
     *
     * @param snapshot    Computer snapshot.
     * @param packageName the package to enable or disable App Lock.
     * @param userId      the user to enable or disable App Lock for the package.
     * @param enabled     {@code true} when the user would like to enable App Lock for the given
     *                    package, {@code false} otherwise
     * @return a {@link PendingIntent} to launch an activity to set App Lock for the passed in
     *         package. If the package does not support App Lock or the package's App Lock state is
     *         already in the passed in state, return null.
     */
    @Nullable
    public PendingIntent getEnableAppLockIntentForPackage(@NonNull Computer snapshot,
            String packageName, int userId, boolean enabled) {
        // If the package doesn't support App Lock, return null.
        if (!isAppLockSupported(packageName, userId, snapshot)) {
            if (DEBUG) {
                Slog.d(TAG, "App Lock not supported for the package, no PendingIntent to return");
            }
            return null;
        }

        // If the package already has App Lock set to the desired state, we should return null
        if (isPackageAppLockEnabled(snapshot, packageName, userId) == enabled) {
            if (DEBUG) {
                Slog.d(TAG,
                        "App Lock enabled state is already set to the passed in value, no "
                                + "PendingIntent to return");
            }
            return null;
        }

        Intent intent = AppLockActivity.createAppLockActivityIntent(packageName, enabled);
        // We use {@link Intent#setIdentifier(String)} to ensure that the Intents within the created
        // {@link PendingIntent} are unique. This is needed because {@link Intent#filterEquals
        // (Intent)} doesn't compare Intent extras, so two PendingIntents that only differ in their
        // extras would be considered the same, leading to unexpected overwrites.
        intent.setIdentifier("unique:" + System.currentTimeMillis());

        final long token = Binder.clearCallingIdentity();
        try {
            // The following activity options prevent the sender of the PendingIntent from using
            // Background Activity Launch (BAL) privileges of the creator, in this case the system.
            ActivityOptions options =
                    ActivityOptions.makeBasic().setPendingIntentCreatorBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED);
            // request code is 0 because we don't call setResult in AppLockActivity     .
            return PendingIntent.getActivityAsUser(mContext, /*requestCode=*/ 0, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT, options.toBundle(),
                    UserHandle.of(userId));
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Returns whether the given UID is signed with the platform certificate.
     *
     * @param snapshot The package manager snapshot
     * @param uid      The UID to check
     * @return {@code true} if the UID is platform-signed, {@code false} otherwise
     */
    private boolean isPlatformSigned(@NonNull Computer snapshot, int uid) {
        return UserHandle.isSameApp(uid, Process.SYSTEM_UID)
                || snapshot.checkUidSignatures(uid, Process.SYSTEM_UID)
                == PackageManager.SIGNATURE_MATCH;
    }

    /**
     * Checks if the package has App Lock enabled.
     *
     * <p>Only called by the system or platform-signed applications.
     *
     * @param snapshot    Computer snapshot
     * @param packageName Name of the package being queried for the App Lock state
     * @param userId      User Id of the user being queried
     * @param callingUid  The UID of the caller
     * @return {@code true} if App Lock is enabled for the package and user, {@code false} otherwise
     * @throws SecurityException if the caller isn't the system or a platform-signed application.
     */
    public boolean isPackageAppLockEnabled(@NonNull Computer snapshot, String packageName,
            int userId, int callingUid) {
        if (!UserHandle.isSameApp(callingUid, Process.ROOT_UID)
                && !isPlatformSigned(snapshot, callingUid)) {
            throw new SecurityException("isPackageAppLockEnabled can only be called by the system"
                    + " or platform-signed apps");
        }
        return isPackageAppLockEnabled(snapshot, packageName, userId);
    }

    private boolean isPackageAppLockEnabled(@NonNull Computer snapshot, String packageName,
            int userId) {
        PackageStateInternal packageState = snapshot.getPackageStateInternal(packageName);
        return packageState != null && packageState.getUserStateOrDefault(
                userId).isAppLockEnabled();
    }

    /**
     * Returns a list of packages that have App Lock enabled. This includes both installed packages
     * and packages that are uninstalled but have app data kept.
     *
     * @param snapshot    Computer snapshot
     * @param userId      User Id to set the App Lock enablement state for
     * @return {@link List} of packages names that have App Lock enabled for the user
     *
     */
    public List<String> getAppLockEnabledPackages(@NonNull Computer snapshot, int userId) {
        final ArrayMap<String, ? extends PackageStateInternal> packageStates =
                snapshot.getPackageStates();
        final List<String> packages = new ArrayList<>();
        for (int i = packageStates.size() - 1; i >= 0; i--) {
            final PackageStateInternal ps = packageStates.valueAt(i);
            final PackageUserStateInternal userState = ps.getUserStateOrDefault(userId);
            final AndroidPackage pkg = ps.getPkg();
            if (userState.isAppLockEnabled() && pkg != null && pkg.getPackageName() != null) {
                packages.add(pkg.getPackageName());
            }
        }
        return packages;
    }

    // Helper to compute the SHA-256 digest of the package's primary signing certificate
    @Nullable
    private byte[] getPackageCertificateSha256(PackageStateInternal ps) {
        final SigningDetails signingDetails = ps.getSigningDetails();
        if (signingDetails == null || signingDetails.getSignatures() == null
                || signingDetails.getSignatures().length == 0) {
            return null;
        }
        final Signature[] signatures = signingDetails.getSignatures();
        return PackageUtils.computeSha256DigestBytes(signatures[0].toByteArray());
    }


    /**
     * Called when the lock credential has been changed or removed for a user. If the device is no
     * longer secure for that user, then disable App Lock for all packages that have App Lock
     * enabled for that user.
     *
     * @param snapshot Computer snapshot
     * @param userId   User Id that had the credential changed or removed.
     */
    public void reportLockCredentialChanged(@NonNull Computer snapshot, int userId) {
        if (mInjector.isDeviceSecure(mContext, userId)) {
            // If the device is secure, no need to do anything
            return;
        }
        // Otherwise, disable App Lock for all packages for the user
        final List<String> packages = getAppLockEnabledPackages(snapshot, userId);
        storeAppLockStateForMultiplePackages(snapshot, packages, userId, /* enabled= */ false,
                APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED);
        synchronized (mUninstalledPackagesWithAppLockEnabled) {
            mUninstalledPackagesWithAppLockEnabled.remove(userId);
        }
    }

    /**
     * Sets the App Lock enablement state for a given package and user.
     *
     * <p>If the caller is neither {@link Process#SYSTEM_UID} nor {@link Process#ROOT_UID}, and
     * does not have {@link Manifest.permission#TEST_LOCK_APPS} this method will throw a
     * {@link SecurityException} since only tests or the system are allowed to change the App Lock
     * enabled state.
     *
     * <p>This method will write the new state to disk if the caller has the necessary
     * permissions and the new enablement state is different from the current state.
     *
     * <p>If the caller is trying to disable App Lock for an app that currently has App Lock enabled
     * this method will disable App Lock and return {@code true}. This will happen even if App Lock
     * is not supported for an app, since unsupported apps should not have App Lock enabled.
     *
     * <p>If the caller is trying to enable App Lock, but it can't be enabled, either because
     * {@link #isAppLockSupported(String, int, Computer)} is {@code false} or because the device is
     * not currently secured with a device credential (e.g., PIN, pattern, or password), this method
     * will not set the target App Lock state and will return {@code false}.
     *
     * <p>If the App Lock state is already set to the desired value, and the caller is permitted to
     * make this change, this method will do nothing and return {@code true}.
     *
     * @param snapshotSupplier    Computer snapshot supplier
     * @param packageName Name of the package to write App Lock enablement state
     * @param userId      User Id to write App Lock enablement state
     * @param enabled     The target App Lock enablement state
     * @param callingUid  The Uid of the caller
     * @return {@code true} if the App Lock enablement state was set to the passed in value for the
     *                      package and user, {@code false} otherwise
     * @throws SecurityException if the caller is neither {@link Process#SYSTEM_UID} nor
     * {@link Process#ROOT_UID} and does not have {@link Manifest.permission#TEST_LOCK_APPS}
     */
    public boolean setPackageAppLockEnabled(@NonNull Supplier<Computer> snapshotSupplier,
            String packageName, int userId, boolean enabled, int callingUid, int callingPid) {
        if (!UserHandle.isSameApp(callingUid, Process.SYSTEM_UID)
                && !UserHandle.isSameApp(callingUid, Process.ROOT_UID)) {
            mContext.enforcePermission(Manifest.permission.TEST_LOCK_APPS, callingPid,
                    callingUid, "setPackageAppLockEnabled can only be called by the system");
        }

        final Computer snapshot = snapshotSupplier.get();
        // Enforce package visibility check. Non-system/non-root callers (such as test apps with
        // the TEST_LOCK_APPS permission) must only be allowed to modify the App Lock state of
        // packages they have visibility to.
        final PackageStateInternal packageState = snapshot.getPackageStateFiltered(
                packageName, callingUid, userId);
        if (packageState == null) {
            if (DEBUG) {
                Slog.d(TAG, "packageName=" + packageName
                        + " not found or not visible to callingUid=" + callingUid);
            }
            return false;
        }
        // Resolve package UID using appId from PackageStateInternal
        final int packageUid = UserHandle.getUid(userId, packageState.getAppId());
        final boolean currentEnabled = isPackageAppLockEnabled(snapshot, packageName, userId);
        final boolean isDeviceSecure = mInjector.isDeviceSecure(mContext, userId);
        final boolean canSetPackageAppLockEnabledState =
                isAppLockSupported(packageName, userId, snapshot) && isDeviceSecure;

        if (!canSetPackageAppLockEnabledState) {
            // Disable App Lock for the package, because the conditions to keep App Lock enabled are
            // no longer satisfied.
            if (currentEnabled) {
                final int reason = !isDeviceSecure
                        ? APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED
                        : APP_LOCK_ENABLED_STATE_CHANGE_REASON_DEVICE_UPDATES;
                storeAppLockState(packageName, packageUid, userId, /* enabled= */ false, reason);
            }
            return !enabled;
        }

        if (enabled != currentEnabled) {
            storeAppLockState(packageName, packageUid, userId, enabled,
                    APP_LOCK_ENABLED_STATE_CHANGE_REASON_USER_SETTINGS);
        }
        return true;
    }

    private void storeAppLockState(String packageName, int packageUid, int userId,
            boolean enabled, @AppLockEnabledStateChangeReason int stateChangeReason) {
        PackageStateMutator.InitialState state = mPms.recordInitialState();
        mPms.commitPackageStateMutation(state, mutator -> {
            final PackageUserStateWrite userState = mutator.forPackage(packageName).userState(
                    userId);
            userState.setAppLockEnabled(enabled);
        });
        mPms.scheduleWritePackageRestrictions(userId);
        mBroadcastHelper.sendPackageAppLockStateChangedForUser(packageName, userId, enabled);
        mFrameworkStatsLogger.logEnabledStateChanged(packageUid, enabled, stateChangeReason);
    }

    private void storeAppLockStateForMultiplePackages(@NonNull Computer snapshot,
            @NonNull List<String> packages, int userId, boolean enabled,
            @AppLockEnabledStateChangeReason int stateChangeReason) {
        if (packages.isEmpty()) {
            return;
        }
        PackageStateMutator.InitialState state = mPms.recordInitialState();
        mPms.commitPackageStateMutation(state, mutator -> {
            for (int i = packages.size() - 1; i >= 0; i--) {
                final PackageUserStateWrite userState = mutator.forPackage(
                        packages.get(i)).userState(userId);
                userState.setAppLockEnabled(enabled);
            }
        });
        mPms.scheduleWritePackageRestrictions(userId);

        for (int i = packages.size() - 1; i >= 0; i--) {
            final String packageName = packages.get(i);
            mBroadcastHelper.sendPackageAppLockStateChangedForUser(packageName, userId, enabled);
            // Resolve package UID from PackageStateInternal. This is a system-initiated cleanup
            // path (device credential removal), so package visibility filtering is not applicable.
            final PackageStateInternal packageState = snapshot.getPackageStateInternal(packageName);
            final int packageUid = packageState != null
                    ? UserHandle.getUid(userId, packageState.getAppId())
                    : Process.INVALID_UID;
            mFrameworkStatsLogger.logEnabledStateChanged(packageUid, enabled, stateChangeReason);
        }
    }

    private void updateUninstalledPackageCache(@NonNull Computer snapshot, String packageName,
            int userId) {
        synchronized (mUninstalledPackagesWithAppLockEnabled) {
            ArrayMap<String, byte[]> enabledPackages = mUninstalledPackagesWithAppLockEnabled.get(
                    userId);
            if (enabledPackages == null) {
                enabledPackages = new ArrayMap<>();
                mUninstalledPackagesWithAppLockEnabled.put(userId, enabledPackages);
            }
            PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
            final byte[] certDigest = ps != null ? getPackageCertificateSha256(ps) : null;
            if (certDigest != null) {
                enabledPackages.put(packageName, certDigest);
            }
        }
    }

    /**
     * Called when a package has been added or installed.
     *
     * <p> If a package has been added or installed that is in the local copy of App Lock
     * enabled apps, that means that package should continue to have App Lock enabled. This
     * method restores that state to enabled and sends the required updates throughout the
     * system.
     *
     * @param packageName      package to set the App Lock enablement state for
     * @param userIds          Array of User Ids to set the App Lock enablement state for
     */
    void onPackageAdded(String packageName, int[] userIds) {
        if (userIds == null) {
            return;
        }
        Computer snapshot = mPms.snapshotComputer();
        for (int i = userIds.length - 1; i >= 0; i--) {
            final int userId = userIds[i];
            final byte[] digest;
            synchronized (mUninstalledPackagesWithAppLockEnabled) {
                if (!mUninstalledPackagesWithAppLockEnabled.contains(userId)) {
                    continue;
                }

                final ArrayMap<String, byte[]> enabledPackages =
                        mUninstalledPackagesWithAppLockEnabled.get(userId);
                if (enabledPackages != null && enabledPackages.containsKey(packageName)) {
                    digest = enabledPackages.get(packageName);
                } else {
                    continue;
                }
            }

            // Already set
            PackageStateInternal ps = snapshot.getPackageStateInternal(packageName);
            if (ps == null || ps.getUserStateOrDefault(userId).isAppLockEnabled()) {
                continue;
            }

            // Verify that the reinstalled package possesses the cached primary digest.
            final boolean signaturesMatch = snapshot.hasSigningCertificate(
                    packageName, digest, PackageManager.CERT_INPUT_SHA256);

            if (signaturesMatch && mInjector.isDeviceSecure(mContext, userId)) {
                // Resolve package UID using appId from PackageStateInternal. This is a
                // system-initiated package restore path, so package visibility filtering is not
                // applicable.
                final int packageUid = UserHandle.getUid(userId, ps.getAppId());
                storeAppLockState(packageName, packageUid, userId, /* enabled= */ true,
                        APP_LOCK_ENABLED_STATE_CHANGE_REASON_LOCKED_APP_REINSTALLED);
                synchronized (mUninstalledPackagesWithAppLockEnabled) {
                    ArrayMap<String, byte[]> packages = mUninstalledPackagesWithAppLockEnabled.get(
                            userId);
                    if (packages != null) {
                        packages.remove(packageName);
                    }
                }
            } else if (!mInjector.isDeviceSecure(mContext, userId)) {
                Slog.w(TAG, "Device does not have LSKF, removing App Lock from app");
                synchronized (mUninstalledPackagesWithAppLockEnabled) {
                    ArrayMap<String, byte[]> packages = mUninstalledPackagesWithAppLockEnabled.get(
                            userId);
                    if (packages != null) {
                        packages.remove(packageName);
                    }
                }
            } else {
                Slog.w(TAG, "Not restoring App Lock enabled state for " + packageName
                        + " due to signature mismatch.");
            }
        }
    }

    void onPackageRemoved(String packageName, int[] userIds) {
        Computer snapshot = mPms.snapshotComputer();
        for (int i = 0; i < userIds.length; i++) {
            if (isPackageAppLockEnabled(snapshot, packageName, userIds[i])) {
                updateUninstalledPackageCache(snapshot, packageName, userIds[i]);
            }
        }
    }

    /**
     * Work to be done to clean up internal states when a user is removed from the device.
     *
     * @param userId        User Id to clean up internal states for
     */
    void onUserRemoved(int userId) {
        synchronized (mUninstalledPackagesWithAppLockEnabled) {
            mUninstalledPackagesWithAppLockEnabled.remove(userId);
        }
    }

    // Return a deep copy of mUninstalledPackagesWithAppLockEnabled for use in tests
    @VisibleForTesting
    SparseArray<ArrayMap<String, byte[]>> getUninstalledPackagesWithAppLockEnabled() {
        synchronized (mUninstalledPackagesWithAppLockEnabled) {
            SparseArray<ArrayMap<String, byte[]>> deepCopy = new SparseArray<>();
            for (int i = 0; i < mUninstalledPackagesWithAppLockEnabled.size(); i++) {
                ArrayMap<String, byte[]> mapCopy = new ArrayMap<>();
                ArrayMap<String, byte[]> map = mUninstalledPackagesWithAppLockEnabled.valueAt(i);
                for (int j = 0; j < map.size(); j++) {
                    mapCopy.put(map.keyAt(j), map.valueAt(j)); //String is immutable so safe to copy
                }
                deepCopy.put(mUninstalledPackagesWithAppLockEnabled.keyAt(i), mapCopy);
            }
            return deepCopy;
        }
    }

    @VisibleForTesting
    void addUninstalledPackagesWithAppLockEnabled(int userId, ArrayMap<String, byte[]> map) {
        synchronized (mUninstalledPackagesWithAppLockEnabled) {
            mUninstalledPackagesWithAppLockEnabled.put(userId, map);
        }
    }


    @VisibleForTesting
    static class AppLockFrameworkStatsLogger {
        void logEnabledStateChanged(int packageUid, boolean enabled, int changeReason) {
            FrameworkStatsLog.write(FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED,
                    packageUid, enabled, changeReason);
        }

        StatsEvent buildDailySnapshotEvent(int userId, int enabledAppCount) {
            return FrameworkStatsLog.buildStatsEvent(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT,
                    userId, enabledAppCount);
        }
    }

    @VisibleForTesting
    interface Injector {
        boolean isDeviceSecure(Context context, int userId);

        default AppLockFrameworkStatsLogger getAppLockFrameworkStatsLogger() {
            return new AppLockFrameworkStatsLogger();
        }

        default Executor getBackgroundExecutor(PackageManagerService pms) {
            return runnable -> pms.mBackgroundHandler.post(runnable);
        }
    }

    private static final class InjectorImpl implements Injector {
        @Override
        public boolean isDeviceSecure(Context context, int userId) {
            final KeyguardManager keyguardManager = context.getSystemService(KeyguardManager.class);
            return keyguardManager != null && keyguardManager.isDeviceSecure(userId);
        }
    }

    private void registerStatsCallback() {
        final StatsManager statsManager = mContext.getSystemService(StatsManager.class);
        if (statsManager != null) {
            statsManager.setPullAtomCallback(
                    FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT,
                    null, // use default PullAtomMetadata values
                    mInjector.getBackgroundExecutor(mPms),
                    this::onPullAtom
            );
        }
    }

    private int onPullAtom(int atomTag, @NonNull List<StatsEvent> data) {
        if (atomTag != FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT) {
            if (DEBUG) {
                Slog.d(TAG, "onPullAtom: Unsupported atom tag " + atomTag);
            }
            return StatsManager.PULL_SKIP;
        }
        final Computer snapshot = mPms.snapshotComputer();
        final UserManagerInternal umInternal = LocalServices.getService(UserManagerInternal.class);
        if (umInternal == null) {
            if (DEBUG) {
                Slog.d(TAG, "onPullAtom: UserManagerInternal is null");
            }
            return StatsManager.PULL_SKIP;
        }
        final int[] userIds = umInternal.getUserIds();
        for (int i = 0; i < userIds.length; i++) {
            final int userId = userIds[i];
            // App Lock is only supported for full users. Skip other user types (e.g. profiles) to
            // optimize daily telemetry logging.
            if (!isFullUser(userId)) {
                continue;
            }
            final List<String> packages = getAppLockEnabledPackages(snapshot, userId);
            final int enabledAppCount = packages.size();
            data.add(mFrameworkStatsLogger.buildDailySnapshotEvent(userId, enabledAppCount));
        }
        return StatsManager.PULL_SUCCESS;
    }
}
