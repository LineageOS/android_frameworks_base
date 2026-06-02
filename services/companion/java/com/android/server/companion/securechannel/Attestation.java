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

package com.android.server.companion.securechannel;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Arrays;
import java.util.Objects;

/** Encapsulates attestation data for either AVF or TrustToken. */
public final class Attestation {

    @IntDef({TYPE_AVF, TYPE_TRUST_TOKEN})
    @Retention(RetentionPolicy.SOURCE)
    public @interface AttestationType {}

    public static final int TYPE_AVF = 0;
    public static final int TYPE_TRUST_TOKEN = 1;

    @AttestationType private final int mType;
    private final byte[] mAvfCertificateChain;
    private final byte[] mTrustToken;
    private final byte[] mChallengeResponse;

    private Attestation(
            @AttestationType int type,
            @Nullable byte[] avfCertificateChain,
            @Nullable byte[] trustToken,
            @Nullable byte[] challengeResponse) {
        mType = type;
        mAvfCertificateChain = avfCertificateChain;
        mTrustToken = trustToken;
        mChallengeResponse = challengeResponse;
    }

    /** Creates an Attestation instance for AVF. */
    @NonNull
    public static Attestation forAvf(@NonNull byte[] certificateChain) {
        return new Attestation(TYPE_AVF, Objects.requireNonNull(certificateChain), null, null);
    }

    /** Creates an Attestation instance for TrustToken. */
    @NonNull
    public static Attestation forTrustToken(@NonNull byte[] token, @NonNull byte[] response) {
        return new Attestation(
                TYPE_TRUST_TOKEN,
                null,
                Objects.requireNonNull(token),
                Objects.requireNonNull(response));
    }

    /** Returns the type of attestation. */
    @AttestationType
    public int getType() {
        return mType;
    }

    /** Returns the AVF certificate chain, or null if not AVF. */
    @Nullable
    public byte[] getAvfCertificateChain() {
        return mAvfCertificateChain != null ? mAvfCertificateChain.clone() : null;
    }

    /** Returns the TrustToken token, or null if not TrustToken. */
    @Nullable
    public byte[] getTrustToken() {
        return mTrustToken != null ? mTrustToken.clone() : null;
    }

    /** Returns the challenge response, or null if not available. */
    @Nullable
    public byte[] getChallengeResponse() {
        return mChallengeResponse != null ? mChallengeResponse.clone() : null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Attestation)) return false;
        Attestation that = (Attestation) o;
        return mType == that.mType
                && Arrays.equals(mAvfCertificateChain, that.mAvfCertificateChain)
                && Arrays.equals(mTrustToken, that.mTrustToken)
                && Arrays.equals(mChallengeResponse, that.mChallengeResponse);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(mType);
        result = 31 * result + Arrays.hashCode(mAvfCertificateChain);
        result = 31 * result + Arrays.hashCode(mTrustToken);
        result = 31 * result + Arrays.hashCode(mChallengeResponse);
        return result;
    }

    @Override
    public String toString() {
        return "Attestation{" + "type=" + typeToString(mType) + '}';
    }

    private static String typeToString(@AttestationType int type) {
        return switch (type) {
            case TYPE_AVF -> "AVF";
            case TYPE_TRUST_TOKEN -> "TRUST_TOKEN";
            default -> "UNKNOWN";
        };
    }
}
