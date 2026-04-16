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

package com.android.server.companion.datatransfer.continuity.universalclipboard.transfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipDescription;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import com.android.framework.protobuf.ByteString;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ClipDataTransferManagerTest {

    private ClipDataTransferManager mManager;

    @Before
    public void setUp() {
        mManager = new ClipDataTransferManager();
    }

    @Test
    public void testStartDataTransfer_success() {
        UniversalClipboardClipMetadata metadata =
                createMetadata("id1", ClipDescription.MIMETYPE_TEXT_PLAIN);
        assertTrue(mManager.startDataTransfer(metadata));
    }

    @Test
    public void testStartDataTransfer_duplicateId_fails() {
        UniversalClipboardClipMetadata metadata =
                createMetadata("id1", ClipDescription.MIMETYPE_TEXT_PLAIN);
        assertTrue(mManager.startDataTransfer(metadata));
        assertFalse(mManager.startDataTransfer(metadata));
    }

    @Test
    public void testProcessChunk_singleChunk_success() {
        String transferId = "id1";
        String text = "hello world";
        UniversalClipboardClipMetadata metadata =
                createMetadata(transferId, ClipDescription.MIMETYPE_TEXT_PLAIN);
        mManager.startDataTransfer(metadata);

        UniversalClipboardClipChunkData chunk = createChunk(transferId, 0, true, text);
        ClipData clipData = mManager.processChunk(chunk);

        assertNotNull(clipData);
        assertEquals(text, clipData.getItemAt(0).getText().toString());
    }

    @Test
    public void testProcessChunk_multipleChunks_success() {
        String transferId = "id1";
        String part1 = "hello ";
        String part2 = "world";
        UniversalClipboardClipMetadata metadata =
                createMetadata(transferId, ClipDescription.MIMETYPE_TEXT_PLAIN, 2);
        mManager.startDataTransfer(metadata);

        UniversalClipboardClipChunkData chunk1 = createChunk(transferId, 0, false, part1);
        assertNull(mManager.processChunk(chunk1));

        UniversalClipboardClipChunkData chunk2 = createChunk(transferId, 1, true, part2);
        ClipData clipData = mManager.processChunk(chunk2);

        assertNotNull(clipData);
        assertEquals(part1 + part2, clipData.getItemAt(0).getText().toString());
    }

    @Test
    public void testProcessChunk_outOfOrderChunk_fails() {
        String transferId = "id1";
        UniversalClipboardClipMetadata metadata =
                createMetadata(transferId, ClipDescription.MIMETYPE_TEXT_PLAIN);
        mManager.startDataTransfer(metadata);

        UniversalClipboardClipChunkData chunk = createChunk(transferId, 1, true, "text");
        assertNull(mManager.processChunk(chunk));

        // Transfer should be removed after failure
        assertNull(mManager.processChunk(createChunk(transferId, 0, true, "text")));
    }

    @Test
    public void testProcessChunk_noActiveTransfer_returnsNull() {
        UniversalClipboardClipChunkData chunk = createChunk("id1", 0, true, "text");
        assertNull(mManager.processChunk(chunk));
    }

    @Test
    public void testProcessChunk_htmlText_success() {
        String transferId = "id1";
        String html = "<b>hello</b>";
        UniversalClipboardClipMetadata metadata =
                createMetadata(transferId, ClipDescription.MIMETYPE_TEXT_HTML);
        mManager.startDataTransfer(metadata);

        UniversalClipboardClipChunkData chunk = createChunk(transferId, 0, true, html);
        ClipData clipData = mManager.processChunk(chunk);

        assertNotNull(clipData);
        assertEquals(html, clipData.getItemAt(0).getHtmlText());
    }

    private UniversalClipboardClipMetadata createMetadata(String id, String mimeType) {
        return createMetadata(id, mimeType, 1);
    }

    private UniversalClipboardClipMetadata createMetadata(
            String id, String mimeType, int chunkCount) {
        return new UniversalClipboardClipMetadata.Builder()
                .setTransferId(id)
                .setMimeType(mimeType)
                .setLabel("label")
                .setExpectedChunkCount(chunkCount)
                .build();
    }

    private UniversalClipboardClipChunkData createChunk(
            String id, int chunkId, boolean isFinal, String content) {
        return new UniversalClipboardClipChunkData.Builder()
                .setTransferId(id)
                .setChunkId(chunkId)
                .setIsFinalChunk(isFinal)
                .setChunkContent(ByteString.copyFrom(content.getBytes(StandardCharsets.UTF_8)))
                .build();
    }
}
