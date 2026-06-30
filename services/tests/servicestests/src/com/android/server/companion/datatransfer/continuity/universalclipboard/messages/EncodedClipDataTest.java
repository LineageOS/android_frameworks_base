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

package com.android.server.companion.datatransfer.continuity.universalclipboard.messages;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.ProtoTest;

import org.junit.Test;

public class EncodedClipDataTest extends ProtoTest<EncodedClipData> {

    @Override
    protected Proto.Builder<EncodedClipData> newBuilder() {
        return new EncodedClipData.Builder();
    }

    @Test
    public void testRoundTrip_populated() throws Exception {
        EncodedClipDataItem item1 =
                new EncodedClipDataItem.Builder().setText("text1").setHtmlText("html1").build();
        EncodedClipDataItem item2 =
                new EncodedClipDataItem.Builder().setText("text2").setHtmlText("html2").build();

        EncodedClipData value =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setLabel("label")
                                        .setIsSensitive(true)
                                        .setTimestampMs(123456789L)
                                        .build())
                        .addItem(item1)
                        .addItem(item2)
                        .build();

        verifyRoundTrip(value);
    }

    @Test
    public void testBuild_defaultDescription() {
        EncodedClipData value = new EncodedClipData.Builder().build();
        assertNotNull(value.description());
        assertNull(value.description().label());
        assertEquals(0L, value.description().timestampMs());
        assertFalse(value.description().isSensitive());
    }
}
