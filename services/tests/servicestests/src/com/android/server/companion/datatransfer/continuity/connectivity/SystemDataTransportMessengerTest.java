/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.connectivity;

import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_TASK_CONTINUITY;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportsChangedListener;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;

import com.android.server.LocalServices;
import com.android.server.companion.CompanionDeviceManagerServiceInternal;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class SystemDataTransportMessengerTest {

    private static final int USER_ID = 1;

    @Mock private CompanionDeviceManagerServiceInternal mMockCompanionDeviceManagerServiceInternal;
    @Mock private SystemDataTransportMessenger.Listener mMockListener;

    private final Executor mExecutor = Runnable::run;

    private SystemDataTransportMessenger mSystemDataTransportMessenger;

    private static final TaskContinuityMessage TEST_MESSAGE =
            new TaskContinuityMessage.Builder().build();

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        LocalServices.addService(
                CompanionDeviceManagerServiceInternal.class,
                mMockCompanionDeviceManagerServiceInternal);
        mSystemDataTransportMessenger =
                new SystemDataTransportMessenger(
                        USER_ID, CompanionDeviceManager.FLAG_TASK_CONTINUITY, mExecutor);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(CompanionDeviceManagerServiceInternal.class);
    }

    @Test
    public void testAddAndRemoveListeners_flowsMessages() throws Exception {
        // Start listening, verifying a message listener is added.
        ArgumentCaptor<IOnMessageReceivedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        mSystemDataTransportMessenger.addListener(mMockListener);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnMessageReceivedListener(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY), listenerCaptor.capture());
        IOnMessageReceivedListener listener = listenerCaptor.getValue();
        assertThat(listener).isNotNull();

        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnTransportsChangedListener(any());
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnAssociationsChangedListener(any(), eq(USER_ID));

        // Send a message to the listener.
        int expectedAssociationId = 1;
        notifyAssociationsChanged(
                createAssociationInfo(
                        expectedAssociationId, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true));
        listener.onMessageReceived(expectedAssociationId, Proto.toBytes(TEST_MESSAGE));
        TestableLooper.get(this).processAllMessages();
        verify(mMockListener, times(1))
                .onMessageReceived(eq(expectedAssociationId), eq(TEST_MESSAGE));

        // Stop listening, verifying the message listener is removed.
        mSystemDataTransportMessenger.removeListener(mMockListener);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnMessageReceivedListener(eq(MESSAGE_ONEWAY_TASK_CONTINUITY), any());
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnTransportsChangedListener(any());
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnAssociationsChangedListener(any(), eq(USER_ID));
    }

    @Test
    public void testAddAndRemoveListeners_multipleListeners_flowsMessages() throws Exception {
        // Start listening, verifying a message listener is added.
        ArgumentCaptor<IOnMessageReceivedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        mSystemDataTransportMessenger.addListener(mMockListener);
        SystemDataTransportMessenger.Listener mockListener2 =
                Mockito.mock(SystemDataTransportMessenger.Listener.class);
        mSystemDataTransportMessenger.addListener(mockListener2);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnMessageReceivedListener(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY), listenerCaptor.capture());
        IOnMessageReceivedListener listener = listenerCaptor.getValue();
        assertThat(listener).isNotNull();
        mSystemDataTransportMessenger.removeListener(mMockListener);
        verify(mMockCompanionDeviceManagerServiceInternal, never())
                .removeOnMessageReceivedListener(eq(MESSAGE_ONEWAY_TASK_CONTINUITY), any());
        verify(mMockCompanionDeviceManagerServiceInternal, never())
                .removeOnTransportsChangedListener(any());
        verify(mMockCompanionDeviceManagerServiceInternal, never())
                .removeOnAssociationsChangedListener(any(), eq(USER_ID));

        mSystemDataTransportMessenger.removeListener(mockListener2);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnMessageReceivedListener(eq(MESSAGE_ONEWAY_TASK_CONTINUITY), any());
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnTransportsChangedListener(any());
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .removeOnAssociationsChangedListener(any(), eq(USER_ID));
    }

    @Test
    public void testOnMessageReceived_associationFromOtherUser_ignoresMessage() throws Exception {
        // Start listening
        ArgumentCaptor<IOnMessageReceivedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        mSystemDataTransportMessenger.addListener(mMockListener);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnMessageReceivedListener(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY), listenerCaptor.capture());
        IOnMessageReceivedListener listener = listenerCaptor.getValue();

        // Connect association for OTHER user
        int foreignAssociationId = 2;
        notifyAssociationsChanged(
                createAssociationInfo(
                        foreignAssociationId, CompanionDeviceManager.FLAG_TASK_CONTINUITY, false));

        // Send message to the listener for the foreign association
        listener.onMessageReceived(foreignAssociationId, Proto.toBytes(TEST_MESSAGE));
        TestableLooper.get(this).processAllMessages();

        // Verify listener was NOT notified
        verify(mMockListener, never()).onMessageReceived(eq(foreignAssociationId), any());
    }

    @Test
    public void testSendMessage_associationSupportsTaskContinuity_sendsMessageToAssociation()
            throws RemoteException, IOException {
        int associationId = 1;
        mSystemDataTransportMessenger.addListener(mMockListener);
        notifyAssociationsChanged(
                createAssociationInfo(
                        associationId, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true));
        SystemDataTransportMessenger.SendMessageResult result =
                mSystemDataTransportMessenger.sendMessage(associationId, TEST_MESSAGE);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .sendMessage(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY),
                        eq(Proto.toBytes(TEST_MESSAGE)),
                        aryEq(new int[] {associationId}));
        assertThat(result).isEqualTo(SystemDataTransportMessenger.SendMessageResult.SUCCESS);
    }

    @Test
    public void testSendMessage_associationDoesNotSupportTaskContinuity_sendsMessageToAssociation()
            throws RemoteException, IOException {
        int associationId = 1;
        mSystemDataTransportMessenger.addListener(mMockListener);
        notifyAssociationsChanged(createAssociationInfo(associationId, 0, false));
        SystemDataTransportMessenger.SendMessageResult result =
                mSystemDataTransportMessenger.sendMessage(associationId, TEST_MESSAGE);
        verify(mMockCompanionDeviceManagerServiceInternal, never())
                .sendMessage(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY),
                        eq(Proto.toBytes(TEST_MESSAGE)),
                        aryEq(new int[] {associationId}));
        assertThat(result)
                .isEqualTo(
                        SystemDataTransportMessenger.SendMessageResult
                                .FAILURE_ASSOCIATION_NOT_FOUND);
    }

    @Test
    public void testSendMessage_associationNotFound_returnsFailure()
            throws RemoteException, IOException {
        int associationId = 1;
        SystemDataTransportMessenger.SendMessageResult result =
                mSystemDataTransportMessenger.sendMessage(associationId, TEST_MESSAGE);
        verify(mMockCompanionDeviceManagerServiceInternal, never())
                .sendMessage(
                        eq(MESSAGE_ONEWAY_TASK_CONTINUITY),
                        eq(Proto.toBytes(TEST_MESSAGE)),
                        aryEq(new int[] {associationId}));
        assertThat(result)
                .isEqualTo(
                        SystemDataTransportMessenger.SendMessageResult
                                .FAILURE_ASSOCIATION_NOT_FOUND);
    }

    @Test
    public void testTransportsChangedListener_associationConnectedAndDisconnected_notifiesObserver()
            throws Exception {
        // Connect an association, verifying it notifies listeners.
        AssociationInfo associationInfo =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        mSystemDataTransportMessenger.addListener(mMockListener);
        Mockito.clearInvocations(mMockListener);
        notifyAssociationsChanged(associationInfo);
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of(associationInfo)));

        // Disconnect the association, verifying it notifies listeners.
        notifyAssociationsChanged();
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of()));
    }

    @Test
    public void testOnAssociationsChanged_associationConnectedAndDisconnected_notifiesObserver()
            throws RemoteException {
        // Connect an association, verifying it notifies listeners.
        AssociationInfo associationInfo =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        mSystemDataTransportMessenger.addListener(mMockListener);
        Mockito.clearInvocations(mMockListener);
        notifyAssociationsChangedViaAssociationsChangedListener(associationInfo);
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of(associationInfo)));

        // Disconnect the association, verifying it notifies listeners.
        notifyAssociationsChangedViaAssociationsChangedListener();
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of()));
    }

    @Test
    public void testOnTransportChanged_notifiedOfAssociationsChanged() throws RemoteException {
        // Initially set up with a connected association
        AssociationInfo associationInfo =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        when(mMockCompanionDeviceManagerServiceInternal.getAllAssociationsWithTransports())
                .thenReturn(List.of(associationInfo));

        // Add the listener. The messenger will check for transports and notify the listener.
        mSystemDataTransportMessenger.addListener(mMockListener);
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of(associationInfo)));

        // Remove FLAG_TASK_CONTINUITY from the association.
        notifyAssociationsChanged(createAssociationInfo(associationInfo.getId(), 0, true));

        // Verify the listener was notified of the changed associations
        verify(mMockListener, times(1)).onAssociationsChanged(eq(List.of()));
    }

    @Test
    public void testGetConnectedAssociations() throws RemoteException {
        mSystemDataTransportMessenger.addListener(mMockListener);

        // Connect two associations.
        AssociationInfo associationInfo1 =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        AssociationInfo associationInfo2 =
                createAssociationInfo(2, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        notifyAssociationsChanged(associationInfo1, associationInfo2);

        // Verify that getConnectedAssociations returns the correct set.
        assertThat(mSystemDataTransportMessenger.getConnectedAssociations())
                .containsExactly(associationInfo1, associationInfo2);

        // Verify that getConnectedAssociationById returns the correct association.
        AssociationInfo result = mSystemDataTransportMessenger.getAssociationInfo(1);
        assertThat(result).isEqualTo(associationInfo1);

        // Disconnect one association.
        notifyAssociationsChanged(associationInfo2);

        // Verify that getConnectedAssociations returns the updated set.
        assertThat(mSystemDataTransportMessenger.getConnectedAssociations())
                .containsExactly(associationInfo2);
    }

    @Test
    public void testGetConnectedAssociations_excludesAssociationsIfFromOtherUsers()
            throws RemoteException {
        mSystemDataTransportMessenger.addListener(mMockListener);

        AssociationInfo availableAssociation =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        AssociationInfo unavailableAssociation =
                createAssociationInfo(2, CompanionDeviceManager.FLAG_TASK_CONTINUITY, false);

        notifyAssociationsChanged(availableAssociation, unavailableAssociation);

        // Verify that getConnectedAssociations returns the correct set.
        assertThat(mSystemDataTransportMessenger.getConnectedAssociations())
                .containsExactly(availableAssociation);
    }

    @Test
    public void testGetConnectedAssociations_excludesAssociationsWithoutTaskContinuityFlag()
            throws Exception {
        mSystemDataTransportMessenger.addListener(mMockListener);

        AssociationInfo availableAssociation =
                createAssociationInfo(1, CompanionDeviceManager.FLAG_TASK_CONTINUITY, true);
        AssociationInfo noFlagAssociation = createAssociationInfo(2, 0, true);

        notifyAssociationsChanged(availableAssociation, noFlagAssociation);

        // Verify that getConnectedAssociations excludes the association without the flag.
        assertThat(mSystemDataTransportMessenger.getConnectedAssociations())
                .containsExactly(availableAssociation);
    }

    private AssociationInfo createAssociationInfo(
            int associationId, int systemDataSyncFlags, boolean isAssociationAvailableForUser) {
        String deviceName = "name" + associationId;
        String packageName = "com.android.test." + associationId;
        int userId = isAssociationAvailableForUser ? USER_ID : USER_ID + 1;

        return new AssociationInfo.Builder(associationId, userId, packageName)
                .setDisplayName(deviceName)
                .setSystemDataSyncFlags(systemDataSyncFlags)
                .build();
    }

    private void notifyAssociationsChanged(AssociationInfo... associationInfos)
            throws RemoteException {
        // Setup the return value for the messenger to pick up
        when(mMockCompanionDeviceManagerServiceInternal.getAllAssociationsWithTransports())
                .thenReturn(List.of(associationInfos));

        ArgumentCaptor<IOnTransportsChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnTransportsChangedListener(listenerCaptor.capture());

        listenerCaptor.getValue().onTransportsChanged(List.of(associationInfos));

        TestableLooper.get(this).processAllMessages();
    }

    private void notifyAssociationsChangedViaAssociationsChangedListener(
            AssociationInfo... associationInfos) throws RemoteException {
        // Setup the return value for the messenger to pick up
        when(mMockCompanionDeviceManagerServiceInternal.getAllAssociationsWithTransports())
                .thenReturn(List.of(associationInfos));

        ArgumentCaptor<IOnAssociationsChangedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockCompanionDeviceManagerServiceInternal, times(1))
                .addOnAssociationsChangedListener(listenerCaptor.capture(), eq(USER_ID));

        listenerCaptor.getValue().onAssociationsChanged(List.of(associationInfos));

        TestableLooper.get(this).processAllMessages();
    }
}
