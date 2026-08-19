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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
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

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlPeripheralNotificationControllerTest {

    private static final int ASSOCIATION_ID = 1;
    private static final int USER_ID = 123;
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
    private Handler mMockHandler;
    @Mock
    private NotificationManager mNotificationManager;
    @Mock
    private NotificationManagerInternal mNotificationManagerInternal;
    @Mock
    private Notification mNotification;

    private ComputerControlPeripheralNotificationController mController;
    private AutoCloseable mMockitoSession;
    private long mCurrentTimeMillis;
    private Runnable mEvictionRunnable;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, mNotificationManagerInternal);

        when(mMockHandler.postDelayed(any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            mEvictionRunnable = invocation.getArgument(0);
            return true;
        });
        when(mMockHandler.postAtTime(any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            mEvictionRunnable = invocation.getArgument(0);
            return true;
        });

        mCurrentTimeMillis = SystemClock.uptimeMillis();
        mController = new ComputerControlPeripheralNotificationController(
                mContext, mCompanionDeviceManager, mMockHandler,
                () -> mCurrentTimeMillis, () -> USER_ID);

        when(mAttributionSource.getPackageName()).thenReturn(PACKAGE_NAME);

        when(mContext.createContextAsUser(any(UserHandle.class), anyInt())).thenReturn(mContext);
        when(mContext.getSystemService(NotificationManager.class)).thenReturn(mNotificationManager);

        when(mParams.getNotificationId()).thenReturn(NOTIFICATION_ID);
        when(mParams.getNotificationTag()).thenReturn(NOTIFICATION_TAG);
        when(mParams.getNotification()).thenReturn(mNotification);
        when(mNotification.getChannelId()).thenReturn("test_channel");
        when(mNotificationManagerInternal.getNotificationChannel(anyString(), anyInt(),
                anyString())).thenReturn(mock(NotificationChannel.class));
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        mMockitoSession.close();
    }

    @Test
    public void setNotification_setsNotificationEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void setNotification_invalidToken_throwsException() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource));
    }

    @Test
    public void setNotification_nullPackageName_throwsException() {
        UUID token = UUID.randomUUID();
        when(mAttributionSource.getPackageName()).thenReturn(null);
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        assertThrows(NullPointerException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource));
    }

    @Test
    public void setNotification_noNotificationChannel_throwsException() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        when(mNotificationManagerInternal.getNotificationChannel(anyString(), anyInt(),
                anyString()))
                .thenReturn(null);

        assertThrows(IllegalStateException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource));
    }

    @Test
    public void onMessageReceived_activeState_showsNotificationAndDoesNotRemoveEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        verify(mContext).createContextAsUser(eq(UserHandle.of(USER_ID)), eq(0));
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

        // Session active.
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // Session closed.
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.CLOSED)
                        .getBytes());

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                eq(PACKAGE_NAME), eq(NOTIFICATION_ID), eq(USER_ID));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onMessageReceived_createContextThrowsException_removesEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        when(mContext.createContextAsUser(any(UserHandle.class), anyInt()))
                .thenThrow(new RuntimeException("test exception"));

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        // Ensure that the key is removed.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onMessageReceived_notifyThrowsException_removesEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        doThrow(new RuntimeException("test")).when(mNotificationManager)
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // Ensure that the key is removed.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onMessageReceived_nullPackageName_doesNothing() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);
        proto.write(ComputerControlCrossDevicePayloadProto.USER_ID, USER_ID);
        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        // Ensure that the key remains untouched.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void onMessageReceived_missingUserId_defaultsToSystemUser() {
        // Re-initialize controller for this test to pretend the calling user was USER_SYSTEM (0)
        // so that the pending notification is inserted with userId = 0.
        mController = new ComputerControlPeripheralNotificationController(
                mContext, mCompanionDeviceManager, mMockHandler, () -> mCurrentTimeMillis,
                () -> UserHandle.USER_SYSTEM);

        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);
        proto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        // Omitted USER_ID intentionally, should default to USER_SYSTEM (0)
        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mContext).createContextAsUser(eq(UserHandle.of(UserHandle.USER_SYSTEM)), eq(0));
        verify(mNotificationManager).notifyAsPackage(eq(PACKAGE_NAME), eq(NOTIFICATION_TAG),
                eq(NOTIFICATION_ID), eq(mNotification));

        // Assert we check against USER_SYSTEM.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, UserHandle.USER_SYSTEM, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void onMessageReceived_unknownState_doesNothing() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.UNKNOWN)
                        .getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        verify(mNotificationManagerInternal, never())
                .removeComputerControlFlagFromNotification(anyString(), anyInt(), anyInt());
        // Ensure that the key remains untouched.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void setNotification_maxPendingNotifications_removesOldestNotificationEntry() {
        final int numNotifications =
                ComputerControlPeripheralNotificationController.MAX_PENDING_NOTIFICATIONS + 1;

        for (int i = 0; i <= numNotifications; i++) {
            UUID token = UUID.randomUUID();
            AssociationInfo info = new AssociationInfo.Builder(ASSOCIATION_ID + i, USER_ID,
                    PACKAGE_NAME + i)
                    .setDisplayName("Device")
                    .build();
            when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(info);

            AttributionSource attrSource = new AttributionSource(1001, PACKAGE_NAME + i, null);
            mController.setComputerControlPeripheralNotification(token, mParams, attrSource);

            // Increment the time slightly to simulate sequential insertions.
            mCurrentTimeMillis += 500L;
        }

        // The first inserted entry should be dropped.
        assertThat(mController.hasComputerControlPeripheralNotification(PACKAGE_NAME + 0, USER_ID,
                ASSOCIATION_ID)).isFalse();
        // The last inserted entry should be present.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME + numNotifications, USER_ID,
                ASSOCIATION_ID + numNotifications)).isTrue();
    }

    @Test
    public void setNotification_afterTtl_removesNotificationEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();

        // Fast-forward time past entry TTL.
        mCurrentTimeMillis += ComputerControlPeripheralNotificationController.ENTRY_TTL_MS + 1;

        // Trigger the handler's eviction runnable
        mEvictionRunnable.run();

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void setNotification_sessionActiveBeforeTtl_doesNotRemoveNotificationEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        // Session active.
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // Fast-forward time past entry TTL.
        mCurrentTimeMillis += ComputerControlPeripheralNotificationController.ENTRY_TTL_MS + 1;

        // Trigger the handler's eviction runnable
        mEvictionRunnable.run();

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
    }

    @Test
    public void onAgentConnectionStopped_sessionActive_makesNotificationDismissibleAndRemovesEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        ProtoOutputStream activeProto = new ProtoOutputStream();
        activeProto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        activeProto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);
        activeProto.write(ComputerControlCrossDevicePayloadProto.USER_ID, USER_ID);
        mController.onMessageReceived(ASSOCIATION_ID, activeProto.getBytes());

        mController.onAgentConnectionStopped(ASSOCIATION_ID);

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                eq(PACKAGE_NAME), eq(NOTIFICATION_ID), eq(USER_ID));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void onAgentConnectionStopped_pendingNotification_removesNotificationEntry() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token))
                .thenReturn(createAssociation());
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource);

        mController.onAgentConnectionStopped(ASSOCIATION_ID);

        verify(mNotificationManagerInternal, never()).removeComputerControlFlagFromNotification(
                anyString(), anyInt(), anyInt());
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    private static AssociationInfo createAssociation() {
        return new AssociationInfo.Builder(ASSOCIATION_ID, USER_ID, PACKAGE_NAME)
                .setDisplayName("Device")
                .build();
    }

    private static ProtoOutputStream createMessageWithSessionState(int state) {
        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE, state);
        proto.write(ComputerControlCrossDevicePayloadProto.USER_ID, USER_ID);
        return proto;
    }
}
