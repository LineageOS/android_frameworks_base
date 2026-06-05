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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.trusttoken.TrustTokenUnavailableException;
import android.util.Pair;
import android.util.Slog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PrivateKey;
import java.security.ProviderException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.UnrecoverableEntryException;
import java.security.cert.CertificateException;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.InvalidParameterSpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.EncryptedPrivateKeyInfo;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.KeyGenerator;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import co.nstant.in.cbor.CborBuilder;
import co.nstant.in.cbor.CborEncoder;
import co.nstant.in.cbor.CborException;
import co.nstant.in.cbor.model.DataItem;

/**
 * Represents the master key that's used to encrypt and attest per-TrustToken keys.
 *
 * <p>The master key is stored in the hardware-backed keystore, which is used to encrypt and attest
 * the per-TrustToken key. It provides methods to use the per-TrustToken key. The plaintext of the
 * private part of the per-TrustToken key created by this class is never revealed.
 */
final class TrustTokenMasterKey {
    private static final String TAG = "TrustTokenMasterKey";
    private static final String ANDROID_KEY_STORE = "AndroidKeyStore";

    @NonNull private final String mKeyPrefix;
    @NonNull private final KeyStoreHelper mHelper;
    @NonNull private final SecretKey mEncryptionKey;
    private AtomicLong mAttestationKeySequence = new AtomicLong(0);

    @NonNull
    static TrustTokenMasterKey generateMasterKey(@NonNull String keyPrefix) {
        var helper = new KeyStoreHelper();
        var encryptionKey = helper.generateEncryptionKey(encryptionKeyAlias(keyPrefix));
        return new TrustTokenMasterKey(keyPrefix, helper, encryptionKey);
    }

    @Nullable
    static TrustTokenMasterKey fromKeyStore(@NonNull String keyPrefix) {
        var helper = new KeyStoreHelper();
        var encryptionEntry =
                (KeyStore.SecretKeyEntry) helper.getEntry(encryptionKeyAlias(keyPrefix));
        if (encryptionEntry == null) {
            return null;
        }
        return new TrustTokenMasterKey(keyPrefix, helper, encryptionEntry.getSecretKey());
    }

    static void removeFromKeyStore(@NonNull String keyPrefix) {
        var helper = new KeyStoreHelper();
        helper.deleteEntry(encryptionKeyAlias(keyPrefix));
    }

    @NonNull
    byte[] sign(@NonNull TrustTokenKey key, @NonNull byte[] message)
            throws TrustTokenUnavailableException {
        PrivateKey privateKey;
        try {
            privateKey = mHelper.unwrap(mEncryptionKey, key.getPrivateKey(), key.getPublicKey());
        } catch (InvalidKeyException e) {
            throw new TrustTokenUnavailableException(
                    TrustTokenUnavailableException.ERROR_MASTER_KEY, "master key invalidated", e);
        }
        return mHelper.sign(privateKey, message);
    }

    @NonNull
    Pair<List<TrustTokenKey>, TrustTokenBatchAttestation> generatePerTokenKeys(
            int num, CancellationSignal cancellation) throws TrustTokenUnavailableException {
        var keys = new ArrayList<TrustTokenKey>(num);
        MessageDigest digest = mHelper.sha256Digest();
        for (int i = 0; i < num; i += 1) {
            // It takes ~10ms to generate one key. Check for cancellation every 50 keys
            // to balance between the cancellation latency and the performance.
            if (i % 50 == 0) {
                cancellation.throwIfCanceled();
            }
            KeyPair key = mHelper.generateKeyPair();
            byte[] publicKey = mHelper.encodePublic(key.getPublic());
            // Use the public key as the AAD so that we can easily verify that the public key and
            // the private key are a pair.
            byte[] privateKey;
            try {
                privateKey = mHelper.wrap(mEncryptionKey, key.getPrivate(), publicKey);
            } catch (InvalidKeyException e) {
                throw new TrustTokenUnavailableException(
                        TrustTokenUnavailableException.ERROR_MASTER_KEY,
                        "master key invalidated",
                        e);
            }
            digest.update(publicKey);
            keys.add(new TrustTokenKey(publicKey, privateKey));
        }
        // The attestation certificate chain contains short-lived certificates. Since we have little
        // insights into their lifecycles, we generate a new attestation key each time.
        byte[] batchHash = digest.digest();
        var keyAlias = attestationKeyAlias(mKeyPrefix);
        var attestationKey = mHelper.generateAttestationKey(keyAlias);
        var attestation =
                new TrustTokenBatchAttestation(
                        batchHash,
                        mHelper.sign(attestationKey.getPrivateKey(), batchHash),
                        Arrays.asList(attestationKey.getCertificateChain()));
        try {
            mHelper.deleteEntry(keyAlias);
        } catch (IllegalStateException e) {
            Slog.w(TAG, "Failed to delete attestation key after use: " + e.toString());
        }
        return new Pair(keys, attestation);
    }

    private TrustTokenMasterKey(
            @NonNull String keyPrefix,
            @NonNull KeyStoreHelper helper,
            @NonNull SecretKey encryptionKey) {
        mKeyPrefix = keyPrefix;
        mHelper = helper;
        mEncryptionKey = encryptionKey;
    }

    @NonNull
    private String attestationKeyAlias(@NonNull String keyPrefix) {
        // It's ok if this overflows, since we only use it as a unique ID.
        long seq = mAttestationKeySequence.addAndGet(1);
        return keyPrefix + "-attestation-" + String.valueOf(seq);
    }

    @NonNull
    private static String encryptionKeyAlias(@NonNull String keyPrefix) {
        // WARNING: Modifying this invalidates all TrustTokens created before.
        return keyPrefix + "-encryption";
    }

    private static class KeyStoreHelper {
        private static final String ED25519 = "Ed25519";
        // COSE IANA IDs needed for Ed25519 CoseKey
        private static final int KEY_PARAMETER_KEY_TYPE = 1;
        private static final int KEY_TYPE_OKP = 1;
        private static final int KEY_PARAMETER_CURVE = -1;
        private static final int KEY_PARAMETER_X = -2;
        private static final int CURVE_OKP_ED25519 = 6;

        @NonNull private final KeyStore mKeyStore;
        @NonNull private final KeyPairGenerator mPerTokenKeyGenerator;
        @NonNull private final KeyFactory mKeyFactory;

        KeyStoreHelper() {
            try {
                mKeyStore = KeyStore.getInstance(ANDROID_KEY_STORE);
                mKeyStore.load(null);
                mPerTokenKeyGenerator = KeyPairGenerator.getInstance(ED25519);
                mPerTokenKeyGenerator.initialize(255);
                mKeyFactory = KeyFactory.getInstance(ED25519);
            } catch (KeyStoreException
                    | CertificateException
                    | IOException
                    | NoSuchAlgorithmException e) {
                throw new RuntimeException("Failed to initialize KeyStore", e);
            }
        }

        @Nullable
        KeyStore.Entry getEntry(@NonNull String alias) {
            try {
                return mKeyStore.getEntry(alias, null);
            } catch (KeyStoreException | UnrecoverableEntryException e) {
                throw new IllegalStateException("cannot load key " + alias, e);
            } catch (NoSuchAlgorithmException impossible) {
                // CTS guarantees Ed25519 is supported.
                throw new AssertionError(impossible);
            }
        }

        void deleteEntry(@NonNull String alias) {
            try {
                mKeyStore.deleteEntry(alias);
            } catch (KeyStoreException e) {
                throw new IllegalStateException("cannot delete key " + alias, e);
            }
        }

        KeyPair generateKeyPair() {
            return mPerTokenKeyGenerator.generateKeyPair();
        }

        byte[] encodePublic(PublicKey key) {
            byte[] rawKey;
            try {
                rawKey = mKeyFactory.getKeySpec(key, RawEncodedKeySpec.class).getEncoded();
            } catch (InvalidKeySpecException impossible) {
                // This method only encodes the public key, and RawEncodedKeySpec is valid.
                throw new AssertionError(impossible);
            }
            // This must comply with RFC9052 Section 4.1, so that we can match keys by bytes.
            // TODO(b/418280383): Explore if we can use cose_lib.
            List<DataItem> items =
                    new CborBuilder()
                            .addMap()
                            .put(KEY_PARAMETER_KEY_TYPE, KEY_TYPE_OKP)
                            .put(KEY_PARAMETER_CURVE, CURVE_OKP_ED25519)
                            .put(KEY_PARAMETER_X, rawKey)
                            .end()
                            .build();
            var output = new ByteArrayOutputStream();
            var encoder = new CborEncoder(output);
            try {
                encoder.encode(items);
            } catch (CborException impossible) {
                // We should always be able to encode an Ed25519 key.
                throw new AssertionError(impossible);
            }
            return output.toByteArray();
        }

        @NonNull
        byte[] wrap(SecretKey masterKey, PrivateKey toWrap, byte[] aad) throws InvalidKeyException {
            // Use ENCRYPT_MODE instead of WRAP_MODE so that we can do AEAD.
            Cipher cipher = getCipher(Cipher.ENCRYPT_MODE, masterKey, null);
            cipher.updateAAD(aad);
            byte[] wrapped;
            try {
                wrapped =
                        cipher.doFinal(
                                mKeyFactory
                                        .getKeySpec(toWrap, PKCS8EncodedKeySpec.class)
                                        .getEncoded());
            } catch (IllegalBlockSizeException
                    | InvalidKeySpecException
                    | BadPaddingException impossible) {
                // The block size, the key spec and the padding are known to be valid.
                throw new AssertionError(impossible);
            }
            try {
                return new EncryptedPrivateKeyInfo(cipher.getParameters(), wrapped).getEncoded();
            } catch (NoSuchAlgorithmException | IOException impossible) {
                // CTS guarantees AES is supported. The parameters are generated by the code
                // itself, so it should always be valid.
                throw new AssertionError(impossible);
            }
        }

        @NonNull
        PrivateKey unwrap(SecretKey masterKey, byte[] wrapped, byte[] aad)
                throws InvalidKeyException {
            EncryptedPrivateKeyInfo encryptedKey;
            try {
                encryptedKey = new EncryptedPrivateKeyInfo(wrapped);
            } catch (IOException e) {
                throw new IllegalArgumentException("invalid key", e);
            }
            // The decoded params use the OID parameter name, but AndroidKeyStore expects "GCM", so
            // we convert it to GCMParameterSpec explicitly.
            AlgorithmParameterSpec params;
            try {
                params = encryptedKey.getAlgParameters().getParameterSpec(GCMParameterSpec.class);
            } catch (InvalidParameterSpecException e) {
                throw new IllegalArgumentException("invalid key", e);
            }
            Cipher cipher = getCipher(Cipher.DECRYPT_MODE, masterKey, params);
            cipher.updateAAD(aad);
            try {
                return mKeyFactory.generatePrivate(
                        new PKCS8EncodedKeySpec(cipher.doFinal(encryptedKey.getEncryptedData())));
            } catch (InvalidKeySpecException | BadPaddingException | IllegalBlockSizeException e) {
                throw new IllegalArgumentException("invalid key", e);
            }
        }

        @NonNull
        byte[] sign(@NonNull PrivateKey key, @NonNull byte[] message) {
            try {
                Signature signature;
                // TODO(b/468195017): Change to only handle Ed25519 once the issue with loading
                // Ed25519 keys is resolved.
                if (key.getAlgorithm().equals(KeyProperties.KEY_ALGORITHM_EC)) {
                    signature = Signature.getInstance("SHA256withECDSA");
                } else {
                    signature = Signature.getInstance(key.getAlgorithm());
                }
                signature.initSign(key);
                signature.update(message);
                return signature.sign();
            } catch (InvalidKeyException e) {
                throw new IllegalArgumentException("invalid key", e);
            } catch (NoSuchAlgorithmException | SignatureException impossible) {
                // CTS guarantees Ed25519 is supported.
                throw new AssertionError(impossible);
            }
        }

        @NonNull
        MessageDigest sha256Digest() {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        }

        @NonNull
        SecretKey generateEncryptionKey(@NonNull String alias) {
            // Since AndroidKeyStore overwrites existing key with the same alias, we remove the key
            // manually to avoid any incompatibility error.
            try {
                deleteEntry(alias);
            } catch (IllegalStateException e) {
                Slog.w(TAG, "Failed to delete previous encryption key: " + e.toString());
            }
            try {
                var keyGenerator =
                        KeyGenerator.getInstance(
                                KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE);
                keyGenerator.init(
                        new KeyGenParameterSpec.Builder(
                                        alias,
                                        KeyProperties.PURPOSE_ENCRYPT
                                                | KeyProperties.PURPOSE_DECRYPT)
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setKeySize(256)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .build());
                return keyGenerator.generateKey();
            } catch (NoSuchAlgorithmException
                    | NoSuchProviderException
                    | InvalidAlgorithmParameterException impossible) {
                // CTS guarantees AES is supported and that AndroidKeyStore is there.
                throw new AssertionError(impossible);
            }
        }

        @NonNull
        KeyStore.PrivateKeyEntry generateAttestationKey(@NonNull String alias) {
            // Since AndroidKeyStore overwrites existing key with the same alias, we remove the key
            // manually to avoid any incompatibility error.
            try {
                deleteEntry(alias);
            } catch (IllegalStateException e) {
                Slog.w(TAG, "Failed to delete previous attestation key: " + e.toString());
            }
            // TODO(b/468195017): Change to Ed25519 once the issue with loading Ed25519 keys is
            // resolved.
            try {
                var keyPairGenerator =
                        KeyPairGenerator.getInstance(
                                KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEY_STORE);
                keyPairGenerator.initialize(
                        new KeyGenParameterSpec.Builder(
                                        alias,
                                        KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                                .setKeySize(256)
                                .setDigests(KeyProperties.DIGEST_SHA256)
                                .setAttestationChallenge(new byte[] {})
                                .build());
                keyPairGenerator.generateKeyPair();
                return (KeyStore.PrivateKeyEntry) getEntry(alias);
            } catch (ProviderException e) {
                // The attestation can fail, e.g. when RKP is not ready.
                throw new TrustTokenUnavailableException(
                        TrustTokenUnavailableException.ERROR_ATTESTATION,
                        "failed to generate the attestation key",
                        e);
            } catch (NoSuchAlgorithmException
                    | NoSuchProviderException
                    | InvalidAlgorithmParameterException impossible) {
                throw new AssertionError(impossible);
            }
        }

        @NonNull
        private static Cipher getCipher(
                int mode, @NonNull SecretKey key, @Nullable AlgorithmParameterSpec params)
                throws InvalidKeyException {
            Cipher cipher;
            try {
                cipher = Cipher.getInstance("AES/GCM/NoPadding");
            } catch (NoSuchAlgorithmException | NoSuchPaddingException impossible) {
                // CTS guarantees AES/GCM/Nopadding is supported.
                throw new AssertionError(impossible);
            }
            try {
                cipher.init(mode, key, params);
            } catch (InvalidAlgorithmParameterException e) {
                throw new IllegalStateException("invalid key", e);
            }
            return cipher;
        }
    }
}
