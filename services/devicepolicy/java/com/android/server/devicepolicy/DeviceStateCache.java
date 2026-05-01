/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static android.app.admin.DevicePolicyManager.MULTIUSER_MANAGED_DEVICE_PROVISIONING_STATE_UNMANAGED;
import static android.app.admin.DevicePolicyManager.MultiuserManagedDeviceProvisioningState;

import android.annotation.UserIdInt;
import android.app.admin.DevicePolicyManager;
import android.util.IndentingPrintWriter;

import com.android.internal.annotations.GuardedBy;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stores a copy of the set of device state maintained by {@link DevicePolicyManager} which
 * is not directly related to admin policies. This lives in its own class so that the state
 * can be accessed from any place without risking dead locks.
 *
 * This class is an implementation detail for {@link DevicePolicyManagerService}.
 */
class DeviceStateCache {
    private final Object mLock = new Object();

    public static final int NO_DEVICE_OWNER = -1;

    private AtomicInteger mDeviceOwnerType = new AtomicInteger(NO_DEVICE_OWNER);
    private Map<Integer, Boolean> mHasProfileOwner = new ConcurrentHashMap<>();
    private Map<Integer, Boolean> mAffiliationWithDevice = new ConcurrentHashMap<>();

    @GuardedBy("mLock")
    private boolean mIsDeviceProvisioned = false;

    @GuardedBy("mLock")
    private boolean mIsDeviceManaged = false;

    @GuardedBy("mLock")
    private @MultiuserManagedDeviceProvisioningState int mMultiuserManagedDeviceProvisioningState =
            MULTIUSER_MANAGED_DEVICE_PROVISIONING_STATE_UNMANAGED;

    DeviceStateCache() {
    }

    public boolean isDeviceProvisioned() {
        return mIsDeviceProvisioned;
    }

    /** Update the device provisioned flag for USER_SYSTEM */
    public void setDeviceProvisioned(boolean provisioned) {
        synchronized (mLock) {
            mIsDeviceProvisioned = provisioned;
        }
    }

    public boolean isDeviceManaged() {
        return mIsDeviceManaged;
    }

    /** Update the device managed flag */
    public void setDeviceManaged(boolean managed) {
        synchronized (mLock) {
            mIsDeviceManaged = managed;
        }
    }

    public @MultiuserManagedDeviceProvisioningState int
            getMultiuserManagedDeviceProvisioningState() {
        synchronized (mLock) {
            return mMultiuserManagedDeviceProvisioningState;
        }
    }

    /** Update the device management state for multiuser devices */
    public void setMultiuserManagedDeviceProvisioningState(
            @MultiuserManagedDeviceProvisioningState int state) {
        synchronized (mLock) {
            mMultiuserManagedDeviceProvisioningState = state;
        }
    }

    void setDeviceOwnerType(int deviceOwnerType) {
        mDeviceOwnerType.set(deviceOwnerType);
    }

    void setHasProfileOwner(int userId, boolean hasProfileOwner) {
        if (hasProfileOwner) {
            mHasProfileOwner.put(userId, true);
        } else {
            mHasProfileOwner.remove(userId);
        }
    }

    void setHasAffiliationWithDevice(int userId, Boolean hasAffiliateProfileOwner) {
        if (hasAffiliateProfileOwner) {
            mAffiliationWithDevice.put(userId, true);
        } else {
            mAffiliationWithDevice.remove(userId);
        }
    }

    public boolean hasAffiliationWithDevice(int userId) {
        return mAffiliationWithDevice.getOrDefault(userId, false);
    }

    public boolean isUserOrganizationManaged(@UserIdInt int userHandle) {
        if (mHasProfileOwner.getOrDefault(userHandle, false)
                || hasEnterpriseDeviceOwner()) {
            return true;
        }

        return false;
    }

    private boolean hasEnterpriseDeviceOwner() {
        return mDeviceOwnerType.get() == DevicePolicyManager.DEVICE_OWNER_TYPE_DEFAULT;
    }

    /** Dump content */
    public void dump(IndentingPrintWriter pw) {
        pw.println("Device state cache:");
        pw.increaseIndent();
        pw.println("Device provisioned: " + mIsDeviceProvisioned);
        pw.println("Device Owner Type: " + mDeviceOwnerType.get());
        pw.println("Has PO:");
        for (Integer id : mHasProfileOwner.keySet()) {
            pw.println("User " + id + ": " + mHasProfileOwner.get(id));
        }
        pw.decreaseIndent();
    }
}
