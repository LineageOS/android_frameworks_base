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

package com.android.server.supervision;

import android.annotation.NonNull;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.os.UserHandle;
import android.util.Slog;

import com.android.server.pm.UserManagerInternal;

import java.util.ArrayList;
import java.util.List;

class SupervisionPolicyMigrator {
    private final Context mContext;
    private final UserManagerInternal mUserManagerInternal;
    private final DevicePolicyManagerInternal mDpmi;
    private final PackageManagerInternal mPmi;
    private final RoleManager mRoleManager;

    SupervisionPolicyMigrator(
            Context context,
            @NonNull UserManagerInternal userManagerInternal,
            @NonNull DevicePolicyManagerInternal dpmi,
            @NonNull PackageManagerInternal pmi,
            @NonNull RoleManager roleManager) {
        mContext = context;
        mUserManagerInternal = userManagerInternal;
        mDpmi = dpmi;
        mPmi = pmi;
        mRoleManager = roleManager;
    }

    /**
     * Performs the upgrade of supervision settings starting from the given version.
     *
     * @param fromVersion the version the settings are currently on
     * @param toVersion the version to upgrade to
     */
    void upgrade(int fromVersion, int toVersion) {
        if (fromVersion >= toVersion) {
            return;
        }
        Slog.i(
                SupervisionLog.TAG,
                "Upgrading supervision settings from " + fromVersion + " to " + toVersion);

        List<UserInfo> users = mUserManagerInternal.getUsers(
                UserManagerInternal.USER_FILTER_WITH_DYING_USERS);

        for (int version = fromVersion + 1; version <= toVersion; version++) {
            switch (version) {
                case 1 -> upgradeToVersion1(users);
                case 3 -> upgradeToVersion3(users);
            }
        }
    }

    /**
     * Clears all application hidden restrictions set by supervision role holders.
     *
     * <p>Supervision Apps should now use the Policy API to block apps.
     *
     * @param users the list of users to perform the upgrade for
     */
    private void upgradeToVersion1(List<UserInfo> users) {
        for (UserInfo user : users) {
            // Clear legacy DPM policies for both supervision roles across all relevant identities.
            mDpmi.clearHiddenApplicationsForRole(RoleManager.ROLE_SUPERVISION, user.id);
            mDpmi.clearHiddenApplicationsForRole(RoleManager.ROLE_SYSTEM_SUPERVISION, user.id);
        }
    }

    /**
     * Clears all package suspensions set by supervision role holders.
     *
     * <p>Supervision Apps should now use the Policy API to apply app usage limits.
     *
     * @param users the list of users to perform the upgrade for
     */
    private void upgradeToVersion3(List<UserInfo> users) {
        for (UserInfo user : users) {
            UserHandle userHandle = user.getUserHandle();
            List<String> allSupervisionRoleHolders =
                    new ArrayList<>(
                            mRoleManager.getRoleHoldersAsUser(
                                    RoleManager.ROLE_SYSTEM_SUPERVISION, userHandle));

            List<String> supervisionRoleHolders =
                    mRoleManager.getRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, userHandle);
            allSupervisionRoleHolders.addAll(supervisionRoleHolders);

            for (String packageName : allSupervisionRoleHolders) {
                mPmi.unsuspendForSuspendingPackage(packageName, user.id, user.id);
            }
        }
    }
}
