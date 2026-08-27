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

package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.DeviceId;
import android.companion.virtual.computercontrol.LifecycleState;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.util.proto.ProtoInputStream;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.function.BiConsumer;
import java.util.function.IntFunction;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlCrossDeviceHostControllerTest {

    private static final int VIRTUAL_DEVICE_ID = 10;
    private static final String PERIPHERAL_PACKAGE_NAME = "com.android.peripheral";
    private static final int PERIPHERAL_AGENT_USER_ID = 123;

    @Mock
    private BiConsumer<DeviceId, byte[]> mPayloadConsumer;
    @Mock
    private IntFunction<CrossDeviceAuthenticatedMessage> mMessageProvider;
    @Mock
    private CrossDeviceAuthenticatedMessage mAuthenticatedMessage;
    @Mock
    private CrossDeviceAuthenticatedMessage.CallingPackage mCallingPackage;

    @Captor
    private ArgumentCaptor<byte[]> mPayloadCaptor;

    private DeviceId mDeviceId;
    private ComputerControlCrossDeviceHostController mController;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        mDeviceId = new DeviceId.Builder()
                .setCustomId("test_device_id")
                .build();
        when(mAuthenticatedMessage.getSourceDeviceId()).thenReturn(mDeviceId);
        when(mCallingPackage.getPackageName()).thenReturn(PERIPHERAL_PACKAGE_NAME);
        when(mCallingPackage.getUser()).thenReturn(UserHandle.of(PERIPHERAL_AGENT_USER_ID));
        when(mAuthenticatedMessage.getCallingPackage()).thenReturn(mCallingPackage);

        when(mMessageProvider.apply(VIRTUAL_DEVICE_ID)).thenReturn(mAuthenticatedMessage);

        mController = new ComputerControlCrossDeviceHostController(
                mPayloadConsumer, mMessageProvider);
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void onSessionStateChanged_noDeviceId_doesNothing() {
        when(mMessageProvider.apply(VIRTUAL_DEVICE_ID)).thenReturn(null);

        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        verify(mPayloadConsumer, never()).accept(any(), any());
    }

    @Test
    public void onSessionStateChanged_activeState_sendsPayload() throws Exception {
        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        verify(mPayloadConsumer).accept(eq(mDeviceId), mPayloadCaptor.capture());
        assertPayload(mPayloadCaptor.getValue(), ComputerControlCrossDevicePayloadProto.ACTIVE);
    }

    @Test
    public void onSessionStateChanged_closedState_sendsPayload() throws Exception {
        // Cache the message on active state.
        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        // Ensure provider returns null when closed.
        when(mMessageProvider.apply(VIRTUAL_DEVICE_ID)).thenReturn(null);
        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, new LifecycleState.Closed(0));

        verify(mPayloadConsumer, times(2)).accept(eq(mDeviceId), mPayloadCaptor.capture());
        assertPayload(mPayloadCaptor.getValue(), ComputerControlCrossDevicePayloadProto.CLOSED);
    }

    @Test
    public void onSessionStateChanged_unsupportedState_doesNothing() {
        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, new LifecycleState.Blocked(0, null));

        verify(mPayloadConsumer, never()).accept(any(), any());
        verify(mMessageProvider, never()).apply(anyInt());
    }

    private static void assertPayload(byte[] payload, int expectedState) throws Exception {
        ProtoInputStream proto = new ProtoInputStream(payload);
        int version = -1;
        int state = -1;
        String packageName = null;
        int userId = -10000;

        while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            if (proto.getFieldNumber() == (int) ComputerControlCrossDevicePayloadProto.VERSION) {
                version = proto.readInt(ComputerControlCrossDevicePayloadProto.VERSION);
            } else if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDevicePayloadProto.SESSION_STATE) {
                state = proto.readInt(ComputerControlCrossDevicePayloadProto.SESSION_STATE);
            } else if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME) {
                packageName = proto.readString(
                        ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME);
            } else if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDevicePayloadProto.USER_ID) {
                userId = proto.readInt(ComputerControlCrossDevicePayloadProto.USER_ID);
            }
        }

        assertEquals(1, version);
        assertEquals(expectedState, state);
        assertEquals(PERIPHERAL_PACKAGE_NAME, packageName);
        assertEquals(PERIPHERAL_AGENT_USER_ID, userId);
    }
}
