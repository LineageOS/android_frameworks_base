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
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import android.annotation.TestApi;
import android.annotation.UserIdInt;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.util.Log;

import java.security.cert.CertificateException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Represents the fully populated cross-device payload, forming a superset
 * of the publicly exposed CrossDeviceAuthenticatedMessage. Used for testing.
 */
@TestApi
@FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
// LINT.IfChange
public final class CrossDeviceAuthenticationSourceDeviceInfo implements Parcelable {
    private static final String TAG = "CrossDeviceAuthenticationSourceDeviceInfo";

    private final byte[] mUuidBytes;
    private final int mUserId;
    private final String mPackageName;
    private final List<Signature> mCurrentSignatures;
    private final List<Signature> mPastSignatures;
    private final int mSignatureSchemeVersion;
    private final List<String> mCallingPackageAliases;
    private final List<String> mRoles;
    private final boolean mCallingPackageIsInForeground;
    private final Instant mTimestamp;
    private final boolean mIsPc;
    private final boolean mIsWatch;
    private final boolean mIsAutomotive;
    private final boolean mIsXrPeripheral;
    private final boolean mIsDeviceSecure;
    private final boolean mIsDeviceLocked;
    @Nullable private final ProtectedServiceExtensions mProtectedServiceExtensions;

    private CrossDeviceAuthenticationSourceDeviceInfo(
            @NonNull byte[] uuid,
            @UserIdInt int userId,
            @NonNull String packageName,
            @NonNull List<Signature> currentSignatures,
            @NonNull List<Signature> pastSignatures,
            int signatureSchemeVersion,
            @NonNull List<String> callingPackageAliases,
            @NonNull List<String> roles,
            boolean callingPackageIsInForeground,
            @NonNull Instant timestamp,
            boolean isPc,
            boolean isWatch,
            boolean isAutomotive,
            boolean isXrPeripheral,
            boolean isDeviceSecure,
            boolean isDeviceLocked,
            @Nullable ProtectedServiceExtensions protectedServiceExtensions) {
        mUuidBytes = Objects.requireNonNull(uuid).clone();
        mUserId = userId;
        mPackageName = Objects.requireNonNull(packageName);
        mCurrentSignatures = List.copyOf(currentSignatures);
        mPastSignatures = List.copyOf(pastSignatures);
        mSignatureSchemeVersion = signatureSchemeVersion;
        mCallingPackageAliases = List.copyOf(callingPackageAliases);
        mRoles = List.copyOf(roles);
        mCallingPackageIsInForeground = callingPackageIsInForeground;
        mTimestamp = Objects.requireNonNull(timestamp);
        mIsPc = isPc;
        mIsWatch = isWatch;
        mIsAutomotive = isAutomotive;
        mIsXrPeripheral = isXrPeripheral;
        mIsDeviceSecure = isDeviceSecure;
        mIsDeviceLocked = isDeviceLocked;
        mProtectedServiceExtensions = protectedServiceExtensions;
    }

    private CrossDeviceAuthenticationSourceDeviceInfo(Parcel in) {
        mUuidBytes = in.createByteArray();
        mUserId = in.readInt();
        mPackageName = in.readString();
        mCurrentSignatures = in.createTypedArrayList(Signature.CREATOR);
        mPastSignatures = in.createTypedArrayList(Signature.CREATOR);
        mSignatureSchemeVersion = in.readInt();
        mCallingPackageAliases = in.createStringArrayList();
        mRoles = in.createStringArrayList();
        mCallingPackageIsInForeground = in.readBoolean();
        mTimestamp = Instant.ofEpochMilli(in.readLong());
        mIsPc = in.readBoolean();
        mIsWatch = in.readBoolean();
        mIsAutomotive = in.readBoolean();
        mIsXrPeripheral = in.readBoolean();
        mIsDeviceSecure = in.readBoolean();
        mIsDeviceLocked = in.readBoolean();
        mProtectedServiceExtensions = in.readTypedObject(ProtectedServiceExtensions.CREATOR);
    }

    @NonNull
    public byte[] getUuidBytes() {
        return mUuidBytes;
    }

    @NonNull
    public UUID getUuid() {
        return getUuidFromBytes(mUuidBytes);
    }

    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    @NonNull
    public List<Signature> getCurrentSignatures() {
        return mCurrentSignatures;
    }

    @NonNull
    public List<Signature> getPastSignatures() {
        return mPastSignatures;
    }

    public int getSignatureSchemeVersion() {
        return mSignatureSchemeVersion;
    }

    /**
     * Constructs a {@link SigningDetails} object from the current signatures, signature scheme
     * version, and past signing certificates.
     */
    @Hide
    @NonNull
    public SigningDetails getSigningDetails() {
        if (mCurrentSignatures.isEmpty()) {
            return SigningDetails.UNKNOWN;
        }
        final Signature[] currentSigs = mCurrentSignatures.toArray(new Signature[0]);
        final Signature[] pastSigs = mPastSignatures.isEmpty()
                ? null
                : mPastSignatures.toArray(new Signature[0]);
        try {
            return new SigningDetails.Builder()
                    .setSignatures(currentSigs)
                    .setSignatureSchemeVersion(mSignatureSchemeVersion)
                    .setPastSigningCertificates(pastSigs)
                    .build();
        } catch (CertificateException e) {
            // SigningDetails.Builder attempts to parse public keys from signatures
            // Synthetic/mock signatures (e.g. tests) may not be valid. Fall back to
            // constructing SigningDetails directly with null public keys.
            Log.w(TAG, "Failed to parse public keys from signatures, falling back to raw "
                    + "signatures", e);
            return new SigningDetails(currentSigs, mSignatureSchemeVersion, null, pastSigs);
        }
    }

    @NonNull
    public List<String> getCallingPackageAliases() {
        return mCallingPackageAliases;
    }

    @NonNull
    public List<String> getRoles() {
        return mRoles;
    }

    public boolean isCallingPackageInForeground() {
        return mCallingPackageIsInForeground;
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

    @Hide
    @Nullable
    public ProtectedServiceExtensions getProtectedServiceExtensions() {
        return mProtectedServiceExtensions;
    }

    @Hide
    @UserIdInt
    public int getUserId() {
        return mUserId;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeByteArray(mUuidBytes);
        dest.writeInt(mUserId);
        dest.writeString(mPackageName);
        dest.writeTypedList(mCurrentSignatures);
        dest.writeTypedList(mPastSignatures);
        dest.writeInt(mSignatureSchemeVersion);
        dest.writeStringList(mCallingPackageAliases);
        dest.writeStringList(mRoles);
        dest.writeBoolean(mCallingPackageIsInForeground);
        dest.writeLong(mTimestamp.toEpochMilli());
        dest.writeBoolean(mIsPc);
        dest.writeBoolean(mIsWatch);
        dest.writeBoolean(mIsAutomotive);
        dest.writeBoolean(mIsXrPeripheral);
        dest.writeBoolean(mIsDeviceSecure);
        dest.writeBoolean(mIsDeviceLocked);
        dest.writeTypedObject(mProtectedServiceExtensions, flags);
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

    /**
     * Represents the evaluation results of protected service extensions on the originating device.
     */
    @Hide
    public static final class ProtectedServiceExtensions implements Parcelable {
        @Nullable private final ComputerControlSourceDeviceInfo mComputerControlSourceDeviceInfo;

        private ProtectedServiceExtensions(
                @Nullable ComputerControlSourceDeviceInfo computerControlSourceDeviceInfo) {
            mComputerControlSourceDeviceInfo = computerControlSourceDeviceInfo;
        }

        private ProtectedServiceExtensions(@NonNull Parcel in) {
            if (in.readBoolean()) {
                mComputerControlSourceDeviceInfo =
                        ComputerControlSourceDeviceInfo.CREATOR.createFromParcel(in);
            } else {
                mComputerControlSourceDeviceInfo = null;
            }
        }

        /** Returns the ComputerControl extension evaluation results, or null if not evaluated. */
        @Nullable
        public ComputerControlSourceDeviceInfo getComputerControlSourceDeviceInfo() {
            return mComputerControlSourceDeviceInfo;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ProtectedServiceExtensions that = (ProtectedServiceExtensions) o;
            return Objects.equals(
                    mComputerControlSourceDeviceInfo, that.mComputerControlSourceDeviceInfo);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mComputerControlSourceDeviceInfo);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            if (mComputerControlSourceDeviceInfo != null) {
                dest.writeBoolean(true);
                mComputerControlSourceDeviceInfo.writeToParcel(dest, flags);
            } else {
                dest.writeBoolean(false);
            }
        }

        @NonNull
        public static final Creator<ProtectedServiceExtensions> CREATOR =
                new Creator<ProtectedServiceExtensions>() {
                    @Override
                    public ProtectedServiceExtensions createFromParcel(Parcel in) {
                        return new ProtectedServiceExtensions(in);
                    }

                    @Override
                    public ProtectedServiceExtensions[] newArray(int size) {
                        return new ProtectedServiceExtensions[size];
                    }
                };

        /** Builder for {@link ProtectedServiceExtensions}. */
        public static final class Builder {
            @Nullable
            private ComputerControlSourceDeviceInfo mComputerControlSourceDeviceInfo = null;

            public Builder() {}

            /** Sets the ComputerControl extension results. */
            @NonNull
            public Builder setComputerControlSourceDeviceInfo(
                    @Nullable ComputerControlSourceDeviceInfo computerControlSourceDeviceInfo) {
                mComputerControlSourceDeviceInfo = computerControlSourceDeviceInfo;
                return this;
            }

            /** Builds the {@link ProtectedServiceExtensions} instance. */
            @NonNull
            public ProtectedServiceExtensions build() {
                return new ProtectedServiceExtensions(mComputerControlSourceDeviceInfo);
            }
        }
    }

    @TestApi
    public static final class Builder {
        private final byte[] mUuid;
        private int mUserId = UserHandle.USER_NULL;
        private String mPackageName = "";
        private List<Signature> mCurrentSignatures = List.of();
        private List<Signature> mPastSignatures = List.of();
        private int mSignatureSchemeVersion = 0;
        private List<String> mCallingPackageAliases = List.of();
        private List<String> mRoles = List.of();
        private boolean mCallingPackageIsInForeground = false;
        private Instant mTimestamp = Instant.now();
        private boolean mIsPc = false;
        private boolean mIsWatch = false;
        private boolean mIsAutomotive = false;
        private boolean mIsXrPeripheral = false;
        private boolean mIsDeviceSecure = false;
        private boolean mIsDeviceLocked = false;
        @Nullable private ProtectedServiceExtensions mProtectedServiceExtensions = null;

        public Builder(@NonNull UUID uuid) {
            mUuid = getBytesFromUuid(Objects.requireNonNull(uuid));
        }

        public Builder(@NonNull byte[] uuidBytes) {
            mUuid = Objects.requireNonNull(uuidBytes).clone();
        }

        @NonNull
        public Builder setPackageName(@NonNull String packageName) {
            mPackageName = packageName;
            return this;
        }

        @NonNull
        public Builder setCurrentSignatures(@NonNull List<Signature> signatures) {
            mCurrentSignatures = signatures;
            return this;
        }

        @NonNull
        public Builder setPastSignatures(@NonNull List<Signature> signatures) {
            mPastSignatures = signatures;
            return this;
        }

        @NonNull
        public Builder setSignatureSchemeVersion(int signatureSchemeVersion) {
            mSignatureSchemeVersion = signatureSchemeVersion;
            return this;
        }

        @NonNull
        public Builder setCallingPackageAliases(@NonNull List<String> callingPackageAliases) {
            mCallingPackageAliases = callingPackageAliases;
            return this;
        }

        @NonNull
        public Builder setRoles(@NonNull List<String> roles) {
            mRoles = roles;
            return this;
        }

        @NonNull
        public Builder setCallingPackageInForeground(boolean callingPackageInForeground) {
            mCallingPackageIsInForeground = callingPackageInForeground;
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

        @Hide
        @NonNull
        public Builder setProtectedServiceExtensions(
                @Nullable ProtectedServiceExtensions protectedServiceExtensions) {
            mProtectedServiceExtensions = protectedServiceExtensions;
            return this;
        }

        @Hide
        @NonNull
        public Builder setUserId(@UserIdInt int userId) {
            mUserId = userId;
            return this;
        }

        @NonNull
        public CrossDeviceAuthenticationSourceDeviceInfo build() {
            Objects.requireNonNull(mPackageName, "packageName cannot be null");
            Objects.requireNonNull(mTimestamp, "timestamp cannot be null");
            return new CrossDeviceAuthenticationSourceDeviceInfo(
                    mUuid,
                    mUserId,
                    mPackageName,
                    mCurrentSignatures,
                    mPastSignatures,
                    mSignatureSchemeVersion,
                    mCallingPackageAliases,
                    mRoles,
                    mCallingPackageIsInForeground,
                    mTimestamp,
                    mIsPc,
                    mIsWatch,
                    mIsAutomotive,
                    mIsXrPeripheral,
                    mIsDeviceSecure,
                    mIsDeviceLocked,
                    mProtectedServiceExtensions
            );
        }
    }

    /**
     * Converts a UUID to a byte array.
     *
     * @param uuid the UUID to convert
     * @return the byte array representation of the UUID
     */
    public static @NonNull byte[] getBytesFromUuid(@NonNull UUID uuid) {
        ByteBuffer bytes = ByteBuffer.allocate(16);
        bytes.order(ByteOrder.BIG_ENDIAN);
        bytes.putLong(uuid.getMostSignificantBits());
        bytes.putLong(uuid.getLeastSignificantBits());
        return bytes.array();
    }

    /**
     * Converts a byte array to a UUID.
     *
     * @param bytes the byte array representation of the UUID
     * @return the UUID
     * @throws IllegalArgumentException if the byte array is not 16 bytes
     */
    public static @NonNull UUID getUuidFromBytes(@NonNull byte[] bytes) {
        if (bytes.length != 16) {
            throw new IllegalArgumentException("Must be 16 bytes to be a valid UUID.");
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.order(ByteOrder.BIG_ENDIAN);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
// LINT.ThenChange(/core/proto/android/server/cross_device_authenticated_payload.proto)
