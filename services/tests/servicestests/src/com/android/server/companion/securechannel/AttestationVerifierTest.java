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

import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_NOT_SET;
import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_STRONG;
import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_WEAK;
import static android.security.attestationverification.AttestationVerificationManager.PROFILE_PEER_DEVICE;
import static android.security.attestationverification.AttestationVerificationManager.TYPE_CHALLENGE;

import static com.android.server.companion.transport.Transport.FLAG_EXTEND_PATCH_DIFF;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.companion.CompanionDeviceManager;
import android.os.Bundle;
import android.security.attestationverification.AttestationProfile;
import android.security.attestationverification.AttestationVerificationManager;
import android.security.attestationverification.VerificationToken;
import android.security.trusttoken.TrustToken;
import android.security.trusttoken.TrustTokenManager;
import android.security.trusttoken.TrustTokenUnavailableException;
import android.security.trusttoken.TrustTokenVerificationResult;
import android.security.trusttoken.TrustTokenWithChallenge;
import android.testing.TestableContext;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.function.BiConsumer;

@RunWith(AndroidJUnit4.class)
public class AttestationVerifierTest {
    @Rule
    public final TestableContext mContext =
            new TestableContext(ApplicationProvider.getApplicationContext(), null);

    private AttestationVerificationManager mMockAvm;
    private TrustTokenManager mMockTtm;
    private AttestationVerifier mVerifier;

    private static final byte[] CHALLENGE = "challenge".getBytes();
    private static final byte[] CERT_CHAIN = "cert_chain".getBytes();
    private static final byte[] TOKEN = "token".getBytes();
    private static final byte[] RESPONSE = "response".getBytes();

    @Before
    public void setUp() {
        mMockAvm = mock(AttestationVerificationManager.class);
        mMockTtm = mock(TrustTokenManager.class);

        mContext.addMockSystemService(AttestationVerificationManager.class, mMockAvm);
        mContext.addMockSystemService(TrustTokenManager.class, mMockTtm);

        mVerifier = new AttestationVerifier(mContext, 0);
    }

    @Test
    public void testVerifyAvf_success() throws Exception {
        setupAvfMock(0);

        AttestationVerifier.Result result = mVerifier.verifyAvf(CERT_CHAIN, CHALLENGE);

        assertThat(result.isVerified()).isTrue();
        assertThat(result.getAttestationLevel())
                .isEqualTo(ATTESTATION_LEVEL_STRONG);
    }

    @Test
    public void testVerifyAvf_failure() throws Exception {
        setupAvfMock(AttestationVerificationManager.FLAG_FAILURE_UNKNOWN);

        AttestationVerifier.Result result = mVerifier.verifyAvf(CERT_CHAIN, CHALLENGE);

        assertThat(result.isVerified()).isFalse();
        assertThat(result.getAttestationLevel())
                .isEqualTo(ATTESTATION_LEVEL_NOT_SET);
    }

    @Test
    public void testVerifyAvf_withFlags() throws Exception {
        mVerifier = new AttestationVerifier(mContext, FLAG_EXTEND_PATCH_DIFF);

        ArgumentCaptor<Bundle> requirementsCaptor = ArgumentCaptor.forClass(Bundle.class);
        doAnswer(
                        invocation -> {
                            BiConsumer<Integer, VerificationToken> callback =
                                    invocation.getArgument(5);
                            callback.accept(0, null);
                            return null;
                        })
                .when(mMockAvm)
                .verifyAttestation(
                        eq(new AttestationProfile(PROFILE_PEER_DEVICE)),
                        eq(TYPE_CHALLENGE),
                        requirementsCaptor.capture(),
                        eq(CERT_CHAIN),
                        any(),
                        any());

        AttestationVerifier.Result result = mVerifier.verifyAvf(CERT_CHAIN, CHALLENGE);

        assertThat(result.isVerified()).isTrue();
        Bundle requirements = requirementsCaptor.getValue();
        assertThat(requirements.getInt("param_max_patch_level_diff_months")).isEqualTo(24);
    }

    @Test
    public void testVerifyTrustToken_returnsResultObject() throws Exception {
        TrustTokenVerificationResult expectedResult =
                new TrustTokenVerificationResult.Builder()
                        .setResultCode(TrustTokenVerificationResult.SUCCESS)
                        .setAttestationLevel(TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG)
                        .setIsCallingPackageSystem(true)
                        .build();
        when(mMockTtm.verifyTrustToken(eq(new TrustToken(TOKEN)), eq(RESPONSE), eq(CHALLENGE)))
                .thenReturn(expectedResult);

        AttestationVerifier.Result result =
                mVerifier.verifyTrustToken(TOKEN, RESPONSE, CHALLENGE);

        assertThat(result.isVerified()).isTrue();
        assertThat(result.getAttestationLevel())
                .isEqualTo(ATTESTATION_LEVEL_STRONG);
    }

    @Test
    public void testVerifyTrustToken_callingPackageNotSystem_failure() throws Exception {
        TrustTokenVerificationResult expectedResult =
                new TrustTokenVerificationResult.Builder()
                        .setResultCode(TrustTokenVerificationResult.SUCCESS)
                        .setAttestationLevel(TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG)
                        .setIsCallingPackageSystem(false)
                        .build();
        when(mMockTtm.verifyTrustToken(eq(new TrustToken(TOKEN)), eq(RESPONSE), eq(CHALLENGE)))
                .thenReturn(expectedResult);

        AttestationVerifier.Result result =
                mVerifier.verifyTrustToken(TOKEN, RESPONSE, CHALLENGE);

        assertThat(result.isVerified()).isFalse();
        assertThat(result.getAttestationLevel())
                .isEqualTo(CompanionDeviceManager.ATTESTATION_LEVEL_NOT_SET);
    }

    @Test
    public void testVerifyTrustToken_failure() throws Exception {
        TrustTokenVerificationResult expectedResult =
                new TrustTokenVerificationResult.Builder()
                        .setResultCode(TrustTokenVerificationResult.FAILURE_SIGNATURE_INVALID)
                        .setAttestationLevel(TrustTokenVerificationResult.ATTESTATION_LEVEL_NOT_SET)
                        .setIsCallingPackageSystem(true)
                        .build();
        when(mMockTtm.verifyTrustToken(eq(new TrustToken(TOKEN)), eq(RESPONSE), eq(CHALLENGE)))
                .thenReturn(expectedResult);

        AttestationVerifier.Result result =
                mVerifier.verifyTrustToken(TOKEN, RESPONSE, CHALLENGE);

        assertThat(result.isVerified()).isFalse();
        assertThat(result.getAttestationLevel())
                .isEqualTo(ATTESTATION_LEVEL_NOT_SET);
    }

    @Test
    public void testResultEqualsAndHashCode() {
        AttestationVerifier.Result r1 =
                new AttestationVerifier.Result(true, ATTESTATION_LEVEL_STRONG);
        AttestationVerifier.Result r2 =
                new AttestationVerifier.Result(true, ATTESTATION_LEVEL_STRONG);
        AttestationVerifier.Result r3 =
                new AttestationVerifier.Result(false, ATTESTATION_LEVEL_STRONG);
        AttestationVerifier.Result r4 =
                new AttestationVerifier.Result(true, ATTESTATION_LEVEL_WEAK);

        assertThat(r1).isEqualTo(r2);
        assertThat(r1.hashCode()).isEqualTo(r2.hashCode());
        assertThat(r1).isNotEqualTo(r3);
        assertThat(r1).isNotEqualTo(r4);
    }

    @Test
    public void testVerifyTrustToken_exception() throws Exception {
        when(mMockTtm.verifyTrustToken(eq(new TrustToken(TOKEN)), eq(RESPONSE), eq(CHALLENGE)))
                .thenThrow(new RuntimeException("Test exception"));

        assertThrows(
                SecureChannelException.class,
                () -> {
                    mVerifier.verifyTrustToken(TOKEN, RESPONSE, CHALLENGE);
                });
    }

    @Test
    public void testGenerateAttestation_avfSuccess() throws Exception {
        Attestation attestation = mVerifier.generateAttestation(Attestation.TYPE_AVF, CHALLENGE);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_AVF);
        assertThat(attestation.getAvfCertificateChain()).isNotNull();
    }

    @Test
    public void testGenerateAttestation_trustTokenSuccess() throws Exception {
        TrustTokenWithChallenge expectedTokenWithChallenge =
                new TrustTokenWithChallenge(new TrustToken(TOKEN), RESPONSE);
        when(mMockTtm.acquireVerifiedDeviceToken(CHALLENGE)).thenReturn(expectedTokenWithChallenge);

        Attestation attestation =
                mVerifier.generateAttestation(Attestation.TYPE_TRUST_TOKEN, CHALLENGE);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_TRUST_TOKEN);
        assertThat(attestation.getTrustToken()).isEqualTo(TOKEN);
        assertThat(attestation.getChallengeResponse()).isEqualTo(RESPONSE);
    }

    @Test
    public void testGenerateAttestation_trustTokenUnavailable_fallbackToAvf() throws Exception {
        when(mMockTtm.acquireVerifiedDeviceToken(CHALLENGE))
                .thenThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_TOKEN_EXHAUSTED));

        Attestation attestation =
                mVerifier.generateAttestation(Attestation.TYPE_TRUST_TOKEN, CHALLENGE);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_AVF);
        assertThat(attestation.getAvfCertificateChain()).isNotNull();
    }

    @Test
    public void testGenerateAttestation_trustAnchorUnavailable_fallbackToAvf() throws Exception {
        when(mMockTtm.acquireVerifiedDeviceToken(CHALLENGE))
                .thenThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_NO_VALID_ANCHOR));

        Attestation attestation =
                mVerifier.generateAttestation(Attestation.TYPE_TRUST_TOKEN, CHALLENGE);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_AVF);
        assertThat(attestation.getAvfCertificateChain()).isNotNull();
    }

    @Test
    public void testGenerateAttestation_unknownType() {
        assertThrows(
                SecureChannelException.class, () -> mVerifier.generateAttestation(999, CHALLENGE));
    }

    private void setupAvfMock(int resultCode) {
        doAnswer(
                        invocation -> {
                            BiConsumer<Integer, VerificationToken> callback =
                                    invocation.getArgument(5);
                            callback.accept(resultCode, null);
                            return null;
                        })
                .when(mMockAvm)
                .verifyAttestation(
                        eq(new AttestationProfile(PROFILE_PEER_DEVICE)),
                        eq(TYPE_CHALLENGE),
                        any(),
                        eq(CERT_CHAIN),
                        any(),
                        any());
    }
}
