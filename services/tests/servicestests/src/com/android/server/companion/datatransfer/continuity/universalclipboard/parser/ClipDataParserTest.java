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

package com.android.server.companion.datatransfer.continuity.universalclipboard.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipDescription;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ClipDataParserTest {

    private static final int CHUNK_SIZE = 512 * 1024;
    private final ClipDataParser mClipDataParser = new ClipDataParser();

    @Test
    public void testParse_plainText() {
        String text = "text content";
        ClipData clipData = ClipData.newPlainText("label", text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clipData.getDescription().setExtras(extras);
        long timestamp = 123456789L;
        clipData.getDescription().setTimestamp(timestamp);

        ParsedClipData parsedData = mClipDataParser.parse(clipData, CHUNK_SIZE);

        assertNotNull(parsedData);
        assertEquals(ClipDescription.MIMETYPE_TEXT_PLAIN, parsedData.metadata().mimeType());
        assertEquals("label", parsedData.metadata().label());
        assertEquals(text.getBytes(StandardCharsets.UTF_8).length, parsedData.metadata().totalSize());
        assertTrue(parsedData.metadata().isSensitive());
        assertEquals(timestamp, parsedData.metadata().timestampWhenCopiedMs());
        assertEquals(1, parsedData.metadata().expectedChunkCount());

        assertEquals(1, parsedData.chunks().size());
        UniversalClipboardClipChunkData chunk = parsedData.chunks().get(0);
        assertTrue(chunk.isFinalChunk());
        assertEquals(0, chunk.chunkId());
        assertEquals(text, chunk.chunkContent().toStringUtf8());
    }

    @Test
    public void testParse_htmlText() {
        String text = "text content";
        String htmlText = "<b>text content</b>";
        ClipData clipData = ClipData.newHtmlText("label", text, htmlText);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
        clipData.getDescription().setExtras(extras);
        long timestamp = 987654321L;
        clipData.getDescription().setTimestamp(timestamp);

        ParsedClipData parsedData = mClipDataParser.parse(clipData, CHUNK_SIZE);

        assertNotNull(parsedData);
        assertEquals(ClipDescription.MIMETYPE_TEXT_HTML, parsedData.metadata().mimeType());
        assertEquals("label", parsedData.metadata().label());
        assertEquals(htmlText.getBytes(StandardCharsets.UTF_8).length, parsedData.metadata().totalSize());
        assertFalse(parsedData.metadata().isSensitive());
        assertEquals(timestamp, parsedData.metadata().timestampWhenCopiedMs());
        assertEquals(1, parsedData.metadata().expectedChunkCount());

        assertEquals(1, parsedData.chunks().size());
        UniversalClipboardClipChunkData chunk = parsedData.chunks().get(0);
        assertTrue(chunk.isFinalChunk());
        assertEquals(htmlText, chunk.chunkContent().toStringUtf8());
    }

    @Test
    public void testParse_largeContent_multipleChunks() {
        // Content size > CHUNK_SIZE
        int largeSize = CHUNK_SIZE + 88 * 1024;
        byte[] largeBytes = new byte[largeSize];
        for (int i = 0; i < largeSize; i++) {
            largeBytes[i] = (byte) ('a' + (i % 26));
        }
        String largeText = new String(largeBytes, StandardCharsets.UTF_8);
        ClipData clipData = ClipData.newPlainText("label", largeText);

        ParsedClipData parsedData = mClipDataParser.parse(clipData, CHUNK_SIZE);

        assertNotNull(parsedData);
        assertEquals(largeSize, parsedData.metadata().totalSize());
        assertEquals("label", parsedData.metadata().label());
        assertEquals(2, parsedData.metadata().expectedChunkCount());
        assertEquals(2, parsedData.chunks().size());

        UniversalClipboardClipChunkData chunk1 = parsedData.chunks().get(0);
        assertFalse(chunk1.isFinalChunk());
        assertEquals(0, chunk1.chunkId());
        assertEquals(CHUNK_SIZE, chunk1.chunkContent().size());

        UniversalClipboardClipChunkData chunk2 = parsedData.chunks().get(1);
        assertTrue(chunk2.isFinalChunk());
        assertEquals(1, chunk2.chunkId());
        assertEquals(88 * 1024, chunk2.chunkContent().size());

        assertEquals(
                largeText,
                chunk1.chunkContent().toStringUtf8() + chunk2.chunkContent().toStringUtf8());
    }

    @Test
    public void testParse_unsupportedType_returnsNull() {
        // Create a ClipData without text or htmlText (e.g., just an Intent)
        ClipData clipData =
                ClipData.newRawUri(
                        "label", android.net.Uri.parse("content://media/external/images/media/1"));

        ParsedClipData parsedData = mClipDataParser.parse(clipData, CHUNK_SIZE);

        assertNull(parsedData);
    }
}
