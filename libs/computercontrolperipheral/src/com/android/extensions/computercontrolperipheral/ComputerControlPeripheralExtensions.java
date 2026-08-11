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

package com.android.extensions.computercontrolperipheral;

import android.Manifest;
import android.annotation.RequiresPermission;
import android.companion.virtual.VirtualDeviceManager;
import android.content.Context;
import android.os.OutcomeReceiver;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.UUID;

/**
 * Extensions for Computer Control on peripherals.
 */
public final class ComputerControlPeripheralExtensions {
    private static final String TAG = "ComputerControlPeripheralExtensions";

    private ComputerControlPeripheralExtensions() {
    }

    /**
     * Returns whether peripheral extensions for computer control are available on the device.
     */
    public static boolean isAvailable(@NonNull Context context) {
        Objects.requireNonNull(context);
        return context.getSystemService(VirtualDeviceManager.class) != null
                && context.getSystemService(AuthenticationPolicyManager.class) != null;
    }

    /**
     * Returns the current version of the extensions.
     */
    public static int getVersion() {
        return VirtualDeviceManager.COMPUTER_CONTROL_PERIPHERAL_VERSION;
    }

    /**
     * Sets the peripheral notification for a computer control session.
     *
     * @param token  The remote device association token, which is passed to
     *               {@link AuthenticationPolicyManager#createCrossDeviceAuthenticationRequest(UUID,
     *               Executor, OutcomeReceiver)}
     * @param params {@link ComputerControlNotificationParams} for the notification
     */
    // TODO(b/522271783): Update javadoc once the behavior is implemented.
    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    public static void setComputerControlSessionNotification(
            @NonNull Context context,
            @NonNull UUID token,
            @NonNull ComputerControlNotificationParams params) {
        if (!isAvailable(context)) {
            throw new UnsupportedOperationException(
                    "Computer control peripheral extensions not available on this device.");
        }

        final VirtualDeviceManager vdm = context.getSystemService(VirtualDeviceManager.class);
        if (vdm != null) {
            vdm.setComputerControlPeripheralNotification(
                    token, params.getSystemNotificationParams());
        } else {
            Log.e(TAG, "VirtualDeviceManager is null");
        }
    }
}
