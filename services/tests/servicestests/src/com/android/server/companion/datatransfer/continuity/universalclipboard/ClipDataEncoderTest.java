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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipDescription;
import android.net.Uri;
import android.os.PersistableBundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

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
    public void testEncode() {
        ClipData.Item item =
                new ClipData.Item.Builder()
                        .setText(TEXT)
                        .setHtmlText(HTML_TEXT)
                        .setUri(URI)
                        .build();

        ClipDescription description =
                new ClipDescription("label", new String[] {ClipDescription.MIMETYPE_TEXT_HTML});
        description.setTimestamp(TIMESTAMP);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        description.setExtras(extras);

        ClipData clipData = new ClipData(description, item);

        EncodedClipData encoded = mEncoder.encode(clipData);

        assertNotNull(encoded);
        assertNotNull(encoded.description());
        assertTrue(encoded.description().isSensitive());
        assertEquals(TIMESTAMP, encoded.description().timestampMs());
        assertEquals(1, encoded.items().size());

        EncodedClipDataItem encodedItem = encoded.items().get(0);
        assertEquals(TEXT, encodedItem.text());
        assertEquals(HTML_TEXT, encodedItem.htmlText());
        assertEquals(URI, encodedItem.uri());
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
        assertEquals(URI, encodedItem.uri());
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
        assertEquals(URI, decodedItem.getUri());
    }

    @Test
    public void testDecode_hasItem_willDecode() {
        EncodedClipData encoded =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setIsSensitive(true)
                                        .setTimestampMs(TIMESTAMP)
                                        .build())
                        .addItem(
                                new EncodedClipDataItem.Builder()
                                        .setText(TEXT)
                                        .setHtmlText(HTML_TEXT)
                                        .build())
                        .addItem(new EncodedClipDataItem.Builder().setUri(URI).build())
                        .build();

        ClipData decoded = mEncoder.decode(encoded.description(), encoded.items());

        assertNotNull(decoded);
        assertEquals(2, decoded.getItemCount());

        ClipData.Item decodedItem = decoded.getItemAt(0);
        assertEquals(TEXT, decodedItem.getText().toString());
        assertEquals(HTML_TEXT, decodedItem.getHtmlText());

        ClipData.Item decodedItem2 = decoded.getItemAt(1);
        assertEquals(URI, decodedItem2.getUri());

        ClipDescription description = decoded.getDescription();
        assertNotNull(description);
        assertEquals(TIMESTAMP, description.getTimestamp());
        assertTrue(description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML));
        assertTrue(description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN));
        assertTrue(description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST));

        PersistableBundle extras = description.getExtras();
        assertNotNull(extras);
        assertTrue(extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE));
    }

    @Test
    public void testDecode_noItems_returnsNull() {
        EncodedClipData encoded =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setIsSensitive(false)
                                        .setTimestampMs(TIMESTAMP)
                                        .build())
                        .build();

        assertNull(mEncoder.decode(encoded.description(), encoded.items()));
    }
}
