/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.annotation.FlaggedApi;

import android.os.Parcel;
import android.os.Parcelable;

import com.android.internal.telephony.flags.Flags;

import java.util.Arrays;

/**
 * EnableResponse is used to store the result of the satellite enablement request
 */
@SystemApi
@FlaggedApi(Flags.FLAG_SATELLITE_UPSELL_26Q4)
public final class EnableResponse implements Parcelable {
    /**
     * Whether satellite is enabled.
     */
    private boolean mIsEnabled;

    /**
     * Whether satellite is enabled for emergency mode.
     *
     * Note that emergency mode is supported only for {@link #CARRIER_ROAMING_NTN_CONNECT_MANUAL}
     * connect type.
     */
    private boolean mIsEmergencyMode;

    /**
     * Whether satellite is enabled in demo mode.
     *
     * Note that demo mode is supported only for {@link #CARRIER_ROAMING_NTN_CONNECT_MANUAL}
     * connect type.
     */
    private boolean mIsDemoMode;

    /**
     * The active request reasons for satellite enablement.
     *
     * The various possible satellite enablement request reasons are defined in {@link
     * SatelliteManager#SatelliteEnablementRequestReason}.
     *
     * For example, if user has enabled satellite to purchase a satellite communication plan,
     * then this array will contain the request reason
     * {@link SatelliteManager#SATELLITE_ENABLEMENT_REQUEST_REASON_PURCHASE}.
     * And lets say if user has initiated to connect to satellite through connect UX, then this
     * array will contain the request reason
     * {@link SatelliteManager#SATELLITE_ENABLEMENT_REQUEST_REASON_USER}.
     */
    @NonNull
    @SatelliteManager.SatelliteEnablementRequestReason
    private int[] mSatelliteEnablementRequestReasons;

    /**
     * The active restrictions blocking satellite communication.
     *
     * The various possible satellite communication restrictions are defined in {@link
     * SatelliteManager#SatelliteCommunicationRestrictionReason}.
     *
     * For example, if user has disabled satellite on settings, then this array will contain
     * the restriction reason
     * {@link SatelliteManager#SATELLITE_COMMUNICATION_RESTRICTION_REASON_USER}.
     * And if carrier hasn't entitled the user for satellite communication, then this array will
     * contain the restriction reason
     * {@link SatelliteManager#SATELLITE_COMMUNICATION_RESTRICTION_REASON_ENTITLEMENT}.
     */
    @NonNull
    @SatelliteManager.SatelliteCommunicationRestrictionReason
    private int[] mRestrictions;

    /**
     * Constructor for {@link EnableResponse}.
     *
     * @param isEnabled Whether satellite is enabled.
     * @param isEmergencyMode Whether satellite is enabled for emergency mode.
     * @param isDemoMode Whether satellite is enabled in demo mode.
     * @param requestReasons The reasons for satellite enablement request.
     */
    @Hide
    public EnableResponse(boolean isEnabled, boolean isEmergencyMode,
            boolean isDemoMode, @NonNull @SatelliteManager.SatelliteEnablementRequestReason
            int[] requestReasons) {
        this(isEnabled, isEmergencyMode, isDemoMode, requestReasons, new int[0]);
    }

    /**
     * Constructor for {@link EnableResponse}.
     *
     * @param isEnabled Whether satellite is enabled.
     * @param isEmergencyMode Whether satellite is enabled for emergency mode.
     * @param isDemoMode Whether satellite is enabled in demo mode.
     * @param requestReasons The reasons for satellite enablement request.
     * @param restrictions The active restrictions blocking satellite communication.
     */
    @Hide
    public EnableResponse(boolean isEnabled, boolean isEmergencyMode,
            boolean isDemoMode, @NonNull @SatelliteManager.SatelliteEnablementRequestReason
            int[] requestReasons, @NonNull @SatelliteManager.SatelliteCommunicationRestrictionReason
            int[] restrictions) {
        mIsEnabled = isEnabled;
        mIsEmergencyMode = isEmergencyMode;
        mIsDemoMode = isDemoMode;
        mSatelliteEnablementRequestReasons = requestReasons;
        mRestrictions = restrictions;
    }

    /**
     * Get whether satellite is enabled.
     *
     * @return Whether satellite is enabled.
     */
    public boolean isEnabled() {
        return mIsEnabled;
    }

    /**
     * Get whether satellite is enabled for emergency mode.
     *
     * @return Whether satellite is enabled for emergency mode.
     */
    public boolean isEmergencyMode() {
        return mIsEmergencyMode;
    }

    /**
     * Get whether satellite is enabled in demo mode.
     *
     * @return Whether satellite is enabled in demo mode.
     */
    public boolean isDemoMode() {
        return mIsDemoMode;
    }

    /**
     * Get the reasons for satellite enablement request.
     *
     * @return The reasons for satellite enablement request.
     */
    @NonNull
    @SatelliteManager.SatelliteEnablementRequestReason
    public int[] getSatelliteEnablementRequestReasons() {
        return mSatelliteEnablementRequestReasons;
    }

    /**
     * Get the active restrictions blocking satellite communication.
     *
     * @return The active restrictions.
     */
    @NonNull
    @SatelliteManager.SatelliteCommunicationRestrictionReason
    public int[] getRestrictions() {
        return mRestrictions;
    }

    @Override
    public String toString() {
        return "EnableResponse{"
                + "mIsEnabled=" + mIsEnabled
                + ", mIsEmergencyMode=" + mIsEmergencyMode
                + ", mIsDemoMode=" + mIsDemoMode
                + ", mSatelliteEnablementRequestReasons="
                + Arrays.toString(mSatelliteEnablementRequestReasons)
                + ", mRestrictions="
                + Arrays.toString(mRestrictions)
                + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mIsEnabled);
        dest.writeBoolean(mIsEmergencyMode);
        dest.writeBoolean(mIsDemoMode);
        dest.writeIntArray(mSatelliteEnablementRequestReasons);
        dest.writeIntArray(mRestrictions);
    }

    private EnableResponse(Parcel in) {
        mIsEnabled = in.readBoolean();
        mIsEmergencyMode = in.readBoolean();
        mIsDemoMode = in.readBoolean();
        mSatelliteEnablementRequestReasons = in.createIntArray();
        mRestrictions = in.createIntArray();
    }

    @NonNull
    public static final Creator<EnableResponse> CREATOR =
            new Creator<EnableResponse>() {
                @Override
                public EnableResponse createFromParcel(Parcel in) {
                    return new EnableResponse(in);
                }

                @Override
                public EnableResponse[] newArray(int size) {
                    return new EnableResponse[size];
                }
            };
}
