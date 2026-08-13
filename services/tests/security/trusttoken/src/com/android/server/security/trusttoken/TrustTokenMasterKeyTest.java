/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.security.trusttoken;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.trusttoken.TrustTokenUnavailableException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;

import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.ProviderException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;

import co.nstant.in.cbor.CborDecoder;
import co.nstant.in.cbor.CborException;
import co.nstant.in.cbor.model.ByteString;
import co.nstant.in.cbor.model.DataItem;
import co.nstant.in.cbor.model.MajorType;
import co.nstant.in.cbor.model.Map;
import co.nstant.in.cbor.model.NegativeInteger;
import co.nstant.in.cbor.model.UnsignedInteger;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenMasterKeyTest {

    // COSE IANA IDs needed for Ed25519 CoseKey
    private static final DataItem KEY_PARAMETER_KEY_TYPE = new UnsignedInteger(1);
    private static final DataItem KEY_TYPE_OKP = new UnsignedInteger(1);
    private static final DataItem KEY_PARAMETER_CURVE = new NegativeInteger(-1);
    private static final DataItem KEY_PARAMETER_X = new NegativeInteger(-2);
    private static final DataItem CURVE_OKP_ED25519 = new UnsignedInteger(6);

    private Context mContext;

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .spyStatic(Cipher.class)
                    .mockStatic(TrustTokenMasterKey.KeyPairGeneratorFactory.class)
                    .build();

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        when(TrustTokenMasterKey.KeyPairGeneratorFactory.getInstance(any(), any()))
                .thenAnswer(Answers.CALLS_REAL_METHODS);
    }

    @Test
    public void generateMasterKey_success() throws Exception {
        TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
    }

    @Test
    public void generateMasterKey_fallbackToStrongBox() throws Exception {
        assumeFalse(Build.IS_USER);

        ExtendedMockito.doAnswer(
                        (invocation) -> {
                            KeyPairGenerator generator =
                                    (KeyPairGenerator) invocation.callRealMethod();
                            var spyKeyPairGenerator =
                                    mock(KeyPairGenerator.class, delegatesTo(generator));
                            boolean[] isStrongBox = new boolean[1];
                            doAnswer(
                                            (initInvocation) -> {
                                                AlgorithmParameterSpec spec =
                                                        initInvocation.getArgument(0);
                                                if (spec instanceof KeyGenParameterSpec) {
                                                    isStrongBox[0] =
                                                            ((KeyGenParameterSpec) spec)
                                                                    .isStrongBoxBacked();
                                                }
                                                generator.initialize(spec);
                                                return null;
                                            })
                                    .when(spyKeyPairGenerator)
                                    .initialize((AlgorithmParameterSpec) any());
                            doAnswer(
                                            (generateInvocation) -> {
                                                if (!isStrongBox[0]) {
                                                    throw new ProviderException(
                                                            "Injected non-StrongBox failure");
                                                }
                                                return generator.generateKeyPair();
                                            })
                                    .when(spyKeyPairGenerator)
                                    .generateKeyPair();
                            return spyKeyPairGenerator;
                        })
                .when(() -> TrustTokenMasterKey.KeyPairGeneratorFactory.getInstance(any(), any()));

        // The master key should be successfully generated using StrongBox.
        TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
    }

    @Test
    public void generatePerTokenKey_keyShouldBeEncrypted() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        TrustTokenKey tokenKey =
                masterKey.generatePerTokenKeys(1, new CancellationSignal()).first.get(0);
        // One should not be able to use the private key directly.
        var keyFactory = KeyFactory.getInstance("Ed25519");
        assertThrows(
                InvalidKeySpecException.class,
                () ->
                        keyFactory.generatePrivate(
                                new PKCS8EncodedKeySpec(tokenKey.getPrivateKey())));
    }

    @Test
    public void generatePerTokenKeys_masterKeyInvalidated() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        TrustTokenMasterKey.removeFromKeyStore(mContext, "trust_token-");

        var e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () -> masterKey.generatePerTokenKeys(1, new CancellationSignal()));
        assertThat(e.getErrorCode()).isEqualTo(TrustTokenUnavailableException.ERROR_MASTER_KEY);
    }

    @Test
    public void generatePerTokenKeys_masterKeyInvalidatedAfterCipherInit() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        var cipherInit = new CountDownLatch(1);
        var cipherInitContinue = new CountDownLatch(1);
        when(Cipher.getInstance("AES/GCM/NoPadding"))
                .thenAnswer(
                        (invocation) -> {
                            Cipher cipher = (Cipher) invocation.callRealMethod();
                            var spyCipher = mock(Cipher.class, delegatesTo(cipher));
                            doAnswer(
                                            (initInvocation) -> {
                                                cipher.init(
                                                        initInvocation.getArgument(0),
                                                        (Key) initInvocation.getArgument(1),
                                                        (AlgorithmParameterSpec)
                                                                initInvocation.getArgument(2));
                                                cipherInit.countDown();
                                                cipherInitContinue.await(
                                                        5000, TimeUnit.MILLISECONDS);
                                                return null;
                                            })
                                    .when(spyCipher)
                                    .init(anyInt(), (Key) any(), (AlgorithmParameterSpec) any());
                            return spyCipher;
                        });
        var deletion =
                new Thread(
                        () -> {
                            try {
                                cipherInit.await();
                            } catch (InterruptedException e) {
                            }
                            TrustTokenMasterKey.removeFromKeyStore(mContext, "trust_token-");
                            cipherInitContinue.countDown();
                        });
        deletion.start();
        // No exception is good.
        masterKey.generatePerTokenKeys(1, new CancellationSignal());
        deletion.join(5000);
        assertFalse(deletion.isAlive());
    }

    @Test
    public void sign_success() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        TrustTokenKey tokenKey =
                masterKey.generatePerTokenKeys(1, new CancellationSignal()).first.get(0);
        PublicKey key = decodeCoseKey(tokenKey.getPublicKey());
        byte[] message = "trust_token".getBytes();
        byte[] signature = masterKey.sign(tokenKey, message);
        Signature verifier = Signature.getInstance(key.getAlgorithm());
        verifier.initVerify(key);
        verifier.update(message);
        assertTrue(verifier.verify(signature));
    }

    @Test
    public void sign_unmatched_key() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        var keys = masterKey.generatePerTokenKeys(2, new CancellationSignal()).first;
        var tokenKey =
                new TrustTokenKey(
                        keys.get(0).getPublicKey(),
                        keys.get(1).getWrappingKey(),
                        keys.get(1).getPrivateKey());
        byte[] message = "trust_token".getBytes();
        assertThrows(IllegalArgumentException.class, () -> masterKey.sign(tokenKey, message));
    }

    @Test
    public void sign_different_master_key() throws Exception {
        var masterKey1 = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token1-");
        var masterKey2 = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token2-");
        TrustTokenKey tokenKey =
                masterKey1.generatePerTokenKeys(1, new CancellationSignal()).first.get(0);
        byte[] message = "trust_token".getBytes();
        assertThrows(IllegalArgumentException.class, () -> masterKey2.sign(tokenKey, message));
    }

    @Test
    public void sign_masterKeyInvalidated() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        TrustTokenKey tokenKey =
                masterKey.generatePerTokenKeys(1, new CancellationSignal()).first.get(0);
        byte[] message = "trust_token".getBytes();
        TrustTokenMasterKey.removeFromKeyStore(mContext, "trust_token-");

        var e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () -> masterKey.sign(tokenKey, message));
        assertThat(e.getErrorCode()).isEqualTo(TrustTokenUnavailableException.ERROR_MASTER_KEY);
    }

    @Test
    public void attest_success() throws Exception {
        var masterKey = TrustTokenMasterKey.generateMasterKey(mContext, "trust_token-");
        TrustTokenBatchAttestation attestation =
                masterKey.generatePerTokenKeys(1, new CancellationSignal()).second;
        assertThat(attestation.getBatchHash().length).isGreaterThan(0);
        assertThat(attestation.getSignature().length).isGreaterThan(0);
        assertThat(attestation.getCertificates().size()).isAtLeast(2);
        // TODO(b/468195017): Change to Ed25519 once the issue with loading Ed25519 keys is
        // resolved.
        var verifier = Signature.getInstance("SHA256WithECDSA");
        verifier.initVerify(attestation.getCertificates().get(0));
        verifier.update(attestation.getBatchHash());
        assertThat(verifier.verify(attestation.getSignature())).isTrue();
    }

    private PublicKey decodeCoseKey(byte[] encoded) throws Exception {
        List<DataItem> items;
        try {
            items = CborDecoder.decode(encoded);
        } catch (CborException e) {
            throw new IllegalArgumentException("invalid CBOR: ", e);
        }
        if (items.size() > 1) {
            throw new IllegalArgumentException("the encoded key contains more than one DataItem");
        }
        if (items.get(0).getMajorType() != MajorType.MAP) {
            throw new IllegalArgumentException("invalid CBOR: not a map");
        }
        var coseKey = (Map) items.get(0);
        var keyType = coseKey.get(KEY_PARAMETER_KEY_TYPE);
        var curve = coseKey.get(KEY_PARAMETER_CURVE);
        if (!keyType.equals(KEY_TYPE_OKP) || !curve.equals(CURVE_OKP_ED25519)) {
            throw new IllegalArgumentException(
                    "invalid key: not a Ed25519 key, key_type=" + keyType + ", curve=" + curve);
        }
        var rawKey = coseKey.get(KEY_PARAMETER_X);
        if (rawKey == null || rawKey.getMajorType() != MajorType.BYTE_STRING) {
            throw new IllegalArgumentException("invalid key: invalid parameter");
        }
        return KeyFactory.getInstance("ED25519")
                .generatePublic(new RawEncodedKeySpec(((ByteString) rawKey).getBytes()));
    }
}
