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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.res.Resources;
import android.platform.test.annotations.Presubmit;

import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipAccessedMessage;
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

@Presubmit
public class UniversalClipboardControllerTest extends TaskContinuityTest {

    private UniversalClipboardController mUniversalClipboardController;

    @Mock private IncomingClipDataTransferManager mMockIncomingClipDataTransferManager;
    @Mock private OutgoingClipDataTransferManager mMockOutgoingClipDataTransferManager;
    @Mock private ClipboardWrapper mMockClipboardWrapper;
    @Mock private ToastPresenter mMockToastPresenter;
    @Mock private Resources mResources;
    @Mock private ContentResolver mMockContentResolver;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getResources()).thenReturn(mResources);
        when(mMockContext.getContentResolver()).thenReturn(mMockContentResolver);

        mUniversalClipboardController =
                new UniversalClipboardController(
                        mMockContext,
                        USER_ID,
                        mMockSystemDataTransportMessenger,
                        mMockClipboardWrapper,
                        mMockIncomingClipDataTransferManager,
                        mMockOutgoingClipDataTransferManager,
                        mMockToastPresenter);
    }

    @Test
    public void testSendClip_controllerDisabled() {
        mUniversalClipboardController.disable();

        String text = "text content";
        ClipData clipData = ClipData.newPlainText("label", text);

        mUniversalClipboardController.sendClip(clipData);
        verify(mMockOutgoingClipDataTransferManager, never())
                .sendClipItemToAssociation(anyInt(), any(), anyInt());
        verify(mMockSystemDataTransportMessenger, never())
                .sendMessage(any(TaskContinuityMessage.class));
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
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association1, association2));
        when(mMockSystemDataTransportMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        ClipData clipData = ClipData.newPlainText("label", "text content");

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockSystemDataTransportMessenger).sendMessage(messageCaptor.capture());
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
    public void testSendClip_emptyLabel_normalizedToNull() throws Exception {
        mUniversalClipboardController.enable();
        AssociationInfo association =
                createAssociationInfo(USER_ID, 1, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));
        when(mMockSystemDataTransportMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(SystemDataTransportMessenger.SendMessageResult.SUCCESS);

        ClipData clipData = ClipData.newPlainText("", "text content");

        mUniversalClipboardController.sendClip(clipData);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockSystemDataTransportMessenger).sendMessage(messageCaptor.capture());
        UniversalClipboardClipChangedMessage changedMessage =
                (UniversalClipboardClipChangedMessage) messageCaptor.getValue().data();
        assertThat(changedMessage.description().label()).isNull();
    }

    @Test
    public void testSendClip_noConnectedAssociations() {
        mUniversalClipboardController.enable();
        when(mMockSystemDataTransportMessenger.getConnectedAssociations()).thenReturn(List.of());

        ClipData clipData = ClipData.newPlainText("label", "text content");

        mUniversalClipboardController.sendClip(clipData);

        verify(mMockSystemDataTransportMessenger, never())
                .sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendClip_isRemote_doesNotClearRemoteStateAndDoesNotSend() {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo association =
                createAssociationInfo(
                        USER_ID, associationId, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        ClipData clipData = ClipData.newPlainText("label", "text content");
        clipData.getDescription().setIsRemoteClipboard(true);

        mUniversalClipboardController.sendClip(clipData);

        // Verify remote state was NOT cleared and message was NOT sent
        verify(mMockClipboardWrapper, never()).setPrimaryClip(any(), anyInt());
        // Verify clip changed message was not sent
        verify(mMockSystemDataTransportMessenger, never())
                .sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testSendClip_optedOut_clearsRemoteState() {
        mUniversalClipboardController.enable();
        int associationId = 1;
        AssociationInfo association =
                createAssociationInfo(
                        USER_ID, associationId, CompanionDeviceManager.FLAG_UNIVERSAL_CLIPBOARD);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        ClipData clipData = ClipData.newPlainText("label", "text content");
        clipData.getDescription().setExcludedFromRemoteClipboard(true);

        mUniversalClipboardController.sendClip(clipData);

        // Verify remote state was cleared
        verify(mMockClipboardWrapper).setPrimaryClip(clipData, 0);
        // Verify clip changed message was not sent
        verify(mMockSystemDataTransportMessenger, never())
                .sendMessage(any(TaskContinuityMessage.class));
    }

    @Test
    public void testOnClipItemRequestMessageReceived_callsOutgoingManager() throws Exception {
        mUniversalClipboardController.enable();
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
        mUniversalClipboardController.enable();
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
        mUniversalClipboardController.enable();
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
        mUniversalClipboardController.enable();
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

    @Test
    public void testOnAccessedEventReceived_showsClipAccessedToast() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;
        UniversalClipboardClipAccessedMessage accessedEvent =
                new UniversalClipboardClipAccessedMessage.Builder()
                        .setDeviceName("Remote Device")
                        .setAppName("com.example.app")
                        .setTimestamp(System.currentTimeMillis())
                        .setAccessType(android.companion.UniversalClipboardClipAccessedMessage.APP)
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(accessedEvent).build());
        verify(mMockToastPresenter).showClipAccessedToast(accessedEvent);
    }

    @Test
    public void testOnPrimaryClipAccessed_sendsMessage() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;
        String packageName = "com.example.app";
        String appName = "Example App";

        RemoteClipState mockRemoteClipState =
                new RemoteClipState(associationId, new ClipDescription("label", new String[0]));
        when(mMockClipboardWrapper.getRemoteClipStateToNotify(eq(packageName), eq(0)))
                .thenReturn(mockRemoteClipState);

        android.content.pm.ApplicationInfo appInfo = new android.content.pm.ApplicationInfo();
        appInfo.packageName = packageName;
        when(mMockPackageManager.getApplicationInfoAsUser(eq(packageName), anyInt(), anyInt()))
                .thenReturn(appInfo);
        when(mMockPackageManager.getApplicationLabel(eq(appInfo))).thenReturn(appName);

        mUniversalClipboardController.onPrimaryClipAccessed(packageName, 0);

        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockSystemDataTransportMessenger)
                .sendMessage(eq(associationId), messageCaptor.capture());

        UniversalClipboardClipAccessedMessage sentEvent =
                (UniversalClipboardClipAccessedMessage) messageCaptor.getValue().data();
        assertThat(sentEvent).isNotNull();
        assertThat(sentEvent.appName()).isEqualTo(appName);
        assertThat(sentEvent.accessType())
                .isEqualTo(android.companion.UniversalClipboardClipAccessedMessage.APP);
    }

    @Test
    public void testOnPrimaryClipAccessed_ignoresIgnoredFlags() throws Exception {
        mUniversalClipboardController.enable();
        int associationId = 1;

        when(mMockClipboardWrapper.getRemoteClipStateToNotify(
                        eq("com.example.app"), eq(ClipboardManagerInternal.FLAG_CLIP_ACCESS_IME)))
                .thenReturn(null);

        // Call with ignored flag (e.g. IME)
        mUniversalClipboardController.onPrimaryClipAccessed(
                "com.example.app", ClipboardManagerInternal.FLAG_CLIP_ACCESS_IME);

        // Verify NO message sent
        verify(mMockSystemDataTransportMessenger, never()).sendMessage(eq(associationId), any());
    }

    @Test
    public void testOnDisabled_cancelsActiveTransferAndClearsRemoteState() {
        mUniversalClipboardController.enable();
        mUniversalClipboardController.disable();

        verify(mMockIncomingClipDataTransferManager).cancelActiveTransfer();
        verify(mMockClipboardWrapper).setPrimaryClip(null, 0);
    }

    @Test
    public void testOnUniversalClipboardMessages_whenDisabled_ignoresMessages() {
        mUniversalClipboardController.disable();
        int associationId = 1;

        // Clip changed
        UniversalClipboardClipChangedMessage changedMessage =
                new UniversalClipboardClipChangedMessage.Builder()
                        .setDescription(new EncodedClipDescription("label", 12345L, false))
                        .setItemCount(1)
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(changedMessage).build());
        verify(mMockIncomingClipDataTransferManager, never())
                .maybeStartTransfer(anyInt(), any(), anyInt());

        // Clip item request
        UniversalClipboardClipItemRequestMessage requestMessage =
                new UniversalClipboardClipItemRequestMessage.Builder()
                        .setDescription(new EncodedClipDescription("label", 12345L, false))
                        .setItemId(0)
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId, new TaskContinuityMessage.Builder().setData(requestMessage).build());
        verify(mMockOutgoingClipDataTransferManager, never())
                .sendClipItemToAssociation(anyInt(), any(), anyInt());

        // Clip item response
        UniversalClipboardClipItemRequestResponseMessage responseMessage =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(new EncodedClipDescription("label", 12345L, false))
                        .setItemId(0)
                        .setItem(new EncodedClipDataItem.Builder().setText("text").build())
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder().setData(responseMessage).build());
        verify(mMockIncomingClipDataTransferManager, never())
                .processClipItemResponse(anyInt(), any());

        // Clip accessed
        UniversalClipboardClipAccessedMessage accessedMessage =
                new UniversalClipboardClipAccessedMessage.Builder()
                        .setDeviceName("Remote Device")
                        .setAppName("com.example.app")
                        .setTimestamp(System.currentTimeMillis())
                        .setAccessType(android.companion.UniversalClipboardClipAccessedMessage.APP)
                        .build();
        mUniversalClipboardController.onMessageReceived(
                associationId,
                new TaskContinuityMessage.Builder().setData(accessedMessage).build());
        verify(mMockToastPresenter, never()).showClipAccessedToast(any());
    }
}
