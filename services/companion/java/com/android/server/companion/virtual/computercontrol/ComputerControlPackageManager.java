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

package com.android.server.companion.virtual.computercontrol;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArraySet;
import android.util.IndentingPrintWriter;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.companion.virtual.computercontrol.allowlist.ComputerControlAllowlistController;
import com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;

/**
 * Implementation of {@link VirtualDeviceManagerInternal.ComputerControlPackageManager} for
 * querying interactor and target applications for computer control automation.
 */
class ComputerControlPackageManager
        implements VirtualDeviceManagerInternal.ComputerControlPackageManager {

    private final Context mContext;
    private final ComputerControlAllowlistController mAllowlistController;
    private final DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    private final DevicePolicyManager mDevicePolicyManager;
    private final UserManager mUserManager;
    private final UserManagerInternal mUserManagerInternal;
    private final PermissionManagerServiceInterface mPermissionManager;

    private final Object mCacheLock = new Object();
    @GuardedBy("mCacheLock")
    private final SparseArray<List<Interactor>> mInteractorsCache = new SparseArray<>();
    @GuardedBy("mCacheLock")
    private final SparseArray<List<Target>> mTargetsCache = new SparseArray<>();

    ComputerControlPackageManager(@NonNull Context context) {
        this(context, new ComputerControlAllowlistController(context),
                LocalServices.getService(DevicePolicyManagerInternal.class),
                context.getSystemService(DevicePolicyManager.class),
                context.getSystemService(UserManager.class),
                LocalServices.getService(UserManagerInternal.class),
                LocalServices.getService(PermissionManagerServiceInterface.class));
    }

    @VisibleForTesting
    ComputerControlPackageManager(@NonNull Context context,
            @NonNull ComputerControlAllowlistController allowlistController,
            @NonNull DevicePolicyManagerInternal devicePolicyManagerInternal,
            @NonNull DevicePolicyManager devicePolicyManager,
            @NonNull UserManager userManager,
            @NonNull UserManagerInternal userManagerInternal,
            @NonNull PermissionManagerServiceInterface permissionManager) {
        mContext = context;
        mAllowlistController = allowlistController;
        mDevicePolicyManagerInternal = devicePolicyManagerInternal;
        mDevicePolicyManager = devicePolicyManager;
        mUserManager = userManager;
        mUserManagerInternal = userManagerInternal;
        mPermissionManager = permissionManager;

        registerPackageChangeReceiver();
        registerUserLifecycleListener();
        mAllowlistController.addOnAllowlistChangedListener(this::clearCache);
    }

    private void registerPackageChangeReceiver() {
        final IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        intentFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        intentFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        intentFilter.addDataScheme(IntentFilter.SCHEME_PACKAGE);
        mContext.registerReceiverForAllUsers(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int userId = UserHandle.USER_NULL;
                if (intent.hasExtra(Intent.EXTRA_USER_HANDLE)) {
                    userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
                } else if (getPendingResult() != null) {
                    userId = getSendingUserId();
                }
                if (userId >= 0 && userId != UserHandle.USER_ALL) {
                    clearCacheForUser(userId);
                } else {
                    clearCache();
                }
            }
        }, intentFilter, null, null);
    }

    private void registerUserLifecycleListener() {
        if (mUserManagerInternal != null) {
            mUserManagerInternal.addUserLifecycleListener(
                    new UserManagerInternal.UserLifecycleListener() {
                        @Override
                        public void onUserRemoved(UserInfo user) {
                            if (user != null) {
                                clearCacheForUser(user.id);
                            }
                        }
                    });
        }
    }

    @VisibleForTesting
    void clearCache() {
        synchronized (mCacheLock) {
            mInteractorsCache.clear();
            mTargetsCache.clear();
        }
    }

    void clearCacheForUser(@UserIdInt int userId) {
        synchronized (mCacheLock) {
            mInteractorsCache.remove(userId);
            mTargetsCache.remove(userId);
        }
    }

    void initialize() {
        mAllowlistController.initialize();
    }

    void monitor() {
        mAllowlistController.monitor();
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getInteractorPackageNames(@UserIdInt int userId) {
        final List<Interactor> interactors = getAvailableInteractors(userId);
        if (interactors == null) {
            return null;
        }
        final List<String> packageNames = new ArrayList<>(interactors.size());
        for (int i = 0; i < interactors.size(); i++) {
            packageNames.add(interactors.get(i).packageName());
        }
        return packageNames;
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getTargetPackageNamesForInteractor(
            @NonNull String interactorPackageName, @UserIdInt int userId) {
        final Interactor interactor = getInteractor(interactorPackageName, userId);
        if (interactor == null) {
            return null;
        }

        final List<Target> targets = getAvailableTargets(userId);
        if (targets == null) {
            return null;
        }

        final List<String> targetPackageNames = new ArrayList<>(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            final Target target = targets.get(i);
            if (isTargetableBy(interactor, target)) {
                targetPackageNames.add(target.packageName());
            }
        }
        return targetPackageNames;
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getInteractorPackageNamesForTarget(
            @NonNull String targetPackageName, @UserIdInt int userId) {
        final List<Interactor> interactors = getAvailableInteractors(userId);
        if (interactors == null) {
            return null;
        }

        final Target target = getTarget(targetPackageName, userId);
        final List<String> targetableInteractors = new ArrayList<>();

        for (int i = 0; i < interactors.size(); i++) {
            final Interactor interactor = interactors.get(i);
            if (isTargetableBy(interactor, target)) {
                targetableInteractors.add(interactor.packageName());
            }
        }

        // For non-targetable apps in absence of super agent or test agent, we should return null
        final boolean isTargetable = target != null && target.isTargetableByAgent();
        if (!isTargetable && targetableInteractors.isEmpty()) {
            return null;
        }
        return targetableInteractors;
    }

    boolean isPackageApprovedToRunAutomation(@NonNull String packageName,
            @UserIdInt int userId) {
        final Interactor interactor = getInteractor(packageName, userId);
        return interactor != null && (interactor.type() == Interactor.TYPE_STANDARD
                || interactor.type() == Interactor.TYPE_SUPER);
    }

    boolean isPackageTargetableForAutomation(@NonNull String targetPackageName,
            @UserIdInt int userId) {
        final Target target = getTarget(targetPackageName, userId);
        return target != null && target.isTargetableByAgent();
    }

    boolean isPackageTargetableForInteractor(@NonNull String targetPackageName,
            @NonNull String interactorPackageName, @UserIdInt int userId) {
        final Interactor interactor = getInteractor(interactorPackageName, userId);
        if (interactor == null) {
            return false;
        }
        final Target target = getTarget(targetPackageName, userId);
        return isTargetableBy(interactor, target);
    }

    boolean isSuperAgent(@NonNull String packageName, @UserIdInt int userId) {
        final Interactor interactor = getInteractor(packageName, userId);
        return interactor != null && interactor.type() == Interactor.TYPE_SUPER;
    }

    boolean isTestAgent(@NonNull String packageName, @UserIdInt int userId) {
        final Interactor interactor = getInteractor(packageName, userId);
        return interactor != null && interactor.type() == Interactor.TYPE_TEST;
    }

    private boolean isTargetableBy(@Nullable Interactor interactor, @Nullable Target target) {
        if (target == null || interactor == null) {
            return false;
        }
        if (interactor.type() == Interactor.TYPE_SUPER) {
            return true;
        } else if (interactor.type() == Interactor.TYPE_TEST) {
            return target.isTestTarget();
        } else if (interactor.type() == Interactor.TYPE_STANDARD) {
            return target.isTargetableByAgent();
        }
        return false;
    }

    @Nullable
    private List<Interactor> getAvailableInteractors(@UserIdInt int userId) {
        if (!isComputerControlAvailableForUser(userId)) {
            return null;
        }

        synchronized (mCacheLock) {
            final List<Interactor> cached = mInteractorsCache.get(userId);
            if (cached != null) {
                return cached;
            }
        }

        final PackageManager pm = getPackageManagerForUser(userId);
        final List<Interactor> interactors = new ArrayList<>();
        final ArraySet<String> seen = new ArraySet<>();

        final List<PackageInfo> packagesHoldingPermission = pm.getPackagesHoldingPermissions(
                new String[] { android.Manifest.permission.ACCESS_COMPUTER_CONTROL },
                PackageManager.PackageInfoFlags.of(0));
        for (int i = 0; i < packagesHoldingPermission.size(); i++) {
            PackageInfo pkg = packagesHoldingPermission.get(i);
            String pkgName = pkg.packageName;
            if (mAllowlistController.isSuperAgent(pkgName, pm)) {
                if (seen.add(pkgName)) {
                    interactors.add(new Interactor(pkgName, Interactor.TYPE_SUPER));
                }
            } else if (mAllowlistController.isPackageApprovedToRunAutomation(pkgName, pm)) {
                if (seen.add(pkgName)) {
                    interactors.add(new Interactor(pkgName, Interactor.TYPE_STANDARD));
                }
            }
        }

        final List<String> superAgentPackages = mAllowlistController.getSuperAgentPackageNames();
        for (int i = 0; i < superAgentPackages.size(); i++) {
            String pkgName = superAgentPackages.get(i);
            if (!seen.contains(pkgName) && mAllowlistController.isSuperAgent(pkgName, pm)) {
                seen.add(pkgName);
                interactors.add(new Interactor(pkgName, Interactor.TYPE_SUPER));
            }
        }

        final List<InstrumentationInfo> testPackages = pm.queryInstrumentation(null, 0);
        for (int i = 0; i < testPackages.size(); i++) {
            String pkgName = testPackages.get(i).packageName;
            if (!seen.contains(pkgName)
                    && ComputerControlUtils.isTestAgent(pkgName, userId, pm, mPermissionManager)) {
                seen.add(pkgName);
                interactors.add(new Interactor(pkgName, Interactor.TYPE_TEST));
            }
        }

        synchronized (mCacheLock) {
            mInteractorsCache.put(userId, interactors);
        }
        return interactors;
    }

    @Nullable
    private List<Target> getAvailableTargets(@UserIdInt int userId) {
        if (!isComputerControlAvailableForUser(userId)) {
            return null;
        }

        synchronized (mCacheLock) {
            final List<Target> cached = mTargetsCache.get(userId);
            if (cached != null) {
                return cached;
            }
        }

        // Only include targets that are targetable by test agents and super agents if there are
        // test agents and super agents installed on the device.
        final List<Interactor> interactors = getAvailableInteractors(userId);
        boolean hasSuperAgent = false;
        boolean hasTestAgent = false;
        if (interactors != null) {
            for (int i = 0; i < interactors.size(); i++) {
                int type = interactors.get(i).type();
                if (type == Interactor.TYPE_SUPER) {
                    hasSuperAgent = true;
                } else if (type == Interactor.TYPE_TEST) {
                    hasTestAgent = true;
                }
            }
        }

        final PackageManager pm = getPackageManagerForUser(userId);
        final List<ApplicationInfo> installedApps = pm.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(0));

        final List<Target> targets = new ArrayList<>(installedApps.size());
        for (int i = 0; i < installedApps.size(); i++) {
            ApplicationInfo app = installedApps.get(i);
            boolean standard = mAllowlistController.isPackageTargetableForAutomation(
                    app.packageName, pm, /* isTestAgent= */ false);
            boolean test = hasTestAgent && mAllowlistController.isPackageTargetableForAutomation(
                    app.packageName, pm, /* isTestAgent= */ true);
            if (hasSuperAgent || standard || test) {
                targets.add(new Target(app.packageName, standard, test));
            }
        }

        synchronized (mCacheLock) {
            mTargetsCache.put(userId, targets);
        }
        return targets;
    }

    @Nullable
    private Interactor getInteractor(@NonNull String packageName, @UserIdInt int userId) {
        final List<Interactor> interactors = getAvailableInteractors(userId);
        if (interactors == null) {
            return null;
        }
        for (int i = 0; i < interactors.size(); i++) {
            final Interactor interactor = interactors.get(i);
            if (interactor.packageName().equals(packageName)) {
                return interactor;
            }
        }
        return null;
    }

    @Nullable
    private Target getTarget(@NonNull String packageName, @UserIdInt int userId) {
        final List<Target> targets = getAvailableTargets(userId);
        if (targets == null) {
            return null;
        }
        for (int i = 0; i < targets.size(); i++) {
            final Target target = targets.get(i);
            if (target.packageName().equals(packageName)) {
                return target;
            }
        }
        return null;
    }

    public void dump(@NonNull IndentingPrintWriter ipw) {
        ipw.println("ComputerControlPackageManager:");
        ipw.increaseIndent();
        final List<UserInfo> aliveUsers = mUserManager.getAliveUsers();
        if (aliveUsers.isEmpty()) {
            ipw.println("No active users found.");
            ipw.decreaseIndent();
            return;
        }
        for (int i = 0; i < aliveUsers.size(); i++) {
            final int userId = aliveUsers.get(i).id;
            ipw.println("User " + userId + ":");
            ipw.increaseIndent();
            final List<Interactor> interactors = getAvailableInteractors(userId);
            if (interactors == null) {
                ipw.println("Interactors: null");
            } else {
                ipw.println("Interactors (" + interactors.size() + "):");
                ipw.increaseIndent();
                for (int j = 0; j < interactors.size(); j++) {
                    ipw.println(interactors.get(j));
                }
                ipw.decreaseIndent();
            }
            final List<Target> targets = getAvailableTargets(userId);
            if (targets == null) {
                ipw.println("Targets: null");
            } else {
                ipw.println("Targets (" + targets.size() + "):");
                ipw.increaseIndent();
                for (int j = 0; j < targets.size(); j++) {
                    ipw.println(targets.get(j));
                }
                ipw.decreaseIndent();
            }
            ipw.decreaseIndent();
        }
        ipw.decreaseIndent();
    }

    private boolean isComputerControlAvailableForUser(@UserIdInt int userId) {
        return ComputerControlUtils.isComputerControlAvailableForUser(userId,
                mDevicePolicyManagerInternal, mDevicePolicyManager, mUserManager);
    }

    private PackageManager getPackageManagerForUser(int userId) {
        return ComputerControlUtils.getPackageManagerForUser(mContext, userId);
    }

    record Interactor(@NonNull String packageName, @InteractorType int type) {
        @IntDef(prefix = {"TYPE_"}, value = {
                TYPE_STANDARD,
                TYPE_SUPER,
                TYPE_TEST,
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface InteractorType {}

        static final int TYPE_STANDARD = 0;
        static final int TYPE_SUPER = 1;
        static final int TYPE_TEST = 2;

        @Override
        public String toString() {
            String typeStr = switch (type) {
                case TYPE_SUPER -> "SUPER";
                case TYPE_TEST -> "TEST";
                case TYPE_STANDARD -> "STANDARD";
                default -> String.valueOf(type);
            };
            return "Interactor{" + packageName + ", type=" + typeStr + "}";
        }
    }

    record Target(@NonNull String packageName, boolean isTargetableByAgent, boolean isTestTarget) {
        @Override
        public String toString() {
            return "Target{" + packageName
                    + ", isTargetableByAgent=" + isTargetableByAgent
                    + ", isTestTarget=" + isTestTarget + "}";
        }
    }
}
