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

package com.android.server.notification;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Process;

import com.android.server.LocalServices;
import com.android.server.companion.virtual.ComputerControlPeripheralManagerInternal;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;

/** NotificationManagerService helper for computer control notifications. */
public interface ComputerControlHelper {
    /** Returns true if the notification is associated with a ComputerControlSession. */
    boolean isComputerControlNotification(
            int notificationId, @Nullable String notificationTag, @NonNull String packageName);

    /**
     * Returns whether the given notification channel is associated with any active computer
     * control session.
     */
    boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
            @NonNull String packageName, int userId, @NonNull String channelId);

    /**
     * Returns true if the given uid is eligible to apply FLAG_COMPUTER_CONTROL on a
     * notification.
     */
    boolean isUidEligibleToSetComputerControlFlag(int uid);

    @NonNull
    static ComputerControlHelper forLocalService() {
        return new Impl();
    }

    class Impl implements ComputerControlHelper {

        @Nullable
        private VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
        @Nullable
        private ComputerControlPeripheralManagerInternal mComputerControlPeripheralManagerInternal;

        @Override
        public boolean isComputerControlNotification(
                int notificationId, @Nullable String notificationTag, @NonNull String packageName) {
            final VirtualDeviceManagerInternal virtualDeviceManagerInternal =
                    getVirtualDeviceManagerInternal();
            return virtualDeviceManagerInternal != null
                    && virtualDeviceManagerInternal.isComputerControlNotification(
                    notificationId, notificationTag, packageName);
        }

        @Override
        public boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
                @NonNull String packageName, int userId, @NonNull String channelId) {
            final VirtualDeviceManagerInternal virtualDeviceManagerInternal =
                    getVirtualDeviceManagerInternal();
            if (virtualDeviceManagerInternal != null && virtualDeviceManagerInternal
                    .isNotificationChannelAssociatedWithAnyComputerControlSession(
                            packageName, userId, channelId)) {
                return true;
            }
            final ComputerControlPeripheralManagerInternal
                    computerControlPeripheralManagerInternal =
                    getComputerControlPeripheralManagerInternal();
            return computerControlPeripheralManagerInternal != null
                    && computerControlPeripheralManagerInternal.hasComputerControlPeripheralNotificationChannel(
                            packageName, userId, channelId);
        }

        @Override
        public boolean isUidEligibleToSetComputerControlFlag(int uid) {
            return uid == Process.SYSTEM_UID;
        }

        @Nullable
        private VirtualDeviceManagerInternal getVirtualDeviceManagerInternal() {
            if (mVirtualDeviceManagerInternal == null) {
                mVirtualDeviceManagerInternal = LocalServices.getService(
                        VirtualDeviceManagerInternal.class);
            }
            return mVirtualDeviceManagerInternal;
        }

        @Nullable
        private ComputerControlPeripheralManagerInternal getComputerControlPeripheralManagerInternal() {
            if (mComputerControlPeripheralManagerInternal == null) {
                mComputerControlPeripheralManagerInternal = LocalServices.getService(
                        ComputerControlPeripheralManagerInternal.class);
            }
            return mComputerControlPeripheralManagerInternal;
        }
    }
}
