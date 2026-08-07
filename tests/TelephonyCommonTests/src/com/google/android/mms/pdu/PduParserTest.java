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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class PduParserTest {

    @Test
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

    @Test
    @SmallTest
    public void testParse_invalidContentTypeIndex_doesNotThrowAIOOBE() {
        byte[] pduData = new byte[] {
            // Headers (Send-Req)
            (byte) 0x8C, (byte) 0x80, // Message-Type: Send-Req
            (byte) 0x98, (byte) '1', (byte) '2', (byte) '3', (byte) 0x00, // Transaction-ID: "123"
            (byte) 0x8D, (byte) 0x90, // MMS-Version: 1.0
            (byte) 0x89, (byte) 0x01, (byte) 0x81, // From: insert-address-token
            (byte) 0x84, (byte) 0xD3, // Content-Type: index 83 (invalid, max is 82)
        };

        PduParser parser = new PduParser(pduData, false);
        try {
            parser.parse();
        } catch (ArrayIndexOutOfBoundsException e) {
            org.junit.Assert.fail("Should not throw ArrayIndexOutOfBoundsException");
        }
    }

    @Test
    @SmallTest
    public void testParse_elementDescriptorWithParams_doesNotThrowNPE() {
        byte[] pduData = new byte[] {
            // Headers (Send-Req)
            (byte) 0x8C, (byte) 0x80, // Message-Type: Send-Req
            (byte) 0x98, (byte) '1', (byte) '2', (byte) '3', (byte) 0x00, // Transaction-ID: "123"
            (byte) 0x8D, (byte) 0x90, // MMS-Version: 1.0
            (byte) 0x89, (byte) 0x01, (byte) 0x81, // From: insert-address-token
            (byte) 0x84, (byte) 0xA3, // Content-Type: multipart/mixed

            // ELEMENT_DESCRIPTOR (which passes null map)
            (byte) 0xB2,
            (byte) 0x03, // Value-length
            (byte) 0xA3, // Media-type: multipart/mixed
            (byte) 0x83, // Parameter: P_TYPE
            (byte) 0x80, // Parameter value: index 0
        };

        PduParser parser = new PduParser(pduData, false);
        try {
            parser.parse();
        } catch (NullPointerException e) {
            org.junit.Assert.fail("Should not throw NullPointerException");
        }
    }

    @Test
    @SmallTest
    public void testParse_emptyCharset_doesNotThrowNPE() {
        byte[] pduData = new byte[] {
            // Headers (Send-Req)
            (byte) 0x8C, (byte) 0x80, // Message-Type: Send-Req
            (byte) 0x98, (byte) '1', (byte) '2', (byte) '3', (byte) 0x00, // Transaction-ID: "123"
            (byte) 0x8D, (byte) 0x90, // MMS-Version: 1.0
            (byte) 0x89, (byte) 0x01, (byte) 0x81, // From: insert-address-token
            (byte) 0x84, // Content-Type
            // Value for Content-Type (with parameters)
            (byte) 0x03, // Value-length
            (byte) 0xA3, // Media-type: multipart/mixed
            (byte) 0x81, // Parameter: P_CHARSET
            (byte) 0x00, // Parameter value: empty string
        };

        PduParser parser = new PduParser(pduData, false);
        try {
            parser.parse();
        } catch (NullPointerException e) {
            org.junit.Assert.fail("Should not throw NullPointerException");
        }
    }

    @Test
    @SmallTest
    public void testPduParserUnderflowOOM() {
        // CONTENT_TYPE (0x84), LENGTH_QUOTE (0x1F), uintvar for Integer.MIN_VALUE, well-known type (0x83)
        byte[] pdu = new byte[] {
                (byte) 0x84,
                (byte) 0x1F,
                (byte) 0x88,
                (byte) 0x80,
                (byte) 0x80,
                (byte) 0x80,
                (byte) 0x00,
                (byte) 0x83
        };

        try {
            PduParser parser = new PduParser(pdu, false);
            // This should not crash with OOM.
            parser.parse();
        } catch (OutOfMemoryError e) {
            fail("Triggered OutOfMemoryError due to integer underflow!");
        }
    }

    @Test
    public void testParse_invalidValueLengthOnAllModifiedHeaders_returnsNull() {
        int[] vulnerableHeaders = new int[] {
            0x87, // DELIVERY_TIME
            0x88, // EXPIRY
            0x89, // FROM
            0x9D, // REPLY_CHARGING_DEADLINE
            0xA0, // PREVIOUSLY_SENT_BY
            0xA1, // PREVIOUSLY_SENT_DATE
            0xA4, // MM_FLAGS
            0xAA, // MBOX_TOTALS
            0xAC  // MBOX_QUOTAS
        };

        for (int header : vulnerableHeaders) {
            byte[] pduData = new byte[] {
                (byte) 0x8C, (byte) 0x82,       // Message-Type: m-notification-ind
                (byte) header, (byte) 0x80      // Header with invalid Value-length (> 31)
            };
            PduParser parser = new PduParser(pduData, false);
            assertNull("Parser should return null without crash for header: " + header,
                    parser.parse());
        }
    }

    @Test
    public void testParse_invalidValueLengthOnPartContentDisposition_returnsNull() {
        // Hits try-catch inside parsePartHeaders() (Content-Disposition: 0xC5)
        byte[] pduData = new byte[] {
            (byte) 0x8C, (byte) 0x84,             // Message-Type: m-retrieve-conf
            (byte) 0x98, (byte) 'a', (byte) 0x00, // Transaction-Id: "a"
            (byte) 0x8D, (byte) 0x90,             // MMS-Version: 1.0
            (byte) 0x84, (byte) 0xA3,             // Content-Type: multipart.mixed
            (byte) 0x01,                          // 1 body part
            (byte) 0x04, (byte) 0x03,             // Header len: 4, Data len: 3
            (byte) 0x80,                          // Part Content-Type: "*/*"
            (byte) 0xC5, (byte) 0x80, (byte) 0x00, // Content-Disposition (0xC5) + invalid len 0x80
            (byte) 'a', (byte) 'b', (byte) 'c'    // Part data
        };
        // MUST pass true for parseContentDisposition to execute L1785-L1796
        PduParser parser = new PduParser(pduData, true);
        assertNull("Parser should return null without crash on invalid Content-Disposition len",
                parser.parse());
    }

    @Test
    public void testParse_unhandledExceptionInHeader_caughtByTopLevelSafetyNet() {
        // Hits top-level try-catch (RuntimeException e) in PduParser.parse() L129-L135
        // Using ELEMENT_DESCRIPTOR (0xB2) which calls parseContentType without local try-catch
        byte[] pduData = new byte[] {
            (byte) 0x8C, (byte) 0x82,       // Message-Type: m-notification-ind
            (byte) 0xB2,                    // ELEMENT_DESCRIPTOR (0xB2)
            (byte) 0x01, (byte) 0x80        // Short len 1 followed by invalid value len 0x80
        };
        PduParser parser = new PduParser(pduData, false);
        assertNull("Top-level parse() safety net should catch unhandled RuntimeException",
                parser.parse());
    }

    @Test
    public void testParse_validModifiedHeaders_success() {
        // Hits normal try-block non-exception paths of modified headers
        // Includes mandatory headers for m-notification-ind (0x82) and valid WSP prefixes
        byte[] pduData = new byte[] {
            (byte) 0x8C, (byte) 0x82,               // Message-Type: m-notification-ind
            (byte) 0x98, (byte) 'T', (byte) 0x00,   // Transaction-Id: "T" (mandatory)
            (byte) 0x8D, (byte) 0x90,               // MMS-Version: 1.0 (mandatory)
            (byte) 0x83, (byte) 'u', (byte) 0x00,   // Content-Location: "u" (mandatory)
            (byte) 0x8A, (byte) 0x80,               // Message-Class: Personal (mandatory)
            (byte) 0x8E, (byte) 0x01, (byte) 0x10,  // Message-Size: len 1, val 16 (mandatory)
            (byte) 0x88, (byte) 0x03, (byte) 0x81,  // Expiry: val-len 3, relative token 0x81
            (byte) 0x01, (byte) 0x10,               // Expiry long-int len 1, val 16
            (byte) 0x87, (byte) 0x03, (byte) 0x81,  // Delivery-Time: val-len 3, relative token
            (byte) 0x01, (byte) 0x20,               // Delivery-Time long-int len 1, val 32
            (byte) 0xA4, (byte) 0x02, (byte) 0x81, (byte) 0x00 // MM-Flags: val-len 2, token 129
        };
        PduParser parser = new PduParser(pduData, false);
        assertNotNull("Parser should successfully parse valid modified headers",
                parser.parse());
    }
}
