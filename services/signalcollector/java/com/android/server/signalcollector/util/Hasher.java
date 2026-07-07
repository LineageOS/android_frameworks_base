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

package com.android.server.signalcollector.util;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Base64;
import android.util.Slog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Utility class for hashing values using SHA-256 with Base64 encoding and truncation.
 *
 * For hashing values that are logged from either the signal collectors or the
 * anomaly detector.
 */
@Hide
public final class Hasher {
    /** Sentinel value representing no truncation. */
    public static final int NO_TRUNCATION = Integer.MAX_VALUE;

    private static final String HASH_TYPE = "SHA-256";
    private static final String TAG = "Hasher";

    private Hasher() {}

    /**
     * Generates a SHA-256 hash with Base64 encoding, without any byte or character truncation.
     *
     * Convenience overload for {@link #getHash(String, int, int)} with truncChars and truncBytes
     * set to {@link #NO_TRUNCATION}.
     *
     * @param valueToHash The input string to hash.
     * @return The final Base64-encoded hash string, or empty string if invalid input.
     */
    @NonNull
    public static String getHash(@Nullable String valueToHash) {
        return getHash(valueToHash, NO_TRUNCATION, NO_TRUNCATION);
    }

    /**
     * Generates a SHA-256 hash with Base64 encoding and character truncation, but without any byte
     * truncation.
     *
     * Convenience overload for {@link #getHash(String, int, int)} with truncBytes set to
     * {@link #NO_TRUNCATION}.
     *
     * @param valueToHash The input string to hash.
     * @param truncChars The number of characters to truncate the Base64-encoded string to, or
     *                   {@link #NO_TRUNCATION} to perform no character truncation.
     * @return The final truncated Base64-encoded hash string, or empty string if invalid input.
     */
    @NonNull
    public static String getHash(@Nullable String valueToHash, int truncChars) {
        return getHash(valueToHash, truncChars, NO_TRUNCATION);
    }

    /**
     * Generates a SHA-256 hash with Base64 encoding, performing both character and byte
     * truncation as specified.
     *
     * @param valueToHash The input string to hash. This value will be trimmed before hashing.
     * @param truncChars The number of characters to truncate the Base64-encoded string to, or
     *                   {@link #NO_TRUNCATION} to perform no character truncation.
     * @param truncBytes The number of byte slice to truncate the SHA-256 hash array, or
     *                   {@link #NO_TRUNCATION} to perform no byte truncation.
     * @return The final truncated Base64-encoded hash string, or empty string if invalid input.
     */
    @NonNull
    public static String getHash(@Nullable String valueToHash, int truncChars, int truncBytes) {
        if (valueToHash == null || truncChars < 0 || truncBytes < 0) {
            return "";
        }

        String trimmed = valueToHash.trim();
        if (trimmed.isEmpty()) {
            return "";
        }

        MessageDigest messageDigest;
        try {
            messageDigest = MessageDigest.getInstance(HASH_TYPE);
        } catch (NoSuchAlgorithmException e) {
            Slog.e(TAG, "Could not find " + HASH_TYPE + " algorithm", e);
            throw new RuntimeException(e);
        }

        messageDigest.update(trimmed.getBytes(StandardCharsets.UTF_8));
        byte[] hashSignature = messageDigest.digest();
        hashSignature = Arrays.copyOf(hashSignature, Math.min(truncBytes, hashSignature.length));

        String base64Hash =
                Base64.encodeToString(hashSignature, Base64.NO_PADDING | Base64.NO_WRAP);

        return base64Hash.substring(0, Math.min(base64Hash.length(), truncChars));
    }
}
