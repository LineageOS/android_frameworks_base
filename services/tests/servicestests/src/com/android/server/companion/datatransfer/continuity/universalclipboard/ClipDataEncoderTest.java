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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipDescription;
import android.net.Uri;
import android.os.PersistableBundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class ClipDataEncoderTest {

    private static final String TEXT = "test text";
    private static final String HTML_TEXT = "<b>test text</b>";
    private static final Uri URI = Uri.parse("https://www.google.com");
    private static final long TIMESTAMP = 123456789L;

    private ClipDataEncoder mEncoder;

    @Before
    public void setUp() {
        mEncoder = new ClipDataEncoder();
    }

    @Test
    public void testEncode_item() {
        ClipData.Item item =
                new ClipData.Item.Builder()
                        .setText(TEXT)
                        .setHtmlText(HTML_TEXT)
                        .setUri(URI)
                        .build();

        EncodedClipDataItem encodedItem = mEncoder.encode(item);

        assertNotNull(encodedItem);
        assertEquals(TEXT, encodedItem.text());
        assertEquals(HTML_TEXT, encodedItem.htmlText());
        assertNull(encodedItem.uri());
    }

    @Test
    public void testDecode_item() {
        EncodedClipDataItem encodedItem =
                new EncodedClipDataItem.Builder()
                        .setText(TEXT)
                        .setHtmlText(HTML_TEXT)
                        .setUri(URI)
                        .build();

        ClipData.Item decodedItem = mEncoder.decode(encodedItem);

        assertNotNull(decodedItem);
        assertEquals(TEXT, decodedItem.getText().toString());
        assertEquals(HTML_TEXT, decodedItem.getHtmlText());
        assertNull(decodedItem.getUri());
    }

    @Test
    public void testDecode_hasItem_willDecode() {
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("label")
                        .setIsSensitive(true)
                        .setTimestampMs(TIMESTAMP)
                        .setDeviceName("testDevice")
                        .build();

        List<EncodedClipDataItem> items = new ArrayList<>();
        items.add(new EncodedClipDataItem.Builder().setText(TEXT).setHtmlText(HTML_TEXT).build());
        items.add(new EncodedClipDataItem.Builder().setUri(URI).build());

        ClipData decoded = mEncoder.decode(description, items);

        assertNotNull(decoded);
        assertEquals(1, decoded.getItemCount());

        ClipData.Item decodedItem = decoded.getItemAt(0);
        assertEquals(TEXT, decodedItem.getText().toString());
        assertEquals(HTML_TEXT, decodedItem.getHtmlText());

        ClipDescription decodedDescription = decoded.getDescription();
        assertNotNull(decodedDescription);
        assertEquals("label", decodedDescription.getLabel().toString());
        assertEquals(TIMESTAMP, decodedDescription.getTimestamp());
        assertEquals("testDevice", decodedDescription.getSourceDeviceName());
        assertTrue(decodedDescription.isRemoteClipboard());
        assertTrue(decodedDescription.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML));
        assertTrue(decodedDescription.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN));
        assertFalse(decodedDescription.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST));

        PersistableBundle extras = decodedDescription.getExtras();
        assertNotNull(extras);
        assertTrue(extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE));
    }

    @Test
    public void testDecode_noItems_returnsNull() {
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setIsSensitive(false)
                        .setTimestampMs(TIMESTAMP)
                        .build();

        assertNull(mEncoder.decode(description, new ArrayList<>()));
    }
}
