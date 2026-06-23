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

package android.telephony.satellite;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.internal.telephony.flags.Flags;

import java.util.Objects;

/**
 * SatelliteEntitlementStatus is used to store the result of the satellite entitlement query.
 */
@FlaggedApi(Flags.FLAG_SATELLITE_UPSELL_26Q4)
public final class SatelliteEntitlementStatus implements Parcelable {
    private final boolean mEnabled;
    private final int mDataMode;
    private final int mVoiceStatus;

    private SatelliteEntitlementStatus(boolean enabled,
            @SatelliteManager.SatelliteDataSupportMode int dataMode,
            @SatelliteManager.SatelliteVoiceSupportMode int voiceStatus) {
        mEnabled = enabled;
        mDataMode = dataMode;
        mVoiceStatus = voiceStatus;
    }

    private SatelliteEntitlementStatus(Parcel in) {
        mEnabled = in.readBoolean();
        mDataMode = in.readInt();
        mVoiceStatus = in.readInt();
    }

    /**
     * @return {@code true} if satellite entitlement is enabled, {@code false} otherwise.
     */
    public boolean isEnabled() {
        return mEnabled;
    }

    /**
     * @return The satellite data support mode.
     */
    @SatelliteManager.SatelliteDataSupportMode
    public int getDataMode() {
        return mDataMode;
    }

    /**
     * @return The satellite voice service status.
     */
    @SatelliteManager.SatelliteVoiceSupportMode
    public int getVoiceStatus() {
        return mVoiceStatus;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mEnabled);
        dest.writeInt(mDataMode);
        dest.writeInt(mVoiceStatus);
    }

    @NonNull
    public static final Creator<SatelliteEntitlementStatus> CREATOR =
            new Creator<SatelliteEntitlementStatus>() {
                @Override
                public SatelliteEntitlementStatus createFromParcel(Parcel in) {
                    return new SatelliteEntitlementStatus(in);
                }

                @Override
                public SatelliteEntitlementStatus[] newArray(int size) {
                    return new SatelliteEntitlementStatus[size];
                }
            };

    @Override
    public String toString() {
        return "SatelliteEntitlementStatus{"
                + "mEnabled=" + mEnabled
                + ", mDataMode=" + mDataMode
                + ", mVoiceStatus=" + mVoiceStatus
                + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SatelliteEntitlementStatus that = (SatelliteEntitlementStatus) o;
        return mEnabled == that.mEnabled && mDataMode == that.mDataMode
                && mVoiceStatus == that.mVoiceStatus;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mEnabled, mDataMode, mVoiceStatus);
    }

    /**
     * Builder for {@link SatelliteEntitlementStatus}.
     */
    @FlaggedApi(Flags.FLAG_SATELLITE_UPSELL_26Q4)
    public static final class Builder {
        private boolean mEnabled;
        private int mDataMode = SatelliteManager.SATELLITE_DATA_SUPPORT_UNKNOWN;
        private int mVoiceStatus = SatelliteManager.SATELLITE_VOICE_SUPPORT_UNKNOWN;

        /**
         * Set whether satellite entitlement is enabled.
         *
         * @param enabled {@code true} if satellite entitlement is enabled, {@code false} otherwise.
         * @return The builder.
         */
        @NonNull
        public Builder setEnabled(boolean enabled) {
            mEnabled = enabled;
            return this;
        }

        /**
         * Set the satellite data support mode.
         *
         * @param dataMode The satellite data support mode.
         * @return The builder.
         */
        @NonNull
        public Builder setDataMode(@SatelliteManager.SatelliteDataSupportMode int dataMode) {
            mDataMode = dataMode;
            return this;
        }

        /**
         * Set the satellite voice service status.
         *
         * @param voiceStatus The satellite voice service status.
         * @return The builder.
         */
        @NonNull
        public Builder setVoiceStatus(@SatelliteManager.SatelliteVoiceSupportMode int voiceStatus) {
            mVoiceStatus = voiceStatus;
            return this;
        }

        /**
         * Build the {@link SatelliteEntitlementStatus}.
         *
         * @return The {@link SatelliteEntitlementStatus}.
         */
        @NonNull
        public SatelliteEntitlementStatus build() {
            return new SatelliteEntitlementStatus(mEnabled, mDataMode, mVoiceStatus);
        }
    }
}
