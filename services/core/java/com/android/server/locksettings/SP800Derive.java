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
 * Implementation of NIST SP800-108
 * "Recommendation for Key Derivation Using Pseudorandom Functions"
 * Hardcoded:
 * [PRF=HMAC_SHA256]
 * [CTRLOCATION=BEFORE_FIXED]
 * [RLEN=32_BITS]
 * L = 256
 * L suffix: 32 bits
 */
class SP800Derive {
    private static final int OUTPUT_LENGTH = 32; // length of output in bytes

    private SP800Derive() {}

    private static Mac getMac(byte[] key) {
        try {
            final Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, m.getAlgorithm()));
            if (m.getMacLength() != OUTPUT_LENGTH) {
                throw new IllegalStateException("Wrong output length");
            }
            return m;
        } catch (InvalidKeyException | NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private static void update32(Mac m, int v) {
        m.update(ByteBuffer.allocate(Integer.BYTES).putInt(v).array());
    }

    /** Derives a subkey from the given key, label, and context, using HMAC-SHA256. */
    public static byte[] hmacSha256Derive(byte[] key, byte[] label, byte[] context) {
        final Mac m = getMac(key);
        update32(m, 1); // Hardwired counter value
        m.update(label);
        m.update((byte) 0);
        m.update(context);
        // We add a length field at the end of the context to disambiguate it from the length even
        // in the presence of zero bytes.
        update32(m, context.length * 8);
        update32(m, OUTPUT_LENGTH * 8); // Hardwired output length
        return doFinal(m);
    }

    // Same as m.doFinal(), but returns the output in a non-movable byte array.
    private static byte[] doFinal(Mac m) {
        final byte[] mac = ArrayUtils.newNonMovableByteArray(OUTPUT_LENGTH);
        try {
            m.doFinal(mac, 0);
            return mac;
        } catch (ShortBufferException e) {
            throw new RuntimeException(e);
        }
    }
}
