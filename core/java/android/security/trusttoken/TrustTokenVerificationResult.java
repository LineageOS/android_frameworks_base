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

package android.security.trusttoken;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Result of a trust token verification. */
@Hide
public final class TrustTokenVerificationResult implements Parcelable {
    /** Verification was successful. */
    public static final int SUCCESS = 0;

    /** Verification failed because the signature was invalid. */
    public static final int FAILURE_SIGNATURE_INVALID = 1;

    /** Verification failed because the challenge response was incorrect. */
    public static final int FAILURE_CHALLENGE_INCORRECT = 2;

    /** Verification failed for an unknown reason. */
    public static final int FAILURE_UNKNOWN = -1;

    @IntDef(
            prefix = {"SUCCESS", "FAILURE_"},
            value = {
                SUCCESS,
                FAILURE_SIGNATURE_INVALID,
                FAILURE_CHALLENGE_INCORRECT,
                FAILURE_UNKNOWN
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ResultCode {}

    /** Attestation level not set. */
    public static final int ATTESTATION_LEVEL_NOT_SET = 0;

    /**
     * Weak attestations are software-based and are not bound to a device nor an application. Due to
     * the high risk of extraction, It should always be used together with other forms of
     * authentication.
     */
    public static final int ATTESTATION_LEVEL_WEAK = 10;

    /**
     * Strong attestations are hardware-backed and bound to the hardware. The attestation includes
     * information about the client application. There is no known way to spoof the attestation
     * without compromising a device hardware-backed key. However, one should still use a channel
     * bound challenge to ensure the ownership of the attestation.
     */
    public static final int ATTESTATION_LEVEL_STRONG = 30;

    /** @hide */
    @IntDef(
            prefix = {"ATTESTATION_LEVEL_"},
            value = {ATTESTATION_LEVEL_NOT_SET, ATTESTATION_LEVEL_WEAK, ATTESTATION_LEVEL_STRONG})
    @Retention(RetentionPolicy.SOURCE)
    public @interface AttestationLevel {}

    private final int mResultCode;
    private final int mAttestationLevel;
    private final @Nullable String mCallingPackageName;
    private final boolean mIsCallingPackageSystem;

    private TrustTokenVerificationResult(
            @ResultCode int resultCode,
            @AttestationLevel int attestationLevel,
            @Nullable String callingPackageName,
            boolean isCallingPackageSystem) {
        mResultCode = resultCode;
        mAttestationLevel = attestationLevel;
        mCallingPackageName = callingPackageName;
        mIsCallingPackageSystem = isCallingPackageSystem;
    }

    private TrustTokenVerificationResult(Parcel in) {
        mResultCode = in.readInt();
        mAttestationLevel = in.readInt();
        mCallingPackageName = in.readString8();
        mIsCallingPackageSystem = in.readBoolean();
    }

    @ResultCode
    public int getResultCode() {
        return mResultCode;
    }

    @AttestationLevel
    public int getAttestationLevel() {
        return mAttestationLevel;
    }

    @Nullable
    public String getCallingPackageName() {
        return mCallingPackageName;
    }

    public boolean isCallingPackageSystem() {
        return mIsCallingPackageSystem;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mResultCode);
        dest.writeInt(mAttestationLevel);
        dest.writeString8(mCallingPackageName);
        dest.writeBoolean(mIsCallingPackageSystem);
    }

    public static final @NonNull Parcelable.Creator<TrustTokenVerificationResult> CREATOR =
            new Parcelable.Creator<TrustTokenVerificationResult>() {
                @Override
                public TrustTokenVerificationResult createFromParcel(Parcel in) {
                    return new TrustTokenVerificationResult(in);
                }

                @Override
                public TrustTokenVerificationResult[] newArray(int size) {
                    return new TrustTokenVerificationResult[size];
                }
            };

    /** Builder for {@link TrustTokenVerificationResult}. */
    public static final class Builder {
        private int mResultCode = FAILURE_UNKNOWN;
        private int mAttestationLevel = ATTESTATION_LEVEL_NOT_SET;
        private @Nullable String mCallingPackageName;
        private boolean mIsCallingPackageSystem = false;

        /** Creates a new {@link Builder}. */
        public Builder() {}

        /**
         * Sets the result code.
         *
         * @param resultCode The result code to set.
         * @return This {@link Builder} instance.
         */
        @NonNull
        public Builder setResultCode(@ResultCode int resultCode) {
            mResultCode = resultCode;
            return this;
        }

        /**
         * Sets the attestation level.
         *
         * @param attestationLevel The attestation level to set.
         * @return This {@link Builder} instance.
         */
        @NonNull
        public Builder setAttestationLevel(@AttestationLevel int attestationLevel) {
            mAttestationLevel = attestationLevel;
            return this;
        }

        /**
         * Sets the calling package name.
         *
         * @param callingPackageName The calling package name to set.
         * @return This {@link Builder} instance.
         */
        @NonNull
        public Builder setCallingPackageName(@Nullable String callingPackageName) {
            mCallingPackageName = callingPackageName;
            return this;
        }

        /**
         * Sets whether the calling package is the system.
         *
         * @param isCallingPackageSystem True if the calling package is the system.
         * @return This {@link Builder} instance.
         */
        @NonNull
        public Builder setIsCallingPackageSystem(boolean isCallingPackageSystem) {
            mIsCallingPackageSystem = isCallingPackageSystem;
            return this;
        }

        /**
         * Builds and returns the {@link TrustTokenVerificationResult}.
         *
         * @return A new {@link TrustTokenVerificationResult} instance.
         */
        @NonNull
        public TrustTokenVerificationResult build() {
            return new TrustTokenVerificationResult(
                    mResultCode, mAttestationLevel, mCallingPackageName, mIsCallingPackageSystem);
        }
    }
}
