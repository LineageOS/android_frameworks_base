/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.hardware.input;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/**
 * Configurations to create virtual mouse.
 */
@SystemApi
@RavenwoodKeepWholeClass
public final class VirtualMouseConfig extends VirtualInputDeviceConfig implements Parcelable {
    @NonNull
    public static final Creator<VirtualMouseConfig> CREATOR = new Creator<>() {
        @Override
        public VirtualMouseConfig createFromParcel(Parcel in) {
            BaseVirtualInputDeviceConfig baseConfig =
                    BaseVirtualInputDeviceConfig.CREATOR.createFromParcel(in);
            return new VirtualMouseConfig(baseConfig);
        }

        @Override
        public VirtualMouseConfig[] newArray(int size) {
            return new VirtualMouseConfig[size];
        }
    };

    @Hide
    public VirtualMouseConfig(@NonNull BaseVirtualInputDeviceConfig baseConfig) {
        // Pass the base configuration to the parent class
        super(baseConfig);
        checkForAssociatedDisplay();
    }

    private VirtualMouseConfig(@NonNull Builder builder) {
        super(builder);
        checkForAssociatedDisplay();
    }

    @Hide
    @NonNull
    public BaseVirtualInputDeviceConfig getAidlConfig() {
        return mBaseAidlConfig;
    }

    @Override
    public int describeContents() {
        return getAidlConfig().describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        getAidlConfig().writeToParcel(dest, flags);
    }

    /**
     * Builder for creating a {@link VirtualMouseConfig}.
     */
    public static final class Builder extends VirtualInputDeviceConfig.Builder<Builder> {

        /**
         * Builds the {@link VirtualMouseConfig} instance.
         */
        @NonNull
        public VirtualMouseConfig build() {
            return new VirtualMouseConfig(this);
        }
    }
}
