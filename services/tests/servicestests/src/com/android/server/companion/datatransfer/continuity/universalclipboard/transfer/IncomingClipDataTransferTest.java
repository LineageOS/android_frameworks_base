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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class IncomingClipDataTransferTest {

    private static final int ASSOCIATION_ID = 1;
    private static final long TIMESTAMP = 12345L;
    private static final EncodedClipDescription DESCRIPTION =
            new EncodedClipDescription("label", TIMESTAMP, false);
    private static final EncodedClipDescription DESCRIPTION_MULTIPLE =
            new EncodedClipDescription("label", TIMESTAMP, false);

    @Before
    public void setUp() {}

    private IncomingClipDataTransfer createTransfer(
            EncodedClipDescription description, int itemCount) {
        return new IncomingClipDataTransfer(ASSOCIATION_ID, description, itemCount);
    }

    @Test
    public void testInitialState() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION, 1);
        assertFalse(transfer.isFinished());
        assertEquals(ASSOCIATION_ID, transfer.getAssociationId());
        assertEquals(DESCRIPTION, transfer.getClipDescription());
        assertNull(transfer.getItems());
    }

    @Test
    public void testConstructor_setsFinishedIfExpectedItemCountIsZero() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION, 0);
        assertTrue(transfer.isFinished());
    }

    @Test
    public void testConstructor_setsCancelledIfExpectedItemCountExceedsMax() {
        IncomingClipDataTransfer transfer =
                createTransfer(DESCRIPTION, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);
        assertFalse(transfer.isFinished());
    }

    @Test
    public void testAddClipItem_completesTransfer() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION, 1);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        transfer.addClipItem(0, item);

        assertTrue(transfer.isFinished());
        assertEquals(1, transfer.getItems().size());
        assertEquals(item, transfer.getItems().get(0));
    }

    @Test
    public void testAddClipItem_multipleItems() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION_MULTIPLE, 2);
        EncodedClipDataItem item1 = new EncodedClipDataItem.Builder().setText("text1").build();
        EncodedClipDataItem item2 = new EncodedClipDataItem.Builder().setText("text2").build();

        transfer.addClipItem(0, item1);
        assertFalse(transfer.isFinished());

        transfer.addClipItem(1, item2);
        assertTrue(transfer.isFinished());

        assertEquals(2, transfer.getItems().size());
        assertEquals(item1, transfer.getItems().get(0));
        assertEquals(item2, transfer.getItems().get(1));
    }

    @Test
    public void testAddClipItem_indexMismatch_cancels() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION, 1);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        transfer.addClipItem(1, item);

        assertFalse(transfer.isFinished());
        assertNull(transfer.getItems());
    }

    @Test
    public void testGetNextClipDataItemToRequest() {
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION_MULTIPLE, 2);
        assertEquals(0, transfer.getNextClipDataItemToRequest());

        EncodedClipDataItem item1 = new EncodedClipDataItem.Builder().setText("text1").build();
        transfer.addClipItem(0, item1);
        assertEquals(1, transfer.getNextClipDataItemToRequest());

        EncodedClipDataItem item2 = new EncodedClipDataItem.Builder().setText("text2").build();
        transfer.addClipItem(1, item2);
        assertEquals(-1, transfer.getNextClipDataItemToRequest());
    }

    @Test
    public void testGetNextClipDataItemToRequest_onCancelled_returnsMinusOne() {
        IncomingClipDataTransfer transfer =
                createTransfer(DESCRIPTION, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);
        assertEquals(-1, transfer.getNextClipDataItemToRequest());
    }

    @Test
    public void testGetReceivedTimestampMs() {
        long before = System.currentTimeMillis();
        IncomingClipDataTransfer transfer = createTransfer(DESCRIPTION, 1);
        long after = System.currentTimeMillis();
        assertTrue(transfer.getReceivedTimestampMs() >= before);
        assertTrue(transfer.getReceivedTimestampMs() <= after);
    }
}
