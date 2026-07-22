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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.UserManager;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.companion.virtual.computercontrol.allowlist.ComputerControlAllowlistController;
import com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils;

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

    ComputerControlPackageManager(@NonNull Context context,
            @NonNull ComputerControlAllowlistController allowlistController) {
        this(context, allowlistController,
                LocalServices.getService(DevicePolicyManagerInternal.class),
                context.getSystemService(DevicePolicyManager.class),
                context.getSystemService(UserManager.class));
    }

    @VisibleForTesting
    ComputerControlPackageManager(@NonNull Context context,
            @NonNull ComputerControlAllowlistController allowlistController,
            @NonNull DevicePolicyManagerInternal devicePolicyManagerInternal,
            @NonNull DevicePolicyManager devicePolicyManager,
            @NonNull UserManager userManager) {
        mContext = context;
        mAllowlistController = allowlistController;
        mDevicePolicyManagerInternal = devicePolicyManagerInternal;
        mDevicePolicyManager = devicePolicyManager;
        mUserManager = userManager;
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getInteractorPackageNames(@UserIdInt int userId) {
        if (!isComputerControlAvailableForUser(userId)) {
            return null;
        }
        final PackageManager pm = getPackageManagerForUser(userId);
        final List<String> allowed = new ArrayList<>();
        final List<PackageInfo> packagesHoldingPermission = pm.getPackagesHoldingPermissions(
                new String[] { android.Manifest.permission.ACCESS_COMPUTER_CONTROL },
                PackageManager.PackageInfoFlags.of(0));
        for (int i = 0; i < packagesHoldingPermission.size(); i++) {
            PackageInfo pkg = packagesHoldingPermission.get(i);
            if (mAllowlistController.isPackageApprovedToRunAutomation(pkg.packageName, pm)) {
                allowed.add(pkg.packageName);
            }
        }
        return allowed;
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getTargetPackageNamesForInteractor(
            @NonNull String interactorPackageName, @UserIdInt int userId) {
        if (!isComputerControlAvailableForUser(userId)) {
            return null;
        }
        final PackageManager pm = getPackageManagerForUser(userId);
        if (!mAllowlistController.isPackageApprovedToRunAutomation(interactorPackageName, pm)) {
            return null;
        }
        final boolean isSuperAgent = mAllowlistController.isSuperAgent(interactorPackageName, pm);

        final List<String> targetable = new ArrayList<>();
        final List<ApplicationInfo> installedApps = pm.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(0));
        for (int i = 0; i < installedApps.size(); i++) {
            ApplicationInfo app = installedApps.get(i);
            if (isSuperAgent) {
                targetable.add(app.packageName);
            } else {
                if (mAllowlistController.isPackageTargetableForAutomation(app.packageName, pm,
                        /* isTestAgent= */ false)) {
                    targetable.add(app.packageName);
                }
            }
        }
        return targetable;
    }

    @Override
    @Nullable
    @WorkerThread
    public List<String> getInteractorPackageNamesForTarget(
            @NonNull String targetPackageName, @UserIdInt int userId) {
        if (!isComputerControlAvailableForUser(userId)) {
            return null;
        }
        final PackageManager pm = getPackageManagerForUser(userId);
        final boolean isTargetable = mAllowlistController.isPackageTargetableForAutomation(
                targetPackageName, pm, /* isTestAgent= */ false);
        final List<String> interactors = getInteractorPackageNames(userId);
        if (interactors == null) {
            return isTargetable ? new ArrayList<>() : null;
        }
        final List<String> targetableInteractors = new ArrayList<>();
        for (int i = 0; i < interactors.size(); i++) {
            String interactorPackageName = interactors.get(i);
            if (isTargetable || mAllowlistController.isSuperAgent(interactorPackageName, pm)) {
                targetableInteractors.add(interactorPackageName);
            }
        }
        // For non-targetable apps in absence of super agent, we should return null
        if (!isTargetable && targetableInteractors.isEmpty()) {
            return null;
        }
        return targetableInteractors;
    }

    private boolean isComputerControlAvailableForUser(@UserIdInt int userId) {
        return ComputerControlUtils.isComputerControlAvailableForUser(userId,
                mDevicePolicyManagerInternal, mDevicePolicyManager, mUserManager);
    }

    private PackageManager getPackageManagerForUser(int userId) {
        return ComputerControlUtils.getPackageManagerForUser(mContext, userId);
    }
}
