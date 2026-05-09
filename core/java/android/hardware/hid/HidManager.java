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

package android.hardware.hid;

import static com.android.hardware.input.Flags.FLAG_HID_API;

import android.Manifest;
import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.annotation.WorkerThread;
import android.content.Context;
import android.content.PermissionChecker;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;

/**
 * Provides access to Human Interface Device (HID) nodes.
 *
 * <p>This manager allows applications to enumerate connected HID devices and query their
 * information (such as vendor/product IDs and report descriptors).
 *
 * <p>HID devices include peripherals such as keyboards, mice, game controllers, and other
 * interactive devices that follow the HID specification.
 *
 * <p>Access to HID devices requires the {@link android.Manifest.permission#ACCESS_HID} permission.
 * Apps are typically granted access to specific devices via a system-provided chooser or
 * permission dialog.
 *
 * <p>Device access may be restricted when the application is in the background or in a cached
 * state to ensure system security and resource efficiency.
 */
@FlaggedApi(FLAG_HID_API)
@SystemService(Context.HID_SERVICE)
public final class HidManager {
    private static final String TAG = "HidManager";

    private final Context mContext;
    private final Object mServiceLock = new Object();
    private volatile IHidManager mService;

    /** @hide */
    public HidManager(Context context) {
        mContext = context;
    }

    /** @hide */
    @VisibleForTesting
    public HidManager(Context context, IHidManager service) {
        mContext = context;
        mService = service;
    }

    private IHidManager getService() {
        IHidManager service = mService;
        if (service != null) {
            return service;
        }
        synchronized (mServiceLock) {
            service = mService;
            if (service == null) {
                // Since the service is lazy, we must wait for it.
                service =
                        IHidManager.Stub.asInterface(
                                ServiceManager.waitForService(Context.HID_SERVICE));
                mService = service;
            }
            return service;
        }
    }

    /**
     * Returns a list of all currently connected HID devices.
     *
     * <p>The returned list contains {@link HidDevice} objects representing each connected HID node
     * that the system has detected and made available.
     *
     * <p>It is recommended to call {@link #canEnumerateDevices()} before calling this method. If
     * {@link #canEnumerateDevices()} returns {@code false}, this method will throw a
     * {@link SecurityException}.
     *
     * @return a list of connected HID devices, or an empty list if no devices are connected or the
     *     HID service is unavailable.
     */
    @NonNull
    @WorkerThread
    @RequiresPermission(Manifest.permission.ACCESS_HID)
    public List<HidDevice> getDevices() {
        if (Looper.getMainLooper().isCurrentThread()) {
            throw new IllegalStateException("getDevices() must not be called on the main thread.");
        }

        try {
            IHidManager service = getService();
            if (service == null) {
                Log.w(TAG, "Service not found");
                return new ArrayList<>();
            }
            List<HidDeviceInfo> infos = service.getDevices();
            List<HidDevice> devices = new ArrayList<>(infos.size());
            for (HidDeviceInfo info : infos) {
                devices.add(new HidDevice(mContext, info, service));
            }
            return devices;
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks if the calling app has the necessary permissions to enumerate connected HID devices.
     *
     * @return {@code true} if the calling app can enumerate HIDs, {@code false} otherwise.
     */
    public boolean canEnumerateDevices() {
        return PermissionChecker.checkPermissionForPreflight(
                        mContext,
                        Manifest.permission.ACCESS_HID,
                        mContext.getAttributionSource())
                == PermissionChecker.PERMISSION_GRANTED;
    }
}
