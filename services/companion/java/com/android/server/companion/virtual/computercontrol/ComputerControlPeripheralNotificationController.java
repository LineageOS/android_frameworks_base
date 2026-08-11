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
import android.annotation.SuppressLint;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.AttributionSource;
import android.os.Binder;
import android.util.ArrayMap;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

import java.util.Map;
import java.util.UUID;

/**
 * Manages the cross-device computer control notifications on the peripheral/remote device.
 */
final class ComputerControlPeripheralNotificationController {
    private static final String TAG = "ComputerControlPeripheralNotificationController";
    private static final int INVALID_ASSOCIATION_ID = -1;
    private final CompanionDeviceManager mCompanionDeviceManager;
    @GuardedBy("itself")
    private final Map<NotificationKey, ComputerControlNotificationParams> mAgentNotificationMap =
            new ArrayMap<>();

    ComputerControlPeripheralNotificationController(
            @NonNull CompanionDeviceManager companionDeviceManager) {
        mCompanionDeviceManager = companionDeviceManager;
    }

    void setComputerControlPeripheralNotification(@NonNull UUID token,
            @NonNull ComputerControlNotificationParams params,
            @NonNull AttributionSource attributionSource) {
        Slog.i(TAG, "setComputerControlPeripheralNotification called");
        final int userId = Binder.getCallingUserHandle().getIdentifier();
        final String packageName = attributionSource.getPackageName();
        if (packageName == null) {
            Slog.w(TAG, "setComputerControlPeripheralNotification called with null packageName");
            return;
        }
        int associationId = getAssociationIdFromToken(token);
        if (associationId == INVALID_ASSOCIATION_ID) {
            Slog.w(TAG,
                    "setComputerControlPeripheralNotification called with invalid CDM association"
                            + " id");
            return;
        }
        synchronized (mAgentNotificationMap) {
            mAgentNotificationMap.put(
                    new NotificationKey(packageName, associationId, userId), params);
        }
    }

    boolean hasComputerControlPeripheralNotification(@NonNull String packageName,
            int userId, int associationId) {
        synchronized (mAgentNotificationMap) {
            return mAgentNotificationMap.containsKey(
                    new NotificationKey(packageName, associationId, userId));
        }
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private int getAssociationIdFromToken(@NonNull UUID token) {
        final AssociationInfo info =
                Binder.withCleanCallingIdentity(
                        () -> mCompanionDeviceManager.getAssociationByAssociationToken(token));
        return info != null ? info.getId() : INVALID_ASSOCIATION_ID;
    }

    private record NotificationKey(@NonNull String packageName, int associationId, int userId) {
    }
}
