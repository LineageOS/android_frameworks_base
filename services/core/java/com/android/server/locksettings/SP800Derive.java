/*
 * Copyright (C) 2018 The Android Open Source Project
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

import com.android.internal.util.ArrayUtils;

import java.nio.ByteBuffer;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

import javax.crypto.Mac;
import javax.crypto.ShortBufferException;
import javax.crypto.spec.SecretKeySpec;

/**
 * Implementation of NIST SP800-108 "Recommendation for Key Derivation Using Pseudorandom
 * Functions".
 *
 * <p>Specifically, this implements "KDF in Counter Mode" using the following parameters:
 *
 * <ol>
 *   <li>[PRF=HMAC_SHA256] or [PRF=HMAC_SHA512] (caller-specified)
 *   <li>[CTRLOCATION=BEFORE_FIXED]
 *   <li>[RLEN=32_BITS]
 *   <li>L = 256
 *   <li>L suffix: 32 bits
 * </ol>
 */
class SP800Derive {
    /**
     * This is the hardcoded output length in bytes.
     *
     * <p>Note that the output length is the same regardless of whether the old MAC algorithm
     * (HMAC-SHA256) or the new MAC algorithm (HMAC-SHA512) is used. The upgrade to HMAC-SHA512 was
     * needed only for its higher internal strength for CNSA compliance. There's no analogous
     * requirement for the output length; 256-bit keys remain standard and perfectly sufficient.
     */
    private static final int OUTPUT_LENGTH = 32;

    private SP800Derive() {}

    private static Mac getMac(byte[] key, String algorithm) {
        try {
            final Mac m = Mac.getInstance(algorithm);
            m.init(new SecretKeySpec(key, algorithm));
            if (m.getMacLength() < OUTPUT_LENGTH) {
                throw new IllegalStateException("Wrong output length");
            }
            return m;
        } catch (InvalidKeyException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void update32(Mac m, int v) {
        m.update(ByteBuffer.allocate(Integer.BYTES).putInt(v).array());
    }

    /** Derives a subkey from the given key, label, and context, using HMAC-SHA256. */
    public static byte[] hmacSha256Derive(byte[] key, byte[] label, byte[] context) {
        return derive(getMac(key, "HmacSHA256"), label, context);
    }

    /** Derives a subkey from the given key, label, and context, using HMAC-SHA512. */
    public static byte[] hmacSha512Derive(byte[] key, byte[] label, byte[] context) {
        return derive(getMac(key, "HmacSHA512"), label, context);
    }

    private static byte[] derive(Mac m, byte[] label, byte[] context) {
        update32(m, 1); // Hardwired counter value
        m.update(label);
        m.update((byte) 0);
        m.update(context);
        // We add a length field at the end of the context to disambiguate it from the length even
        // in the presence of zero bytes.
        update32(m, context.length * 8);
        update32(m, OUTPUT_LENGTH * 8); // Hardwired output length

        // Output the full MAC to a temporary array.
        final byte[] untruncatedMac = ArrayUtils.newNonMovableByteArray(m.getMacLength());
        try {
            m.doFinal(untruncatedMac, 0);
            // Copy and return the first OUTPUT_LENGTH bytes of the MAC.
            return ArrayUtils.copyOfArrayNonMovable(untruncatedMac, OUTPUT_LENGTH);
        } catch (ShortBufferException e) {
            throw new IllegalStateException(e);
        } finally {
            // Zeroize the temporary array.
            ArrayUtils.zeroize(untruncatedMac);
        }
    }
}
