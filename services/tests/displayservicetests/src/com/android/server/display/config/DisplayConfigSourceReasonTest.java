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

package com.android.server.display.config;

import static org.junit.Assert.assertEquals;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DisplayConfigSourceReasonTest {

    @Test
    public void testToString_sources() {
        assertEquals("src:display_xml",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                        DisplayConfigSourceReason.REASON_NONE).toString());

        assertEquals("src:global_xml",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_GLOBAL_XML,
                        DisplayConfigSourceReason.REASON_NONE).toString());

        assertEquals("src:default",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_NONE).toString());

        assertEquals("src:unknown",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_UNKNOWN,
                        DisplayConfigSourceReason.REASON_NONE).toString());
    }

    @Test
    public void testToString_reasons() {
        assertEquals("src:display_xml, display_xml:IDLE_MISSING",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                        DisplayConfigSourceReason.REASON_IDLE_MISSING).toString());

        assertEquals("src:display_xml, display_xml:IDLE_INVALID",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DISPLAY_XML,
                        DisplayConfigSourceReason.REASON_IDLE_INVALID).toString());

        assertEquals("src:default, display_xml:MISSING",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_DISPLAY_MISSING).toString());

        assertEquals("src:default, display_xml:INVALID",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_DISPLAY_INVALID).toString());

        assertEquals("src:default, global_xml:MISSING",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_GLOBAL_MISSING).toString());

        assertEquals("src:default, global_xml:INVALID",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_GLOBAL_INVALID).toString());
    }

    @Test
    public void testToString_combinedIdleAndDisplayReasons() {
        // IDLE_MISSING + DISPLAY_MISSING
        assertEquals("src:default, display_xml:IDLE_MISSING, display_xml:NORMAL_MISSING",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_IDLE_MISSING
                                | DisplayConfigSourceReason.REASON_DISPLAY_MISSING).toString());

        // IDLE_INVALID + DISPLAY_MISSING
        assertEquals("src:default, display_xml:IDLE_INVALID, display_xml:NORMAL_MISSING",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_IDLE_INVALID
                                | DisplayConfigSourceReason.REASON_DISPLAY_MISSING).toString());

        // IDLE_MISSING + DISPLAY_INVALID
        assertEquals("src:default, display_xml:IDLE_MISSING, display_xml:NORMAL_INVALID",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_IDLE_MISSING
                                | DisplayConfigSourceReason.REASON_DISPLAY_INVALID).toString());

        // IDLE_INVALID + DISPLAY_INVALID
        assertEquals("src:default, display_xml:IDLE_INVALID, display_xml:NORMAL_INVALID",
                new DisplayConfigSourceReason(
                        DisplayConfigSourceReason.SOURCE_DEFAULT,
                        DisplayConfigSourceReason.REASON_IDLE_INVALID
                                | DisplayConfigSourceReason.REASON_DISPLAY_INVALID).toString());
    }

    @Test
    public void testToString_allCombined() {
        DisplayConfigSourceReason reason = new DisplayConfigSourceReason(
                DisplayConfigSourceReason.SOURCE_DEFAULT
                        | DisplayConfigSourceReason.REASON_IDLE_MISSING
                        | DisplayConfigSourceReason.REASON_IDLE_INVALID
                        | DisplayConfigSourceReason.REASON_DISPLAY_MISSING
                        | DisplayConfigSourceReason.REASON_DISPLAY_INVALID
                        | DisplayConfigSourceReason.REASON_GLOBAL_MISSING
                        | DisplayConfigSourceReason.REASON_GLOBAL_INVALID);

        assertEquals("src:default, display_xml:IDLE_MISSING, display_xml:IDLE_INVALID, "
                + "display_xml:NORMAL_MISSING, display_xml:NORMAL_INVALID, "
                + "global_xml:MISSING, global_xml:INVALID", reason.toString());
    }
}
