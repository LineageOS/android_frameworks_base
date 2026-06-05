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

package com.android.server.hid;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.PermissionManuallyEnforced;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.hardware.hid.HidDeviceInfo;
import android.hardware.hid.HidPermissionResult;
import android.hardware.hid.IHidPermissionCallback;
import android.hardware.hid.IHidPermissionManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.SystemService;

import java.util.Objects;

/**
 * Service handling HID device permissions.
 *
 * <p>This service is completely stateless, acting as an on-demand broker between the native
 * hidservice and SystemUI.
 */
@Hide
public class HidPermissionManagerService extends IHidPermissionManager.Stub {
    private static final String TAG = "HidPermissionManagerService";

    /** Intent extra containing the human-readable label of the app requesting permission. */
    public static final String EXTRA_APP_NAME = "extra_app_name";

    /** Intent extra containing the name of the HID device requesting access. */
    public static final String EXTRA_DEVICE_NAME = "extra_device_name";

    /** Intent extra containing the transport type of the HID device. */
    public static final String EXTRA_TRANSPORT = "extra_transport";

    /** Intent extra containing a bundle with the callback binder proxy. */
    public static final String EXTRA_BINDER_BUNDLE = "extra_binder_bundle";

    /** Bundle extra containing the binder proxy for the permission callback. */
    public static final String EXTRA_CALLBACK = "extra_callback";

    private final Context mContext;

    public HidPermissionManagerService(Context context) {
        mContext = context;
    }

    public static class Lifecycle extends SystemService {
        private HidPermissionManagerService mService;

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            mService = new HidPermissionManagerService(getContext());
            publishBinderService("hid_permission", mService);
        }
    }

    @VisibleForTesting
    protected int getBinderCallingUid() {
        return Binder.getCallingUid();
    }

    /**
     * Requests permission for HID device access.
     *
     * <p>Called by the HID service to request permission, which runs as SYSTEM_UID.
     * SYSTEM_UID inherently possesses INTERACT_ACROSS_USERS.
     */
    @Override
    @PermissionManuallyEnforced
    public void requestPermission(@NonNull HidDeviceInfo info, @NonNull String packageName,
            int uid, @NonNull IHidPermissionCallback callback) throws RemoteException {
        int callingUid = getBinderCallingUid();
        if (callingUid != Process.SYSTEM_UID) {
            throw new SecurityException("Only SYSTEM_UID is allowed to call requestPermission");
        }

        Objects.requireNonNull(info, "info must not be null");
        Objects.requireNonNull(callback, "callback must not be null");

        if (TextUtils.isEmpty(packageName)) {
            throw new IllegalArgumentException("packageName must not be null or empty");
        }

        if (!com.android.hardware.input.Flags.hidApi()) {
            notifyPermissionDenied(callback, "HID API feature flag disabled");
            return;
        }

        // Verify that the package name corresponds to the passed uid.
        final int userId = UserHandle.getUserId(uid);
        final PackageManagerInternal pmInternal =
                LocalServices.getService(PackageManagerInternal.class);
        if (pmInternal == null) {
            throw new IllegalStateException("PackageManagerInternal not available");
        }
        if (!pmInternal.isSameApp(packageName, uid, userId)) {
            Slog.w(TAG, "Package " + packageName + " does not match UID " + uid);
            throw new SecurityException(
                    "Package " + packageName + " does not match UID " + uid);
        }

        Slog.d(TAG, "requestPermission for " + packageName
                + " (uid=" + uid + "), device=" + info.name);

        String appName = getApplicationLabel(pmInternal, packageName, userId);
        launchPermissionActivity(info, appName, uid, callback);
    }

    private String getApplicationLabel(@NonNull PackageManagerInternal pmInternal,
            @NonNull String packageName, int userId) {
        var appInfo = pmInternal.getApplicationInfo(
                packageName, 0L, Process.SYSTEM_UID, userId);
        if (appInfo != null) {
            PackageManager packageManager = mContext.getPackageManager();
            return packageManager.getApplicationLabel(appInfo).toString();
        }
        Slog.w(TAG, "ApplicationInfo not found for " + packageName + " for user " + userId);
        throw new IllegalArgumentException("ApplicationInfo not found for package: " + packageName);
    }

    private void launchPermissionActivity(@NonNull HidDeviceInfo info, @NonNull String appName,
            int uid, @NonNull IHidPermissionCallback callback) {
        Intent intent = new Intent();
        intent.setClassName("com.android.systemui",
                "com.android.systemui.hid.HidPermissionActivity");
        intent.putExtra(EXTRA_APP_NAME, appName);
        intent.putExtra(EXTRA_DEVICE_NAME, info.name);
        intent.putExtra(EXTRA_TRANSPORT, info.transport);

        // Pack the callback binder proxy inside a Bundle
        Bundle binderBundle = new Bundle();
        binderBundle.putBinder(EXTRA_CALLBACK, callback.asBinder());
        intent.putExtra(EXTRA_BINDER_BUNDLE, binderBundle);

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        UserHandle userHandle = UserHandle.getUserHandleForUid(uid);
        final long identity = Binder.clearCallingIdentity();
        try {
            mContext.startActivityAsUser(intent, userHandle);
        } catch (ActivityNotFoundException e) {
            notifyPermissionDenied(callback, "HidPermissionActivity not found");
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void notifyPermissionDenied(@NonNull IHidPermissionCallback callback,
            @NonNull String reason) {
        Slog.w(TAG, "Permission denied: " + reason);
        try {
            callback.onPermissionResult(HidPermissionResult.DENIED);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to report error in callback: " + e);
        }
    }
}
