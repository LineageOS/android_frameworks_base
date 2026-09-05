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

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.res.Resources;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ToastPresenter;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.List;

@Presubmit
public class OutgoingClipDataTransferManagerTest extends TaskContinuityTest {

    private static final int ASSOCIATION_ID = 1;

    private OutgoingClipDataTransferManager mOutgoingClipDataTransferManager;

    @Mock private ClipDataEncoder mMockClipDataEncoder;
    @Mock private ToastPresenter mMockToastPresenter;
    @Mock private Resources mResources;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getResources()).thenReturn(mResources);
        mOutgoingClipDataTransferManager =
                new OutgoingClipDataTransferManager(
                        mMockContext,
                        USER_ID,
                        mMockSystemDataTransportMessenger,
                        mMockClipDataEncoder,
                        mMockToastPresenter);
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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertResponse(
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(description)
                        .setItemId(itemId)
                        .setItem(encodedClipDataItem)
                        .build());
    }

    @Test
    public void testSendClipItemToAssociation_emptyLabelMatchesNullLabel_sendsMessage()
            throws Exception {
        int itemId = 0;
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder().setLabel("").setTimestampMs(1000L).build();
        ClipData clipData = setPrimaryClip(primaryDescription, 1);
        ClipData.Item clipDataItem = clipData.getItemAt(itemId);

        EncodedClipDescription requestDescription =
                new EncodedClipDescription.Builder().setLabel(null).setTimestampMs(1000L).build();

        EncodedClipDataItem encodedClipDataItem =
                new EncodedClipDataItem.Builder().setText("myText").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem))).thenReturn(encodedClipDataItem);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertResponse(
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(requestDescription)
                        .setItemId(itemId)
                        .setItem(encodedClipDataItem)
                        .build());
    }

    @Test
    public void testSendClipItemToAssociation_nullLabelMatchesEmptyLabel_sendsMessage()
            throws Exception {
        int itemId = 0;
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder().setLabel(null).setTimestampMs(1000L).build();
        ClipData clipData = setPrimaryClip(primaryDescription, 1);
        ClipData.Item clipDataItem = clipData.getItemAt(itemId);

        EncodedClipDescription requestDescription =
                new EncodedClipDescription.Builder().setLabel("").setTimestampMs(1000L).build();

        EncodedClipDataItem encodedClipDataItem =
                new EncodedClipDataItem.Builder().setText("myText").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem))).thenReturn(encodedClipDataItem);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertResponse(
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(requestDescription)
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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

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
    public void testSendClipItemToAssociation_optedOutClip_sendsFailure() throws Exception {
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        ClipData clipData = setPrimaryClip(primaryDescription, 1);
        when(clipData.getDescription().isExcludedFromRemoteClipboard()).thenReturn(true);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertFailure(
                primaryDescription,
                0,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode
                        .CURRENT_CLIP_DOES_NOT_MATCH);
    }

    @Test
    public void testSendClipItemToAssociation_remoteClip_sendsFailure() throws Exception {
        EncodedClipDescription primaryDescription =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        ClipData clipData = setPrimaryClip(primaryDescription, 1);
        when(clipData.getDescription().isRemoteClipboard()).thenReturn(true);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertFailure(
                primaryDescription,
                0,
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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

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
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        sendClipItemAndAssertFailure(
                description,
                itemId,
                UniversalClipboardClipItemRequestResponseMessage.FailureCode.ITEM_ID_NOT_FOUND);
    }

    @Test
    public void testSendClipItemToAssociation_lastItem_showsToastOncePerClip() throws Exception {
        int itemId = 0;
        EncodedClipDescription description1 =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        ClipData clipData1 = setPrimaryClip(description1, 1); // 1 item, so index 0 is last item
        ClipData.Item clipDataItem1 = clipData1.getItemAt(itemId);

        EncodedClipDataItem encodedClipDataItem1 =
                new EncodedClipDataItem.Builder().setText("myText").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem1))).thenReturn(encodedClipDataItem1);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        // First transfer of Clip 1 completes
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                ASSOCIATION_ID, description1, itemId);

        // Verify toast shown
        verify(mMockToastPresenter).showTransferredToast();

        // Second transfer of Clip 1 completes (simulating another device)
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                ASSOCIATION_ID + 1, description1, itemId);

        // Verify toast NOT shown again (still only 1 call to showTransferredToast)
        verify(mMockToastPresenter, times(1)).showTransferredToast();

        // Now change to Clip 2
        EncodedClipDescription description2 =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel2")
                        .setTimestampMs(2000L)
                        .build();
        ClipData clipData2 = setPrimaryClip(description2, 1);
        ClipData.Item clipDataItem2 = clipData2.getItemAt(itemId);
        EncodedClipDataItem encodedClipDataItem2 =
                new EncodedClipDataItem.Builder().setText("myText2").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem2))).thenReturn(encodedClipDataItem2);

        // Transfer of Clip 2 completes
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                ASSOCIATION_ID, description2, itemId);

        // Verify toast shown again (total 2 calls now)
        verify(mMockToastPresenter, times(2)).showTransferredToast();
    }

    @Test
    public void testSendClipItemToAssociation_nonLastItem_doesNotShowToast() throws Exception {
        int itemId = 0;
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("myLabel")
                        .setTimestampMs(1000L)
                        .build();
        ClipData clipData = setPrimaryClip(description, 2); // 2 items, index 0 is not last
        ClipData.Item clipDataItem = clipData.getItemAt(itemId);

        EncodedClipDataItem encodedClipDataItem =
                new EncodedClipDataItem.Builder().setText("myText").build();
        when(mMockClipDataEncoder.encode(eq(clipDataItem))).thenReturn(encodedClipDataItem);
        setSendMessageResult(
                ASSOCIATION_ID, SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                ASSOCIATION_ID, description, itemId);

        // Verify NO toast shown
        verify(mMockToastPresenter, never()).showTransferredToast();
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
        when(mMockClipboardManagerInternal.getPrimaryClip(eq(USER_ID), anyInt()))
                .thenReturn(clipData);
        return clipData;
    }

    private void clearPrimaryClip() throws Exception {
        when(mMockClipboardManagerInternal.getPrimaryClip(eq(USER_ID), anyInt())).thenReturn(null);
    }
}
