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

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.security.trusttoken.TrustTokenVerificationResult;
import android.testing.TestableContext;

import androidx.test.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.Arrays;
import java.util.Collection;

@RunWith(Parameterized.class)
public final class SecureChannelCompatibilityTest {

    static class TestParams {
        final int mInitiatorVersion;
        final int mResponderVersion;
        final int mExpectedPeerVersionOnInitiator;
        final int mExpectedPeerVersionOnResponder;

        private TestParams(Builder builder) {
            this.mInitiatorVersion = builder.mInitiatorVersion;
            this.mResponderVersion = builder.mResponderVersion;
            this.mExpectedPeerVersionOnInitiator = builder.mExpectedPeerVersionOnInitiator;
            this.mExpectedPeerVersionOnResponder = builder.mExpectedPeerVersionOnResponder;
        }

        @Override
        public String toString() {
            return "initiator=" + mInitiatorVersion + ", responder=" + mResponderVersion;
        }

        static class Builder {
            private int mInitiatorVersion;
            private int mResponderVersion;
            private int mExpectedPeerVersionOnInitiator;
            private int mExpectedPeerVersionOnResponder;

            Builder setInitiatorVersion(int version) {
                mInitiatorVersion = version;
                return this;
            }

            Builder setResponderVersion(int version) {
                mResponderVersion = version;
                return this;
            }

            Builder setExpectedPeerVersionOnInitiator(int version) {
                mExpectedPeerVersionOnInitiator = version;
                return this;
            }

            Builder setExpectedPeerVersionOnResponder(int version) {
                mExpectedPeerVersionOnResponder = version;
                return this;
            }

            TestParams build() {
                return new TestParams(this);
            }
        }
    }

    @Parameterized.Parameters(name = "{0}")
    public static Collection<TestParams> data() {
        return Arrays.asList(
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V1)
                        .setResponderVersion(SecureChannel.V1)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V1)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V1)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V2)
                        .setResponderVersion(SecureChannel.V2)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V2)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V2)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V2)
                        .setResponderVersion(SecureChannel.V1)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V1)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V1)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V1)
                        .setResponderVersion(SecureChannel.V2)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V1)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V1)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V3)
                        .setResponderVersion(SecureChannel.V2)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V2)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V3)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V2)
                        .setResponderVersion(SecureChannel.V3)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V3)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V2)
                        .build(),
                new TestParams.Builder()
                        .setInitiatorVersion(SecureChannel.V3)
                        .setResponderVersion(SecureChannel.V3)
                        .setExpectedPeerVersionOnInitiator(SecureChannel.V3)
                        .setExpectedPeerVersionOnResponder(SecureChannel.V3)
                        .build());
    }

    private final TestParams mParams;

    public SecureChannelCompatibilityTest(TestParams params) {
        mParams = params;
    }

    @Rule
    public TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getContext(), null);

    private AttestationVerifier mMockVerifier;

    @Before
    public void setUp() throws Exception {
        mMockVerifier = mock(AttestationVerifier.class);
        when(mMockVerifier.verifyAvf(any(), any())).thenReturn(true);
        when(mMockVerifier.verifyTrustToken(any(), any(), any()))
                .thenReturn(
                        new TrustTokenVerificationResult.Builder()
                                .setResultCode(TrustTokenVerificationResult.SUCCESS)
                                .setAttestationLevel(
                                        TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG)
                                .build());
        when(mMockVerifier.generateAttestation(eq(Attestation.TYPE_AVF), any()))
                .thenReturn(Attestation.forAvf("some-avf".getBytes()));
        when(mMockVerifier.generateAttestation(eq(Attestation.TYPE_TRUST_TOKEN), any()))
                .thenReturn(
                        Attestation.forTrustToken(
                                "some-token".getBytes(), "some-challenge-response".getBytes()));
    }

    @Test
    public void testSecureChannelCompatibility() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        SecureChannel alice =
                new SecureChannel(
                        mParams.mInitiatorVersion,
                        aliceIn,
                        aliceOut,
                        aliceCallback,
                        null,
                        mMockVerifier,
                        0);
        SecureChannel bob =
                new SecureChannel(
                        mParams.mResponderVersion,
                        bobIn,
                        bobOut,
                        bobCallback,
                        null,
                        mMockVerifier,
                        0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(mParams.mExpectedPeerVersionOnInitiator, alice.getPeerVersion());
        assertEquals(mParams.mExpectedPeerVersionOnResponder, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }
}
