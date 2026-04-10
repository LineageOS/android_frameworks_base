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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.IClipboard;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;

import com.android.framework.protobuf.ByteString;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;
import com.android.server.companion.datatransfer.continuity.universalclipboard.parser.ClipDataParser;
import com.android.server.companion.datatransfer.continuity.universalclipboard.parser.ParsedClipData;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Presubmit
public class UniversalClipboardControllerTest extends TaskContinuityTest {

    private static final int CHUNK_SIZE = 512 * 1024;

    private UniversalClipboardController mUniversalClipboardController;

    @Mock private IClipboard mMockIClipboard;
    @Mock private ClipDataParser mMockClipDataParser;

    @Before
    public void setUp() throws Exception {
        mUniversalClipboardController =
                new UniversalClipboardController(
                        mMockContext,
                        USER_ID,
                        mMockTaskContinuityMessenger,
                        mMockIClipboard,
                        mMockClipDataParser);
    }

    @Test
    public void testSendClip_plainText() {
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(), any()))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        String text = "text content";
        ClipData clipData = ClipData.newPlainText("label", text);
        String transferId = "transfer_id";
        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(text.length())
                        .setSensitive(true)
                        .setTimestampWhenCopiedMs(123456789L)
                        .build();
        UniversalClipboardClipChunkData chunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFromUtf8(text))
                        .build();
        when(mMockClipDataParser.parse(eq(clipData), eq(CHUNK_SIZE)))
                .thenReturn(new ParsedClipData(metadata, List.of(chunk)));

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger, times(2))
                .sendMessage(eq(new int[] {associationId}), messageCaptor.capture());

        List<TaskContinuityMessage> sentMessages = messageCaptor.getAllValues();

        assertEquals(metadata, sentMessages.get(0).universalClipboardClipMetadata());
        assertEquals(chunk, sentMessages.get(1).universalClipboardClipChunkData());
    }

    @Test
    public void testSendClip_htmlText() {
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(), any()))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        String text = "text content";
        String htmlText = "<b>text content</b>";
        ClipData clipData = ClipData.newHtmlText("label", text, htmlText);
        String transferId = "transfer_id";
        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                        .setTotalSize(htmlText.length())
                        .setSensitive(false)
                        .setTimestampWhenCopiedMs(987654321L)
                        .build();
        UniversalClipboardClipChunkData chunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFromUtf8(htmlText))
                        .build();
        when(mMockClipDataParser.parse(eq(clipData), eq(CHUNK_SIZE)))
                .thenReturn(new ParsedClipData(metadata, List.of(chunk)));

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger, times(2))
                .sendMessage(eq(new int[] {associationId}), messageCaptor.capture());

        List<TaskContinuityMessage> sentMessages = messageCaptor.getAllValues();

        assertEquals(metadata, sentMessages.get(0).universalClipboardClipMetadata());
        assertEquals(chunk, sentMessages.get(1).universalClipboardClipChunkData());
    }

    @Test
    public void testSendClip_multipleChunks() {
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(), any()))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        ClipData clipData = ClipData.newPlainText("label", "large content");
        String transferId = "transfer_id";
        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(1000)
                        .build();
        UniversalClipboardClipChunkData chunk1 =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(false)
                        .setChunkContent(ByteString.copyFrom(new byte[512]))
                        .build();
        UniversalClipboardClipChunkData chunk2 =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(1)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFrom(new byte[488]))
                        .build();
        when(mMockClipDataParser.parse(eq(clipData), eq(CHUNK_SIZE)))
                .thenReturn(new ParsedClipData(metadata, List.of(chunk1, chunk2)));

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger, times(3))
                .sendMessage(eq(new int[] {associationId}), messageCaptor.capture());

        List<TaskContinuityMessage> sentMessages = messageCaptor.getAllValues();

        assertEquals(metadata, sentMessages.get(0).universalClipboardClipMetadata());
        assertEquals(chunk1, sentMessages.get(1).universalClipboardClipChunkData());
        assertEquals(chunk2, sentMessages.get(2).universalClipboardClipChunkData());
    }

    @Test
    public void testSendClip_unsupportedType_aborts() {
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));

        ClipData clipData =
                ClipData.newRawUri(
                        "label", android.net.Uri.parse("content://media/external/images/media/1"));
        when(mMockClipDataParser.parse(eq(clipData), eq(CHUNK_SIZE))).thenReturn(null);

        mUniversalClipboardController.sendClip(clipData);

        verify(mMockTaskContinuityMessenger, times(0)).sendMessage(any(), any());
    }

    @Test
    public void testSendClip_multipleItems_sendFirst() {
        int associationId = 1;
        AssociationInfo associationInfo =
                new AssociationInfo.Builder(associationId, USER_ID, COMPANION_APP_PACKAGE_NAME)
                        .setSystemDataSyncFlags(CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD)
                        .setDisplayName("test device")
                        .build();
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(associationInfo));
        when(mMockTaskContinuityMessenger.sendMessage(any(), any()))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        String plainText = "text content";
        ClipData clipData = ClipData.newPlainText("label", plainText);
        String htmlText = "<b>html content</b>";
        clipData.addItem(new ClipData.Item(plainText, htmlText));

        String transferId = "transfer_id";
        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(plainText.length())
                        .build();
        UniversalClipboardClipChunkData chunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFromUtf8(plainText))
                        .build();
        when(mMockClipDataParser.parse(eq(clipData), eq(CHUNK_SIZE)))
                .thenReturn(new ParsedClipData(metadata, List.of(chunk)));

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger, times(2)).sendMessage(any(), messageCaptor.capture());

        assertEquals(
                ClipDescription.MIMETYPE_TEXT_PLAIN,
                messageCaptor.getAllValues().get(0).universalClipboardClipMetadata().mimeType());
        assertEquals(
                plainText,
                messageCaptor
                        .getAllValues()
                        .get(1)
                        .universalClipboardClipChunkData()
                        .chunkContent()
                        .toStringUtf8());
    }

    @Test
    public void testOnMetadataAndChunkReceived_setsPrimaryClip_plainText() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        String text = "received text";
        byte[] textBytes = text.getBytes(StandardCharsets.UTF_8);
        long timestamp = 12345L;

        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(textBytes.length)
                        .setSensitive(true)
                        .setTimestampWhenCopiedMs(timestamp)
                        .setExpectedChunkCount(1)
                        .setLabel("label")
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build());

        UniversalClipboardClipChunkData chunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFrom(textBytes))
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(chunk)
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
        assertEquals(timestamp, receivedClip.getDescription().getTimestamp());
    }

    @Test
    public void testOnMetadataAndChunkReceived_skipIfLocalClipIsNewer() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        String text = "received text";
        long receivedTimestamp = 10000L;
        long localTimestamp = 20000L;

        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(text.length())
                        .setTimestampWhenCopiedMs(receivedTimestamp)
                        .setExpectedChunkCount(1)
                        .setLabel("label")
                        .build();

        ClipDescription localDescription =
                new ClipDescription("local", new String[] {"text/plain"});
        localDescription.setTimestamp(localTimestamp);
        when(mMockIClipboard.getPrimaryClipDescription(any(), any(), anyInt(), anyInt()))
                .thenReturn(localDescription);

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build());

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(
                                new UniversalClipboardClipChunkData.Builder()
                                        .setTransferId(transferId)
                                        .setChunkId(0)
                                        .setIsFinalChunk(true)
                                        .setChunkContent(ByteString.copyFrom(text.getBytes()))
                                        .build())
                        .build());

        verify(mMockIClipboard, times(0)).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void testOnMetadataAndChunkReceived_setsIfLocalDescriptionIsNull() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        String text = "received text";

        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(text.length())
                        .setTimestampWhenCopiedMs(10000L)
                        .setExpectedChunkCount(1)
                        .setLabel("label")
                        .build();

        when(mMockIClipboard.getPrimaryClipDescription(any(), any(), anyInt(), anyInt()))
                .thenReturn(null);

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build());

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(
                                new UniversalClipboardClipChunkData.Builder()
                                        .setTransferId(transferId)
                                        .setChunkId(0)
                                        .setIsFinalChunk(true)
                                        .setChunkContent(ByteString.copyFrom(text.getBytes()))
                                        .build())
                        .build());

        verify(mMockIClipboard).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void testOnMetadataAndChunkReceived_outOfOrderChunk_abortsTransfer() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        String text = "received text";

        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(text.length())
                        .setExpectedChunkCount(1)
                        .setLabel("label")
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build());

        UniversalClipboardClipChunkData chunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(1) // Should be 0
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFrom(text.getBytes()))
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(chunk)
                        .build());

        verify(mMockIClipboard, times(0)).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());

        // Subsequent correct chunk for the SAME transferId should now be ignored because transfer
        // was aborted (transferId reset)
        UniversalClipboardClipChunkData correctChunk =
                new UniversalClipboardClipChunkData.Builder()
                        .setTransferId(transferId)
                        .setChunkId(0)
                        .setIsFinalChunk(true)
                        .setChunkContent(ByteString.copyFrom(text.getBytes()))
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(correctChunk)
                        .build());
        verify(mMockIClipboard, times(0)).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void testOnMetadataAndChunkReceived_multipleChunks_success() throws Exception {
        int associationId = 1;
        String transferId = "transfer_id";
        String chunk1Text = "part 1 ";
        String chunk2Text = "part 2";
        byte[] chunk1Bytes = chunk1Text.getBytes(StandardCharsets.UTF_8);
        byte[] chunk2Bytes = chunk2Text.getBytes(StandardCharsets.UTF_8);

        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                        .setTotalSize(chunk1Bytes.length + chunk2Bytes.length)
                        .setExpectedChunkCount(2)
                        .setLabel("label")
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build());

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(
                                new UniversalClipboardClipChunkData.Builder()
                                        .setTransferId(transferId)
                                        .setChunkId(0)
                                        .setIsFinalChunk(false)
                                        .setChunkContent(ByteString.copyFrom(chunk1Bytes))
                                        .build())
                        .build());

        // Verify setPrimaryClip is NOT called before the final chunk
        verify(mMockIClipboard, times(0)).setPrimaryClip(any(), any(), any(), anyInt(), anyInt());

        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipChunkData(
                                new UniversalClipboardClipChunkData.Builder()
                                        .setTransferId(transferId)
                                        .setChunkId(1)
                                        .setIsFinalChunk(true)
                                        .setChunkContent(ByteString.copyFrom(chunk2Bytes))
                                        .build())
                        .build());

        // Verify setPrimaryClip IS called after the final chunk
        ArgumentCaptor<ClipData> clipDataCaptor = ArgumentCaptor.forClass(ClipData.class);
        verify(mMockIClipboard)
                .setPrimaryClip(clipDataCaptor.capture(), any(), any(), anyInt(), anyInt());
        assertEquals(
                chunk1Text + chunk2Text,
                clipDataCaptor.getValue().getItemAt(0).getText().toString());
    }
}
