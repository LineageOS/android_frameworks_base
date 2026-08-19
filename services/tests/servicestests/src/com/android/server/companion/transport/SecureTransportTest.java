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

package com.android.server.companion.transport;

import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_NOT_SET;
import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_STRONG;
import static android.companion.CompanionDeviceManager.ATTESTATION_LEVEL_WEAK;
import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_CROSS_DEVICE_SYNC;
import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_PING;
import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_TASK_CONTINUITY;
import static android.companion.CompanionDeviceManager.MESSAGE_REQUEST_PING;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.CompanionDeviceManager;
import android.companion.IOnMessageReceivedListener;
import android.content.Context;
import android.os.ParcelFileDescriptor;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.securechannel.SecureChannel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.ByteBuffer;

@RunWith(AndroidJUnit4.class)
public class SecureTransportTest {

    private static final int ASSOCIATION_ID = 1;
    private static final byte[] TEST_PAYLOAD = "test_payload".getBytes();

    private Context mContext;
    private SecureChannel mSecureChannel;
    private AssociationStore mAssociationStore;
    private ParcelFileDescriptor[] mPipe;
    private SecureTransport mSecureTransport;
    private IOnMessageReceivedListener mMessageListener;

    @Before
    public void setUp() throws IOException {
        mContext = mock(Context.class);
        mSecureChannel = mock(SecureChannel.class);
        mAssociationStore = mock(AssociationStore.class);
        mPipe = ParcelFileDescriptor.createPipe();
        mMessageListener = mock(IOnMessageReceivedListener.class);

        when(mSecureChannel.isPskVerified()).thenReturn(false);

        mSecureTransport = new SecureTransport(
                ASSOCIATION_ID, mPipe[0], mContext, mSecureChannel, mAssociationStore);
    }

    @After
    public void tearDown() throws IOException {
        mSecureTransport.close();
        if (mPipe[0] != null) {
            mPipe[0].close();
        }
        if (mPipe[1] != null) {
            mPipe[1].close();
        }
    }

    private byte[] createMessage(int messageType, int sequence, byte[] data) {
        return ByteBuffer.allocate(Transport.HEADER_LENGTH + data.length)
                .putInt(messageType)
                .putInt(sequence)
                .putInt(data.length)
                .put(data)
                .array();
    }

    @Test
    public void testGetMinAttestationLevel() {
        assertEquals(ATTESTATION_LEVEL_WEAK,
                CompanionDeviceManager.getMinAttestationLevel(MESSAGE_ONEWAY_TASK_CONTINUITY));
        assertEquals(ATTESTATION_LEVEL_STRONG,
                CompanionDeviceManager.getMinAttestationLevel(MESSAGE_ONEWAY_CROSS_DEVICE_SYNC));
        assertEquals(ATTESTATION_LEVEL_STRONG,
                CompanionDeviceManager.getMinAttestationLevel(MESSAGE_ONEWAY_PING));
        assertEquals(ATTESTATION_LEVEL_STRONG,
                CompanionDeviceManager.getMinAttestationLevel(MESSAGE_REQUEST_PING));
    }

    @Test
    public void testOnSecureMessageReceived_insufficientAttestation_dropsMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_NOT_SET);
        mSecureTransport.addListener(MESSAGE_ONEWAY_TASK_CONTINUITY, mMessageListener);

        byte[] rawMessage = createMessage(MESSAGE_ONEWAY_TASK_CONTINUITY, 1, TEST_PAYLOAD);
        mSecureTransport.onSecureMessageReceived(rawMessage);

        verify(mMessageListener, never()).onMessageReceived(anyInt(), any());
    }

    @Test
    public void testOnSecureMessageReceived_sufficientAttestation_handlesMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_WEAK);
        mSecureTransport.addListener(MESSAGE_ONEWAY_TASK_CONTINUITY, mMessageListener);

        byte[] rawMessage = createMessage(MESSAGE_ONEWAY_TASK_CONTINUITY, 1, TEST_PAYLOAD);
        mSecureTransport.onSecureMessageReceived(rawMessage);

        verify(mMessageListener).onMessageReceived(eq(ASSOCIATION_ID), eq(TEST_PAYLOAD));
    }

    @Test
    public void testOnSecureMessageReceived_crossDeviceSync_insufficientAttestation_dropsMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_NOT_SET);
        mSecureTransport.addListener(MESSAGE_ONEWAY_CROSS_DEVICE_SYNC, mMessageListener);

        byte[] rawMessage = createMessage(MESSAGE_ONEWAY_CROSS_DEVICE_SYNC, 1, TEST_PAYLOAD);
        mSecureTransport.onSecureMessageReceived(rawMessage);

        verify(mMessageListener, never()).onMessageReceived(anyInt(), any());
    }

    @Test
    public void testOnSecureMessageReceived_crossDeviceSync_sufficientAttestation_handlesMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_STRONG);
        mSecureTransport.addListener(MESSAGE_ONEWAY_CROSS_DEVICE_SYNC, mMessageListener);

        byte[] rawMessage = createMessage(MESSAGE_ONEWAY_CROSS_DEVICE_SYNC, 1, TEST_PAYLOAD);
        mSecureTransport.onSecureMessageReceived(rawMessage);

        verify(mMessageListener).onMessageReceived(eq(ASSOCIATION_ID), eq(TEST_PAYLOAD));
    }

    @Test
    public void testSendSecureMessage_insufficientAttestation_doesNotSendMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_NOT_SET);
        mSecureTransport.onSecureConnection();

        mSecureTransport.sendMessage(MESSAGE_ONEWAY_TASK_CONTINUITY, TEST_PAYLOAD);

        verify(mSecureChannel, timeout(200).times(0)).sendSecureMessage(any());
    }

    @Test
    public void testSendSecureMessage_sufficientAttestation_sendsMessage()
            throws Exception {
        when(mSecureChannel.getAttestationLevel()).thenReturn(ATTESTATION_LEVEL_WEAK);
        mSecureTransport.onSecureConnection();

        mSecureTransport.sendMessage(MESSAGE_ONEWAY_TASK_CONTINUITY, TEST_PAYLOAD);

        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(mSecureChannel, timeout(1000)).sendSecureMessage(captor.capture());

        byte[] sent = captor.getValue();
        ByteBuffer buffer = ByteBuffer.wrap(sent);
        assertEquals(MESSAGE_ONEWAY_TASK_CONTINUITY, buffer.getInt());
    }
}
