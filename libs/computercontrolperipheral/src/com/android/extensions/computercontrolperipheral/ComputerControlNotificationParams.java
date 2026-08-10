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

import android.app.Notification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Parameters for the notification associated with a computer control session.
 */
public final class ComputerControlNotificationParams {
    private final android.companion.virtual.computercontrol.ComputerControlNotificationParams
            mNotificationParams;

    private ComputerControlNotificationParams(
            @NonNull android.companion.virtual.computercontrol.ComputerControlNotificationParams notificationParams) {
        mNotificationParams = notificationParams;
    }

    /**
     * Returns the notification to be posted.
     */
    @NonNull
    public Notification getNotification() {
        return mNotificationParams.getNotification();
    }

    /**
     * Returns the id of the notification.
     */
    public int getNotificationId() {
        return mNotificationParams.getNotificationId();
    }

    /**
     * Returns the tag of the notification.
     */
    @Nullable
    public String getNotificationTag() {
        return mNotificationParams.getNotificationTag();
    }

    @NonNull
    android.companion.virtual.computercontrol.ComputerControlNotificationParams getSystemNotificationParams() {
        return mNotificationParams;
    }

    /** Builder for {@link NotificationParams}. */
    public static final class Builder {
        private final android.companion.virtual.computercontrol.ComputerControlNotificationParams.Builder
                mBuilder;

        /**
         * @param notification   the {@link Notification} associated with this session
         * @param notificationId the identifier for the notification, as per
         *                       {@link android.app.NotificationManager#notify(String, int,
         *                       Notification)}
         */
        public Builder(@NonNull Notification notification, int notificationId) {
            mBuilder =
                    new android.companion.virtual.computercontrol.ComputerControlNotificationParams.Builder(
                            notification, notificationId);
        }

        /**
         * Sets the optional tag for the notification.
         *
         * @param notificationTag the tag for the notification, as per
         *                        {@link android.app.NotificationManager#notify(String, int,
         *                        Notification)}
         */
        @NonNull
        public Builder setNotificationTag(@Nullable String notificationTag) {
            mBuilder.setNotificationTag(notificationTag);
            return this;
        }

        /** Builds the {@link ComputerControlNotificationParams} instance. */
        @NonNull
        public ComputerControlNotificationParams build() {
            return new ComputerControlNotificationParams(mBuilder.build());
        }
    }
}
