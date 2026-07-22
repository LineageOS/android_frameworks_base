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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;


import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.OutgoingClipDataTransferManager;


import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.util.List;

import java.util.List;

@Presubmit
public class UniversalClipboardControllerTest extends TaskContinuityTest {

    private UniversalClipboardController mUniversalClipboardController;

    @Mock private IncomingClipDataTransferManager mMockIncomingClipDataTransferManager;
    @Mock private OutgoingClipDataTransferManager mMockOutgoingClipDataTransferManager;

    @Before
    public void setUp() throws Exception {
        mUniversalClipboardController =
                new UniversalClipboardController(
                        USER_ID,
                        mMockTaskContinuityMessenger,
                        mMockIncomingClipDataTransferManager,
                        mMockOutgoingClipDataTransferManager);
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
    public void testSendClip_sendsToConnectedAssociations() throws Exception {
        mUniversalClipboardController.enable();
        int associationId1 = 1;
        AssociationInfo association1 =
                createAssociationInfo(
                        USER_ID, associationId1, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        int associationId2 = 2;
        AssociationInfo association2 =
                createAssociationInfo(
                        USER_ID, associationId2, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(association1, association2));
        when(mMockTaskContinuityMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(TaskContinuityMessenger.SendMessageResult.SUCCESS);

        ClipData clipData = ClipData.newPlainText("label", "text content");

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockTaskContinuityMessenger).sendMessage(messageCaptor.capture());
        TaskContinuityMessage sentMessage = messageCaptor.getValue();
        assertThat(sentMessage.data()).isInstanceOf(UniversalClipboardClipChangedMessage.class);
        UniversalClipboardClipChangedMessage changedMessage =
                (UniversalClipboardClipChangedMessage) sentMessage.data();
        assertEquals(
                clipData.getDescription().getTimestamp(),
                changedMessage.description().timestampMs());
        assertEquals("label", changedMessage.description().label());
        assertEquals(1, changedMessage.itemCount());
    }

    @Test
    public void testSendClip_noConnectedAssociations() {
        mUniversalClipboardController.enable();
        when(mMockTaskContinuityMessenger.getConnectedAssociations()).thenReturn(List.of());

        ClipData clipData = ClipData.newPlainText("label", "text content");

        mUniversalClipboardController.sendClip(clipData);

        verify(mMockTaskContinuityMessenger, never()).sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendClip_isRemote_doesNotSend() {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo association =
                createAssociationInfo(
                        USER_ID, associationId, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        when(mMockTaskContinuityMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        ClipData clipData = ClipData.newPlainText("label", "text content");
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
        clipData.getDescription().setExtras(extras);

        mUniversalClipboardController.sendClip(clipData);

        verify(mMockTaskContinuityMessenger, never()).sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testOnClipItemRequestMessageReceived_callsOutgoingManager() throws Exception {
        int associationId = 1;
        UniversalClipboardClipItemRequestMessage message =
                new UniversalClipboardClipItemRequestMessage.Builder()
                        .setDescription(new EncodedClipDescription("label", 12345L, false))
                        .setItemId(0)
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(message).build());

        verify(mMockOutgoingClipDataTransferManager)
                .sendClipItemToAssociation(
                        eq(associationId), eq(message.description()), eq(message.itemId()));
    }

    @Test
    public void testOnClipChangedMessageReceived_startsRequest() {
        int associationId = 1;
        long timestamp = 12345L;
        EncodedClipDescription description = new EncodedClipDescription("label", timestamp, false);
        UniversalClipboardClipChangedMessage message =
                new UniversalClipboardClipChangedMessage.Builder()
                        .setDescription(description)
                        .setItemCount(1)
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(message).build());

        verify(mMockIncomingClipDataTransferManager)
                .maybeStartTransfer(associationId, description, 1);
    }

    @Test
    public void testOnClipItemRequestResponseReceived_callsIncomingClipDataTransferManager() {
        int associationId = 1;
        UniversalClipboardClipItemRequestResponseMessage response =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(new EncodedClipDescription("label", 12345L, false))
                        .setItemId(0)
                        .setItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(response).build());

        verify(mMockIncomingClipDataTransferManager)
                .processClipItemResponse(eq(associationId), eq(response));
    }

    @Test
    public void testOnClipItemRequestReceived_sendsClipItemToAssociation() throws Exception {
        int associationId = 1;
        UniversalClipboardClipItemRequestMessage request =
                new UniversalClipboardClipItemRequestMessage.Builder()
                        .setDescription(
                                new EncodedClipDescription.Builder().setLabel("label").build())
                        .setItemId(0)
                        .build();

        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(request).build());

        verify(mMockOutgoingClipDataTransferManager)
                .sendClipItemToAssociation(associationId, request.description(), request.itemId());
    }
}
