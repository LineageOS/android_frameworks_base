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
 * Filter containing information about inclusion of a set of battery properties. Used to specify
 * which properties a listener is interested in when registering, and to indicate which
 * properties have changed when received in a callback.
 */
// TODO(b/527346548): Add all battery properties that current clients are interested in.
@Hide
@RavenwoodKeepWholeClass
public final class BatteryStateFilter {

    private final int mFlags;

    BatteryStateFilter(Builder builder) {
        this.mFlags = builder.mFlags;
    }

    /**
     * Returns the bitwise OR combination of the {@link BatteryStateFlags} representing the
     * configured properties.
     */
    int getFlags() {
        return mFlags;
    }

    /**
     * Returns whether the battery level is included in this filter.
     * <p>
     * When used in a registration request, this indicates that the client is interested in
     * receiving battery level updates. When received in a callback event, this indicates that the
     * battery level has changed and is included in the accompanying {@link BatteryState}.
     *
     * @return {@code true} if the battery level is included; {@code false} otherwise
     */
    public boolean isBatteryLevelIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_BATTERY_LEVEL) != 0;
    }

    /**
     * Returns whether the battery status is included in this filter.
     * <p>
     * When used in a registration request, this indicates that the client is interested in
     * receiving battery status updates. When received in a callback event, this indicates that the
     * battery status has changed and is included in the accompanying {@link BatteryState}.
     *
     * @return {@code true} if the battery status is included; {@code false} otherwise
     */
    public boolean isBatteryStatusIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_BATTERY_STATUS) != 0;
    }

    /**
     * Returns whether the plugged in state is included in these properties.
     *
     * @return {@code true} if the plugged in state is included; {@code false} otherwise
     */
    public boolean isPluggedInIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_PLUGGED_IN) != 0;
    }

    /**
     * Returns whether the battery defender active state is included in these properties.
     *
     * @return {@code true} if the battery defender active state is included;
     *         {@code false} otherwise
     */
    public boolean isBatteryDefenderActiveIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE) != 0;
    }

    /**
     * Returns whether the incompatible charging state is included in these properties.
     *
     * @return {@code true} if the incompatible charging state is included; {@code false} otherwise
     */
    public boolean isIncompatibleChargingIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING) != 0;
    }

    /**
     * Returns whether the power save state is included in these properties.
     *
     * @return {@code true} if the power save state is included; {@code false} otherwise
     */
    public boolean isPowerSaveIncluded() {
        return (mFlags & BatteryStateFlags.FLAG_POWER_SAVE) != 0;
    }

    /**
     * Builder for {@link BatteryStateFilter}.
     */
    @Hide
    public static final class Builder {
        private int mFlags = 0;

        /**
         * Builds and returns the {@link BatteryStateFilter} instance.
         *
         * @return the built {@link BatteryStateFilter} instance
         */
        public @NonNull BatteryStateFilter build() {
            return new BatteryStateFilter(this);
        }

        /**
         * Sets whether the battery level is included in the filter.
         *
         * @param included {@code true} if the battery level should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryLevelIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_BATTERY_LEVEL)
                    : (mFlags & ~BatteryStateFlags.FLAG_BATTERY_LEVEL);
            return this;
        }

        /**
         * Sets whether the battery status is included in the filter.
         *
         * @param included {@code true} if the battery status should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryStatusIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_BATTERY_STATUS)
                    : (mFlags & ~BatteryStateFlags.FLAG_BATTERY_STATUS);
            return this;
        }

        /**
         * Sets whether the plugged in state is included in the properties.
         *
         * @param included {@code true} if the plugged in state should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPluggedInIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_PLUGGED_IN)
                    : (mFlags & ~BatteryStateFlags.FLAG_PLUGGED_IN);
            return this;
        }

        /**
         * Sets whether the battery defender active state is included in the properties.
         *
         * @param included {@code true} if the battery defender active state should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setBatteryDefenderActiveIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE)
                    : (mFlags & ~BatteryStateFlags.FLAG_BATTERY_DEFENDER_ACTIVE);
            return this;
        }

        /**
         * Sets whether the incompatible charging state is included in the properties.
         *
         * @param included {@code true} if the incompatible charging state should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setIncompatibleChargingIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING)
                    : (mFlags & ~BatteryStateFlags.FLAG_INCOMPATIBLE_CHARGING);
            return this;
        }

        /**
         * Sets whether the power save state is included in the properties.
         *
         * @param included {@code true} if the power save state should be included;
         *                 {@code false} otherwise
         * @return this {@link Builder} instance
         */
        public @NonNull Builder setPowerSaveIncluded(boolean included) {
            mFlags = included
                    ? (mFlags | BatteryStateFlags.FLAG_POWER_SAVE)
                    : (mFlags & ~BatteryStateFlags.FLAG_POWER_SAVE);
            return this;
        }
    }
}
