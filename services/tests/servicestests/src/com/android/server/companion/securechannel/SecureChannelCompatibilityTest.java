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

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
        when(mMockVerifier.verifyAttestation(any(), any())).thenReturn(true);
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
                new SecureChannel(aliceIn, aliceOut, aliceCallback, null, mMockVerifier, 0);
        SecureChannel bob = new SecureChannel(bobIn, bobOut, bobCallback, null, mMockVerifier, 0);

        alice.start();
        bob.start();

        alice.establishSecureConnection();

        verify(aliceCallback, timeout(5000)).onSecureConnection();
        verify(bobCallback, timeout(5000)).onSecureConnection();

        byte[] messageToBob = "Hello Bob".getBytes();
        alice.sendSecureMessage(messageToBob);
        verify(bobCallback, timeout(5000)).onSecureMessageReceived(messageToBob);

        byte[] messageToAlice = "Hello Alice".getBytes();
        bob.sendSecureMessage(messageToAlice);
        verify(aliceCallback, timeout(5000)).onSecureMessageReceived(messageToAlice);
    }
}
