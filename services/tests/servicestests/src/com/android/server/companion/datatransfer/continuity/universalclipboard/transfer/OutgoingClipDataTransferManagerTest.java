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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.res.Resources;
import android.platform.test.annotations.Presubmit;
import com.android.internal.R;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ToastPresenter;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

@Presubmit
public class OutgoingClipDataTransferManagerTest extends TaskContinuityTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int MAX_CHUNK_SIZE = 512 * 1024; // 512KB for a single chunk
    private static final int MAX_CHUNK_COUNT = 2;

    private OutgoingClipDataTransferManager mOutgoingClipDataTransferManager;

    @Mock private ClipDataEncoder mMockClipDataEncoder;
    @Mock private ToastPresenter mMockToastPresenter;
    @Mock private Resources mResources;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getResources()).thenReturn(mResources);
        when(mResources.getText(R.string.universal_clipboard_transferred_to_nearby_devices))
                .thenReturn("Clip synced to nearby devices");
        mOutgoingClipDataTransferManager =
                new OutgoingClipDataTransferManager(
                        mMockContext,
                        USER_ID,
                        MAX_CHUNK_SIZE,
                        MAX_CHUNK_COUNT,
                        mMockTaskContinuityMessenger,
                        mMockClipDataEncoder,
                        mMockToastPresenter);
    }

    @Test
    public void testSendCurrentClip_nullClip_returnsEarly() throws Exception {
        clearPrimaryClip();

        mOutgoingClipDataTransferManager.sendCurrentClip();

        verify(mMockTaskContinuityMessenger, never()).sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendCurrentClip_emitsMessagesFromEncoder() throws Exception {
        setSendMessageResult(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("label")
                        .setIsSensitive(true)
                        .setTimestampMs(123456789L)
                        .build();
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder().setDescription(description).build();
        ClipData clipData = setPrimaryClip(description, 0);
        when(mMockClipDataEncoder.encode(eq(clipData))).thenReturn(encodedClipData);

        mOutgoingClipDataTransferManager.sendCurrentClip();

        List<TaskContinuityMessage> sentMessages = verifyMessageSent(2);

        UniversalClipboardClipTransferStartMessage metadata =
                (UniversalClipboardClipTransferStartMessage) sentMessages.get(0).data();
        assertEquals(metadata.expectedChunkCount() + 1, sentMessages.size());

        List<byte[]> chunks = new ArrayList<>();
        for (int i = 1; i < sentMessages.size(); i++) {
            assertThat(sentMessages.get(i).data())
                    .isInstanceOf(UniversalClipboardClipTransferChunkMessage.class);
            UniversalClipboardClipTransferChunkMessage chunk =
                    (UniversalClipboardClipTransferChunkMessage) sentMessages.get(i).data();
            assertThat(chunk.transferId()).isEqualTo(metadata.transferId());
            chunks.add(chunk.chunkContent());
        }

        EncodedClipData actualEmittedClipData =
                new EncodedClipData.Builder().readFromChunks(chunks).build();

        assertEquals(encodedClipData, actualEmittedClipData);
        verify(mMockToastPresenter).showToast("Clip synced to nearby devices");
    }

    @Test
    public void testSendCurrentClip_failure_no_toast() throws Exception {
        setSendMessageResult(TaskContinuityMessenger.SendMessageResult.FAILURE_INTERNAL_ERROR);

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("label")
                        .setIsSensitive(true)
                        .setTimestampMs(123456789L)
                        .build();
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder().setDescription(description).build();
        ClipData clipData = setPrimaryClip(description, 0);
        when(mMockClipDataEncoder.encode(eq(clipData))).thenReturn(encodedClipData);

        mOutgoingClipDataTransferManager.sendCurrentClip();

        verify(mMockToastPresenter, never()).showToast(any());
    }

    @Test
    public void testSendClipItemToAssociation_matchSucceeds_sendsMessage() throws Exception {
        int itemId = 42;
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        ClipData clipData = setPrimaryClip(description, 100);
        ClipData.Item clipDataItem = clipData.getItemAt(itemId);

        EncodedClipDataItem encodedClipDataItem =
                new EncodedClipDataItem.Builder().setText("myText").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem))).thenReturn(encodedClipDataItem);
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertResponse(
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(itemId)
                        .setItem(encodedClipDataItem)
                        .build());
    }

    @Test
    public void testSendClipItemToAssociation_labelMismatch_sendsFailure() throws Exception {
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        setPrimaryClip(primaryDescription, 0);
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("differentLabel")
                        .setTimestampMs(1000L)
                        .build();

        sendClipItemAndAssertFailure(
                description,
                42,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode
                        .CURRENT_CLIP_DOES_NOT_MATCH);
    }

    @Test
    public void testSendClipItemToAssociation_timestampMismatch_sendsFailure() throws Exception {
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        setPrimaryClip(primaryDescription, 0);
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(2000L)
                        .build();

        sendClipItemAndAssertFailure(
                description,
                42,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode
                        .CURRENT_CLIP_DOES_NOT_MATCH);
    }

    @Test
    public void testSendClipItemToAssociation_nullClipData_sendsFailure() throws Exception {
        clearPrimaryClip();
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();

        sendClipItemAndAssertFailure(
                description,
                42,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode
                        .CURRENT_CLIP_DOES_NOT_MATCH);
    }

    @Test
    public void testSendClipItemToAssociation_itemIdTooLarge_sendsFailure() throws Exception {
        int itemId = 2; // only 1 item (index 0)
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        setPrimaryClip(description, 1);
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertFailure(
                description,
                itemId,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode.ITEM_ID_NOT_FOUND);
    }

    @Test
    public void testSendClipItemToAssociation_itemIdNegative_sendsFailure() throws Exception {
        int itemId = -1;
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        setPrimaryClip(description, 1);
        setSendMessageResult(ASSOCIATION_ID, TaskContinuityMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertFailure(
                description,
                itemId,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode.ITEM_ID_NOT_FOUND);
    }

    private void sendClipItemAndAssertResponse(
            UniversalClipboardClipItemRequestResponseMessage expectedResponse) {
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                ASSOCIATION_ID, expectedResponse.description(), expectedResponse.itemId());
        List<TaskContinuityMessage> sentMessages = verifyMessageSent(ASSOCIATION_ID, 1);
        TaskContinuityMessage sentMessage = sentMessages.get(0);
        UniversalClipboardClipItemRequestResponseMessage sentData =
                (UniversalClipboardClipItemRequestResponseMessage) sentMessage.data();
        assertThat(sentData).isEqualTo(expectedResponse);
    }

    private void sendClipItemAndAssertFailure(
            EncodedClipDescription description,
            int itemId,
            UniversalClipboardClipItemRequestResponseMessage.FailureCode failureCode) {
        sendClipItemAndAssertResponse(
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(itemId)
                        .setFailureCode(failureCode)
                        .build());
    }

    private ClipData setPrimaryClip(EncodedClipDescription description, int itemCount)
            throws Exception {
        ClipDescription clipDescription = mock(ClipDescription.class);
        when(clipDescription.getLabel()).thenReturn(description.label());
        when(clipDescription.getTimestamp()).thenReturn(description.timestampMs());
        ClipData clipData = mock(ClipData.class);
        when(clipData.getDescription()).thenReturn(clipDescription);
        when(clipData.getItemCount()).thenReturn(itemCount);
        for (int i = 0; i < itemCount; i++) {
            ClipData.Item item = mock(ClipData.Item.class);
            when(clipData.getItemAt(i)).thenReturn(item);
        }
        when(mMockIClipboard.getPrimaryClip(any(), any(), eq(USER_ID), anyInt()))
                .thenReturn(clipData);
        return clipData;
    }

    private void clearPrimaryClip() throws Exception {
        when(mMockIClipboard.getPrimaryClip(any(), any(), eq(USER_ID), anyInt())).thenReturn(null);
    }
}
