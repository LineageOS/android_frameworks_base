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

import static com.google.common.truth.Truth.assertThat;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class HasherTests {

    @Test
    public void hash_deterministic_sameInputProducesSameHash() {
        String input = "content://com.example.app.provider/foo/bar";
        String hash1 = Hasher.getHash(input, 11, 9);
        String hash2 = Hasher.getHash(input, 11, 9);
        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).isNotEmpty();
        assertThat(hash1.length()).isEqualTo(11);
    }

    @Test
    public void hash_differentInputs_producesDifferentHashes() {
        String input1 = "content://com.example.app.provider/foo/bar";
        String input2 = "content://com.example.app.provider/foo/baz";
        String hash1 = Hasher.getHash(input1, 11, 9);
        String hash2 = Hasher.getHash(input2, 11, 9);
        assertThat(hash1).isNotEqualTo(hash2);
    }

    @Test
    public void hash_nullInput_returnsEmptyString() {
        String hash = Hasher.getHash(null, 11, 9);
        assertThat(hash).isEmpty();
    }

    @Test
    public void hash_negativeTruncBytes_returnsEmptyString() {
        String hash = Hasher.getHash("value", 11, -1);
        assertThat(hash).isEmpty();
    }

    @Test
    public void hash_negativeTruncChars_returnsEmptyString() {
        String hash = Hasher.getHash("value", -1, 9);
        assertThat(hash).isEmpty();
    }

    @Test
    public void hash_noCharacterTruncation_matchesManualSentinel() {
        String input = "content://com.example.app.provider/foo/bar";
        String hashManual = Hasher.getHash(input, Hasher.NO_TRUNCATION, 9);
        assertThat(hashManual).isNotEmpty();
        // 9 bytes in base64 has a length of 12 (ceil(9 * 4 / 3)) without padding.
        assertThat(hashManual.length()).isEqualTo(12);
    }

    @Test
    public void hash_noTruncationsOverload_matchesDoubleManualSentinel() {
        String input = "content://com.example.app.provider/foo/bar";
        String hashOverload = Hasher.getHash(input);
        String hashManual = Hasher.getHash(input, Hasher.NO_TRUNCATION, Hasher.NO_TRUNCATION);
        assertThat(hashOverload).isEqualTo(hashManual);
        // Full SHA-256 (32 bytes) base64 encoded has a length of 43 characters.
        assertThat(hashOverload.length()).isEqualTo(43);
    }

    @Test
    public void hash_noByteTruncationOverload_matchesManualSentinel() {
        String input = "content://com.example.app.provider/foo/bar";
        String hashOverload = Hasher.getHash(input, 11);
        String hashManual = Hasher.getHash(input, 11, Hasher.NO_TRUNCATION);
        assertThat(hashOverload).isEqualTo(hashManual);
        assertThat(hashOverload.length()).isEqualTo(11);
    }

    @Test
    public void hash_largeTruncBytes_clampsToMaxDigestBytesAndSucceeds() {
        String input = "some_value";
        // 100 bytes exceeds 32 bytes (SHA-256 length); should clamp and not crash
        String hash = Hasher.getHash(input, 40, 100);
        assertThat(hash).isNotEmpty();
    }

    @Test
    public void hash_largeTruncChars_clampsToMaxBase64LengthAndSucceeds() {
        String input = "some_value";
        // truncChars = 1000 exceeds base64 length of SHA-256 hash; should clamp and not crash
        String hash = Hasher.getHash(input, 1000, 32);
        assertThat(hash).isNotEmpty();
        assertThat(hash.length()).isLessThan(1000);
    }

    @Test
    public void hash_zeroTruncBytes_truncatesToZero() {
        String input = "content://com.example.app.provider/foo/bar";
        String hashZeroBytes = Hasher.getHash(input, 11, 0);
        assertThat(hashZeroBytes).isEmpty();
    }

    @Test
    public void hash_zeroTruncChars_truncatesToZero() {
        String input = "content://com.example.app.provider/foo/bar";
        String hashZeroChars = Hasher.getHash(input, 0, 9);
        assertThat(hashZeroChars).isEmpty();
    }

    @Test
    public void hash_trimmedString_producesSameHashAsPureString() {
        String untrimmedInput = "  content://com.example.app.provider/foo/bar\n ";
        String pureInput = "content://com.example.app.provider/foo/bar";
        String hash1 = Hasher.getHash(untrimmedInput, 11, 9);
        String hash2 = Hasher.getHash(pureInput, 11, 9);
        assertThat(hash1).isEqualTo(hash2);
    }

    @Test
    public void hash_emptyOrBlankString_returnsEmptyString() {
        // Empty string
        String hashEmpty = Hasher.getHash("", 11, 9);
        assertThat(hashEmpty).isEmpty();

        // Blank string consisting of whitespaces and newlines
        String hashBlank = Hasher.getHash("   \n  ", 11, 9);
        assertThat(hashBlank).isEmpty();
    }
}
