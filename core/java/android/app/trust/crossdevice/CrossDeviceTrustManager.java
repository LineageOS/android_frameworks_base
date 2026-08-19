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

package android.app.trust.crossdevice;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.RequiresFeature;
import android.annotation.RequiresFlag;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.annotation.UserHandleAware;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.RemoteException;
import android.security.Flags;

/**
 * This class provides interfaces to communicate with the CrossDeviceTrustService.
 *
 * <p>Privileged system services and applications must hold the {@link
 * android.Manifest.permission#MANAGE_CROSS_DEVICE_TRUST} permission to use APIs of this class.
 *
 * @hide
 */
@Hide
@RequiresFlag(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
@SystemService(Context.CROSS_DEVICE_TRUST_SERVICE)
public class CrossDeviceTrustManager {
    private final Context mContext;
    private final ICrossDeviceTrustManager mService;

    public CrossDeviceTrustManager(
            @NonNull Context context, @NonNull ICrossDeviceTrustManager service) {
        mContext = context;
        mService = service;
    }

    private ICrossDeviceTrustManager getService() {
        return mService;
    }

    /**
     * Enrolls the given association ID for Cross-device unlock for the current user associated with
     * the {@link Context} used to instantiate this {@link CrossDeviceTrustManager}.
     *
     * @param associationId the association ID to enroll.
     */
    @UserHandleAware
    @RequiresFeature(PackageManager.FEATURE_SECURE_LOCK_SCREEN)
    @RequiresPermission(android.Manifest.permission.MANAGE_CROSS_DEVICE_TRUST)
    public void enrollUnlock(int associationId) {
        ICrossDeviceTrustManager service = getService();
        try {
            service.enroll(mContext.getUserId(), associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Unenrolls the given association ID from Cross-device unlock for the current user associated
     * with the {@link Context} used to instantiate this {@link CrossDeviceTrustManager}.
     *
     * @param associationId the association ID to unenroll.
     */
    @UserHandleAware
    @RequiresFeature(PackageManager.FEATURE_SECURE_LOCK_SCREEN)
    @RequiresPermission(android.Manifest.permission.MANAGE_CROSS_DEVICE_TRUST)
    public void unenrollUnlock(int associationId) {
        ICrossDeviceTrustManager service = getService();
        try {
            service.unenroll(mContext.getUserId(), associationId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
