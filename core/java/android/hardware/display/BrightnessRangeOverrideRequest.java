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

package android.hardware.display;

import static com.android.internal.util.Preconditions.checkArgument;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * A request to override the range of display brightness.
 *
 * <p>The range can be specified in any supported {@link DisplayManager.BrightnessUnit}. The range
 * is inclusive and can be open on either side.
 *
 * <p>More details at {@link DisplayManager#setBrightnessRangeOverride}.
 */
@Hide
public final class BrightnessRangeOverrideRequest implements Parcelable {

    /** A value indicating the brightness field is unset. */
    public static final float BRIGHTNESS_UNSET = -1.0f;

    /** A value indicating the animation duration field is unset. */
    public static final long ANIMATION_DURATION_UNSET = -1L;

    /** Brightness override is requested without any specific reason. */
    public static final int REASON_NONE = 0;

    /** Brightness override is requested for user authentication. */
    public static final int REASON_USER_AUTHENTICATION = 1;

    /** Brightness override is requested by ADB shell. */
    public static final int REASON_SHELL_REQUEST = 2;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"REASON_"}, value = {
            REASON_NONE,
            REASON_USER_AUTHENTICATION,
            REASON_SHELL_REQUEST,
    })
    public @interface Reason {}

    @Reason private final int mReason;
    private final float mMinBrightness;
    private final float mMaxBrightness;
    @DisplayManager.BrightnessUnit private final int mBrightnessUnit;
    private final long mAnimationDurationMillis;

    private BrightnessRangeOverrideRequest(int reason, float minBrightness, float maxBrightness,
            int brightnessUnit, long animationDurationMillis) {
        mReason = reason;
        mMinBrightness = minBrightness;
        mMaxBrightness = maxBrightness;
        mBrightnessUnit = brightnessUnit;
        mAnimationDurationMillis = animationDurationMillis;
    }

    /** Returns the reason for requesting a brightness range override. */
    @Reason
    public int getReason() {
        return mReason;
    }

    /**
     * Returns the minimum brightness value, or {@link #BRIGHTNESS_UNSET} if unset.
     *
     * <p>The display brightness will not be allowed below this threshold while this override is
     * active, but will remain unchanged if already above this value.
     *
     * <p>This value is still subject to the device's maximum brightness values set by
     * other system components (e.g. lux level, thermal throttling, etc), so it'll be ignored if the
     * value is higher than the max allowed brightness.
     */
    public float getMinBrightness() {
        return mMinBrightness;
    }

    /**
     * Returns the maximum brightness value for the override, or {@link #BRIGHTNESS_UNSET} if unset.
     *
     * <p>The display brightness will not be allowed above this threshold while this override is
     * active, but will remain unchanged if already below this value.
     *
     * <p>This value is still subject to the device's minimum brightness values set by
     * other system components (e.g. lux level, thermal throttling, etc), so it'll be ignored if the
     * value is lower than the min allowed brightness.
     */
    public float getMaxBrightness() {
        return mMaxBrightness;
    }

    /** Returns the unit of the brightness values. */
    @DisplayManager.BrightnessUnit
    public int getBrightnessUnit() {
        return mBrightnessUnit;
    }

    /**
     * Returns the duration of the brightness animation in milliseconds, or
     * {@link #ANIMATION_DURATION_UNSET} if unset.
     *
     * <p>This duration will be applied once when this override is set, and only if the display
     * brightness changes due to this range override. If this request is unsetting the brightness
     * range limits then the duration will also be applied only once if the brightness changes back
     * to values outside the previous range.
     */
    public long getAnimationDurationMillis() {
        return mAnimationDurationMillis;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof BrightnessRangeOverrideRequest that)) {
            return false;
        }
        return mReason == that.mReason
                && Float.compare(mMinBrightness, that.mMinBrightness) == 0
                && Float.compare(mMaxBrightness, that.mMaxBrightness) == 0
                && mBrightnessUnit == that.mBrightnessUnit
                && mAnimationDurationMillis == that.mAnimationDurationMillis;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mReason, mMinBrightness, mMaxBrightness, mBrightnessUnit,
                mAnimationDurationMillis);
    }

    public static final @NonNull Creator<BrightnessRangeOverrideRequest> CREATOR = new Creator<>() {
        public BrightnessRangeOverrideRequest createFromParcel(Parcel in) {
            return new BrightnessRangeOverrideRequest(in.readInt(), in.readFloat(), in.readFloat(),
                    in.readInt(), in.readLong());
        }

        public BrightnessRangeOverrideRequest[] newArray(int size) {
            return new BrightnessRangeOverrideRequest[size];
        }
    };

    @Override
    public void writeToParcel(Parcel out, int flags) {
        out.writeInt(mReason);
        out.writeFloat(mMinBrightness);
        out.writeFloat(mMaxBrightness);
        out.writeInt(mBrightnessUnit);
        out.writeLong(mAnimationDurationMillis);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public String toString() {
        return "BrightnessRangeOverrideRequest{mReason=" + reasonToString(mReason)
                + ", mMinBrightness=" + mMinBrightness
                + ", mMaxBrightness=" + mMaxBrightness
                + ", mBrightnessUnit=" + DisplayManager.brightnessUnitToString(mBrightnessUnit)
                + ", mAnimationDurationMillis=" + mAnimationDurationMillis
                + '}';
    }

    public static String reasonToString(@Reason int reason) {
        return switch (reason) {
            case REASON_NONE -> "none";
            case REASON_USER_AUTHENTICATION -> "user_authentication";
            case REASON_SHELL_REQUEST -> "shell_request";
            default -> Integer.toString(reason);
        };
    }

    /**
     * A builder for {@link BrightnessRangeOverrideRequest}.
     */
    public static final class Builder {
        private final int mReason;
        private float mMinBrightness = BRIGHTNESS_UNSET;
        private float mMaxBrightness = BRIGHTNESS_UNSET;
        private int mBrightnessUnit = DisplayManager.BRIGHTNESS_UNIT_RAW;
        private long mAnimationDurationMillis = ANIMATION_DURATION_UNSET;

        public Builder(@Reason int reason) {
            mReason = reason;
        }

        /**
         * Sets the minimum brightness value for the override.
         *
         * @see BrightnessRangeOverrideRequest#getMinBrightness()
         */
        public Builder setMinBrightness(float minBrightness) {
            mMinBrightness = minBrightness;
            return this;
        }

        /**
         * Sets the maximum brightness value for the override.
         *
         * @see BrightnessRangeOverrideRequest#getMaxBrightness()
         */
        public Builder setMaxBrightness(float maxBrightness) {
            mMaxBrightness = maxBrightness;
            return this;
        }

        /**
         * Sets the unit of the brightness values.
         *
         * @see BrightnessRangeOverrideRequest#getBrightnessUnit()
         */
        public Builder setBrightnessUnit(@DisplayManager.BrightnessUnit int brightnessUnit) {
            mBrightnessUnit = brightnessUnit;
            return this;
        }

        /**
         * Sets the duration of the brightness animation in milliseconds.
         *
         * @see BrightnessRangeOverrideRequest#getAnimationDurationMillis()
         */
        public Builder setAnimationDurationMillis(long animationDurationMillis) {
            mAnimationDurationMillis = animationDurationMillis;
            return this;
        }

        public BrightnessRangeOverrideRequest build() {
            checkArgument(mAnimationDurationMillis == ANIMATION_DURATION_UNSET
                            || mAnimationDurationMillis > 0,
                    "Brightness animation duration must be positive");
            checkArgument(mMinBrightness == BRIGHTNESS_UNSET || mMaxBrightness == BRIGHTNESS_UNSET
                            || mMaxBrightness >= mMinBrightness,
                    "Brightness range must have minBrightness <= maxBrightness");
            return new BrightnessRangeOverrideRequest(mReason, mMinBrightness, mMaxBrightness,
                    mBrightnessUnit, mAnimationDurationMillis);
        }
    }
}
