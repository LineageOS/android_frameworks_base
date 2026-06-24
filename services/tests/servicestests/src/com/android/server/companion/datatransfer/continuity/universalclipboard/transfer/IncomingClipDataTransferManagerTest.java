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

import static com.android.server.testutils.TestUtils.flushLoopers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.TestLooperManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.util.List;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class IncomingClipDataTransferManagerTest {

    private static final int MAX_CHUNK_SIZE = 512 * 1024; // 512KB
    private static final int MAX_CHUNK_COUNT = 100;

    @Mock private ClipDataEncoder mClipDataEncoder;

    private TestLooperManager mTestLooperManager;
    private Handler mHandler;
    private IncomingClipDataTransferManager mIncomingClipDataTransferManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTestLooperManager =
                InstrumentationRegistry.getInstrumentation()
                        .acquireLooperManager(Looper.getMainLooper());
        mHandler = new Handler(Looper.getMainLooper());
        TimeoutManager timeoutManager = new TimeoutManager(mHandler);
        mIncomingClipDataTransferManager =
                new IncomingClipDataTransferManager(
                        mClipDataEncoder, MAX_CHUNK_SIZE, MAX_CHUNK_COUNT, timeoutManager);
    }

    @After
    public void tearDown() {
        flushLoopers(mTestLooperManager);
        mTestLooperManager.release();
    }

    @Test
    public void testStartTransfer_returnsTrueIfNoOtherTransferWithSameIdExists() {
        assertTrue(mIncomingClipDataTransferManager.startTransfer("transfer_id", 1));
    }

    @Test
    public void testStartTransfer_returnsFalseIfOtherTransferWithSameIdExists() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
        assertFalse(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
    }

    @Test
    public void testStartTransfer_returnsFalseIfExpectedChunkCountIsZero() {
        assertFalse(mIncomingClipDataTransferManager.startTransfer("transfer_id", 0));
    }

    @Test
    public void testStartTransfer_returnsFalseIfExpectedChunkCountIsNegative() {
        assertFalse(mIncomingClipDataTransferManager.startTransfer("transfer_id", -1));
    }

    @Test
    public void testStartTransfer_returnsFalseIfExpectedChunkCountIsTooLarge() {
        assertFalse(
                mIncomingClipDataTransferManager.startTransfer("transfer_id", MAX_CHUNK_COUNT + 1));
    }

    @Test
    public void testStartTransfer_schedulesTimeout() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        assertEquals(transferId, msg.obj);
        assertNull("Should only be one message", mTestLooperManager.poll());
    }

    @Test
    public void testProcessChunk_resetsTimeout() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 2));

        assertNull(mIncomingClipDataTransferManager.processChunk(transferId, 0, new byte[1]));

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        assertEquals(transferId, msg.obj);
        assertNull("Old message should have been cancelled", mTestLooperManager.poll());
    }

    @Test
    public void testProcessChunk_completesTransfer_cancelsTimeout() throws IOException {
        String transferId = "transfer_id";
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setIsSensitive(false)
                                        .setTimestampMs(1000L)
                                        .build())
                        .addItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();

        List<byte[]> chunks = Proto.toChunkedBytes(encodedClipData, 1);

        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, chunks.size()));

        for (int i = 0; i < chunks.size() - 1; i++) {
            mIncomingClipDataTransferManager.processChunk(transferId, i, chunks.get(i));
        }

        mIncomingClipDataTransferManager.processChunk(
                transferId, chunks.size() - 1, chunks.getLast());

        assertNull("Timeout should be cancelled on completion", mTestLooperManager.poll());
    }

    @Test
    public void testTimeout_removesTransfer() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        mTestLooperManager.execute(msg);

        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
    }

    @Test
    public void testProcessChunk_multipleChunksForValidTransfer_returnsClipData()
            throws IOException {
        String transferId = "transfer_id";
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setIsSensitive(false)
                                        .setTimestampMs(1000L)
                                        .build())
                        .addItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();

        ClipData expectedClipData = ClipData.newPlainText("label", "content");
        when(mClipDataEncoder.decode(encodedClipData.description(), encodedClipData.items()))
                .thenReturn(expectedClipData);
        List<byte[]> chunks = Proto.toChunkedBytes(encodedClipData, 1);

        // Start a transfer.
        mIncomingClipDataTransferManager.startTransfer(transferId, chunks.size());

        // Confirm all chunks before the last one return null.
        for (int i = 0; i < chunks.size() - 1; i++) {
            assertNull(mIncomingClipDataTransferManager.processChunk(transferId, i, chunks.get(i)));
        }

        // Confirm the last chunk returns the ClipData.
        assertEquals(
                expectedClipData,
                mIncomingClipDataTransferManager.processChunk(
                        transferId, chunks.size() - 1, chunks.get(chunks.size() - 1)));

        // Make sure the transfer is removed from the active transfers by starting a new transfer
        // with the same ID.
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
    }

    @Test
    public void testProcessChunk_tooLargeChunk_fails() {
        String transferId = "id1";
        mIncomingClipDataTransferManager.startTransfer(transferId, 1);

        assertNull(
                mIncomingClipDataTransferManager.processChunk(
                        transferId, 0, new byte[MAX_CHUNK_SIZE + 1]));

        // Transfer should be removed after failure
        assertNull(
                mIncomingClipDataTransferManager.processChunk(
                        transferId, 1, new byte[MAX_CHUNK_SIZE]));
    }

    @Test
    public void testProcessChunk_noTransferWithSameId_returnsNull() {
        assertNull(mIncomingClipDataTransferManager.processChunk("transfer_id", 0, new byte[1]));
    }

    @Test
    public void testProcessChunk_indexLessThanZero_returnsNull() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
        assertNull(mIncomingClipDataTransferManager.processChunk(transferId, -1, new byte[1]));
    }

    @Test
    public void testProcessChunk_indexOutOfBounds_returnsNull() {
        String transferId = "transfer_id";
        assertTrue(mIncomingClipDataTransferManager.startTransfer(transferId, 1));
        assertNull(mIncomingClipDataTransferManager.processChunk(transferId, 1, new byte[1]));
    }
}
