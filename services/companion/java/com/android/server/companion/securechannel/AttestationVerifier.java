/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_NOT_SET;
import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_STRONG;
import static android.security.attestationverification.AttestationVerificationManager.PARAM_CHALLENGE;
import static android.security.attestationverification.AttestationVerificationManager.PARAM_MAX_PATCH_LEVEL_DIFF_MONTHS;
import static android.security.attestationverification.AttestationVerificationManager.PROFILE_PEER_DEVICE;
import static android.security.attestationverification.AttestationVerificationManager.TYPE_CHALLENGE;

import static com.android.server.companion.transport.Transport.FLAG_EXTEND_PATCH_DIFF;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.companion.CompanionDeviceManager.AttestationLevel;
import android.content.Context;
import android.os.Bundle;
import android.security.attestationverification.AttestationProfile;
import android.security.attestationverification.AttestationVerificationManager;
import android.security.attestationverification.VerificationToken;
import android.security.trusttoken.TrustToken;
import android.security.trusttoken.TrustTokenManager;
import android.security.trusttoken.TrustTokenUnavailableException;
import android.security.trusttoken.TrustTokenVerificationResult;
import android.security.trusttoken.TrustTokenWithChallenge;
import android.util.Slog;

import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** Helper class to perform attestation verification synchronously. */
@Hide
public class AttestationVerifier {

    private static final String TAG = "CDM_AttestationVerifier";
    private static final long ATTESTATION_VERIFICATION_TIMEOUT_SECONDS = 10; // 10 seconds
    private static final String PARAM_OWNED_BY_SYSTEM = "android.key_owned_by_system";

    private static final int EXTENDED_PATCH_LEVEL_DIFF_MONTHS = 24; // 2 years


    /** Result of attestation verification. */
    public static final class Result {
        private final boolean mVerified;
        @AttestationLevel private final int mAttestationLevel;

        public Result(boolean verified) {
            this(verified, ATTESTATION_LEVEL_NOT_SET);
        }

        public Result(boolean verified, @AttestationLevel int attestationLevel) {
            mVerified = verified;
            mAttestationLevel = attestationLevel;
        }

        public boolean isVerified() {
            return mVerified;
        }

        @AttestationLevel
        public int getAttestationLevel() {
            return mAttestationLevel;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Result)) return false;
            Result result = (Result) o;
            return mVerified == result.mVerified && mAttestationLevel == result.mAttestationLevel;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mVerified, mAttestationLevel);
        }

        @Override
        public String toString() {
            return "Result{"
                    + "mVerified=" + mVerified
                    + ", mAttestationLevel=" + mAttestationLevel
                    + '}';
        }
    }

    private final Context mContext;
    private final int mFlags;

    AttestationVerifier(Context context, int flags) {
        this.mContext = context;
        this.mFlags = flags;
    }

    /**
     * Synchronously verify AVF remote attestation on current thread.
     *
     * @param remoteAttestation the attestation certificate chain.
     * @param attestationChallenge attestation challenge for authentication.
     * @return the {@link Result} of the verification.
     */
    @NonNull
    public Result verifyAvf(
            @NonNull byte[] remoteAttestation, @NonNull byte[] attestationChallenge)
            throws SecureChannelException {
        final Bundle requirements = new Bundle();
        requirements.putByteArray(PARAM_CHALLENGE, attestationChallenge);
        requirements.putBoolean(PARAM_OWNED_BY_SYSTEM, true); // Custom parameter for CDM

        // Apply flags to verifier requirements
        updateRequirements(requirements);

        // Synchronously execute attestation verification.
        AtomicInteger verificationResult = new AtomicInteger(0);
        CountDownLatch verificationFinished = new CountDownLatch(1);
        BiConsumer<Integer, VerificationToken> onVerificationResult =
                (result, token) -> {
                    verificationResult.set(result);
                    verificationFinished.countDown();
                };

        mContext.getSystemService(AttestationVerificationManager.class)
                .verifyAttestation(
                        new AttestationProfile(PROFILE_PEER_DEVICE),
                        /* localBindingType */ TYPE_CHALLENGE,
                        requirements,
                        remoteAttestation,
                        Runnable::run,
                        onVerificationResult);

        boolean finished;
        try {
            finished =
                    verificationFinished.await(
                            ATTESTATION_VERIFICATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new SecureChannelException("Attestation verification was interrupted", e);
        }

        if (!finished) {
            throw new SecureChannelException("Attestation verification timed out.");
        }

        int result = verificationResult.get();
        if (result != 0) {
            Slog.e(TAG, "AVF verification failed with error code: " + result);
            return new Result(false, ATTESTATION_LEVEL_NOT_SET);
        }
        return new Result(true, ATTESTATION_LEVEL_STRONG);
    }

    /**
     * Synchronously verify a TrustToken.
     *
     * @param tokenBytes the encoded TrustToken bytes.
     * @param responseBytes the challenge response bytes.
     * @param expectedChallenge the expected challenge bytes.
     * @return the {@link Result} of the verification.
     */
    @NonNull
    public Result verifyTrustToken(
            @NonNull byte[] tokenBytes,
            @NonNull byte[] responseBytes,
            @NonNull byte[] expectedChallenge)
            throws SecureChannelException {
        TrustTokenManager trustTokenManager = mContext.getSystemService(TrustTokenManager.class);
        if (trustTokenManager == null) {
            throw new SecureChannelException("TrustTokenManager is not available.");
        }

        TrustToken token = new TrustToken(tokenBytes);
        try {
            TrustTokenVerificationResult result =
                    trustTokenManager.verifyTrustToken(token, responseBytes, expectedChallenge);
            if (result.getResultCode() != TrustTokenVerificationResult.SUCCESS) {
                Slog.e(TAG, "TrustToken verification failed with error code: "
                        + result.getResultCode());
                return new Result(false, ATTESTATION_LEVEL_NOT_SET);
            }
            if (!result.isCallingPackageSystem()) {
                Slog.e(TAG, "TrustToken verification failed: calling package is not system");
                return new Result(false, ATTESTATION_LEVEL_NOT_SET);
            }
            return new Result(true, result.getAttestationLevel());
        } catch (Exception e) {
            throw new SecureChannelException("TrustToken verification failed", e);
        }
    }

    /**
     * Generate attestation (AVF or TrustToken) with a challenge.
     *
     * <p>If {@code preferredType} is {@link Attestation#TYPE_TRUST_TOKEN} and it fails to generate
     * due to unavailability, it will fallback to {@link Attestation#TYPE_AVF}.
     *
     * @param preferredType the preferred type of attestation to generate.
     * @param challenge challenge for authentication.
     * @return the generated attestation.
     */
    @NonNull
    public Attestation generateAttestation(int preferredType, @NonNull byte[] challenge)
            throws SecureChannelException {
        switch (preferredType) {
            case Attestation.TYPE_AVF:
                return generateAvfAttestation(challenge);
            case Attestation.TYPE_TRUST_TOKEN:
                try {
                    return generateTrustTokenAttestation(challenge);
                } catch (TrustTokenUnavailableException e) {
                    Slog.w(TAG, "TrustToken unavailable, falling back to AVF", e);
                    return generateAvfAttestation(challenge);
                }
            default:
                throw new SecureChannelException("Unknown attestation type: " + preferredType);
        }
    }

    @NonNull
    private Attestation generateAvfAttestation(@NonNull byte[] challenge)
            throws SecureChannelException {
        String alias;
        do {
            alias = "secure-channel-" + UUID.randomUUID();
        } while (KeyStoreUtils.aliasExists(alias));

        try {
            KeyStoreUtils.generateAttestationKeyPair(alias, challenge);
            byte[] certChain = KeyStoreUtils.getEncodedCertificateChain(alias);
            return Attestation.forAvf(certChain);
        } catch (GeneralSecurityException e) {
            throw new SecureChannelException("Failed to generate AVF attestation", e);
        } finally {
            KeyStoreUtils.cleanUp(alias);
        }
    }

    @NonNull
    private Attestation generateTrustTokenAttestation(@NonNull byte[] challenge)
            throws TrustTokenUnavailableException, SecureChannelException {
        TrustTokenManager trustTokenManager = mContext.getSystemService(TrustTokenManager.class);
        if (trustTokenManager == null) {
            throw new SecureChannelException("TrustTokenManager is not available.");
        }
        TrustTokenWithChallenge tokenWithChallenge =
                trustTokenManager.acquireVerifiedDeviceToken(challenge);
        return Attestation.forTrustToken(
                tokenWithChallenge.getToken().encoded(), tokenWithChallenge.getChallengeResponse());
    }

    private void updateRequirements(Bundle requirements) {
        if (mFlags == 0) {
            return;
        }

        if ((mFlags & FLAG_EXTEND_PATCH_DIFF) > 0) {
            requirements.putInt(
                    PARAM_MAX_PATCH_LEVEL_DIFF_MONTHS, EXTENDED_PATCH_LEVEL_DIFF_MONTHS);
        }
    }
}
