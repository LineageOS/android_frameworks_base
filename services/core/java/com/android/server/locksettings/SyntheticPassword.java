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

package com.android.server.locksettings;

import android.annotation.NonNull;
import android.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;

import libcore.util.HexEncoding;

import java.util.Objects;
import java.util.function.IntFunction;

/**
 * A synthetic password (SP) is the main cryptographic secret for a user. The SP is used only as
 * input to a Key Derivation Function (KDF) to derive other keys.
 *
 * <p>SPs are created by {@link SyntheticPassword#create()} as the hash of two random values P0 and
 * P1. E0 (P0 encrypted by an SP-derived key) and P1 can then be stored on-disk. This approach is
 * used instead of direct random generation of the SP so that escrow token-based protectors can
 * protect P0 instead of the SP itself. This makes it possible to cryptographically disable the
 * ability to create and use such protectors by deleting (or never storing) E0 and P1.
 *
 * <p>When protecting the SP directly, use {@link SyntheticPassword#getSyntheticPassword()} to get
 * the raw SP, and later {@link SyntheticPassword#recreateDirectly(byte[])} to re-create the SP.
 * When protecting P0, use {@link SyntheticPassword#getEscrowSecret()} to get P0, and later {@link
 * SyntheticPassword#setEscrowData(byte[], byte[])} followed by {@link
 * SyntheticPassword#recreateFromEscrow()} to re-create the SP.
 */
final class SyntheticPassword {

    // Careful: the SYNTHETIC_PASSWORD_* version numbers are overloaded to identify both the version
    // of the protector and the version of the synthetic password itself. All a user's protectors
    // must use a version that treats the synthetic password itself in a compatible way.
    static final byte VERSION_1 = 1;
    static final byte VERSION_2 = 2;
    static final byte VERSION_3 = 3;

    // The security strength of the synthetic password, in bytes
    private static final int SECURITY_STRENGTH = 256 / 8;

    private static final byte[] PERSONALIZATION_KEY_STORE_PASSWORD = "keystore-password".getBytes();
    private static final byte[] PERSONALIZATION_SP_GK_AUTH = "sp-gk-authentication".getBytes();
    private static final byte[] PERSONALIZATION_FBE_KEY = "fbe-key".getBytes();
    private static final byte[] PERSONALIZATION_AUTHSECRET_KEY = "authsecret-hal".getBytes();
    private static final byte[] PERSONALIZATION_AUTHSECRET_ENCRYPTION_KEY =
            "vendor-authsecret-encryption-key".getBytes();
    private static final byte[] PERSONALIZATION_SP_SPLIT = "sp-split".getBytes();
    private static final byte[] PERSONALIZATION_PASSWORD_HASH = "pw-hash".getBytes();
    private static final byte[] PERSONALIZATION_E0 = "e0-encryption".getBytes();
    private static final byte[] PERSONALIZATION_PASSWORD_METRICS = "password-metrics".getBytes();
    private static final byte[] PERSONALIZATION_CONTEXT =
            "android-synthetic-password-personalization-context".getBytes();
    private final byte mVersion;

    /**
     * Here is the relationship between these fields:
     *
     * <ul>
     *   <li>Generate two random block P0 and P1. P1 is recorded in mEscrowSplit1 but P0 is not.
     *   <li>mSyntheticPassword = hash(P0 || P1)
     *   <li>E0 = P0 encrypted under syntheticPassword, recorded in mEncryptedEscrowSplit0.
     * </ul>
     */
    private @NonNull byte[] mSyntheticPassword;

    private @Nullable byte[] mEncryptedEscrowSplit0;
    private @Nullable byte[] mEscrowSplit1;

    SyntheticPassword(byte version) {
        mVersion = version;
    }

    @VisibleForTesting
    static byte[] bytesToHex(byte[] bytes) {
        return HexEncoding.encodeToString(bytes).getBytes();
    }

    /**
     * Derives a subkey from the synthetic password. For v3 and later synthetic passwords the
     * subkeys are 256-bit; for v1 and v2 they are 512-bit.
     */
    private byte[] deriveSubkey(byte[] personalization) {
        if (mVersion == VERSION_3) {
            return (new SP800Derive(mSyntheticPassword))
                    .withContext(personalization, PERSONALIZATION_CONTEXT);
        } else {
            return SyntheticPasswordCrypto.personalizedHash(personalization, mSyntheticPassword);
        }
    }

    public byte[] deriveKeyStorePassword() {
        return bytesToHex(deriveSubkey(PERSONALIZATION_KEY_STORE_PASSWORD));
    }

    public byte[] deriveGkPassword() {
        return deriveSubkey(PERSONALIZATION_SP_GK_AUTH);
    }

    public byte[] deriveFileBasedEncryptionKey() {
        return deriveSubkey(PERSONALIZATION_FBE_KEY);
    }

    public byte[] deriveVendorAuthSecret() {
        return deriveSubkey(PERSONALIZATION_AUTHSECRET_KEY);
    }

    public byte[] derivePasswordHashFactor() {
        return deriveSubkey(PERSONALIZATION_PASSWORD_HASH);
    }

    /** Derives key used to encrypt password metrics */
    public byte[] deriveMetricsKey() {
        return deriveSubkey(PERSONALIZATION_PASSWORD_METRICS);
    }

    public byte[] deriveVendorAuthSecretEncryptionKey() {
        return deriveSubkey(PERSONALIZATION_AUTHSECRET_ENCRYPTION_KEY);
    }

    /**
     * Assigns escrow data to this synthetic password. This is a prerequisite to call {@link
     * SyntheticPassword#recreateFromEscrow}.
     */
    public void setEscrowData(
            @Nullable byte[] encryptedEscrowSplit0, @Nullable byte[] escrowSplit1) {
        mEncryptedEscrowSplit0 = encryptedEscrowSplit0;
        mEscrowSplit1 = escrowSplit1;
    }

    /**
     * Re-creates a synthetic password from the escrow secret (escrowSplit0, returned from {@link
     * SyntheticPassword#getEscrowSecret}). Escrow data needs to be loaded by {@link #setEscrowData}
     * before calling this.
     */
    public void recreateFromEscrow(byte[] escrowSplit0) {
        Objects.requireNonNull(mEscrowSplit1);
        Objects.requireNonNull(mEncryptedEscrowSplit0);
        recreate(escrowSplit0, mEscrowSplit1);
    }

    /** Re-creates a synthetic password from its raw bytes. */
    public void recreateDirectly(byte[] syntheticPassword) {
        this.mSyntheticPassword =
                ArrayUtils.copyOfArrayNonMovable(syntheticPassword, syntheticPassword.length);
    }

    /** Zeroizes a synthetic password. */
    public void zeroize() {
        ArrayUtils.zeroize(mSyntheticPassword);
        mSyntheticPassword = null;
    }

    /** Generates a new random synthetic password with escrow data. */
    static SyntheticPassword create() {
        return create(SecureRandomUtils::randomBytes);
    }

    /**
     * Generates a new synthetic password from the given seed source, which is called twice to
     * generate two byte arrays of length SECURITY_STRENGTH.
     */
    @VisibleForTesting
    static SyntheticPassword create(IntFunction<byte[]> seedSource) {
        SyntheticPassword result = new SyntheticPassword(VERSION_3);
        byte[] escrowSplit0 = seedSource.apply(SECURITY_STRENGTH);
        byte[] escrowSplit1 = seedSource.apply(SECURITY_STRENGTH);
        result.recreate(escrowSplit0, escrowSplit1);
        byte[] encryptedEscrowSplit0 =
                SyntheticPasswordCrypto.encrypt(
                        result.mSyntheticPassword, PERSONALIZATION_E0, escrowSplit0);
        result.setEscrowData(encryptedEscrowSplit0, escrowSplit1);
        return result;
    }

    /**
     * Re-creates synthetic password from both escrow splits. See javadoc for
     * SyntheticPassword.mSyntheticPassword for details on what each block means.
     */
    private void recreate(byte[] escrowSplit0, byte[] escrowSplit1) {
        mSyntheticPassword =
                bytesToHex(
                        SyntheticPasswordCrypto.personalizedHash(
                                PERSONALIZATION_SP_SPLIT, escrowSplit0, escrowSplit1));
    }

    /**
     * Returns the escrow secret that can be used later to reconstruct this synthetic password from
     * {@link #recreateFromEscrow(byte[])}. Only possible if escrow is not disabled
     * (encryptedEscrowSplit0 known).
     */
    public byte[] getEscrowSecret() {
        if (mEncryptedEscrowSplit0 == null) {
            return null;
        }
        return SyntheticPasswordCrypto.decrypt(
                mSyntheticPassword, PERSONALIZATION_E0, mEncryptedEscrowSplit0);
    }

    /**
     * Gets the E0 value. If the SyntheticPassword was just generated by {@link #create()} this
     * always returns non-null, otherwise this can return null.
     */
    byte[] getEncryptedEscrowSplit0() {
        return mEncryptedEscrowSplit0;
    }

    /**
     * Gets the P1 value. If the SyntheticPassword was just generated by {@link #create()} this
     * always returns non-null, otherwise this can return null.
     */
    byte[] getEscrowSplit1() {
        return mEscrowSplit1;
    }

    /** Returns the raw synthetic password, for later use with {@link #recreateDirectly(byte[])}. */
    public byte[] getSyntheticPassword() {
        return mSyntheticPassword;
    }

    /**
     * Returns the version number of this synthetic password. This version number determines the
     * algorithm used to derive subkeys.
     */
    public byte getVersion() {
        return mVersion;
    }
}
