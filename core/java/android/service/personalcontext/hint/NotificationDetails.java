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
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.annotation.TestApi;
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
    private final long mPostTimeMillis;
    private final @NonNull String mKey;
    private final @NonNull UserHandle mUser;

    /**
     * Creates a new {@link NotificationDetails}.
     *
     * @param notification the underlying {@link Notification} payload
     * @param packageName the package name of the app that posted the notification
     * @param postTimeMillis the post timestamp of the notification in milliseconds since epoch
     * @param key the unique key that stably identifies the notification
     * @param user the {@link UserHandle} associated with the notification
     */
    @TestApi
    public NotificationDetails(
            @NonNull Notification notification,
            @NonNull String packageName,
            long postTimeMillis,
            @NonNull String key,
            @NonNull android.os.UserHandle user) {
        mNotification = requireNonNull(notification);
        mPackageName = requireNonNull(packageName);
        mPostTimeMillis = postTimeMillis;
        mKey = requireNonNull(key);
        mUser = requireNonNull(user);
    }

    /** Creates a new {@link NotificationDetails} from a {@link StatusBarNotification}. */
    @Hide
    public NotificationDetails(@NonNull StatusBarNotification sbn) {
        requireNonNull(sbn);
        mNotification = requireNonNull(sbn.getNotification());
        mPackageName = requireNonNull(sbn.getPackageName());
        mPostTimeMillis = sbn.getPostTime();
        mKey = requireNonNull(sbn.getKey());
        mUser = requireNonNull(sbn.getUser());
    }

    private NotificationDetails(Parcel in) {
        mNotification = requireNonNull(in.readTypedObject(Notification.CREATOR));
        mPackageName = requireNonNull(in.readString8());
        mPostTimeMillis = in.readLong();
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


    /** Returns the post timestamp of the notification in milliseconds since epoch. */
    public long getPostTimeMillis() {
        return mPostTimeMillis;
    }

    /** Returns the unique key that stably identifies this notification from others in the system */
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
        dest.writeLong(mPostTimeMillis);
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
        return mPostTimeMillis == that.mPostTimeMillis
                && Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mKey, that.mKey)
                && Objects.equals(mUser, that.mUser);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mPostTimeMillis, mKey, mUser);
    }

    @Override
    public String toString() {
        return "NotificationDetails{"
                + "mPackageName='"
                + mPackageName
                + '\''
                + ", mPostTimeMillis="
                + mPostTimeMillis
                + ", mKey='"
                + mKey
                + '\''
                + ", mUser="
                + mUser
                + '}';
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
