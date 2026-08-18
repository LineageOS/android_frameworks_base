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

package com.android.server.trust.crossdevice.primary;

import android.Manifest;
import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.app.trust.crossdevice.ICrossDeviceTrustManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.PermissionEnforcer;
import android.os.UserHandle;
import android.security.Flags;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.SystemService;

/** Service managing cross-device trust in system_server. */
@RequiresFlag(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
public class CrossDeviceTrustManagerService extends SystemService {
    private static final String TAG = "CDT_managerservice";

    private final Context mContext;
    private final IBinder mService;

    public CrossDeviceTrustManagerService(@NonNull Context context) {
        this(context, null);
    }

    @VisibleForTesting
    CrossDeviceTrustManagerService(
            @NonNull Context context, @Nullable PermissionEnforcer permissionEnforcer) {
        super(context);
        mContext = context;
        PermissionEnforcer enforcer =
                permissionEnforcer != null
                        ? permissionEnforcer
                        : PermissionEnforcer.fromContext(context);
        mService =
                new ICrossDeviceTrustManager.Stub(enforcer) {
                    @Override
                    @EnforcePermission(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST)
                    @SuppressWarnings("AndroidFrameworkRequiresPermission")
                    public void enroll(int userId, int associationId) {
                        enroll_enforcePermission();
                        if (userId != UserHandle.getUserId(Binder.getCallingUid())) {
                            mContext.enforceCallingPermission(
                                    Manifest.permission.INTERACT_ACROSS_USERS_FULL,
                                    "enroll for cross-device trust for another user");
                        }
                        if (!hasSecureLockScreenFeature()) {
                            throw new IllegalStateException(
                                    "Cross Device Trust is not supported on this device.");
                        }
                        Log.i(TAG, "enroll userId=" + userId + ", associationId=" + associationId);
                    }

                    @Override
                    @EnforcePermission(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST)
                    @SuppressWarnings("AndroidFrameworkRequiresPermission")
                    public void unenroll(int userId, int associationId) {
                        unenroll_enforcePermission();
                        if (userId != UserHandle.getUserId(Binder.getCallingUid())) {
                            mContext.enforceCallingPermission(
                                    Manifest.permission.INTERACT_ACROSS_USERS_FULL,
                                    "enroll for cross-device trust for another user");
                        }
                        if (!hasSecureLockScreenFeature()) {
                            throw new IllegalStateException(
                                    "Cross Device Trust is not supported on this device.");
                        }
                        Log.i(
                                TAG,
                                "unenroll userId=" + userId + ", associationId=" + associationId);
                    }
                };
    }

    @Override
    public void onStart() {
        publishBinderService(Context.CROSS_DEVICE_TRUST_SERVICE, mService);
    }

    @VisibleForTesting
    IBinder getBinderService() {
        return mService;
    }

    private boolean hasSecureLockScreenFeature() {
        return getContext()
                .getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_SECURE_LOCK_SCREEN);
    }
}
