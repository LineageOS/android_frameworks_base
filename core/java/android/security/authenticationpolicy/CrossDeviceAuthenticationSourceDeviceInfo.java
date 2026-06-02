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

package android.security.authenticationpolicy;

import static android.hardware.biometrics.Flags.FLAG_AGENT_AUTH_XDEVICE_TOKEN;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.SuppressLint;
import android.annotation.TestApi;
import android.content.pm.Signature;
import android.os.Parcel;
import android.os.Parcelable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Represents the fully populated cross-device payload, forming a superset
 * of the publicly exposed CrossDeviceAuthenticatedMessage. Used for testing.
 */
@TestApi
@FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
@SuppressLint("MissingGetterMatchingBuilder")
// LINT.IfChange
public final class CrossDeviceAuthenticationSourceDeviceInfo implements Parcelable {
    private final String mPackageName;
    private final List<Signature> mSignatures;
    private final boolean mWasCallingPackageInForeground;
    private final Instant mTimestamp;
    private final boolean mIsPc;
    private final boolean mIsWatch;
    private final boolean mIsAutomotive;
    private final boolean mIsXrPeripheral;
    private final boolean mIsDeviceSecure;
    private final boolean mIsDeviceLocked;

    private CrossDeviceAuthenticationSourceDeviceInfo(
            @NonNull String packageName,
            @NonNull List<Signature> signatures,
            boolean wasCallingPackageInForeground,
            @NonNull Instant timestamp,
            boolean isPc,
            boolean isWatch,
            boolean isAutomotive,
            boolean isXrPeripheral,
            boolean isDeviceSecure,
            boolean isDeviceLocked) {
        mPackageName = Objects.requireNonNull(packageName);
        mSignatures = List.copyOf(signatures);
        mWasCallingPackageInForeground = wasCallingPackageInForeground;
        mTimestamp = Objects.requireNonNull(timestamp);
        mIsPc = isPc;
        mIsWatch = isWatch;
        mIsAutomotive = isAutomotive;
        mIsXrPeripheral = isXrPeripheral;
        mIsDeviceSecure = isDeviceSecure;
        mIsDeviceLocked = isDeviceLocked;
    }

    private CrossDeviceAuthenticationSourceDeviceInfo(Parcel in) {
        mPackageName = in.readString();
        mSignatures = in.createTypedArrayList(Signature.CREATOR);
        mWasCallingPackageInForeground = in.readBoolean();
        mTimestamp = Instant.ofEpochMilli(in.readLong());
        mIsPc = in.readBoolean();
        mIsWatch = in.readBoolean();
        mIsAutomotive = in.readBoolean();
        mIsXrPeripheral = in.readBoolean();
        mIsDeviceSecure = in.readBoolean();
        mIsDeviceLocked = in.readBoolean();
    }

    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    @NonNull
    public List<Signature> getSignatures() {
        return mSignatures;
    }

    public boolean wasCallingPackageInForeground() {
        return mWasCallingPackageInForeground;
    }

    @NonNull
    public Instant getTimestamp() {
        return mTimestamp;
    }

    public boolean isDevicePc() {
        return mIsPc;
    }

    public boolean isDeviceWatch() {
        return mIsWatch;
    }

    public boolean isDeviceAutomotive() {
        return mIsAutomotive;
    }

    public boolean isDeviceXrPeripheral() {
        return mIsXrPeripheral;
    }

    public boolean isDeviceSecure() {
        return mIsDeviceSecure;
    }

    public boolean isDeviceLocked() {
        return mIsDeviceLocked;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mPackageName);
        dest.writeTypedList(mSignatures);
        dest.writeBoolean(mWasCallingPackageInForeground);
        dest.writeLong(mTimestamp.toEpochMilli());
        dest.writeBoolean(mIsPc);
        dest.writeBoolean(mIsWatch);
        dest.writeBoolean(mIsAutomotive);
        dest.writeBoolean(mIsXrPeripheral);
        dest.writeBoolean(mIsDeviceSecure);
        dest.writeBoolean(mIsDeviceLocked);
    }

    @NonNull
    public static final Creator<CrossDeviceAuthenticationSourceDeviceInfo> CREATOR =
            new Creator<CrossDeviceAuthenticationSourceDeviceInfo>() {
                @Override
                public CrossDeviceAuthenticationSourceDeviceInfo createFromParcel(Parcel in) {
                    return new CrossDeviceAuthenticationSourceDeviceInfo(in);
                }

                @Override
                public CrossDeviceAuthenticationSourceDeviceInfo[] newArray(int size) {
                    return new CrossDeviceAuthenticationSourceDeviceInfo[size];
                }
            };

    @TestApi
    @SuppressLint("MissingGetterMatchingBuilder")
    public static final class Builder {
        private String mPackageName;
        private List<Signature> mSignatures = List.of();
        private boolean mWasCallingPackageInForeground;
        private Instant mTimestamp = Instant.now();
        private boolean mIsPc;
        private boolean mIsWatch;
        private boolean mIsAutomotive;
        private boolean mIsXrPeripheral;
        private boolean mIsDeviceSecure;
        private boolean mIsDeviceLocked;

        public Builder() {}

        @NonNull
        public Builder setPackageName(@NonNull String packageName) {
            mPackageName = packageName;
            return this;
        }

        @NonNull
        public Builder setSignatures(@NonNull List<Signature> signatures) {
            mSignatures = signatures;
            return this;
        }

        @NonNull
        @SuppressLint("MissingGetterMatchingBuilder")
        public Builder setWasCallingPackageInForeground(boolean wasCallingPackageInForeground) {
            mWasCallingPackageInForeground = wasCallingPackageInForeground;
            return this;
        }

        @NonNull
        public Builder setTimestamp(@NonNull Instant timestamp) {
            mTimestamp = timestamp;
            return this;
        }

        @NonNull
        public Builder setDevicePc(boolean isPc) {
            mIsPc = isPc;
            return this;
        }

        @NonNull
        public Builder setDeviceWatch(boolean isWatch) {
            mIsWatch = isWatch;
            return this;
        }

        @NonNull
        public Builder setDeviceAutomotive(boolean isAutomotive) {
            mIsAutomotive = isAutomotive;
            return this;
        }

        @NonNull
        public Builder setDeviceXrPeripheral(boolean isXrPeripheral) {
            mIsXrPeripheral = isXrPeripheral;
            return this;
        }

        @NonNull
        public Builder setDeviceSecure(boolean isDeviceSecure) {
            mIsDeviceSecure = isDeviceSecure;
            return this;
        }

        @NonNull
        public Builder setDeviceLocked(boolean isDeviceLocked) {
            mIsDeviceLocked = isDeviceLocked;
            return this;
        }

        @NonNull
        public CrossDeviceAuthenticationSourceDeviceInfo build() {
            Objects.requireNonNull(mPackageName, "packageName cannot be null");
            Objects.requireNonNull(mTimestamp, "timestamp cannot be null");
            return new CrossDeviceAuthenticationSourceDeviceInfo(
                    mPackageName,
                    mSignatures,
                    mWasCallingPackageInForeground,
                    mTimestamp,
                    mIsPc,
                    mIsWatch,
                    mIsAutomotive,
                    mIsXrPeripheral,
                    mIsDeviceSecure,
                    mIsDeviceLocked
            );
        }
    }
}
// LINT.ThenChange(frameworks/base/core/proto/android/server/cross_device_authenticated_payload.proto)
