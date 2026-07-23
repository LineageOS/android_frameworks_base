/*
 * Copyright 2025 The Android Open Source Project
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

package android.service.personalcontext.hint;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.app.Notification;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.Flags;

import java.util.Objects;

/** Details of a notification. */
@SystemApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class NotificationDetails implements Parcelable {
    private final @NonNull Notification mNotification;
    private final @NonNull String mPackageName;
    private final int mId;
    private final long mPostTime;
    private final @NonNull String mKey;
    private final @NonNull UserHandle mUser;

    private NotificationDetails(
            @NonNull Notification notification,
            @NonNull String packageName,
            int id,
            long postTime,
            @NonNull String key,
            @NonNull UserHandle user) {
        mNotification = requireNonNull(notification);
        mPackageName = requireNonNull(packageName);
        mId = id;
        mPostTime = postTime;
        mKey = requireNonNull(key);
        mUser = requireNonNull(user);
    }

    /** Creates a new {@link NotificationDetails} from a {@link StatusBarNotification}. */
    public NotificationDetails(@NonNull StatusBarNotification sbn) {
        requireNonNull(sbn);
        mNotification = requireNonNull(sbn.getNotification());
        mPackageName = requireNonNull(sbn.getPackageName());
        mId = sbn.getId();
        mPostTime = sbn.getPostTime();
        mKey = requireNonNull(sbn.getKey());
        mUser = requireNonNull(sbn.getUser());
    }

    private NotificationDetails(Parcel in) {
        mNotification = requireNonNull(in.readTypedObject(Notification.CREATOR));
        mPackageName = requireNonNull(in.readString8());
        mId = in.readInt();
        mPostTime = in.readLong();
        mKey = requireNonNull(in.readString8());
        mUser =
                requireNonNull(
                        in.readParcelable(UserHandle.class.getClassLoader(), UserHandle.class));
    }

    /** Returns the underlying {@link Notification} payload. */
    @NonNull
    public Notification getNotification() {
        return mNotification;
    }

    /** Returns the package name of the app that posted the notification. */
    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    /** Returns the notification ID. */
    public int getId() {
        return mId;
    }

    /** Returns the post timestamp of the notification in milliseconds since epoch. */
    public long getPostTime() {
        return mPostTime;
    }

    /** Returns the unique status bar key of the notification. */
    @NonNull
    public String getKey() {
        return mKey;
    }

    /** Returns the user associated with this notification. */
    @NonNull
    public UserHandle getUser() {
        return mUser;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mNotification, flags);
        dest.writeString8(mPackageName);
        dest.writeInt(mId);
        dest.writeLong(mPostTime);
        dest.writeString8(mKey);
        dest.writeParcelable(mUser, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NotificationDetails)) return false;
        NotificationDetails that = (NotificationDetails) o;
        return mId == that.mId
                && mPostTime == that.mPostTime
                && Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mKey, that.mKey)
                && Objects.equals(mUser, that.mUser);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mId, mPostTime, mKey, mUser);
    }

    @Override
    public String toString() {
        return "NotificationDetails{"
                + "mPackageName='"
                + mPackageName
                + '\''
                + ", mId="
                + mId
                + ", mPostTime="
                + mPostTime
                + ", mKey='"
                + mKey
                + '\''
                + ", mUser="
                + mUser
                + '}';
    }

    /** Builder for {@link NotificationDetails}. */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final class Builder {
        private @Nullable Notification mNotification;
        private @Nullable String mPackageName;
        private @Nullable Integer mId;
        private @Nullable Long mPostTime;
        private @Nullable String mKey;
        private @Nullable UserHandle mUser;

        public Builder() {}

        /** Sets the underlying {@link Notification}. */
        @NonNull
        public Builder setNotification(@NonNull Notification notification) {
            mNotification = requireNonNull(notification);
            return this;
        }

        /** Sets the package name of the app that posted the notification. */
        @NonNull
        public Builder setPackageName(@NonNull String packageName) {
            mPackageName = requireNonNull(packageName);
            return this;
        }

        /** Sets the notification ID. */
        @NonNull
        public Builder setId(int id) {
            mId = id;
            return this;
        }

        /** Sets the post timestamp of the notification in milliseconds since epoch. */
        @NonNull
        public Builder setPostTime(long postTime) {
            mPostTime = postTime;
            return this;
        }

        /** Sets the unique status bar key of the notification. */
        @NonNull
        public Builder setKey(@NonNull String key) {
            mKey = requireNonNull(key);
            return this;
        }

        /** Sets the user associated with this notification. */
        @SuppressLint("UserHandleName")
        @NonNull
        public Builder setUser(@NonNull UserHandle user) {
            mUser = requireNonNull(user);
            return this;
        }

        /** Builds the {@link NotificationDetails}. */
        @NonNull
        public NotificationDetails build() {
            return new NotificationDetails(
                    requireNonNull(mNotification),
                    requireNonNull(mPackageName),
                    requireNonNull(mId),
                    requireNonNull(mPostTime),
                    requireNonNull(mKey),
                    requireNonNull(mUser));
        }
    }

    public static final @NonNull Creator<NotificationDetails> CREATOR =
            new Creator<>() {
                @Override
                public NotificationDetails createFromParcel(Parcel in) {
                    return new NotificationDetails(in);
                }

                @Override
                public NotificationDetails[] newArray(int size) {
                    return new NotificationDetails[size];
                }
            };
}
