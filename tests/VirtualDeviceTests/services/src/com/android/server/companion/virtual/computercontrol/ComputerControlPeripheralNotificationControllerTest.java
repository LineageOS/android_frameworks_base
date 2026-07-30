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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.IntentFilter;
import android.os.UserHandle;
import android.util.proto.ProtoOutputStream;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class ComputerControlPeripheralNotificationControllerTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int VIRTUAL_DEVICE_ID = 10;

    @Mock
    private NotificationManager mNotificationManager;
    @Mock
    private ComputerControlCdmMonitor mCdmMonitor;
    @Mock
    private ComputerControlPeripheralNotificationController.PendingIntentFactory
            mPendingIntentFactory;

    private ComputerControlPeripheralNotificationController mController;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        Context context = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(mNotificationManager).when(context).getSystemService(NotificationManager.class);
        doReturn("com.example").when(context).getPackageName();
        doReturn(UserHandle.SYSTEM).when(context).getUser();
        doReturn("Title").when(context)
                .getString(eq(R.string.computer_control_notification_title), anyString());
        doReturn("Text").when(context)
                .getString(eq(R.string.computer_control_notification_text), anyString());
        doReturn("Stop").when(context)
                .getString(eq(R.string.computer_control_notification_stop_action), anyString());
        doReturn("Channel").when(context)
                .getString(eq(R.string.computer_control_notification_channel_name), anyString());
        when(mPendingIntentFactory.createBroadcast(anyInt(), any(), anyInt())).thenReturn(
                mock(PendingIntent.class));

        mController = new ComputerControlPeripheralNotificationController(context, mCdmMonitor,
                mPendingIntentFactory);

        // Verify channel created
        verify(mNotificationManager).createNotificationChannel(any(NotificationChannel.class));
        // Verify broadcast receiver registered
        verify(context).registerReceiverForAllUsers(any(BroadcastReceiver.class),
                any(IntentFilter.class),
                any(), any(), eq(Context.RECEIVER_NOT_EXPORTED));
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void onMessageReceived_activeSession_showsNotification() {
        byte[] payload = createPayload(
                ComputerControlCrossDeviceNotificationProto.ACTIVE,
                "DeviceName", "OwnerApp", List.of("TargetApp"));

        mController.onMessageReceived(ASSOCIATION_ID, payload);

        verify(mNotificationManager).notify(
                eq("ComputerControlPeripheralNotification"), anyInt(), any(Notification.class));
    }

    @Test
    public void onMessageReceived_closedSession_cancelsNotification() {
        byte[] payloadActive = createPayload(
                ComputerControlCrossDeviceNotificationProto.ACTIVE,
                "DeviceName", "OwnerApp", List.of("TargetApp"));
        mController.onMessageReceived(ASSOCIATION_ID, payloadActive);

        byte[] payloadClosed = createPayload(
                ComputerControlCrossDeviceNotificationProto.CLOSED,
                null, null, List.of());

        mController.onMessageReceived(ASSOCIATION_ID, payloadClosed);

        verify(mNotificationManager).cancel(
                eq("ComputerControlPeripheralNotification"), anyInt());
    }

    private static byte[] createPayload(int sessionState, String deviceName,
            String ownerAppName, List<String> targetAppNames) {
        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDeviceNotificationProto.VIRTUAL_DEVICE_ID,
                ComputerControlPeripheralNotificationControllerTest.VIRTUAL_DEVICE_ID);
        if (deviceName != null) {
            proto.write(ComputerControlCrossDeviceNotificationProto.DEVICE_NAME, deviceName);
        }
        if (ownerAppName != null) {
            proto.write(ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME, ownerAppName);
        }
        proto.write(ComputerControlCrossDeviceNotificationProto.SESSION_STATE, sessionState);
        for (String targetAppName : targetAppNames) {
            proto.write(ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES,
                    targetAppName);
        }
        return proto.getBytes();
    }
}
