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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.IClipboard;
import android.content.res.Resources;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;

import com.android.internal.R;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;

@Presubmit
public class UniversalClipboardControllerTest extends TaskContinuityTest {

    private static final int MAX_CHUNK_SIZE = 512 * 1024; // 512KB for a single chunk
    private static final int MAX_CHUNK_COUNT = 2;

    private UniversalClipboardController mUniversalClipboardController;

    @Mock private IClipboard mMockIClipboard;
    @Mock private IncomingClipDataTransferManager mMockIncomingClipDataTransferManager;
    @Mock private Resources mResources;
    @Mock private ClipDataEncoder mMockClipDataEncoder;
    @Mock private ToastPresenter mMockToastPresenter;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getResources()).thenReturn(mResources);
        mUniversalClipboardController =
                new UniversalClipboardController(
                        mMockContext,
                        USER_ID,
                        MAX_CHUNK_SIZE,
                        MAX_CHUNK_COUNT,
                        mMockTaskContinuityMessenger,
                        mMockIClipboard,
                        mMockIncomingClipDataTransferManager,
                        mMockClipDataEncoder,
                        mMockToastPresenter);
    }

    @Test
    public void testSendClip_controllerDisabled() {
        mUniversalClipboardController.disable();

        String text = "text content";
        ClipData clipData = ClipData.newPlainText("label", text);

        mUniversalClipboardController.sendClip(clipData);
        verify(mMockTaskContinuityMessenger, never()).sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendClip_clipTooLarge_returnsEarly() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));

        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < MAX_CHUNK_SIZE * 3; i++) {
            longText.append("a");
        }
        ClipData clipData = ClipData.newPlainText("label", "text");
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder().setLabel("label").build())
                        .addItem(
                                new EncodedClipDataItem.Builder()
                                        .setText(longText.toString())
                                        .build())
                        .build();
        when(mMockClipDataEncoder.encode(eq(clipData))).thenReturn(encodedClipData);

        mUniversalClipboardController.sendClip(clipData);

        verify(mMockTaskContinuityMessenger, never()).sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendClip_emitsMessagesFromEncoder() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);
        CharSequence expectedToastMessage = "Clip synced to nearby devices";
        when(mResources.getText(R.string.universal_clipboard_transferred_to_nearby_devices))
                .thenReturn(expectedToastMessage);

        String text = "text content";
        ClipData clipData = ClipData.newPlainText("label", text);
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setLabel("label")
                                        .setIsSensitive(true)
                                        .setTimestampMs(123456789L)
                                        .build())
                        .build();
        when(mMockClipDataEncoder.encode(eq(clipData))).thenReturn(encodedClipData);

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger, times(3)).sendMessage(messageCaptor.capture());

        List<TaskContinuityMessage> sentMessages = messageCaptor.getAllValues();

        UniversalClipboardClipTransferStartMessage metadata =
                sentMessages.get(0).universalClipboardClipTransferStartMessage();
        assertEquals(metadata.expectedChunkCount() + 2, sentMessages.size());

        List<byte[]> chunks = new ArrayList<>();
        for (int i = 1; i < sentMessages.size() - 1; i++) {
            assertThat(sentMessages.get(i).universalClipboardClipTransferChunkMessage())
                    .isNotNull();
            assertThat(
                            sentMessages
                                    .get(i)
                                    .universalClipboardClipTransferChunkMessage()
                                    .transferId())
                    .isEqualTo(metadata.transferId());
            chunks.add(
                    sentMessages
                            .get(i)
                            .universalClipboardClipTransferChunkMessage()
                            .chunkContent());
        }

        UniversalClipboardClipChangedMessage changedMessage =
                sentMessages.get(sentMessages.size() - 1).universalClipboardClipChangedMessage();
        assertThat(changedMessage).isNotNull();
        assertEquals(
                clipData.getDescription().getTimestamp(), changedMessage.creationTimestampMs());

        EncodedClipData actualEmittedClipData =
                new EncodedClipData.Builder().readFromChunks(chunks).build();

        assertEquals(encodedClipData, actualEmittedClipData);
        verify(mMockToastPresenter).showToast(expectedToastMessage);
    }

    @Test
    public void testSendClip_failure_no_toast() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.FAILURE_INTERNAL_ERROR);
        when(mResources.getText(R.string.universal_clipboard_transferred_to_nearby_devices))
                .thenReturn("Clip synced to nearby devices");

        ClipData incomingClipData = ClipData.newPlainText("label", "text content");
        EncodedClipData encodedClipData =
                new EncodedClipData.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder()
                                        .setLabel("label")
                                        .setIsSensitive(true)
                                        .setTimestampMs(123456789L)
                                        .build())
                        .build();
        when(mMockClipDataEncoder.encode(eq(incomingClipData))).thenReturn(encodedClipData);

        mUniversalClipboardController.sendClip(incomingClipData);

        verify(mMockToastPresenter, never()).showToast(any());
    }

    @Test
    public void testOnMetadataReceived_startsDataTransfer() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        int expectedChunkCount = 1;
        UniversalClipboardClipTransferStartMessage metadata =
                new UniversalClipboardClipTransferStartMessage.Builder()
                        .setTransferId(transferId)
                        .setExpectedChunkCount(expectedChunkCount)
                        .setDeviceId("local")
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipTransferStartMessage(metadata)
                        .build());

        verify(mMockIncomingClipDataTransferManager).startTransfer(transferId, expectedChunkCount);
    }

    @Test
    public void testOnChunkReceived_transferManagerReturnsClipData_setsPrimaryClip()
            throws Exception {
        int associationId = 1;
        int expectedChunkCount = 1;
        String transferId = "transfer_id";
        String text = "received text";

        UniversalClipboardClipTransferStartMessage metadata =
                new UniversalClipboardClipTransferStartMessage.Builder()
                        .setTransferId("transfer_id")
                        .setExpectedChunkCount(expectedChunkCount)
                        .setDeviceId("local")
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipTransferStartMessage(metadata)
                        .build());

        verify(mMockIncomingClipDataTransferManager).startTransfer(transferId, expectedChunkCount);

        ClipData mockClipData = ClipData.newPlainText("label", text);
        when(mMockIncomingClipDataTransferManager.processChunk(any(), anyInt(), any()))
                .thenReturn(mockClipData);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
        mockClipData.getDescription().setExtras(extras);
        mockClipData.getDescription().setTimestamp(12345L);
        when(mMockIncomingClipDataTransferManager.processChunk(any(), anyInt(), any()))
                .thenReturn(mockClipData);

        UniversalClipboardClipTransferChunkMessage chunk =
                new UniversalClipboardClipTransferChunkMessage.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setChunkContent(new byte[10])
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipTransferChunkMessage(chunk)
                        .build());

        ArgumentCaptor<ClipData> clipDataCaptor = ArgumentCaptor.forClass(ClipData.class);
        verify(mMockIClipboard)
                .setPrimaryClip(clipDataCaptor.capture(), any(), any(), anyInt(), anyInt());

        ClipData receivedClip = clipDataCaptor.getValue();
        assertEquals(text, receivedClip.getItemAt(0).getText().toString());
        assertTrue(
                receivedClip
                        .getDescription()
                        .getExtras()
                        .getBoolean(ClipDescription.EXTRA_IS_SENSITIVE));
        assertTrue(
                receivedClip
                        .getDescription()
                        .getExtras()
                        .getBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE));
        assertEquals(12345L, receivedClip.getDescription().getTimestamp());
    }

    @Test
    public void testOnMetadataAndChunkReceived_skipIfLocalClipIsNewer() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        long receivedTimestamp = 10000L;
        long localTimestamp = 20000L;

        ClipData mockClipData = ClipData.newPlainText("label", "text");
        mockClipData.getDescription().setTimestamp(receivedTimestamp);
        when(mMockIncomingClipDataTransferManager.processChunk(any(), anyInt(), any()))
                .thenReturn(mockClipData);

        ClipDescription localDescription =
                new ClipDescription("local", new String[] {"text/plain"});
        localDescription.setTimestamp(localTimestamp);
        when(mMockIClipboard.getPrimaryClipDescription(any(), any(), anyInt(), anyInt()))
                .thenReturn(localDescription);

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipTransferChunkMessage(
                                new UniversalClipboardClipTransferChunkMessage.Builder()
                                        .setTransferId(transferId)
                                        .setChunkId(0)
                                        .setChunkContent(new byte[10])
                                        .build())
                        .build());

        verify(mMockIClipboard, times(0)).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }
}
