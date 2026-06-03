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

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AttestationTest {

    private static final byte[] CERT_CHAIN = "cert_chain".getBytes();
    private static final byte[] TOKEN = "token".getBytes();
    private static final byte[] RESPONSE = "response".getBytes();

    @Test
    public void testForAvf() {
        Attestation attestation = Attestation.forAvf(CERT_CHAIN);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_AVF);
        assertThat(attestation.getAvfCertificateChain()).isEqualTo(CERT_CHAIN);
        assertThat(attestation.getTrustToken()).isNull();
        assertThat(attestation.getChallengeResponse()).isNull();
    }

    @Test
    public void testForTrustToken() {
        Attestation attestation = Attestation.forTrustToken(TOKEN, RESPONSE);

        assertThat(attestation.getType()).isEqualTo(Attestation.TYPE_TRUST_TOKEN);
        assertThat(attestation.getAvfCertificateChain()).isNull();
        assertThat(attestation.getTrustToken()).isEqualTo(TOKEN);
        assertThat(attestation.getChallengeResponse()).isEqualTo(RESPONSE);
    }

    @Test
    public void testEqualsAndHashCode() {
        Attestation avf1 = Attestation.forAvf(CERT_CHAIN);
        Attestation avf2 = Attestation.forAvf(CERT_CHAIN);
        Attestation avfDifferent = Attestation.forAvf("different".getBytes());
        Attestation tt = Attestation.forTrustToken(TOKEN, RESPONSE);

        assertThat(avf1).isEqualTo(avf2);
        assertThat(avf1.hashCode()).isEqualTo(avf2.hashCode());

        assertThat(avf1).isNotEqualTo(avfDifferent);
        assertThat(avf1).isNotEqualTo(tt);
    }

    @Test
    public void testSerialization_avf() throws Exception {
        Attestation original = Attestation.forAvf(CERT_CHAIN);
        byte[] serialized = original.toByteArray();

        Attestation deserialized = Attestation.parseFrom(serialized);

        assertThat(deserialized).isEqualTo(original);
    }

    @Test
    public void testSerialization_trustToken() throws Exception {
        Attestation original = Attestation.forTrustToken(TOKEN, RESPONSE);
        byte[] serialized = original.toByteArray();

        Attestation deserialized = Attestation.parseFrom(serialized);

        assertThat(deserialized).isEqualTo(original);
    }
}
