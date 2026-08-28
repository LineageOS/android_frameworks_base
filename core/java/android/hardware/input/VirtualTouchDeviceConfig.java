/*
 * Copyright 2023 The Android Open Source Project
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
import android.os.Parcel;

import java.util.Objects;

/**
 * Configurations to create a virtual touch-based device.
 */
@Hide
abstract class VirtualTouchDeviceConfig extends VirtualInputDeviceConfig {

    private final BaseVirtualTouchDeviceConfig mBaseTouchConfig;

    VirtualTouchDeviceConfig(@NonNull BaseVirtualTouchDeviceConfig baseConfig) {
        super(Objects.requireNonNull(baseConfig.baseConfig,
                "Missing baseConfig in AIDL structural payload"));
        mBaseTouchConfig = baseConfig;
        checkForAssociatedDisplay();
    }

    VirtualTouchDeviceConfig(@NonNull Builder<? extends Builder<?>> builder) {
        super(builder);
        checkForAssociatedDisplay();

        mBaseTouchConfig = new BaseVirtualTouchDeviceConfig();
        mBaseTouchConfig.baseConfig = this.mBaseAidlConfig;
        mBaseTouchConfig.height = builder.mHeight;
        mBaseTouchConfig.width = builder.mWidth;
    }

    /** Returns the touch device width. */
    public int getWidth() {
        return mBaseTouchConfig.width;
    }

    /** Returns the touch device height. */
    public int getHeight() {
        return mBaseTouchConfig.height;
    }

    @Hide
    @NonNull
    public BaseVirtualTouchDeviceConfig getAidlConfig() {
        return mBaseTouchConfig;
    }

    @Override
    void writeToParcel(@NonNull Parcel dest, int flags) {
        mBaseTouchConfig.writeToParcel(dest, flags);
    }

    @Override
    @NonNull
    String additionalFieldsToString() {
        return " width=" + getWidth() + " height=" + getHeight();
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof VirtualTouchDeviceConfig that)) {
            return false;
        }
        return Objects.equals(mBaseTouchConfig, that.mBaseTouchConfig);
    }
    @Override
    public int hashCode() {
        return Objects.hashCode(mBaseTouchConfig);
    }

    /**
     * Builder for creating a {@link VirtualTouchDeviceConfig}.
     *
     * @param <T> The subclass to be built.
     */
    abstract static class Builder<T extends Builder<T>>
            extends VirtualInputDeviceConfig.Builder<T> {

        private final int mWidth;
        private final int mHeight;

        /**
         * Creates a new instance for the given dimensions of the touch device.
         *
         * <p>The dimensions are not pixels but in the screen's raw coordinate space. They do
         * not necessarily have to correspond to the display size or aspect ratio. In this case the
         * framework will handle the scaling appropriately.
         *
         * @param touchDeviceWidth The width of the touch device.
         * @param touchDeviceHeight The height of the touch device.
         */
        Builder(@IntRange(from = 1) int touchDeviceWidth,
                @IntRange(from = 1) int touchDeviceHeight) {
            if (touchDeviceHeight <= 0 || touchDeviceWidth <= 0) {
                throw new IllegalArgumentException(
                        "Cannot create a virtual touch-based device, dimensions must be "
                                + "positive. Got: (" + touchDeviceHeight + ", "
                                + touchDeviceWidth + ")");
            }
            mHeight = touchDeviceHeight;
            mWidth = touchDeviceWidth;
        }
    }
}
