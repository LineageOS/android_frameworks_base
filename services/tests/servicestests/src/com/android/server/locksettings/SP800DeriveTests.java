/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.util.HexDump;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SP800DeriveTests {

    private static final byte[] TEST_KEY =
            HexDump.hexStringToByteArray(
                    "e204d6d466aad507ffaf6d6dab0a5b26152c9e21e764370464e360c8fbc765c6");
    private static final byte[] TEST_LABEL =
            HexDump.hexStringToByteArray("ed8282442dbfe03aaa1799faa5");
    private static final byte[] TEST_CONTEXT = HexDump.hexStringToByteArray("6c0b857412ef52");

    @Test
    public void testHmacSha256Derive() {
        byte[] expected =
                HexDump.hexStringToByteArray(
                        "21658822e750a33d9ed743627697f0ea12543b5edef19cc453f01da949e5e37f");
        byte[] actual = SP800Derive.hmacSha256Derive(TEST_KEY, TEST_LABEL, TEST_CONTEXT);
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testHmacSha512Derive() {
        byte[] expected =
                HexDump.hexStringToByteArray(
                        "a5c4e73fc9f530c970bf2029b42e16eb3170788a97a4024d4fbaed834289f0bf");
        byte[] actual = SP800Derive.hmacSha512Derive(TEST_KEY, TEST_LABEL, TEST_CONTEXT);
        assertThat(actual).isEqualTo(expected);
    }
}
