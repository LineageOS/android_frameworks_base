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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import android.os.Bundle;
import android.security.attestationverification.AttestationProfile;
import android.security.attestationverification.AttestationVerificationManager;
import android.security.attestationverification.VerificationToken;
import android.testing.TestableContext;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.infra.AndroidFuture;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** Unit tests for {@link AttestationVerifier}. */
@RunWith(AndroidJUnit4.class)
public class AttestationVerifierTest {

    private static final byte[] TEST_CERT_1 = new byte[] {0x01, 0x02, 0x03};
    private static final byte[] TEST_CERT_2 = new byte[] {0x04, 0x05, 0x06};
    private static final byte[] TEST_CHALLENGE = new byte[] {0x07, 0x08, 0x09, 0x0A};
    private static final String PARAM_OWNED_BY_SYSTEM = "android.key_owned_by_system";

    @Rule
    public final TestableContext mContext =
            new TestableContext(ApplicationProvider.getApplicationContext(), null);

    private AttestationVerificationManager mMockAvm;
    private AttestationVerifier mVerifier;

    @Before
    public void setUp() {
        mMockAvm = mock(AttestationVerificationManager.class);
        mContext.addMockSystemService(AttestationVerificationManager.class, mMockAvm);
        mVerifier = new AttestationVerifier(mContext);
    }

    @Test
    public void testVerifyAttestation_nullCertificates_throwsException() {
        assertThrows(
                NullPointerException.class,
                () -> mVerifier.verifyAttestation(null, TEST_CHALLENGE));
    }

    @Test
    public void testVerifyAttestation_nullChallenge_throwsException() {
        assertThrows(
                NullPointerException.class,
                () -> mVerifier.verifyAttestation(List.of(TEST_CERT_1), null));
    }

    @Test
    public void testVerifyAttestation_emptyCertificates_completesExceptionally() {
        AndroidFuture<Boolean> future = mVerifier.verifyAttestation(List.of(), TEST_CHALLENGE);

        ExecutionException thrown =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertThat(thrown.getCause())
                .isInstanceOf(AttestationVerifier.AttestationVerificationException.class);
        assertThat(thrown.getCause()).hasMessageThat().contains("Certificate list is empty");
    }

    @Test
    public void testVerifyAttestation_nullCertInList_completesExceptionally() {
        AndroidFuture<Boolean> future =
                mVerifier.verifyAttestation(Collections.singletonList(null), TEST_CHALLENGE);

        ExecutionException thrown =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertThat(thrown.getCause())
                .isInstanceOf(AttestationVerifier.AttestationVerificationException.class);
        assertThat(thrown.getCause())
                .hasMessageThat()
                .contains("Certificate at index 0 is null or empty");
    }

    @Test
    public void testVerifyAttestation_emptyCertInList_completesExceptionally() {
        AndroidFuture<Boolean> future =
                mVerifier.verifyAttestation(List.of(new byte[0]), TEST_CHALLENGE);

        ExecutionException thrown =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertThat(thrown.getCause())
                .isInstanceOf(AttestationVerifier.AttestationVerificationException.class);
        assertThat(thrown.getCause())
                .hasMessageThat()
                .contains("Certificate at index 0 is null or empty");
    }

    @Test
    public void testVerifyAttestation_avmNotAvailable_completesExceptionally() {
        TestableContext contextWithoutAvm =
                new TestableContext(ApplicationProvider.getApplicationContext(), null);
        contextWithoutAvm.addMockSystemService(AttestationVerificationManager.class, null);
        AttestationVerifier verifierNoAvm = new AttestationVerifier(contextWithoutAvm);

        AndroidFuture<Boolean> future =
                verifierNoAvm.verifyAttestation(List.of(TEST_CERT_1), TEST_CHALLENGE);

        ExecutionException thrown =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertThat(thrown.getCause())
                .isInstanceOf(AttestationVerifier.AttestationVerificationException.class);
        assertThat(thrown.getCause())
                .hasMessageThat()
                .contains("AttestationVerificationManager is not available");
    }

    @Test
    public void testVerifyAttestation_success_returnsTrue() throws Exception {
        ArgumentCaptor<Bundle> requirementsCaptor = ArgumentCaptor.forClass(Bundle.class);
        ArgumentCaptor<byte[]> attestationCaptor = ArgumentCaptor.forClass(byte[].class);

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
                        attestationCaptor.capture(),
                        any(),
                        any());

        AndroidFuture<Boolean> future =
                mVerifier.verifyAttestation(List.of(TEST_CERT_1, TEST_CERT_2), TEST_CHALLENGE);

        assertThat(future.get(5, TimeUnit.SECONDS)).isTrue();

        Bundle requirements = requirementsCaptor.getValue();
        assertThat(requirements.getByteArray(PARAM_CHALLENGE)).isEqualTo(TEST_CHALLENGE);
        assertThat(requirements.getBoolean(PARAM_OWNED_BY_SYSTEM)).isTrue();

        byte[] expectedAttestation = new byte[] {0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        assertThat(attestationCaptor.getValue()).isEqualTo(expectedAttestation);
    }

    @Test
    public void testVerifyAttestation_verificationFailure_returnsFalse() throws Exception {
        doAnswer(
                        invocation -> {
                            BiConsumer<Integer, VerificationToken> callback =
                                    invocation.getArgument(5);
                            callback.accept(1, null);
                            return null;
                        })
                .when(mMockAvm)
                .verifyAttestation(
                        eq(new AttestationProfile(PROFILE_PEER_DEVICE)),
                        eq(TYPE_CHALLENGE),
                        any(),
                        any(),
                        any(),
                        any());

        AndroidFuture<Boolean> future =
                mVerifier.verifyAttestation(List.of(TEST_CERT_1), TEST_CHALLENGE);

        assertThat(future.get(5, TimeUnit.SECONDS)).isFalse();
    }

    @Test
    public void testVerifyAttestation_avmThrowsException_completesExceptionally() {
        doThrow(new RuntimeException("Service error"))
                .when(mMockAvm)
                .verifyAttestation(any(), eq(TYPE_CHALLENGE), any(), any(), any(), any());

        AndroidFuture<Boolean> future =
                mVerifier.verifyAttestation(List.of(TEST_CERT_1), TEST_CHALLENGE);

        ExecutionException thrown =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertThat(thrown.getCause())
                .isInstanceOf(AttestationVerifier.AttestationVerificationException.class);
        assertThat(thrown.getCause())
                .hasMessageThat()
                .contains("Failed to invoke verifyAttestation");
    }
}
