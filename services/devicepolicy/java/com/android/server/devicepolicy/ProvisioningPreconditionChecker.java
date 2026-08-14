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

package com.android.server.devicepolicy;

import static android.app.admin.DevicePolicyManager.STATUS_ACCOUNTS_NOT_EMPTY;
import static android.app.admin.DevicePolicyManager.STATUS_HAS_DEVICE_OWNER;
import static android.app.admin.DevicePolicyManager.STATUS_INCOMPATIBLE_OS_BUILD;
import static android.app.admin.DevicePolicyManager.STATUS_MULTIUSER_MANAGEMENT_NOT_SUPPORTED;
import static android.app.admin.DevicePolicyManager.STATUS_NON_DEFAULT_DEVICE_POLICY_MANAGEMENT_ROLE_HOLDER_EXISTS;
import static android.app.admin.DevicePolicyManager.STATUS_NOT_FULL_USER;
import static android.app.admin.DevicePolicyManager.STATUS_OK;
import static android.app.admin.DevicePolicyManager.STATUS_SYSTEM_USER;
import static android.app.admin.DevicePolicyManager.STATUS_USER_HAS_PROFILE;
import static android.app.admin.DevicePolicyManager.STATUS_USER_HAS_PROFILE_OWNER;
import static android.app.admin.DevicePolicyManager.STATUS_USER_NOT_RUNNING;
import static android.app.admin.DevicePolicyManager.STATUS_USER_SETUP_COMPLETED;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.Context;
import android.content.pm.UserInfo;
import android.os.UserHandle;
import android.os.UserManager;

import com.android.server.utils.Slogf;

/**
 * Helper class to check provisioning preconditions and return specific error codes if provisioning
 * the requested mode is not allowed.
 *
 * <p>All methods in this class must be called with a cleared calling identity and no permission
 * checks are performed in this class.
 */
class ProvisioningPreconditionChecker {
    interface Delegate {
        boolean hasNonDefaultDevicePolicyManagementRoleHolder();

        boolean hasIncompatibleAccountsOnAnyUser();

        boolean isPackageTestOnly(String packageName);
    }

    public static final String LOG_TAG = "DevicePolicyManager";

    private final Context mContext;
    private final Injector mInjector;
    private final Delegate mDelegate;
    private final DeviceAdmins mDeviceAdmins;
    private final UserManager mUserManager;

    public ProvisioningPreconditionChecker(
            Context context, Injector injector, DeviceAdmins deviceAdmins, Delegate delegate) {
        mContext = context;
        mInjector = injector;
        mDelegate = delegate;

        mDeviceAdmins = deviceAdmins;
        mUserManager = mInjector.getUserManager();
    }

    public int checkMultiuserManagedDeviceProvisioningPreCondition(@Nullable String packageName) {
        final int code = checkMultiuserManagedProvisioningPreCondition(packageName);
        if (code != STATUS_OK) {
            return code;
        }

        // There must be no users that have completed setup.
        int userId = mDeviceAdmins.getUserWithSetupCompleted();
        if (userId != UserHandle.USER_NULL) {
            Slogf.d(
                    LOG_TAG,
                    "checkMultiuserManagedDeviceProvisioningPreCondition: User %d has "
                            + "completed setup",
                    userId);
            return STATUS_USER_SETUP_COMPLETED;
        }

        // Check that there are no incompatible accounts on the device. Although users that have not
        // completed setup (above check) should not have any accounts, this can happen in testing
        // since we can reset the flag that indicates that the user has completed setup. To ensure
        // that this cannot be used on devices with real user data, we only allow provisioning if
        // there are no incompatible accounts on any user.
        if (mDelegate.hasIncompatibleAccountsOnAnyUser()) {
            return STATUS_ACCOUNTS_NOT_EMPTY;
        }

        return STATUS_OK;
    }

    public int checkMultiuserManagedUserProvisioningPreCondition(
            @Nullable String packageName, @UserIdInt int userId) {
        final int code = checkMultiuserManagedProvisioningPreCondition(packageName);
        if (code != STATUS_OK) {
            return code;
        }

        // The user is not running, i.e. not the current user.
        if (!mUserManager.isUserRunning(new UserHandle(userId))) {
            return STATUS_USER_NOT_RUNNING;
        }

        // Cannot make the system user a MUM managed user.
        if (userId == UserHandle.USER_SYSTEM) {
            return STATUS_SYSTEM_USER;
        }

        // The device is already set to DO.
        if (mDeviceAdmins.hasDeviceOwner()) {
            return STATUS_HAS_DEVICE_OWNER;
        }

        // User already has PO.
        if (mDeviceAdmins.hasProfileOwner(userId)) {
            return STATUS_USER_HAS_PROFILE_OWNER;
        }

        UserInfo userInfo = mUserManager.getUserInfo(userId);

        // The current user is not a full user.
        if (!userInfo.isFull()) {
            return STATUS_NOT_FULL_USER;
        }

        // The user already has a profile or is a profile.
        if (mUserManager.getProfileIds(userId, /* enabledOnly= */ false).length > 1) {
            return STATUS_USER_HAS_PROFILE;
        }

        // The user has already completed the setup.
        if (mInjector.hasUserSetupCompleted(mDeviceAdmins.getUserData(userId))) {
            return STATUS_USER_SETUP_COMPLETED;
        }

        return STATUS_OK;
    }

    private int checkMultiuserManagedProvisioningPreCondition(@Nullable String packageName) {
        // Device needs to support multiuser management.
        if (!isMultiuserManagementEnabled()) {
            return STATUS_MULTIUSER_MANAGEMENT_NOT_SUPPORTED;
        }
        // Cannot provision non-HSUM.
        if (!mInjector.userManagerIsHeadlessSystemUserMode()) {
            return STATUS_INCOMPATIBLE_OS_BUILD;
        }
        // Cannot provision devices with main user.
        if (mInjector.getUserManagerInternal().isMainUserPermanentAdmin()) {
            return STATUS_INCOMPATIBLE_OS_BUILD;
        }
        // Cannot provision if we cannot switch to headless system user.
        if (!mInjector
                .getUserManagerInternal()
                .getUserInfo(UserHandle.USER_SYSTEM)
                .supportsSwitchTo()) {
            return STATUS_INCOMPATIBLE_OS_BUILD;
        }
        // Cannot provision if there is a non-default DMRH, unless the package is test only.
        if (android.app.admin.flags.Flags.secureAdbRoleBypassing()
                && mDelegate.hasNonDefaultDevicePolicyManagementRoleHolder()
                && !mDelegate.isPackageTestOnly(packageName)) {
            return STATUS_NON_DEFAULT_DEVICE_POLICY_MANAGEMENT_ROLE_HOLDER_EXISTS;
        }
        // TODO(b/512835404): Can only run on a laptop form factor.
        return STATUS_OK;
    }

    private boolean isMultiuserManagementEnabled() {
        final boolean multiUserManagementEnabled =
                mContext.getResources()
                        .getBoolean(com.android.internal.R.bool.config_enableMultiuserManagement);
        return multiUserManagementEnabled;
    }
}
