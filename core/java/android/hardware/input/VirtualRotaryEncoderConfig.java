/*
 * Copyright (C) 2024 The Android Open Source Project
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

/**
 * Configuration for creating a virtual rotary encoder.
 *
 * @see android.companion.virtual.VirtualDeviceManager.VirtualDevice#createVirtualRotaryEncoder
 */
@SystemApi
public final class VirtualRotaryEncoderConfig extends VirtualInputDeviceConfig
        implements Parcelable {
    @NonNull
    public static final Creator<VirtualRotaryEncoderConfig> CREATOR = new Creator<>() {
        @Override
        public VirtualRotaryEncoderConfig createFromParcel(Parcel in) {
            BaseVirtualInputDeviceConfig baseConfig =
                    BaseVirtualInputDeviceConfig.CREATOR.createFromParcel(in);
            return new VirtualRotaryEncoderConfig(baseConfig);
        }

        @Override
        public VirtualRotaryEncoderConfig[] newArray(int size) {
            return new VirtualRotaryEncoderConfig[size];
        }
    };

    @Hide
    public VirtualRotaryEncoderConfig(@NonNull BaseVirtualInputDeviceConfig baseConfig) {
        // Pass the base configuration to the parent class
        super(baseConfig);
        checkForAssociatedDisplay();
    }

    private VirtualRotaryEncoderConfig(@NonNull VirtualRotaryEncoderConfig.Builder builder) {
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
     * Builder for creating a {@link VirtualRotaryEncoderConfig}.
     */
    public static final class Builder extends VirtualInputDeviceConfig.Builder<Builder> {
        /**
         * Builds the {@link VirtualRotaryEncoderConfig} instance.
         */
        @NonNull
        public VirtualRotaryEncoderConfig build() {
            return new VirtualRotaryEncoderConfig(this);
        }
    }
}
