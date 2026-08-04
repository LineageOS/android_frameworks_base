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

package android.companion.virtual.computercontrol;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Notification;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Parameters for the notification associated with a computer control session.
 */
@Hide
public final class ComputerControlNotificationParams implements Parcelable {
    @NonNull
    private final Notification mNotification;
    private final int mNotificationId;
    @Nullable
    private final String mNotificationTag;

    private ComputerControlNotificationParams(@NonNull Notification notification,
            int notificationId, @Nullable String notificationTag) {
        mNotification = notification;
        mNotificationId = notificationId;
        mNotificationTag = notificationTag;
    }

    private ComputerControlNotificationParams(Parcel in) {
        mNotification = Objects.requireNonNull(in.readTypedObject(Notification.CREATOR));
        mNotificationId = in.readInt();
        mNotificationTag = in.readString8();
    }

    /** Returns the notification to be posted. */
    @NonNull
    public Notification getNotification() {
        return mNotification;
    }

    /** Returns the id of the notification. */
    public int getNotificationId() {
        return mNotificationId;
    }

    /** Returns the tag of the notification. */
    @Nullable
    public String getNotificationTag() {
        return mNotificationTag;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mNotification, flags);
        dest.writeInt(mNotificationId);
        dest.writeString8(mNotificationTag);
    }

    @NonNull
    public static final Creator<ComputerControlNotificationParams> CREATOR = new Creator<>() {
        @Override
        @NonNull
        public ComputerControlNotificationParams createFromParcel(@NonNull Parcel in) {
            return new ComputerControlNotificationParams(in);
        }

        @Override
        @NonNull
        public ComputerControlNotificationParams[] newArray(int size) {
            return new ComputerControlNotificationParams[size];
        }
    };

    /** Builder for {@link ComputerControlNotificationParams}. */
    @Hide
    public static final class Builder {
        @NonNull
        private final Notification mNotification;
        private final int mNotificationId;
        @Nullable
        private String mNotificationTag;

        /**
         * @param notification   the {@link Notification} associated with this session
         * @param notificationId the identifier for the notification, as per
         *                       {@link android.app.NotificationManager#notify(String, int,
         *                       Notification)}
         */
        public Builder(@NonNull Notification notification, int notificationId) {
            Objects.requireNonNull(notification, "Notification must not be null");
            if (!notification.hasPromotableCharacteristics()) {
                throw new IllegalArgumentException(
                        "Notification must have promotable characteristics,"
                                + " i.e., notification.hasPromotableCharacteristics() must"
                                + " return true");
            }
            mNotification = notification;
            mNotificationId = notificationId;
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
            mNotificationTag = notificationTag;
            return this;
        }

        /** Builds the {@link ComputerControlNotificationParams} instance. */
        @NonNull
        public ComputerControlNotificationParams build() {
            return new ComputerControlNotificationParams(
                    mNotification, mNotificationId, mNotificationTag);
        }
    }
}
