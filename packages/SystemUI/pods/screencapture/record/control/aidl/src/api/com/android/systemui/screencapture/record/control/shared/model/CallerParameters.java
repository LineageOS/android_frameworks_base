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

package com.android.systemui.screencapture.record.control.shared.model;

import android.annotation.NonNull;
import android.content.ComponentName;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Parameters for the System UI to use to identify which component called the Media Projection API.
 */
public record CallerParameters(
        @NonNull ComponentName callingComponent,
        @NonNull Integer callingUserId
) implements Parcelable {

    public CallerParameters {
        Objects.requireNonNull(callingComponent, "callingComponent must not be null");
        Objects.requireNonNull(callingUserId, "callingUserId must not be null");
    }

    private CallerParameters(Parcel parcel) {
        this(
                Objects.requireNonNull(
                        parcel.readParcelable(ComponentName.class.getClassLoader(),
                                ComponentName.class)
                ),
                parcel.readInt()
        );
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeParcelable(callingComponent, flags);
        dest.writeInt(callingUserId);
    }

    public static final Creator<CallerParameters> CREATOR =
            new Creator<>() {
                @Override
                public CallerParameters createFromParcel(Parcel parcel) {
                    return new CallerParameters(parcel);
                }

                @Override
                public CallerParameters[] newArray(int size) {
                    return new CallerParameters[size];
                }
            };
}
