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
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Configurations to create virtual navigation touchpad.
 */
@SystemApi
public final class VirtualNavigationTouchpadConfig extends VirtualInputDeviceConfig
        implements Parcelable {

    @NonNull
    private final BaseVirtualTouchDeviceConfig mTouchConfig;

    private VirtualNavigationTouchpadConfig(@NonNull BaseVirtualTouchDeviceConfig touchConfig) {
        // Pass the base configuration to the parent class
        super(Objects.requireNonNull(touchConfig.baseConfig,
                "Missing baseConfig in AIDL structural payload"));
        mTouchConfig = touchConfig;
        checkForAssociatedDisplay();
    }

    private VirtualNavigationTouchpadConfig(@NonNull Builder builder) {
        super(builder);
        checkForAssociatedDisplay();
        mTouchConfig = new BaseVirtualTouchDeviceConfig();
        mTouchConfig.baseConfig = this.mBaseAidlConfig;

        mTouchConfig.height = builder.mHeight;
        mTouchConfig.width = builder.mWidth;
    }

    /** Returns the touchpad height. */
    @IntRange(from = 1) public int getHeight() {
        return mTouchConfig.height;
    }

    /** Returns the touchpad width. */
    @IntRange(from = 1) public int getWidth() {
        return mTouchConfig.width;
    }

    @Hide
    @NonNull
    public BaseVirtualTouchDeviceConfig getAidlConfig() {
        return mTouchConfig;
    }

    @Override
    public int describeContents() {
        return mTouchConfig.describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        mTouchConfig.writeToParcel(dest, flags);
    }

    @Override
    @NonNull
    String additionalFieldsToString() {
        return " width=" + getWidth() + " height=" + getHeight();
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (!(o instanceof VirtualNavigationTouchpadConfig that)) return false;
        return Objects.equals(mTouchConfig, that.mTouchConfig);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mTouchConfig);
    }

    @NonNull
    public static final Creator<VirtualNavigationTouchpadConfig> CREATOR = new Creator<>() {
        @Override
        public VirtualNavigationTouchpadConfig createFromParcel(Parcel in) {
            BaseVirtualTouchDeviceConfig touchConfig =
                    BaseVirtualTouchDeviceConfig.CREATOR.createFromParcel(in);
            return new VirtualNavigationTouchpadConfig(touchConfig);
        }

        @Override
        public VirtualNavigationTouchpadConfig[] newArray(int size) {
            return new VirtualNavigationTouchpadConfig[size];
        }
    };

    /**
     * Builder for creating a {@link VirtualNavigationTouchpadConfig}.
     */
    public static final class Builder extends VirtualInputDeviceConfig.Builder<Builder> {
        private final int mHeight;
        private final int mWidth;

        /**
         * Creates a new instance for the given dimensions of the {@link VirtualNavigationTouchpad}.
         *
         * @param touchpadWidth The width of the touchpad.
         * @param touchpadHeight The height of the touchpad.
         */
        public Builder(@IntRange(from = 1) int touchpadWidth,
                @IntRange(from = 1) int touchpadHeight) {
            if (touchpadHeight <= 0 || touchpadWidth <= 0) {
                throw new IllegalArgumentException(
                        "Cannot create a virtual navigation touchpad, touchpad dimensions must be "
                                + "positive. Got: (" + touchpadHeight + ", "
                                + touchpadWidth + ")");
            }
            mHeight = touchpadHeight;
            mWidth = touchpadWidth;
        }

        /**
         * Builds the {@link VirtualNavigationTouchpadConfig} instance.
         */
        @NonNull
        public VirtualNavigationTouchpadConfig build() {
            return new VirtualNavigationTouchpadConfig(this);
        }
    }
}
