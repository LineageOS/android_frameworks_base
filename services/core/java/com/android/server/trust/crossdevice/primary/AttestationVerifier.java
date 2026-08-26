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

package com.android.server.trust.crossdevice.primary;

import static android.security.attestationverification.AttestationVerificationManager.PARAM_CHALLENGE;
import static android.security.attestationverification.AttestationVerificationManager.PROFILE_PEER_DEVICE;
import static android.security.attestationverification.AttestationVerificationManager.TYPE_CHALLENGE;

import android.annotation.NonNull;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.security.attestationverification.AttestationProfile;
import android.security.attestationverification.AttestationVerificationManager;
import android.util.Slog;

import com.android.internal.infra.AndroidFuture;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Handles certificate chain validation and key attestation verification. */
class AttestationVerifier {
    private static final String TAG = "CDT_AttestationVerifier";
    private static final boolean DEBUG = Build.isDebuggable();
    private static final long ATTESTATION_VERIFICATION_TIMEOUT_SECONDS = 10;
    private static final String PARAM_OWNED_BY_SYSTEM = "android.key_owned_by_system";

    /** Exception thrown when certificate validation or key attestation verification fails. */
    public static class AttestationVerificationException extends Exception {
        AttestationVerificationException(String message) {
            super(message);
        }

        AttestationVerificationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Context mContext;

    AttestationVerifier(@NonNull Context context) {
        mContext = Objects.requireNonNull(context);
    }

    /**
     * Verifies the given certificate chain against the expected challenge.
     *
     * @param certificates list of DER-encoded certificate byte arrays, with leaf certificate first.
     * @param challenge the expected challenge bytes.
     * @return an {@link AndroidFuture} completed with true if attestation is successfully verified;
     *     false otherwise.
     */
    public AndroidFuture<Boolean> verifyAttestation(
            @NonNull List<byte[]> certificates, @NonNull byte[] challenge) {
        Objects.requireNonNull(certificates);
        Objects.requireNonNull(challenge);
        if (certificates.isEmpty()) {
            AndroidFuture<Boolean> future = new AndroidFuture<>();
            future.completeExceptionally(
                    new AttestationVerificationException("Certificate list is empty"));
            return future;
        }

        return verifyWithAvf(certificates, challenge);
    }

    /**
     * Verifies AVF remote attestation.
     *
     * @param certificates the attestation certificate chain.
     * @param attestationChallenge attestation challenge for authentication.
     * @return an {@link AndroidFuture} completed with true if attestation is successfully verified;
     *     false otherwise.
     */
    private AndroidFuture<Boolean> verifyWithAvf(
            @NonNull List<byte[]> certificates, @NonNull byte[] attestationChallenge) {
        Objects.requireNonNull(certificates);
        Objects.requireNonNull(attestationChallenge);

        AndroidFuture<Boolean> future = new AndroidFuture<>();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        for (int i = 0; i < certificates.size(); i++) {
            byte[] cert = certificates.get(i);
            if (cert == null || cert.length == 0) {
                future.completeExceptionally(
                        new AttestationVerificationException(
                                "Certificate at index " + i + " is null or empty"));
                return future;
            }
            try {
                baos.write(cert);
            } catch (IOException e) {
                future.completeExceptionally(
                        new AttestationVerificationException(
                                "Failed to write certificate at index " + i, e));
                return future;
            }
        }
        byte[] remoteAttestation = baos.toByteArray();

        final Bundle requirements = new Bundle();
        requirements.putByteArray(PARAM_CHALLENGE, attestationChallenge);
        requirements.putBoolean(PARAM_OWNED_BY_SYSTEM, true);

        AttestationVerificationManager avm =
                mContext.getSystemService(AttestationVerificationManager.class);
        if (avm == null) {
            future.completeExceptionally(
                    new AttestationVerificationException(
                            "AttestationVerificationManager is not available"));
            return future;
        }

        try {
            avm.verifyAttestation(
                    new AttestationProfile(PROFILE_PEER_DEVICE),
                    /* localBindingType= */ TYPE_CHALLENGE,
                    requirements,
                    remoteAttestation,
                    Runnable::run,
                    (result, token) -> {
                        if (result != 0) {
                            Slog.e(TAG, "AVF verification failed with error code: " + result);
                            future.complete(false);
                        } else {
                            if (DEBUG) {
                                Slog.d(TAG, "Key attestation verification succeeded");
                            }
                            future.complete(true);
                        }
                    });
        } catch (Exception e) {
            future.completeExceptionally(
                    new AttestationVerificationException("Failed to invoke verifyAttestation", e));
            return future;
        }

        return future.orTimeout(ATTESTATION_VERIFICATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
}
