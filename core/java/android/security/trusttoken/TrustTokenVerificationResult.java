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
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Result of a trust token verification.
 */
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

    private final int mResultCode;

    private TrustTokenVerificationResult(int resultCode) {
        mResultCode = resultCode;
    }

    private TrustTokenVerificationResult(Parcel in) {
        mResultCode = in.readInt();
    }

    @ResultCode
    public int getResultCode() {
        return mResultCode;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mResultCode);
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
         * Builds and returns the {@link TrustTokenVerificationResult}.
         *
         * @return A new {@link TrustTokenVerificationResult} instance.
         */
        @NonNull
        public TrustTokenVerificationResult build() {
            return new TrustTokenVerificationResult(mResultCode);
        }
    }
}
