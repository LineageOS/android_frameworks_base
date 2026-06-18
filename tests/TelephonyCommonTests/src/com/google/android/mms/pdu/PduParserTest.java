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

package com.google.android.mms.pdu;

import static org.junit.Assert.assertNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PduParserTest {

    @Test
    @SmallTest
    public void testParse_malformedHugeHeaderLength_doesNotOOM() {
        byte[] pduData = new byte[] {
            // Headers (Send-Req)
            (byte) 0x8C, (byte) 0x80, // Message-Type: Send-Req
            (byte) 0x98, (byte) '1', (byte) '2', (byte) '3', (byte) 0x00, // Transaction-ID: "123"
            (byte) 0x8D, (byte) 0x90, // MMS-Version: 1.0
            (byte) 0x89, (byte) 0x01, (byte) 0x81, // From: insert-address-token
            (byte) 0x84, (byte) 0xA3, // Content-Type: multipart/mixed

            // Body (Multipart)
            (byte) 0x01, // Part count = 1
            // Part 1
            // Part Header Length: 0x7FFFFFFF
            (byte) 0x87, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0x7F,
            (byte) 0x00, // Part Data Length: 0
            (byte) 0x83, // Part Content-Type: text/plain
        };

        PduParser parser = new PduParser(pduData, false);
        assertNull(parser.parse()); // Should return null instead of throwing OOM
    }
}
