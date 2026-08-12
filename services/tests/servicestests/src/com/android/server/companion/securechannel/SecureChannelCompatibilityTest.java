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
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;

@RunWith(AndroidJUnit4.class)
public final class SecureChannelCompatibilityTest {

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
    public void testSecureChannel() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V1, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V1, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V1, alice.getPeerVersion());
        assertEquals(SecureChannel.V1, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelV2() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V2, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V2, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V2, alice.getPeerVersion());
        assertEquals(SecureChannel.V2, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelCompatibility_V2_to_V1() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        // Alice is V2, Bob is V1
        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V2, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V1, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V1, alice.getPeerVersion());
        // Alice should operate the V1 protocol since Bob is V1.
        assertEquals(SecureChannel.V1, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelCompatibility_V1_to_V2() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        // Alice is V1, Bob is V2
        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V1, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V2, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        // Bob should operate the V1 protocol since Alice is V1.
        assertEquals(SecureChannel.V1, alice.getPeerVersion());
        assertEquals(SecureChannel.V1, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelV3() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        // We need to mock generateAttestation to return TrustToken for V3
        when(mMockVerifier.generateAttestation(eq(Attestation.TYPE_TRUST_TOKEN), any()))
                .thenReturn(Attestation.forTrustToken(new byte[]{1}, new byte[]{2}));

        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V3, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V3, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V3, alice.getPeerVersion());
        assertEquals(SecureChannel.V3, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelCompatibility_V3_to_V2() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        // Alice is V3, Bob is V2
        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V3, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V2, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V2, alice.getPeerVersion());
        assertEquals(SecureChannel.V3, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }

    @Test
    public void testSecureChannelCompatibility_V2_to_V3() throws Exception {
        PipedInputStream aliceIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream bobOut = new PipedOutputStream(aliceIn);

        PipedInputStream bobIn = new PipedInputStream(1024 * 1024);
        PipedOutputStream aliceOut = new PipedOutputStream(bobIn);

        SecureChannel.Callback aliceCallback = mock(SecureChannel.Callback.class);
        SecureChannel.Callback bobCallback = mock(SecureChannel.Callback.class);

        // Alice is V2, Bob is V3
        SecureChannel alice =
                new SecureChannel(
                        SecureChannel.V2, aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob =
                new SecureChannel(
                        SecureChannel.V3, bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        assertEquals(SecureChannel.V3, alice.getPeerVersion());
        assertEquals(SecureChannel.V2, bob.getPeerVersion());

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }
}
