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

package com.android.internal.telephony.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.provider.Telephony;

import com.android.internal.telephony.SmsMessageBase;

import org.junit.Test;

public class ExtractAddrSpecTest {

    @Test
    public void testExtractAddrSpec_normal() {
        // Test standard email address extraction
        assertEquals("user@example.com", Telephony.Mms.extractAddrSpec("Name <user@example.com>"));
        assertEquals("<user@example.com>", Telephony.Mms.extractAddrSpec("<user@example.com>"));
        assertEquals("user@example.com",
                Telephony.Mms.extractAddrSpec("  Name  <user@example.com>  "));

        // If pattern does not match, return original string
        assertEquals("user@example.com", Telephony.Mms.extractAddrSpec("user@example.com"));
        assertEquals("just_name", Telephony.Mms.extractAddrSpec("just_name"));

        // Test long display name cases (limit is 512 characters)
        String longName240 = new String(new char[240]).replace('\0', 'A');
        String validLongAddress = longName240 + " <user@example.com>";
        assertEquals("user@example.com", Telephony.Mms.extractAddrSpec(validLongAddress));

        String longName500 = new String(new char[500]).replace('\0', 'A');
        String invalidTooLongAddress = longName500 + " <user@example.com>";
        assertEquals(invalidTooLongAddress, Telephony.Mms.extractAddrSpec(invalidTooLongAddress));
    }

    @Test
    public void testExtractAddrSpec_longSpacesReDoS() {
        // Prior to the fix, this would cause catastrophic backtracking and hang the test.
        // With the fix (possessive quantifiers + length guard), it should return instantly.
        String longSpaces = new String(new char[2000]).replace('\0', ' ');

        long startTime = System.currentTimeMillis();
        String result = Telephony.Mms.extractAddrSpec(longSpaces);
        long duration = System.currentTimeMillis() - startTime;

        // Should return the original string because it does not match the pattern
        assertEquals(longSpaces, result);
        // It must finish quickly (usually < 10ms, but we set a generous limit of 500ms
        // for test stability)
        assertTrue("ReDoS detected! Method took too long: " + duration + "ms", duration < 500);
    }

    @Test
    public void testSmsMessageBase_isEmailAddress() {
        assertTrue(SmsMessageBase.isEmailAddress("Name <user@example.com>"));
        assertTrue(SmsMessageBase.isEmailAddress("user@example.com"));
        assertFalse(SmsMessageBase.isEmailAddress("not_an_email"));

        // ReDoS check
        String longSpaces = new String(new char[2000]).replace('\0', ' ');
        long startTime = System.currentTimeMillis();
        boolean result = SmsMessageBase.isEmailAddress(longSpaces);
        long duration = System.currentTimeMillis() - startTime;

        assertFalse(result);
        assertTrue("ReDoS in SmsMessageBase! Method took too long: " + duration + "ms",
                duration < 500);
    }
}
