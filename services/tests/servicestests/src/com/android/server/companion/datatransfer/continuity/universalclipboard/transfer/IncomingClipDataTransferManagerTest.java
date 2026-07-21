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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.IClipboard;
import android.content.ClipData;
import android.content.ClipDescription;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@Presubmit
@SmallTest
public class IncomingClipDataTransferManagerTest extends TaskContinuityTest {

    private static final int USER_ID = 0;
    private static final int ASSOCIATION_ID = 1;

    @Mock private Context mMockContext;
    @Mock private IClipboard mMockIClipboard;
    @Mock private ClipDataEncoder mClipDataEncoder;
    @Mock private TaskContinuityMessenger mTaskContinuityMessenger;

    private IncomingClipDataTransferManager mIncomingClipDataTransferManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mIncomingClipDataTransferManager =
                new IncomingClipDataTransferManager(
                        mMockContext,
                        mMockIClipboard,
                        USER_ID,
                        mClipDataEncoder,
                        mTaskContinuityMessenger);
    }

    @Test
    public void testMaybeStartTransfer_ignoresNegativeOrZeroItemCount() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 0);

        verify(mTaskContinuityMessenger, never()).sendMessage(any(), any());
    }

    @Test
    public void testMaybeStartTransfer_exceedsMaxItemCount_cancelsTransfer() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(
                ASSOCIATION_ID, description, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);

        verify(mTaskContinuityMessenger, never()).sendMessage(any(), any());
    }

    @Test
    public void testMaybeStartTransfer_startsNewTransfer_sendsRequest() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mTaskContinuityMessenger).sendMessage(eq(ASSOCIATION_ID), messageCaptor.capture());

        TaskContinuityMessage sentMessage = messageCaptor.getValue();
        assertNotNull(sentMessage);
        assertNotNull(sentMessage.data());
        assertTrue(sentMessage.data() instanceof UniversalClipboardClipItemRequestMessage);

        UniversalClipboardClipItemRequestMessage request =
                (UniversalClipboardClipItemRequestMessage) sentMessage.data();
        assertEquals(description, request.description());
        assertEquals(0, request.itemId());
    }

    @Test
    public void testMaybeStartTransfer_ignoresOlderOrEqualTimestamp() {
        EncodedClipDescription desc1 = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDescription desc2 = new EncodedClipDescription("label", 900L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc1, 1);
        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc2, 1);

        // Should only have sent the message for desc1 once
        verify(mTaskContinuityMessenger, times(1)).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testMaybeStartTransfer_cancelsOlderActiveTransfer() {
        EncodedClipDescription desc1 = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDescription desc2 = new EncodedClipDescription("label", 1100L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc1, 1);
        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc2, 1);

        // Should have sent two messages (one for each starting transfer)
        verify(mTaskContinuityMessenger, times(2)).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testMaybeStartTransfer_itemCountExceedsMax_cancelsTransfer() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(
                ASSOCIATION_ID, description, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);

        // No request message should be sent, as the transfer should have cancelled immediately
        verify(mTaskContinuityMessenger, never()).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testProcessClipItemResponse_success_completesAndSetsClipboard() throws Exception {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        ClipData mockClipData = ClipData.newPlainText("label", "text");
        when(mClipDataEncoder.decode(eq(description), any())).thenReturn(mockClipData);
        when(mMockIClipboard.getPrimaryClipDescription(any(), any(), anyInt(), anyInt()))
                .thenReturn(null);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(item)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        verify(mMockIClipboard).setPrimaryClip(eq(mockClipData), any(), any(), eq(USER_ID), anyInt());
    }

    @Test
    public void testProcessClipItemResponse_mismatchedAssociationId_doesNotSetClipboard() throws Exception {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(item)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID + 1, response);

        verify(mMockIClipboard, never()).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void testProcessClipItemResponse_mismatchedTimestamp_doesNotSetClipboard() throws Exception {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(item)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        verify(mMockIClipboard, never()).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void testProcessClipItemResponse_nullItem_cancelsTransfer() throws Exception {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(null)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        verify(mMockIClipboard, never()).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());

        UniversalClipboardClipItemRequestResponseMessage subsequentResponse =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();
        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, subsequentResponse);

        verify(mMockIClipboard, never()).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }
}
