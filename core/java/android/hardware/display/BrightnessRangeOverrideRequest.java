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

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import android.os.PowerManager;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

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

    /** Brightness override is requested without any specific reason. */
    public static final int REASON_NONE = 0;

    /** Brightness override is requested for user authentication. */
    public static final int REASON_USER_AUTHENTICATION = 1;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"REASON_"}, value = {
            REASON_NONE,
            REASON_USER_AUTHENTICATION,
    })
    public @interface Reason {}

    @Reason private final int mReason;
    private final float mMinBrightness;
    private final float mMaxBrightness;
    @DisplayManager.BrightnessUnit private final int mBrightnessUnit;

    private BrightnessRangeOverrideRequest(int reason, float minBrightness, float maxBrightness,
            int brightnessUnit) {
        mReason = reason;
        mMinBrightness = minBrightness;
        mMaxBrightness = maxBrightness;
        mBrightnessUnit = brightnessUnit;
    }

    @Reason
    public int getReason() {
        return mReason;
    }

    public float getMinBrightness() {
        return mMinBrightness;
    }

    public float getMaxBrightness() {
        return mMaxBrightness;
    }

    @DisplayManager.BrightnessUnit
    public int getBrightnessUnit() {
        return mBrightnessUnit;
    }

    public static final @NonNull Creator<BrightnessRangeOverrideRequest> CREATOR = new Creator<>() {
        public BrightnessRangeOverrideRequest createFromParcel(Parcel in) {
            return new BrightnessRangeOverrideRequest(in.readInt(), in.readFloat(), in.readFloat(),
                    in.readInt());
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
                + '}';
    }

    public static String reasonToString(@Reason int reason) {
        return switch (reason) {
            case REASON_NONE -> "none";
            case REASON_USER_AUTHENTICATION -> "user_authentication";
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

        public Builder(@Reason int reason) {
            mReason = reason;
        }

        public Builder setMinBrightness(float minBrightness) {
            mMinBrightness = minBrightness;
            return this;
        }

        public Builder setMaxBrightness(float maxBrightness) {
            mMaxBrightness = maxBrightness;
            return this;
        }

        public Builder setBrightnessUnit(@DisplayManager.BrightnessUnit int brightnessUnit) {
            mBrightnessUnit = brightnessUnit;
            return this;
        }

        public BrightnessRangeOverrideRequest build() {
            return new BrightnessRangeOverrideRequest(mReason, mMinBrightness, mMaxBrightness,
                    mBrightnessUnit);
        }
    }
}
