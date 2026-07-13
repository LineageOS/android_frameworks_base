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

import android.os.Parcel;
import android.os.Parcelable;

/** Boolean setting for UI customization. */
public record BooleanSetting(boolean isAllowed, boolean isEnabled) implements Parcelable {

    public BooleanSetting() {
        this(true, false);
    }

    private BooleanSetting(Parcel parcel) {
        this(parcel.readBoolean(), parcel.readBoolean());
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeBoolean(isAllowed);
        dest.writeBoolean(isEnabled);
    }

    public static final Creator<BooleanSetting> CREATOR =
            new Creator<>() {
                @Override
                public BooleanSetting createFromParcel(Parcel parcel) {
                    return new BooleanSetting(parcel);
                }

                @Override
                public BooleanSetting[] newArray(int size) {
                    return new BooleanSetting[size];
                }
            };
}
