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
    private final boolean mPluggedIn;
    private final boolean mBatteryDefenderActive;
    private final boolean mIncompatibleCharging;
    private final boolean mPowerSaveEnabled;


    private BatteryState(Builder builder) {
        this.mBatteryLevel = builder.mBatteryLevel;
        this.mBatteryStatus = builder.mBatteryStatus;
        this.mPluggedIn = builder.mPluggedIn;
        this.mBatteryDefenderActive = builder.mBatteryDefenderActive;
        this.mIncompatibleCharging = builder.mIncompatibleCharging;
        this.mPowerSaveEnabled = builder.mPowerSaveEnabled;

    }

    private BatteryState(@NonNull Parcel in) {
        mBatteryLevel = in.readInt();
        mBatteryStatus = in.readInt();
        mPluggedIn = in.readBoolean();
        mBatteryDefenderActive = in.readBoolean();
        mIncompatibleCharging = in.readBoolean();
        mPowerSaveEnabled = in.readBoolean();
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

    /**
     * Returns whether the device is plugged in.
     *
     * @return {@code true} if the device is plugged in; {@code false} otherwise
     */
    public boolean isPluggedIn() {
        return mPluggedIn;
    }

    /**
     * Returns whether the battery defender is active.
     *
     * @return {@code true} if the battery defender is active; {@code false} otherwise
     */
    public boolean isBatteryDefenderActive() {
        return mBatteryDefenderActive;
    }

    /**
     * Returns whether incompatible charging is active.
     *
     * @return {@code true} if incompatible charging is active; {@code false} otherwise
     */
    public boolean isIncompatibleCharging() {
        return mIncompatibleCharging;
    }

    /**
     * Returns whether power save mode is active.
     *
     * @return {@code true} if power save mode is active; {@code false} otherwise
     */
    public boolean isPowerSaveEnabled() {
        return mPowerSaveEnabled;
    }


    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mBatteryLevel);
        dest.writeInt(mBatteryStatus);
        dest.writeBoolean(mPluggedIn);
        dest.writeBoolean(mBatteryDefenderActive);
        dest.writeBoolean(mIncompatibleCharging);
        dest.writeBoolean(mPowerSaveEnabled);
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
        private boolean mPluggedIn;
        private boolean mBatteryDefenderActive;
        private boolean mIncompatibleCharging;
        private boolean mPowerSaveEnabled;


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
         * Sets whether the device is plugged in.
         *
         * @param pluggedIn {@code true} if the device is plugged in; {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPluggedIn(boolean pluggedIn) {
            mPluggedIn = pluggedIn;
            return this;
        }

        /**
         * Sets whether the battery defender is active.
         *
         * @param batteryDefenderActive {@code true} if battery defender is active;
         *                              {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryDefenderActive(boolean batteryDefenderActive) {
            mBatteryDefenderActive = batteryDefenderActive;
            return this;
        }

        /**
         * Sets whether incompatible charging is active.
         *
         * @param incompatibleCharging {@code true} if incompatible charging is active;
         *                             {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setIncompatibleCharging(boolean incompatibleCharging) {
            mIncompatibleCharging = incompatibleCharging;
            return this;
        }

        /**
         * Sets whether power save mode is active.
         *
         * @param powerSaveEnabled {@code true} if power save mode is active;
         *                         {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPowerSaveEnabled(boolean powerSaveEnabled) {
            mPowerSaveEnabled = powerSaveEnabled;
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
