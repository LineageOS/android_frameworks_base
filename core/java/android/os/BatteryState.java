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

package android.os;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/**
 * Representation of the battery state (containing the actual values of battery properties).
 */
// TODO(b/527346548): Add all battery properties that current clients are interested in.
@Hide
@RavenwoodKeepWholeClass
public final class BatteryState implements Parcelable {

    private final int mBatteryLevel;
    private final int mBatteryStatus;

    private BatteryState(Builder builder) {
        this.mBatteryLevel = builder.mBatteryLevel;
        this.mBatteryStatus = builder.mBatteryStatus;
    }

    private BatteryState(@NonNull Parcel in) {
        mBatteryLevel = in.readInt();
        mBatteryStatus = in.readInt();
    }

    /**
     * Returns the current battery level.
     *
     * @return the battery level as a percentage (0 to 100)
     */
    public int getBatteryLevel() {
        return mBatteryLevel;
    }

    /**
     * Returns the current battery status.
     *
     * @return the battery status, which is one of the {@code BATTERY_STATUS_*} constants
     *         defined in {@link BatteryManager}
     */
    public int getBatteryStatus() {
        return mBatteryStatus;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mBatteryLevel);
        dest.writeInt(mBatteryStatus);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Creator<BatteryState> CREATOR = new Creator<BatteryState>() {
        @Override
        public BatteryState createFromParcel(Parcel in) {
            return new BatteryState(in);
        }

        @Override
        public BatteryState[] newArray(int size) {
            return new BatteryState[size];
        }
    };

    /**
     * Builder for {@link BatteryState}.
     */
    @Hide
    public static final class Builder {
        private int mBatteryLevel;
        private int mBatteryStatus;

        /**
         * Sets the battery level.
         *
         * @param batteryLevel the battery level as a percentage (0 to 100)
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryLevel(int batteryLevel) {
            mBatteryLevel = batteryLevel;
            return this;
        }

        /**
         * Sets the battery status.
         *
         * @param batteryStatus the battery status, which must be one of the
         *                      {@code BATTERY_STATUS_*} constants in {@link BatteryManager}
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryStatus(int batteryStatus) {
            mBatteryStatus = batteryStatus;
            return this;
        }

        /**
         * Builds and returns the {@link BatteryState} instance.
         *
         * @return the built {@link BatteryState} instance
         */
        public @NonNull BatteryState build() {
            return new BatteryState(this);
        }
    }
}
