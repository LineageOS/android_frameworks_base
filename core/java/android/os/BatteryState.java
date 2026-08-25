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

    private final int mPropertiesFilter;
    private final int mBatteryLevel;
    private final int mBatteryStatus;
    private final boolean mPluggedIn;
    private final @BatteryManager.BatteryPluggedType int mPluggedType;
    private final boolean mBatteryDefenderActive;
    private final boolean mIncompatibleCharging;
    private final boolean mPowerSaveEnabled;
    private final boolean mExtremePowerSaveEnabled;
    private final boolean mStateUnknown;
    private final boolean mShowBatteryPercentSettingEnabled;
    private final long mBatteryTimeRemainingEstimateMillis;

    private BatteryState(Builder builder) {
        this.mPropertiesFilter = builder.mPropertiesFilter;
        this.mBatteryLevel = builder.mBatteryLevel;
        this.mBatteryStatus = builder.mBatteryStatus;
        this.mPluggedIn = builder.mPluggedIn;
        this.mPluggedType = builder.mPluggedType;
        this.mBatteryDefenderActive = builder.mBatteryDefenderActive;
        this.mIncompatibleCharging = builder.mIncompatibleCharging;
        this.mPowerSaveEnabled = builder.mPowerSaveEnabled;
        this.mExtremePowerSaveEnabled = builder.mExtremePowerSaveEnabled;
        this.mStateUnknown = builder.mStateUnknown;
        this.mShowBatteryPercentSettingEnabled = builder.mShowBatteryPercentSettingEnabled;
        this.mBatteryTimeRemainingEstimateMillis = builder.mBatteryTimeRemainingEstimateMillis;
    }

    private BatteryState(@NonNull Parcel in) {
        mPropertiesFilter = in.readInt();
        mBatteryLevel = in.readInt();
        mBatteryStatus = in.readInt();
        mPluggedIn = in.readBoolean();
        mPluggedType = in.readInt();
        mBatteryDefenderActive = in.readBoolean();
        mIncompatibleCharging = in.readBoolean();
        mPowerSaveEnabled = in.readBoolean();
        mExtremePowerSaveEnabled = in.readBoolean();
        mStateUnknown = in.readBoolean();
        mShowBatteryPercentSettingEnabled = in.readBoolean();
        mBatteryTimeRemainingEstimateMillis = in.readLong();
    }

    /**
     * Returns whether the specified battery property is included in this battery state.
     *
     * @param propertyFlag one of the {@code FLAG_*} constants defined in {@link BatteryStateFlags}
     * @return {@code true} if the property is included; {@code false} otherwise
     */
    public boolean hasProperty(int propertyFlag) {
        return (mPropertiesFilter & propertyFlag) != 0;
    }

    /**
     * Returns the bitmask of all battery properties included in this battery state.
     *
     * @return bitmask of included property flags
     */
    public int getPropertiesFilter() {
        return mPropertiesFilter;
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

    /**
     * Returns whether extreme power save mode is enabled.
     *
     * @return {@code true} if extreme power save mode is enabled; {@code false} otherwise
     */
    public boolean isExtremePowerSaveEnabled() {
        return mExtremePowerSaveEnabled;
    }

    /**
     * Returns whether the battery state is unknown, meaning that the battery cannot be detected.
     *
     * @return {@code true} if the battery state is unknown; {@code false} otherwise
     */
    public boolean isStateUnknown() {
        return mStateUnknown;
    }

    /**
     * Returns whether the show battery percent setting is enabled.
     *
     * @return {@code true} if the show battery percent setting is enabled; {@code false} otherwise
     */
    public boolean isShowBatteryPercentSettingEnabled() {
        return mShowBatteryPercentSettingEnabled;
    }

    /**
     * Returns the battery time remaining estimate in milliseconds.
     *
     * @return the battery time remaining estimate in milliseconds, or a negative value if not
     *         available
     */
    public long getBatteryTimeRemainingEstimateMillis() {
        return mBatteryTimeRemainingEstimateMillis;
    }

    /**
     * Returns the plugged type of the device.
     *
     * @return the plugged type, which is one of the {@code BATTERY_PLUGGED_*} constants
     *         defined in {@link BatteryManager}
     */
    public @BatteryManager.BatteryPluggedType int getPluggedType() {
        return mPluggedType;
    }


    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mPropertiesFilter);
        dest.writeInt(mBatteryLevel);
        dest.writeInt(mBatteryStatus);
        dest.writeBoolean(mPluggedIn);
        dest.writeInt(mPluggedType);
        dest.writeBoolean(mBatteryDefenderActive);
        dest.writeBoolean(mIncompatibleCharging);
        dest.writeBoolean(mPowerSaveEnabled);
        dest.writeBoolean(mExtremePowerSaveEnabled);
        dest.writeBoolean(mStateUnknown);
        dest.writeBoolean(mShowBatteryPercentSettingEnabled);
        dest.writeLong(mBatteryTimeRemainingEstimateMillis);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BatteryState that = (BatteryState) o;
        return mPropertiesFilter == that.mPropertiesFilter
                && mBatteryLevel == that.mBatteryLevel
                && mBatteryStatus == that.mBatteryStatus
                && mPluggedIn == that.mPluggedIn
                && mPluggedType == that.mPluggedType
                && mBatteryDefenderActive == that.mBatteryDefenderActive
                && mIncompatibleCharging == that.mIncompatibleCharging
                && mPowerSaveEnabled == that.mPowerSaveEnabled
                && mExtremePowerSaveEnabled == that.mExtremePowerSaveEnabled
                && mStateUnknown == that.mStateUnknown
                && mShowBatteryPercentSettingEnabled == that.mShowBatteryPercentSettingEnabled
                && mBatteryTimeRemainingEstimateMillis == that.mBatteryTimeRemainingEstimateMillis;
    }

    @Override
    public int hashCode() {
        int result = mPropertiesFilter;
        result = 31 * result + mBatteryLevel;
        result = 31 * result + mBatteryStatus;
        result = 31 * result + (mPluggedIn ? 1 : 0);
        result = 31 * result + mPluggedType;
        result = 31 * result + (mBatteryDefenderActive ? 1 : 0);
        result = 31 * result + (mIncompatibleCharging ? 1 : 0);
        result = 31 * result + (mPowerSaveEnabled ? 1 : 0);
        result = 31 * result + (mExtremePowerSaveEnabled ? 1 : 0);
        result = 31 * result + (mStateUnknown ? 1 : 0);
        result = 31 * result + (mShowBatteryPercentSettingEnabled ? 1 : 0);
        result = 31 * result + Long.hashCode(mBatteryTimeRemainingEstimateMillis);
        return result;
    }

    public static final @NonNull Parcelable.Creator<BatteryState> CREATOR =
            new Parcelable.Creator<BatteryState>() {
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
        private int mPropertiesFilter;
        private int mBatteryLevel;
        private int mBatteryStatus;
        private boolean mPluggedIn;
        private @BatteryManager.BatteryPluggedType int mPluggedType;
        private boolean mBatteryDefenderActive;
        private boolean mIncompatibleCharging;
        private boolean mPowerSaveEnabled;
        private boolean mExtremePowerSaveEnabled;
        private boolean mStateUnknown;
        private boolean mShowBatteryPercentSettingEnabled;
        private long mBatteryTimeRemainingEstimateMillis;

        /**
         * Sets the bitmask of properties included in this battery state, explicitly overriding
         * any property flags set by previous setter invocations.
         *
         * @param propertiesFilter bitmask of property flags
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPropertiesFilter(int propertiesFilter) {
            mPropertiesFilter = propertiesFilter;
            return this;
        }

        /**
         * Sets the battery level.
         *
         * @param batteryLevel the battery level as a percentage (0 to 100)
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryLevel(int batteryLevel) {
            mBatteryLevel = batteryLevel;
            mPropertiesFilter |= BatteryStateFlags.FLAG_BATTERY_LEVEL;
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
            mPropertiesFilter |= BatteryStateFlags.FLAG_BATTERY_STATUS;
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
            mPropertiesFilter |= BatteryStateFlags.FLAG_PLUGGED_IN;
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
            mPropertiesFilter |= BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE;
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
            mPropertiesFilter |= BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING;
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
            mPropertiesFilter |= BatteryStateFlags.FLAG_POWER_SAVE;
            return this;
        }

        /**
         * Sets whether extreme power save mode is enabled.
         *
         * @param extremePowerSaveEnabled {@code true} if extreme power save mode is enabled;
         *                                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setExtremePowerSaveEnabled(boolean extremePowerSaveEnabled) {
            mExtremePowerSaveEnabled = extremePowerSaveEnabled;
            mPropertiesFilter |= BatteryStateFlags.FLAG_EXTREME_POWER_SAVE;
            return this;
        }

        /**
         * Sets whether the battery state is unknown, meaning that the battery cannot be detected.
         *
         * @param stateUnknown {@code true} if the battery state is unknown; {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setStateUnknown(boolean stateUnknown) {
            mStateUnknown = stateUnknown;
            mPropertiesFilter |= BatteryStateFlags.FLAG_STATE_UNKNOWN;
            return this;
        }

        /**
         * Sets whether the show battery percent setting is enabled.
         *
         * @param showBatteryPercentSettingEnabled {@code true} if the show battery percent
         *                                         setting is enabled;
         *                                         {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setShowBatteryPercentSettingEnabled(
                boolean showBatteryPercentSettingEnabled) {
            mShowBatteryPercentSettingEnabled = showBatteryPercentSettingEnabled;
            mPropertiesFilter |= BatteryStateFlags.FLAG_SHOW_BATTERY_PERCENT_SETTING;
            return this;
        }

        /**
         * Sets the battery time remaining estimate in milliseconds.
         *
         * @param batteryTimeRemainingEstimateMillis the battery time remaining estimate
         *                                           in milliseconds
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryTimeRemainingEstimateMillis(
                long batteryTimeRemainingEstimateMillis) {
            mBatteryTimeRemainingEstimateMillis = batteryTimeRemainingEstimateMillis;
            mPropertiesFilter |= BatteryStateFlags.FLAG_BATTERY_TIME_REMAINING_ESTIMATE;
            return this;
        }

        /**
         * Sets the plugged type of the device.
         *
         * @param pluggedType the plugged type, which must be one of the
         *                    {@code BATTERY_PLUGGED_*} constants in {@link BatteryManager}
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPluggedType(
                @BatteryManager.BatteryPluggedType int pluggedType) {
            mPluggedType = pluggedType;
            mPropertiesFilter |= BatteryStateFlags.FLAG_PLUGGED_TYPE;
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
