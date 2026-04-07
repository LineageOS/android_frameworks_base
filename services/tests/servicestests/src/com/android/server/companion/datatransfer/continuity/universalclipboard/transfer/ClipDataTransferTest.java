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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipDescription;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.framework.protobuf.ByteString;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ClipDataTransferTest {

    private static final String LABEL = "test_label";
    private static final String PLAIN_TEXT = "plain text content";
    private static final String HTML_TEXT = "<b>html content</b>";
    private static final long TIMESTAMP = 123456789L;

    @Test
    public void testAddChunk_success_plainText() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 2);

        assertEquals(ClipDataTransfer.State.TRANSFERRING, transfer.getState());

        transfer.addChunk(0, ByteString.copyFrom("part 1 ".getBytes(StandardCharsets.UTF_8)));
        assertEquals(ClipDataTransfer.State.TRANSFERRING, transfer.getState());
        assertNull(transfer.getClipData());

        transfer.addChunk(1, ByteString.copyFrom("part 2".getBytes(StandardCharsets.UTF_8)));
        assertEquals(ClipDataTransfer.State.COMPLETED, transfer.getState());

        ClipData clipData = transfer.getClipData();
        assertEquals(LABEL, clipData.getDescription().getLabel());
        assertEquals("part 1 part 2", clipData.getItemAt(0).getText().toString());
        assertTrue(clipData.getDescription().getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE));
        assertTrue(clipData.getDescription().getExtras().getBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE));
        assertEquals(TIMESTAMP, clipData.getDescription().getTimestamp());
    }

    @Test
    public void testAddChunk_success_htmlText() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_HTML, false, TIMESTAMP, 1);

        transfer.addChunk(0, ByteString.copyFrom(HTML_TEXT.getBytes(StandardCharsets.UTF_8)));
        assertEquals(ClipDataTransfer.State.COMPLETED, transfer.getState());

        ClipData clipData = transfer.getClipData();
        assertEquals(LABEL, clipData.getDescription().getLabel());
        assertEquals(HTML_TEXT, clipData.getItemAt(0).getHtmlText());
        assertEquals(TIMESTAMP, clipData.getDescription().getTimestamp());
    }

    @Test
    public void testAddChunk_duplicateId_fails() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 2);

        transfer.addChunk(0, ByteString.copyFrom("part 1".getBytes(StandardCharsets.UTF_8)));
        transfer.addChunk(0, ByteString.copyFrom("part 1 duplicate".getBytes(StandardCharsets.UTF_8)));

        assertEquals(ClipDataTransfer.State.FAILED, transfer.getState());
        assertNull(transfer.getClipData());
    }

    @Test
    public void testAddChunk_outOfRangeId_fails() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 2);

        transfer.addChunk(2, ByteString.copyFrom("out of range".getBytes(StandardCharsets.UTF_8)));

        assertEquals(ClipDataTransfer.State.FAILED, transfer.getState());
        assertNull(transfer.getClipData());
    }

    @Test
    public void testAddChunk_negativeId_fails() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 2);

        transfer.addChunk(-1, ByteString.copyFrom("negative id".getBytes(StandardCharsets.UTF_8)));

        assertEquals(ClipDataTransfer.State.FAILED, transfer.getState());
        assertNull(transfer.getClipData());
    }

    @Test
    public void testAddChunk_afterFailed_ignored() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 2);

        transfer.addChunk(3, ByteString.copyFrom("fail it".getBytes(StandardCharsets.UTF_8)));
        assertEquals(ClipDataTransfer.State.FAILED, transfer.getState());

        transfer.addChunk(0, ByteString.copyFrom("part 1".getBytes(StandardCharsets.UTF_8)));
        assertEquals(ClipDataTransfer.State.FAILED, transfer.getState());
    }

    @Test
    public void testConstructor_zeroExpectedChunks_completedImmediately() {
        ClipDataTransfer transfer = new ClipDataTransfer(
                LABEL, ClipDescription.MIMETYPE_TEXT_PLAIN, true, TIMESTAMP, 0);

        assertEquals(ClipDataTransfer.State.COMPLETED, transfer.getState());
        ClipData clipData = transfer.getClipData();
        assertEquals(LABEL, clipData.getDescription().getLabel());
        assertEquals("", clipData.getItemAt(0).getText().toString());
    }
}
