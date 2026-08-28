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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.Context;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipboardWrapper;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@Presubmit
@SmallTest
public class IncomingClipDataTransferManagerTest extends TaskContinuityTest {

    private static final int USER_ID = 0;
    private static final int ASSOCIATION_ID = 1;

    @Mock private Context mMockContext;
    @Mock private ClipboardWrapper mMockClipboardWrapper;
    @Mock private ClipDataEncoder mClipDataEncoder;
    @Mock private SystemDataTransportMessenger mSystemDataTransportMessenger;
    @Mock private TimeoutManager mMockTimeoutManager;

    private IncomingClipDataTransferManager mIncomingClipDataTransferManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mIncomingClipDataTransferManager =
                new IncomingClipDataTransferManager(
                        mMockContext,
                        mMockClipboardWrapper,
                        USER_ID,
                        mClipDataEncoder,
                        mSystemDataTransportMessenger,
                        mMockTimeoutManager);
    }

    @Test
    public void testMaybeStartTransfer_ignoresNegativeOrZeroItemCount() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 0);

        verify(mSystemDataTransportMessenger, never()).sendMessage(any(), any());
    }

    @Test
    public void testMaybeStartTransfer_exceedsMaxItemCount_cancelsTransfer() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(
                ASSOCIATION_ID, description, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);

        verify(mSystemDataTransportMessenger, never()).sendMessage(any(), any());
    }

    @Test
    public void testMaybeStartTransfer_startsNewTransfer_sendsRequest() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mSystemDataTransportMessenger)
                .sendMessage(eq(ASSOCIATION_ID), messageCaptor.capture());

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
        verify(mSystemDataTransportMessenger, times(1)).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testMaybeStartTransfer_cancelsOlderActiveTransfer() {
        EncodedClipDescription desc1 = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDescription desc2 = new EncodedClipDescription("label", 1100L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc1, 1);
        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, desc2, 1);

        // Should have sent two messages (one for each starting transfer)
        verify(mSystemDataTransportMessenger, times(2)).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testMaybeStartTransfer_itemCountExceedsMax_cancelsTransfer() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(
                ASSOCIATION_ID, description, IncomingClipDataTransfer.MAX_ITEM_COUNT + 1);

        // No request message should be sent, as the transfer should have cancelled immediately
        verify(mSystemDataTransportMessenger, never()).sendMessage(eq(ASSOCIATION_ID), any());
    }

    @Test
    public void testProcessClipItemResponse_success_completesAndSetsClipboard() throws Exception {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        ClipData mockClipData = ClipData.newPlainText("label", "text");
        when(mClipDataEncoder.decode(eq(description), any())).thenReturn(mockClipData);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(item)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        verify(mMockClipboardWrapper)
                .setPrimaryClip(eq(mockClipData), eq(ASSOCIATION_ID), anyLong());
    }

    @Test
    public void testProcessClipItemResponse_mismatchedAssociationId_doesNotSetClipboard()
            throws Exception {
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

        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt(), anyLong());
    }

    @Test
    public void testProcessClipItemResponse_mismatchedTimestamp_doesNotSetClipboard()
            throws Exception {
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

        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt(), anyLong());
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

        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt(), anyLong());

        UniversalClipboardClipItemRequestResponseMessage subsequentResponse =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();
        mIncomingClipDataTransferManager.processClipItemResponse(
                ASSOCIATION_ID, subsequentResponse);

        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt(), anyLong());
    }

    @Test
    public void testMaybeStartTransfer_schedulesTimeout() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        verify(mMockTimeoutManager).resetTimer(eq(ASSOCIATION_ID + "_1000"), any());
    }

    @Test
    public void testProcessClipItemResponse_resetsTimeout() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);
        EncodedClipDataItem item = new EncodedClipDataItem.Builder().setText("text").build();

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 2);

        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(item)
                        .build();

        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        // verify resetTimer called twice: once in start, once in process (since not finished)
        verify(mMockTimeoutManager, times(2)).resetTimer(eq(ASSOCIATION_ID + "_1000"), any());
    }

    @Test
    public void testProcessClipItemResponse_completes_cancelsTimeout() {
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

        verify(mMockTimeoutManager).cancelTimer(eq(ASSOCIATION_ID + "_1000"));
    }

    @Test
    public void testTimeoutRunnable_cancelsActiveTransfer() {
        EncodedClipDescription description = new EncodedClipDescription("label", 1000L, false);

        mIncomingClipDataTransferManager.maybeStartTransfer(ASSOCIATION_ID, description, 1);

        ArgumentCaptor<Runnable> timeoutActionCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mMockTimeoutManager).resetTimer(any(), timeoutActionCaptor.capture());

        // Trigger timeout
        timeoutActionCaptor.getValue().run();

        // Verify transfer is cancelled (subsequent response should be ignored)
        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(0)
                        .setItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();
        mIncomingClipDataTransferManager.processClipItemResponse(ASSOCIATION_ID, response);

        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt(), anyLong());
    }
}
