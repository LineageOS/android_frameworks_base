/*
 * Copyright (C) 2022 The Android Open Source Project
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

import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Utilities using a static SecureRandom */
public class SecureRandomUtils {
    private static final SecureRandom RNG = new SecureRandom();

    /** Uses SecureRandom to generate a SecretKey for the specified algorithm and key size. */
    public static SecretKey randomKey(String algorithm, int keyBits)
            throws NoSuchAlgorithmException {
        KeyGenerator keyGenerator = KeyGenerator.getInstance(algorithm);
        keyGenerator.init(keyBits, RNG);
        return keyGenerator.generateKey();
    }

    /** Uses SecureRandom to generate `length` random bytes. */
    public static byte[] randomBytes(int length) {
        byte[] res = new byte[length];
        RNG.nextBytes(res);
        return res;
    }

    /** Uses SecureRandom to generate a random int in [0, bound). */
    public static int randomInt(int bound) {
        return RNG.nextInt(bound);
    }

    /** Uses SecureRandom to generate a random long. */
    public static long randomLong() {
        return RNG.nextLong();
    }
}
