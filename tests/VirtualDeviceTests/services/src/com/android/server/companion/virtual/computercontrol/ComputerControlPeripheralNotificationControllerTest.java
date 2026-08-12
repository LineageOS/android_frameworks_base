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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.AttributionSource;
import android.content.Context;
import android.os.UserHandle;
import android.util.proto.ProtoOutputStream;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.LocalServices;
import com.android.server.notification.NotificationManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class ComputerControlPeripheralNotificationControllerTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int USER_ID = UserHandle.myUserId();
    private static final String PACKAGE_NAME = "com.test.pkg";
    private static final int NOTIFICATION_ID = 123;
    private static final String NOTIFICATION_TAG = "test_tag";

    @Mock
    private Context mContext;
    @Mock
    private CompanionDeviceManager mCompanionDeviceManager;
    @Mock
    private ComputerControlNotificationParams mParams;
    @Mock
    private AttributionSource mAttributionSource;
    @Mock
    private NotificationManager mNotificationManager;
    @Mock
    private NotificationManagerInternal mNotificationManagerInternal;
    @Mock
    private Notification mNotification;

    private ComputerControlPeripheralNotificationController mController;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, mNotificationManagerInternal);

        mController = new ComputerControlPeripheralNotificationController(
                mContext, mCompanionDeviceManager);

        when(mAttributionSource.getPackageName()).thenReturn(PACKAGE_NAME);

        when(mContext.createContextAsUser(any(UserHandle.class), anyInt())).thenReturn(mContext);
        when(mContext.getSystemService(NotificationManager.class)).thenReturn(mNotificationManager);

        when(mParams.getNotificationId()).thenReturn(NOTIFICATION_ID);
        when(mParams.getNotificationTag()).thenReturn(NOTIFICATION_TAG);
        when(mParams.getNotification()).thenReturn(mNotification);
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        mMockitoSession.close();
    }

    @Test
    public void setNotification_validToken_hasNotification() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void setNotification_invalidToken_doesNotHaveNotification() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(null);

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void setNotification_nullPackageName_doesNotHaveNotification() {
        UUID token = UUID.randomUUID();
        when(mAttributionSource.getPackageName()).thenReturn(null);
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onMessageReceived_activeState_showsNotificationAndDoesNotRemoveEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mNotificationManager).notifyAsPackage(eq(PACKAGE_NAME), eq(NOTIFICATION_TAG),
                eq(NOTIFICATION_ID), eq(mNotification));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void onMessageReceived_closedState_makesNotificationDismissibleAndRemovesEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.CLOSED);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                eq(PACKAGE_NAME), eq(NOTIFICATION_ID), eq(USER_ID));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onMessageReceived_nullPackageName_doesNothing() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void onMessageReceived_unknownState_doesNothing() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.UNKNOWN);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        verify(mNotificationManagerInternal, never())
                .removeComputerControlFlagFromNotification(anyString(), anyInt(), anyInt());
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    private static AssociationInfo createAssociation() {
        return new AssociationInfo.Builder(ASSOCIATION_ID, USER_ID, PACKAGE_NAME)
                .setDisplayName("Device")
                .build();
    }
}
