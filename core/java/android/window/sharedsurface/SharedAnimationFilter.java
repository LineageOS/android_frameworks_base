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
package android.window.sharedsurface;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Allows a SharedAnimationProvider to declare that it can provide a shared surface when a
 * transition occurs with predefined condition.
 *
 * @hide
 */
@FlaggedApi(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
public final class SharedAnimationFilter implements Parcelable {
    final ComponentName mComponent;
    final String mPackageName;
    final IBinder mLaunchCookie;
    final int mUserId;

    private SharedAnimationFilter(Parcel in) {
        mComponent = in.readTypedObject(ComponentName.CREATOR);
        mPackageName = in.readString8();
        mLaunchCookie = in.readStrongBinder();
        mUserId = in.readInt();
    }

    public SharedAnimationFilter(@Nullable ComponentName activity,
            @Nullable IBinder launchCookie, int userId) {
        mComponent = activity;
        mPackageName = null;
        mLaunchCookie = launchCookie;
        mUserId = userId;
    }

    public SharedAnimationFilter(@NonNull String packageName,
            @Nullable IBinder launchCookie, int userId) {
        mComponent = null;
        mPackageName = packageName;
        mLaunchCookie = launchCookie;
        mUserId = userId;
    }

    public @Nullable ComponentName getComponentName() {
        return mComponent;
    }

    public @Nullable String getPackageName() {
        return mPackageName;
    }

    public @Nullable IBinder getLaunchCookie() {
        return mLaunchCookie;
    }

    public int getUserId() {
        return mUserId;
    }

    public static final @NonNull Creator<SharedAnimationFilter> CREATOR =
            new Creator<SharedAnimationFilter>() {
                @Override
                public SharedAnimationFilter createFromParcel(Parcel in) {
                    return new SharedAnimationFilter(in);
                }

                @Override
                public SharedAnimationFilter[] newArray(int size) {
                    return new SharedAnimationFilter[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mComponent, flags);
        dest.writeString8(mPackageName);
        dest.writeStrongBinder(mLaunchCookie);
        dest.writeInt(mUserId);
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj instanceof SharedAnimationFilter other) {
            return Objects.equals(mComponent, other.mComponent)
                    && Objects.equals(mPackageName, other.mPackageName)
                    && Objects.equals(mLaunchCookie, other.mLaunchCookie)
                    && mUserId == other.mUserId;
        } else {
            return false;
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(mComponent, mPackageName, mLaunchCookie, mUserId);
    }

    @Override
    public String toString() {
        return "SharedAnimationFilter{"
                + " userId=" + mUserId
                + " topActivity=" + mComponent
                + " packageName=" + mPackageName
                + " launchCookie=" + mLaunchCookie
                + "}";
    }
}
