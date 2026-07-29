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

package com.android.server.privatecompute;

import static android.app.ondeviceintelligence.flags.Flags.onDeviceIntelligence26q4;
import static android.app.privatecompute.flags.Flags.enablePccWearableSensingService;
import static android.app.role.RoleManager.ROLE_ASSISTANT;
import static android.app.role.RoleManager.ROLE_CONTENT_SAFETY;

import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__INTRA_SANDBOX;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__INCORRECT_PACKAGE_NAME;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__REMOTE_SERVICE_TERMINATED;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__REMOTE_SERVICE_UNREACHABLE;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__UNSAFE_PARCEL;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.SuppressLint;
import android.app.ActivityManagerInternal;
import android.app.AppGlobals;
import android.app.privatecompute.IPccService;
import android.app.privatecompute.IResultCallback;
import android.app.privatecompute.flags.Flags;
import android.app.role.OnRoleHoldersChangedListener;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.os.BadParcelableException;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.ParcelableException;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseBooleanArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService;
import com.android.server.pm.pkg.AndroidPackage;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Local interface for the PccSandboxManager that is used by other system services to interact with
 * the PCC sandbox.
 */
@Hide
public class PccSandboxManagerInternal implements OnRoleHoldersChangedListener {
    private static final String TAG = "PccSandboxManagerInternal";

    @VisibleForTesting
    static final String REASON_PCC_ROLE_REVOKED = "PCC role revoked";

    private final PackageManagerInternal mPackageManagerInternal;
    private final ExecutorService mExecutor;


    @VisibleForTesting
    @GuardedBy("mLock")
    final Set<String> mPccTrustedPackages = new ArraySet<>();

    /**
     * If true, clients that are currently being instrumented are considered trusted.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    volatile boolean mTrustInstrumentedClients = false;

    /**
     * The set of specific test packages that are considered trusted for instrumentation.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    final Set<String> mTrustedInstrumentedPackages = new ArraySet<>();

    /**
     * Sets whether instrumented clients should be considered trusted.
     */
    public void setTrustInstrumentedClients(boolean trust) {
        synchronized (mLock) {
            mTrustInstrumentedClients = trust;
        }
    }

    /**
     * Adds a package to the set of trusted instrumented packages.
     */
    public void addTrustedInstrumentedPackage(String packageName) {
        synchronized (mLock) {
            mTrustedInstrumentedPackages.add(packageName);
        }
    }

    /**
     * Removes a package from the set of trusted instrumented packages.
     * If packageName is null, clears the entire set.
     */
    public void removeTrustedInstrumentedPackage(String packageName) {
        synchronized (mLock) {
            if (packageName == null) {
                mTrustedInstrumentedPackages.clear();
            } else {
                mTrustedInstrumentedPackages.remove(packageName);
            }
        }
    }

    @VisibleForTesting
    @GuardedBy("mLock")
    final SparseArray<Set<String>> mPccAllowedPackages = new SparseArray<>();
    @VisibleForTesting
    @GuardedBy("mLock")
    final SparseArray<Set<String>> mRestrictedPccAllowedPackages = new SparseArray<>();

    @GuardedBy("mLock")
    final Set<String> mPccAllowedPackagesForTesting = new ArraySet<>();

    @GuardedBy("mLock")
    private final SparseBooleanArray mPcsUidCache = new SparseBooleanArray();

    @VisibleForTesting
    static final int[] TRUSTED_UIDS = new int[]{
            Process.BLUETOOTH_UID,
            Process.SYSTEM_UID,
            Process.PHONE_UID
    };

    // Only packages that hold one or more of these roles are allowed to have
    // PCC components.
    private static final List<String> BASE_ALLOWED_ROLES = List.of(
            "android.app.role.ASSISTANT",
            "android.app.role.SYSTEM_AMBIENT_AUDIO_INTELLIGENCE",
            "android.app.role.SYSTEM_APP_PROTECTION_SERVICE",
            "android.app.role.SYSTEM_AUDIO_INTELLIGENCE",
            "android.app.role.SYSTEM_NOTIFICATION_INTELLIGENCE",
            "android.app.role.SYSTEM_TEXT_INTELLIGENCE",
            "android.app.role.SYSTEM_VISUAL_INTELLIGENCE",
            "android.app.role.SYSTEM_VENDOR_INTELLIGENCE",
            "android.app.role.SYSTEM_UI_INTELLIGENCE"
    );

    private List<String> getAllowedRoles() {
        if (android.permission.flags.Flags.contentRestrictionRoleEnabled()) {
            List<String> roles = new ArrayList<>(BASE_ALLOWED_ROLES);
            roles.add(ROLE_CONTENT_SAFETY);
            return roles;
        }
        return BASE_ALLOWED_ROLES;
    }

    private final Context mContext;
    private final PccSandboxManagerServiceImpl mPccSandboxManagerService;
    private final Object mLock = new Object();

    @VisibleForTesting
    @GuardedBy("mLock")
    final Map<IBinder, PccServiceInfo> mPccServiceConnections = new ArrayMap<>();

    public PccSandboxManagerInternal(
            Context context, PccSandboxManagerServiceImpl pccSandboxManagerService) {
        mContext = context;
        mPccSandboxManagerService = pccSandboxManagerService;
        mPackageManagerInternal = LocalServices.getService(PackageManagerInternal.class);
        mExecutor = pccSandboxManagerService.getExecutorService();

        mPackageManagerInternal.getPackageList(new PackageReceiver());
    }

    /**
     * Waits for the list of trusted and allowed PCC packages to be populated.
     */
    void awaitPccInitialization() {
        RoleManager roleManager = mContext.getSystemService(RoleManager.class);
        if (roleManager != null) {
            roleManager.addOnRoleHoldersChangedListenerAsUser(mExecutor, this, UserHandle.ALL);
        } else {
            Slog.w(TAG, "RoleManager is null during PCC initialization");
        }
        try {
            populatePccTrustedPackages();
            populatePccAllowedPackages();
            populatePcsUids();
        } catch (Exception e) {
            Slog.e(TAG, "Error populating PCC packages", e);
        }
    }

    @VisibleForTesting
    void populatePcsUids() {
        List<PackageInfo> packages = mContext.getPackageManager().getPackagesHoldingPermissions(
                new String[]{android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES},
                PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);

        synchronized (mLock) {
            StringBuilder s = new StringBuilder();
            if (packages != null) {
                for (PackageInfo info : packages) {
                    if (info.applicationInfo != null) {
                        mPcsUidCache.put(info.applicationInfo.uid, true);
                        s.append(info.applicationInfo.uid).append(",");
                    }
                }
            }
            Slog.d(TAG, "Populated PCC gateway app UIDs cache with UIDs: " + s);
        }
    }

    @VisibleForTesting
    void populatePccTrustedPackages() {
        String settingsIntelligencePackage = mContext.getString(
                com.android.internal.R.string.config_systemSettingsIntelligence);
        String systemUiPackage = mContext.getString(
                com.android.internal.R.string.config_systemUi);
        String recentsUiComponent = mContext.getString(
                com.android.internal.R.string.config_recentsComponentName);
        String recentsUiPackage = null;
        if (recentsUiComponent != null && !recentsUiComponent.isEmpty()) {
            ComponentName cn = ComponentName.unflattenFromString(recentsUiComponent);
            if (cn != null) {
                recentsUiPackage = cn.getPackageName();
            }
        }

        String defaultOnDeviceIntelligencePackageName = null;
        if (onDeviceIntelligence26q4()) {
            String defaultOnDeviceIntelligenceServicePackage = mContext.getString(
                    com.android.internal.R.string.config_defaultOnDeviceIntelligenceService);
            if (defaultOnDeviceIntelligenceServicePackage != null
                    && !defaultOnDeviceIntelligenceServicePackage.isEmpty()) {
                ComponentName componentName = ComponentName.unflattenFromString(
                        defaultOnDeviceIntelligenceServicePackage);
                if (componentName != null) {
                    defaultOnDeviceIntelligencePackageName = componentName.getPackageName();
                }
            }
        }

        String mediaStorePackage = resolveProviderPackageName(
                android.provider.MediaStore.AUTHORITY);
        String telephonyPackage = resolveProviderPackageName("telephony");
        String contactsPackage = resolveProviderPackageName(
                android.provider.ContactsContract.AUTHORITY);
        String calendarPackage = resolveProviderPackageName(
                android.provider.CalendarContract.AUTHORITY);
        String downloadsPackage = resolveProviderPackageName(
                android.provider.Downloads.Impl.AUTHORITY);
        String externalStoragePackage = resolveProviderPackageName(
                android.provider.DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY);
        String settingsPackage = resolveProviderPackageName(
                android.provider.Settings.AUTHORITY);
        String blockedNumberPackage = resolveProviderPackageName(
                android.provider.BlockedNumberContract.AUTHORITY);

        Intent setupWizardIntent = new Intent(Intent.ACTION_MAIN);
        setupWizardIntent.addCategory(Intent.CATEGORY_SETUP_WIZARD);
        List<ResolveInfo> setupMatches = mContext.getPackageManager().queryIntentActivities(
                setupWizardIntent,
                PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DIRECT_BOOT_AWARE
                        | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);

        synchronized (mLock) {
            if (settingsIntelligencePackage != null && !settingsIntelligencePackage.isEmpty()) {
                mPccTrustedPackages.add(settingsIntelligencePackage);
            }

            if (systemUiPackage != null && !systemUiPackage.isEmpty()) {
                mPccTrustedPackages.add(systemUiPackage);
            }

            if (recentsUiPackage != null && !recentsUiPackage.isEmpty()) {
                mPccTrustedPackages.add(recentsUiPackage);
            }

            if (defaultOnDeviceIntelligencePackageName != null) {
                mPccTrustedPackages.add(defaultOnDeviceIntelligencePackageName);
            }

            if (mediaStorePackage != null) {
                mPccTrustedPackages.add(mediaStorePackage);
            }
            if (telephonyPackage != null) {
                mPccTrustedPackages.add(telephonyPackage);
            }
            if (contactsPackage != null) {
                mPccTrustedPackages.add(contactsPackage);
            }
            if (calendarPackage != null) {
                mPccTrustedPackages.add(calendarPackage);
            }
            if (downloadsPackage != null) {
                mPccTrustedPackages.add(downloadsPackage);
            }
            if (externalStoragePackage != null) {
                mPccTrustedPackages.add(externalStoragePackage);
            }
            if (settingsPackage != null) {
                mPccTrustedPackages.add(settingsPackage);
            }
            if (blockedNumberPackage != null) {
                mPccTrustedPackages.add(blockedNumberPackage);
            }
            for (ResolveInfo info : setupMatches) {
                if (info.activityInfo != null && info.activityInfo.packageName != null) {
                    mPccTrustedPackages.add(info.activityInfo.packageName);
                }
            }

            Slog.d(TAG, "Trusted PCC Packages: " + mPccTrustedPackages);
        }
    }

    @VisibleForTesting
    @SuppressLint("AndroidFrameworkRequiresPermission")
    void populatePccAllowedPackages() {
        UserManager userManager = mContext.getSystemService(UserManager.class);
        if (userManager != null) {
            List<UserHandle> users = userManager.getUserHandles(true);
            for (UserHandle user : users) {
                updateAllowedPackagesForUser(user.getIdentifier());
            }
        }
    }

    @VisibleForTesting
    void updateAllowedPackagesForUser(int userId) {
        String defaultOnDeviceIntelligencePackageName = null;
        if (!onDeviceIntelligence26q4()) {
            String defaultOnDeviceIntelligenceServicePackage = mContext.getString(
                    com.android.internal.R.string.config_defaultOnDeviceIntelligenceService);
            if (defaultOnDeviceIntelligenceServicePackage != null
                    && !defaultOnDeviceIntelligenceServicePackage.isEmpty()) {
                ComponentName componentName = ComponentName.unflattenFromString(
                        defaultOnDeviceIntelligenceServicePackage);
                if (componentName != null) {
                    defaultOnDeviceIntelligencePackageName = componentName.getPackageName();
                }
            }
        }

        String defaultWearableSensingServicePackage = null;
        String defaultWearableSensingServicePackageName = null;
        if (enablePccWearableSensingService()) {
            defaultWearableSensingServicePackage = mContext.getString(
                    com.android.internal.R.string.config_defaultWearableSensingService);

            if (defaultWearableSensingServicePackage != null
                    && !defaultWearableSensingServicePackage.isEmpty()) {
                ComponentName componentName = ComponentName.unflattenFromString(
                        defaultWearableSensingServicePackage);
                if (componentName != null) {
                    defaultWearableSensingServicePackageName = componentName.getPackageName();
                }
            }
        }

        RoleManager roleManager = mContext.getSystemService(RoleManager.class);
        Set<String> rolePackages = new ArraySet<>();
        Set<String> restrictedPackages = new ArraySet<>();
        if (roleManager != null) {
            UserHandle user = UserHandle.of(userId);
            for (String role : getAllowedRoles()) {
                try {
                    List<String> holders = roleManager.getRoleHoldersAsUser(role, user);
                    if (holders != null) {
                        if (ROLE_ASSISTANT.equals(role) && !Flags.enablePccAssistantEgress()) {
                            // Assistants must hold MANAGE_HOTWORD_DETECTION permission to be
                            // allowed to use PCC.
                            for (String holder : holders) {
                                int permissionStatus = checkPermission(
                                        android.Manifest.permission.MANAGE_HOTWORD_DETECTION,
                                        holder,
                                        userId);
                                if (permissionStatus == PackageManager.PERMISSION_GRANTED) {
                                    rolePackages.add(holder);
                                } else {
                                    Slog.d(TAG, "Package " + holder + " is not qualified for"
                                            + " hotword detection and can't start a PCC"
                                            + " Process");
                                }
                            }
                        } else {
                            rolePackages.addAll(holders);
                            if (isRestrictedRole(role)) {
                                restrictedPackages.addAll(holders);
                            }
                        }
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Error fetching role holders for role: " + role + " user: "
                            + userId, e);
                }
            }
        }

        if (defaultOnDeviceIntelligencePackageName != null) {
            rolePackages.add(defaultOnDeviceIntelligencePackageName);
        }

        if (enablePccWearableSensingService()) {
            if (defaultWearableSensingServicePackageName != null) {
                rolePackages.add(defaultWearableSensingServicePackageName);
            }
        }

        Set<String> oldPackages;
        synchronized (mLock) {
            oldPackages = mPccAllowedPackages.get(userId);
            mPccAllowedPackages.put(userId, rolePackages);
            mRestrictedPccAllowedPackages.put(userId, restrictedPackages);
            Slog.d(TAG, "Updated allowed PCC Packages for user " + userId + ": " + rolePackages);
            Slog.d(TAG, "Updated restricted PCC Packages for user " + userId + ": "
                    + restrictedPackages);
        }

        if (Flags.enablePccAssistantEgress() && oldPackages != null) {
            android.app.IActivityManager am = getActivityManager();
            for (String oldPackage : oldPackages) {
                if (!rolePackages.contains(oldPackage)) {
                    int pccUid = mPackageManagerInternal.getPccUidForPackage(
                            oldPackage, 0, userId);
                    if (pccUid != Process.INVALID_UID) {
                        try {
                            am.killUid(
                                    UserHandle.getAppId(pccUid),
                                    userId,
                                    REASON_PCC_ROLE_REVOKED);
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to kill PCC process for package: "
                                    + oldPackage, e);
                        }
                    }
                }
            }
        }
    }

    @VisibleForTesting
    protected android.app.IActivityManager getActivityManager() {
        return android.app.ActivityManager.getService();
    }

    @VisibleForTesting
    int checkPermission(String permission, String packageName, int userId) {
        try {
            return AppGlobals.getPackageManager().checkPermission(permission, packageName, userId);
        } catch (RemoteException e) {
            Slog.d(TAG, "Received RemoteException while validating permission " + permission
                        + " for package " + packageName + " and user: " + userId);
            return PackageManager.PERMISSION_DENIED;
        }
    }

    @Nullable
    private String resolveProviderPackageName(String authority) {
        final PackageManager pm = mContext.getPackageManager();
        int flags = PackageManager.MATCH_DIRECT_BOOT_AWARE
                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE
                | PackageManager.MATCH_SYSTEM_ONLY;
        ProviderInfo providerInfo = pm.resolveContentProvider(authority, flags);
        return providerInfo != null ? providerInfo.packageName : null;
    }

    /**
     * Returns true if the app is considered a "Trusted System Component" by the framework.
     * This includes:
     * <ul>
     *     <li>Trusted System UIDs (System, Bluetooth, Phone)</li>
     *     <li>Private Compute Services (PCS) packages (which extend the framework trust boundary)
     *     </li>
     *     <li>Explicitly allowlisted system packages</li>
     * </ul>
     *
     * @param appUid     The UID of the application.
     * @param appPackage The package name of the application.
     */
    public boolean isPccTrustedSystemComponent(int appUid, String appPackage) {
        if (!Flags.enablePccFrameworkSupportV2() && mTrustInstrumentedClients) {
            if (isInstrumentationTarget(appUid)) {
                return true;
            }
        }
        for (int uid : TRUSTED_UIDS) {
            if (UserHandle.isSameApp(appUid, uid)) {
                return true;
            }
        }

        if (appPackage != null) {
            // Verify that the provided package name belongs to the provided UID.
            if (!mPackageManagerInternal.isSameApp(appPackage, appUid,
                    UserHandle.getUserId(appUid))) {
                return false;
            }
        }

        // PCS applications are trusted.
        if (isPrivateComputeServicesUid(appUid)) {
            return true;
        }

        if (appPackage != null) {
            synchronized (mLock) {
                if (mPccTrustedPackages.contains(appPackage)) {
                    return true;
                }
            }
        }

        if (Flags.enablePccFrameworkSupportV2()) {
            if (appPackage != null) {
                synchronized (mLock) {
                    if (mTrustedInstrumentedPackages.contains(appPackage)) {
                        if (isInstrumentationTarget(appUid)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean isInstrumentationTarget(int uid) {
        ActivityManagerInternal ami = LocalServices.getService(
                ActivityManagerInternal.class);
        if (ami != null) {
            int sourceUid = ami.getInstrumentationSourceUid(uid);
            if (sourceUid != Process.INVALID_UID) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the given {@code uid} is a restricted Private Compute Core package.
     *
     * <p>A restricted PCC package has extra system health restrictions.
     *
     * @param uid The UID of the package to check.
     * @param packageName The name of the package, or {@code null} if it needs to be resolved.
     *        If the package name cannot be resolved, this method defaults to true for security.
     */
    public boolean isRestrictedPccUid(int uid, @Nullable String packageName) {
        if (!Flags.enablePccAssistantEgress()
                && !android.permission.flags.Flags.contentRestrictionRoleEnabled()) {
            return false;
        }
        if (!Process.isPrivateComputeCoreUid(uid)) {
            return false;
        }

        if (packageName == null) {
            packageName = mPackageManagerInternal.getNameForUid(uid);
        }

        if (packageName == null) {
            Slog.w(TAG, "isRestrictedPccUid: No package name found for uid " + uid);
            return true;
        }

        synchronized (mLock) {
            Set<String> restrictedPackages = mRestrictedPccAllowedPackages.get(
                    UserHandle.getUserId(uid));
            if (restrictedPackages != null && restrictedPackages.contains(packageName)) {
                return true;
            }
        }

        return false;
    }

    private boolean isRestrictedRole(String role) {
        if (Flags.enablePccAssistantEgress() && ROLE_ASSISTANT.equals(role)) {
            return true;
        }
        if (android.permission.flags.Flags.contentRestrictionRoleEnabled()
                && ROLE_CONTENT_SAFETY.equals(role)) {
            return true;
        }
        return false;
    }

    /**
     * Returns {@code true} if the given UID belongs to a package that provides Private Compute
     * services.
     */
    public boolean isPrivateComputeServicesUid(int uid) {
        // Do not cache the result for shell UID. In CTS tests, shell gets temporary elevated
        // privileges for setup purposes.
        if (uid == Process.SHELL_UID) {
            return mPccSandboxManagerService.isPrivateComputeServicesUid(uid);
        }
        synchronized (mLock) {
            int index = mPcsUidCache.indexOfKey(uid);
            if (index >= 0) {
                return mPcsUidCache.valueAt(index);
            }
        }
        boolean isPcs = mPccSandboxManagerService.isPrivateComputeServicesUid(uid);
        synchronized (mLock) {
            mPcsUidCache.put(uid, isPcs);
        }
        return isPcs;
    }

    /**
     * Returns {@code true} if the given package is allowed to run in a PCC process for the given
     * user.
     */
    public boolean isPccAllowedPackage(String packageName, int userId) {
        synchronized (mLock) {
            Set<String> userAllowedPackages = mPccAllowedPackages.get(userId);
            return (userAllowedPackages != null && userAllowedPackages.contains(packageName))
                    || mPccAllowedPackagesForTesting.contains(packageName);
        }
    }

    /**
     * Write to audit log on behalf of a package and user.
     * Only callable by system_server components.
     */
    public boolean writeToAuditLog(
            @NonNull PersistableBundle bundle,
            @NonNull String packageName,
            int userId) {
        return mPccSandboxManagerService.writeToAuditLogInternal(
                bundle, packageName, userId, Process.SYSTEM_UID);
    }

    @VisibleForTesting
    void addTestAllowedPackage(@NonNull String packageName) {
        synchronized (mLock) {
            mPccAllowedPackagesForTesting.add(packageName);
        }
    }

    @VisibleForTesting
    void removeTestAllowedPackage(String packageName) {
        synchronized (mLock) {
            mPccAllowedPackagesForTesting.remove(packageName);
        }
    }

    /**
     * Called when a new client binds to a PCC service.
     *
     * <p>This method tracks the new client connection. The client is untrusted and external to the
     * PCC sandbox, hence we return a wrapped {@link PccServiceProxy} binder that sanitizes the
     * input data.
     *
     * @param name      The ComponentName of the PCC service.
     * @param userId    The user ID of the client process.
     * @param intent    The Intent used to bind to the service.
     * @param binder    The raw IBinder of the PCC service.
     * @param clientUid The UID of the client process.
     * @param hasSysConfigExemption Whether there's a sys config exemption for connection from this
     *                              client
     * @return one of the following:
     * <ul>
     *     <li>The original binder if the client is trusted</li>
     *     <li>The wrapped {@link PccServiceProxy} binder if the client is untrusted and the
     *     binder extends {@link android.app.privatecompute.IPccService}</li>
     *     <li>null if the service doesn't extend {@link android.app.privatecompute.IPccService}
     *     </li>
     * </ul>
     */
    public IBinder createPccProxyIfNeeded(ComponentName name, int userId, Intent intent,
            IBinder binder, int clientUid, boolean hasSysConfigExemption) {
        if (binder == null) {
            return binder;
        }

        // TODO(b/496291774): The sysconfig exemption will be removed in future releases
        if (!isTrustedClient(clientUid) && !hasSysConfigExemption) {
            binder = validatePccServiceBinder(binder);
            if (binder == null) {
                return null;
            }
        }

        if (hasSysConfigExemption) {
            Trace.instant(Trace.TRACE_TAG_SYSTEM_SERVER,
                    "createPccProxyIfNeeded#hasSysConfigExemption");
        }

        synchronized (mLock) {
            PccServiceConnectionInfo newConnectionInfo = new PccServiceConnectionInfo(name, userId,
                    intent, clientUid);
            PccServiceInfo pccServiceInfo = mPccServiceConnections.get(binder);
            if (pccServiceInfo == null) {
                DeathRecipient deathRecipient = new DeathRecipient(binder);
                try {
                    binder.linkToDeath(deathRecipient, 0);
                    pccServiceInfo = new PccServiceInfo(this, binder, deathRecipient);
                    pccServiceInfo.mConnectionInfos.add(newConnectionInfo);
                    mPccServiceConnections.put(binder, pccServiceInfo);
                } catch (RemoteException e) {
                    Slog.w(TAG, "Failed to link to death recipient, service has died: " + binder,
                            e);
                    return null;
                }
            } else {
                pccServiceInfo.mConnectionInfos.add(newConnectionInfo);
            }

            if (isTrustedClient(clientUid) || hasSysConfigExemption) {
                return binder;
            }

            return pccServiceInfo.getWrappedBinder();
        }
    }

    /**
     * Retrieves the existing PCC proxy binder associated with the given raw service binder.
     *
     * @param binder    The raw IBinder of the PCC service.
     * @param clientUid The UID of the client process.
     * @param hasSysConfigExemption If the client has a sys config exemption to bind to service
     * @return one of the following:
     * <ul>
     *     <li>The original binder if the client is trusted</li>
     *     <li>The wrapped {@link PccServiceProxy} binder if the client is untrusted and proxy
     *     connection exists.</li>
     *     <li>null if the proxy connection doesn't exist.</li>
     * </ul>
     */
    public IBinder fetchPccProxyIfNeeded(IBinder binder, int clientUid,
            boolean hasSysConfigExemption) {
        if (isTrustedClient(clientUid) || hasSysConfigExemption) {
            return binder;
        }

        // Validate the binder. It might have been cached by an exempted
        // client that bypassed validation. If invalid, reject the peek.
        if (validatePccServiceBinder(binder) == null) {
            Slog.w(TAG, "Cannot fetch proxy: cached binder is not a valid IPccService.");
            return null;
        }

        synchronized (mLock) {
            PccServiceInfo pccServiceInfo = mPccServiceConnections.get(binder);
            if (pccServiceInfo != null) {
                return pccServiceInfo.getWrappedBinder();
            }
            return null;
        }
    }

    /**
     * Called when a client unbinds from a PCC service.
     *
     * <p>This method removes the client from the connection records. If it's the last client for a
     * given PCC service, it cleans up the associated resources, including destroying the proxy
     * binder to release binder references.
     *
     * @param name      The ComponentName of the PCC service.
     * @param userId    The user ID of the client process.
     * @param intent    The Intent used to bind to the service.
     * @param binder    The raw IBinder of the PCC service.
     * @param clientUid The UID of the client process
     */
    public void removePccProxyIfNeeded(ComponentName name, int userId, Intent intent,
            IBinder binder, int clientUid) {
        synchronized (mLock) {
            if (!mPccServiceConnections.containsKey(binder)) {
                Slog.w(TAG, "Cannot find PCC connection for the binder: " + binder);
                return;
            }

            PccServiceInfo serviceInfo = mPccServiceConnections.get(binder);
            if (serviceInfo != null) {
                PccServiceConnectionInfo connectionInfo = new PccServiceConnectionInfo(name, userId,
                        intent, clientUid);
                serviceInfo.mConnectionInfos.remove(connectionInfo);

                if (serviceInfo.mConnectionInfos.isEmpty()) {
                    mPccServiceConnections.remove(binder);
                    binder.unlinkToDeath(serviceInfo.mDeathRecipient, 0);
                    serviceInfo.destroy();
                }
            }
        }
    }

    /**
     * Validates if the provided {@code binder} is a valid {@link IPccService}.
     *
     * <p>This method only performs validation and does not modify or wrap the binder. It returns
     * the original binder instance if valid, or {@code null} otherwise.
     *
     * @param binder The {@link IBinder} to validate.
     * @return The original {@link IBinder} if it's a valid {@link IPccService}, or {@code null}.
     */
    private IBinder validatePccServiceBinder(IBinder binder) {
        try {
            if (binder == null || !IPccService.DESCRIPTOR.equals(binder.getInterfaceDescriptor())) {
                return null;
            }
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to get interface descriptor for binder: " + binder, e);
            return null;
        }
        return binder;
    }

    private boolean isTrustedClient(int clientUid) {
        if (Process.isPrivateComputeCoreUid(clientUid)) {
            return true;
        }
        AndroidPackage androidPackage = mPackageManagerInternal.getPackage(clientUid);
        if (androidPackage != null) {
            return isPccTrustedSystemComponent(clientUid, androidPackage.getPackageName());
        }
        return isPccTrustedSystemComponent(clientUid, null);
    }

    /**
     * Validates if the package {@code callerPackage} running under user
     * handle {@code callerUid} is allowed association with the package
     * {@code targetPackage} running under user handle {@code targetUid}.
     *
     * @return An encoded primitive integer containing both the boolean decision and the
     *         integer {@code ASSOCIATION_TYPE} reason for telemetry logging.
     *         The caller can decode the boolean decision and the reason using helper methods in
     *         {@link PrivateComputeStatsLogUtil}.
     * {@code extras} are checked for some associations, to ensure one-way
     * information flow into the PCC sandbox.
     */
    public int validateAssociationAllowed(
            int callerUid, String callerPackage, int targetUid, String targetPackage,
            @ActivityManagerService.AssociationType int associationType, @Nullable Bundle extras) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER,
                "PccSandboxManagerInternal#validateAssociationAllowed");
        try {
            // Self-association is allowed.
            if (callerUid == targetUid) {
                return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                        PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID,
                        true);
            }

            if ((Flags.enablePccAssistantEgress()
                    || android.permission.flags.Flags.contentRestrictionRoleEnabled())
                    && (associationType == ActivityManagerService.ASSOCIATION_TYPE_PROVIDER
                    || associationType == ActivityManagerService.ASSOCIATION_TYPE_SERVICE)) {

                boolean callerIsRestricted = isRestrictedPccUid(callerUid, callerPackage);
                boolean targetIsRestricted = isRestrictedPccUid(targetUid, targetPackage);

                if (callerIsRestricted || targetIsRestricted) {
                    if (callerIsRestricted
                            && !isPccTrustedSystemComponent(targetUid, targetPackage)) {
                        return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                                false);
                    }

                    if (targetIsRestricted
                            && !isPccTrustedSystemComponent(callerUid, callerPackage)) {
                        return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                                false);
                    }

                    // If we reach here, the association is allowed because the other
                    // component is trusted.
                    if (callerIsRestricted) {
                        return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                                true);
                    } else { // targetIsRestricted
                        if (associationType == ActivityManagerService.ASSOCIATION_TYPE_PROVIDER) {
                            return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER,
                                    true);
                        } else {
                            return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                                    true);
                        }
                    }
                }
            }

            final boolean callerIsPcc = Process.isPrivateComputeCoreUid(callerUid);
            final boolean targetIsPcc = Process.isPrivateComputeCoreUid(targetUid);
            // PCC to PCC association is allowed.
            if (callerIsPcc && targetIsPcc) {
                return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                        PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__INTRA_SANDBOX,
                        true);
            }

            // Allow some non-PCC to PCC association, with one-way data flow enforced.
            if (!callerIsPcc && targetIsPcc) {
                switch (associationType) {
                    case ActivityManagerService.ASSOCIATION_TYPE_PROVIDER -> {
                        // ContentProvider association from regular to pcc components is disallowed
                        // because it can be used to egress sensitive data.
                        boolean isPccTrustedSystemComponent = isPccTrustedSystemComponent(
                                callerUid, callerPackage);
                        return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                isPccTrustedSystemComponent
                                        ?
                                        PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER
                                        : PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                                isPccTrustedSystemComponent);
                    }
                    case ActivityManagerService.ASSOCIATION_TYPE_RECEIVER,
                         ActivityManagerService.ASSOCIATION_TYPE_SERVICE -> {
                        try {
                            if (!isPccTrustedSystemComponent(callerUid, callerPackage)) {
                                PccBundleSanitizationUtil.sanitizeBundle(extras);
                            }
                            return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                                    true);
                        } catch (IllegalArgumentException e) {
                            Slog.e(TAG, "Intent extras have disallowed data types", e);
                            return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                                    false);
                        }
                    }
                    default -> {
                        // Should not be reached.
                        return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                                false);
                    }
                }
            }

            // Since this method is only called if either caller or target is PCC,
            // if we're here, the caller is a PCC UID and the target is not.
            // Allow PCC to trusted component association.
            if (isPccTrustedSystemComponent(targetUid, targetPackage)) {
                return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                        PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                        true);
            }

            return PrivateComputeStatsLogUtil.encodeAssociationDecisionReason(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                    false);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }


    @Override
    public void onRoleHoldersChanged(@NonNull String roleName, @NonNull UserHandle user) {
        if (getAllowedRoles().contains(roleName)) {
            Slog.i(TAG, "Role " + roleName + " changed, refreshing allowed packages for user "
                    + user.getIdentifier());
            updateAllowedPackagesForUser(user.getIdentifier());
        }
    }

    private final class PackageReceiver implements PackageManagerInternal.PackageListObserver {
        @Override
        public void onPackageAdded(@NonNull String packageName, int uid) {
            synchronized (mLock) {
                mPcsUidCache.delete(uid);
            }
            logWhenPccNotAllowed(packageName, uid);
        }

        @Override
        public void onPackageChanged(@NonNull String packageName, int uid) {
            synchronized (mLock) {
                mPcsUidCache.delete(uid);
            }
            logWhenPccNotAllowed(packageName, uid);
        }

        @Override
        public void onPackageRemoved(@NonNull String packageName, int uid) {
            synchronized (mLock) {
                mPcsUidCache.delete(uid);
            }
        }

        private void logWhenPccNotAllowed(@NonNull String packageName, int uid) {
            int userId = UserHandle.getUserId(uid);
            ApplicationInfo appInfo = mPackageManagerInternal.getApplicationInfo(
                    packageName, 0, Process.SYSTEM_UID, userId);
            if (appInfo != null && Process.isPrivateComputeCoreUid(appInfo.pccUid)) {
                if (!isPccAllowedPackage(packageName, userId)) {
                    Slog.w(TAG, "New/Updated package " + packageName + " (pccUid " + appInfo.pccUid
                            + ") provides PCC components but is currently not allowed to "
                            + "start any.");
                }
            }
        }
    }

    @VisibleForTesting
    final class PccServiceProxy extends IPccService.Stub {
        private volatile IBinder mRealBinder;

        PccServiceProxy(IBinder realBinder) {
            this.mRealBinder = realBinder;
        }

        @RequiresNoPermission
        @Override
        public void sendData(Bundle data, String packageName, IResultCallback callback) {
            Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER,
                    "PccSandboxManagerInternal.PccServiceProxy#sendData()");
            try {
                if (mRealBinder == null) {
                    callback.onFailure(new ParcelableException(
                            new IllegalStateException("PCC service is already closed.")));
                    PrivateComputeStatsLogUtil.logPccBinderProxyTransactionFailure(
                            PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__REMOTE_SERVICE_TERMINATED);
                    return;
                }

                IPccService realService = IPccService.Stub.asInterface(mRealBinder);

                final int callingUid = Binder.getCallingUid();

                if (mPackageManagerInternal.isSameApp(packageName, callingUid,
                        UserHandle.getUserId(callingUid))) {
                    try {
                        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER,
                                "PccBundleSanitizationUtil#sanitizeBundle()");
                        try {
                            PccBundleSanitizationUtil.sanitizeBundle(data);
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
                        }

                        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER,
                                "PccSandboxManagerInternal.realService#sendData()");
                        try {
                            realService.sendData(data, packageName, null);

                            PrivateComputeStatsLogUtil.logPccBinderProxyTransactionSuccess();
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
                        }
                    } catch (RemoteException | IllegalArgumentException e) {
                        if (e instanceof RemoteException) {
                            PrivateComputeStatsLogUtil.logPccBinderProxyTransactionFailure(
                                    PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__REMOTE_SERVICE_UNREACHABLE);
                        } else {
                            PrivateComputeStatsLogUtil.logPccBinderProxyTransactionFailure(
                                    PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__UNSAFE_PARCEL);
                        }
                        callback.onFailure(new ParcelableException(e));
                        return;
                    } finally {
                        closeBundleResources(data);
                    }

                    callback.onSuccess();
                } else {
                    PrivateComputeStatsLogUtil.logPccBinderProxyTransactionFailure(
                            PCC_BINDER_PROXY_TRANSACTION_REPORTED__FAILURE_REASON__INCORRECT_PACKAGE_NAME);
                    callback.onFailure(new ParcelableException(new SecurityException(
                            "Calling UID: " + callingUid + " is not associated with package: "
                                    + packageName)));
                }

            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to invoke " + IResultCallback.class.getSimpleName()
                        + " for client: " + packageName, e);
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
            }
        }

        /**
         * A cleanup method to clear the reference to the real binder once the service is brought
         * down. This is to reduce the memory footprint.
         */
        public void destroy() {
            mRealBinder = null;
        }

        @VisibleForTesting
        IBinder getRealBinder() {
            return mRealBinder;
        }
    }

    private static void closeBundleResources(Bundle bundle) {
        if (bundle == null || !bundle.hasFileDescriptors()) {
            return;
        }

        for (String key : bundle.keySet()) {
            Object value;
            try {
                value = bundle.get(key);
                if (value == null) {
                    continue;
                }
            } catch (BadParcelableException e) {
                continue;
            }

            switch (value) {
                case Closeable closeable -> {
                    try {
                        closeable.close();
                    } catch (IOException e) {
                        Slog.e(TAG, "Failed to close resource for key: " + key, e);
                    }
                }
                case Parcelable[] parcelables -> {
                    for (Parcelable p : parcelables) {
                        if (p instanceof Bundle b) {
                            closeBundleResources(b);
                        }
                    }
                }
                case Bundle subBundle -> closeBundleResources(subBundle);
                default -> {
                }
            }
        }
    }

    private record PccServiceConnectionInfo(ComponentName name, int userId,
                                            Intent.FilterComparison intentFilter, int clientUid) {
        PccServiceConnectionInfo(ComponentName name, int userId, Intent intent, int clientUid) {
            this(name, userId, new Intent.FilterComparison(intent), clientUid);
        }
    }

    @VisibleForTesting
    static final class PccServiceInfo {
        private final List<PccServiceConnectionInfo> mConnectionInfos;
        private final IBinder.DeathRecipient mDeathRecipient;
        private final IBinder mRealBinder;
        private final PccSandboxManagerInternal mPccSandboxManagerInternal;

        private PccServiceProxy mProxy;

        PccServiceInfo(PccSandboxManagerInternal pccSandboxManagerInternal, IBinder realBinder,
                IBinder.DeathRecipient deathRecipient) {
            mPccSandboxManagerInternal = pccSandboxManagerInternal;
            mRealBinder = realBinder;
            mDeathRecipient = deathRecipient;
            mConnectionInfos = new ArrayList<>(1);
        }

        public PccServiceProxy getWrappedBinder() {
            if (mProxy == null) {
                mProxy = mPccSandboxManagerInternal.new PccServiceProxy(mRealBinder);
            }
            return mProxy;
        }

        public void destroy() {
            if (mProxy != null) {
                mProxy.destroy();
            }
        }

        @VisibleForTesting
        int getConnectionCount() {
            return mConnectionInfos.size();
        }

        @VisibleForTesting
        IBinder.DeathRecipient getDeathRecipient() {
            return mDeathRecipient;
        }

        @VisibleForTesting
        PccServiceProxy getPccServiceProxy() {
            return mProxy;
        }
    }

    private final class DeathRecipient implements IBinder.DeathRecipient {
        private final IBinder mRealBinder;

        DeathRecipient(IBinder realBinder) {
            this.mRealBinder = realBinder;
        }

        @Override
        public void binderDied() {
            synchronized (mLock) {
                PccServiceInfo serviceInfo = mPccServiceConnections.remove(mRealBinder);
                if (serviceInfo != null) {
                    serviceInfo.destroy();
                }
            }
        }
    }

}
