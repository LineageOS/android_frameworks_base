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

package android.app.admin;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.role.RoleManager;
import android.app.supervision.SupervisionManager;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Class that contains information about the admins that are enforcing a specific policy. */
@Hide
public class PolicyEnforcementInfo {
    /** Same as {@link com.android.server.pm.PackageManagerService.PLATFORM_PACKAGE_NAME} */
    private static final String PLATFORM_PACKAGE_NAME = "android";

    // Contains all admins who has enforced the policy. The admins will be ordered as
    // supervision, DPC admin then any other admin if they exist in the list.
    @NonNull private final List<EnforcingAdmin> mAllAdmins;

    @Hide
    public PolicyEnforcementInfo(@NonNull List<EnforcingAdmin> enforcingAdmins) {
        Objects.requireNonNull(enforcingAdmins);
        mAllAdmins =
                enforcingAdmins.stream()
                        .sorted(
                                Comparator.comparingInt(
                                        admin -> {
                                            if (isSupervisionAdmin(admin)) {
                                                return 0; // Supervision admin have the highest
                                                          // priority.
                                            }
                                            if (isDpcAdmin(admin)) {
                                                return 1; // DPC are next.
                                            }
                                            return 2; // All other admins at the end.
                                        }))
                        .toList();
    }

    @Hide
    public List<EnforcingAdmin> getAllAdmins() {
        return mAllAdmins;
    }

    /** Returns true if the policy is only enforced by system authorities. */
    @Hide
    public boolean isOnlyEnforcedBySystem() {
        return !mAllAdmins.isEmpty()
                && mAllAdmins.stream().allMatch(PolicyEnforcementInfo::isSystemAuthority);
    }

    /** Returns true if the policy is enforced by system authorities. */
    @Hide
    public boolean isEnforcedBySystem() {
        return mAllAdmins.stream().anyMatch(PolicyEnforcementInfo::isSystemAuthority);
    }

    /**
     * Returns true if the policy is only enforced by a supervision admin. This encompasses
     * restrictions natively enforced by the platform via the supervision system entity as well as
     * restrictions enforced by a supervision role authority.
     */
    @Hide
    public boolean isOnlyEnforcedBySupervision() {
        return mAllAdmins.size() == 1 && isSupervisionAdmin(mAllAdmins.get(0));
    }

    /** Returns true if the policy is only enforced by the supervision system entity. */
    @Hide
    public boolean isOnlyEnforcedBySupervisionSystemEntity() {
        return mAllAdmins.size() == 1 && isSupervisionSystemEntity(mAllAdmins.get(0));
    }

    /** Returns true if the policy is enforced by any admin, including system authorities. */
    @Hide
    public boolean isEnforced() {
        return !mAllAdmins.isEmpty();
    }

    /**
     * Returns one EnforcingAdmin from all admins that enforced the policy. If there is a
     * supervision admin, returns that admin as supervision admins have higher priority due to
     * regulations (b/392057517). If there are no admins enforcing the particular policy on device,
     * will return null.
     */
    @Hide
    @Nullable
    public EnforcingAdmin getMostImportantEnforcingAdmin() {
        // Returns the first admin if the list is not empty.
        return mAllAdmins.isEmpty() ? null : mAllAdmins.getFirst();
    }

    /**
     * Returns true if UI should be shown to the user to explain the setting is restricted by the
     * admin. If the policy is enforced by system authorities as base restriction, it won't be shown
     * as disabled by admin.
     */
    @Hide
    public boolean shouldShowEnforcingAdminDetails() {
        return isEnforced() && !isEnforcedAsBaseRestriction();
    }

    private boolean isEnforcedAsBaseRestriction() {
        // Base restriction covers where system sets the restriction using legacy
        // UserManager APIs. They are queried and added to PolicyEnforcementInfo by generic
        // platform package name by DevicePolicyManager. Other system entities such as supervision
        // or advanced protection that sets restrictions with DevicePolicyManager APIs are
        // represented with their proper system entity names.
        return mAllAdmins.stream()
                .anyMatch(
                        admin ->
                                admin.getAuthority() instanceof SystemAuthority authority
                                        && PLATFORM_PACKAGE_NAME.equals(
                                                authority.getSystemEntity()));
    }

    private static boolean isSystemAuthority(EnforcingAdmin enforcingAdmin) {
        return enforcingAdmin.getAuthority() instanceof SystemAuthority;
    }

    private static boolean isSupervisionAdmin(EnforcingAdmin admin) {
        return isSupervisionRole(admin) || isSupervisionSystemEntity(admin);
    }

    private static boolean isSupervisionRole(EnforcingAdmin enforcingAdmin) {
        if (!(enforcingAdmin.getAuthority() instanceof RoleAuthority)) {
            return false;
        }
        Set<String> adminRoles = ((RoleAuthority) enforcingAdmin.getAuthority()).getRoles();
        return adminRoles.contains(RoleManager.ROLE_SYSTEM_SUPERVISION)
                || adminRoles.contains(RoleManager.ROLE_SUPERVISION);
    }

    private static boolean isSupervisionSystemEntity(EnforcingAdmin admin) {
        if (!(admin.getAuthority() instanceof SystemAuthority)) {
            return false;
        }
        return ((SystemAuthority) admin.getAuthority())
                .getSystemEntity()
                .contains(SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
    }

    private static boolean isDpcAdmin(EnforcingAdmin enforcingAdmin) {
        return enforcingAdmin.getAuthority() instanceof DpcAuthority;
    }
}
