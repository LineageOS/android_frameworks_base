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
import android.os.IBinder;
import android.os.RemoteException;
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

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.Executor;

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
    @Mock
    private IBinder mClientToken;
    @Mock
    private Executor mMockMainExecutor;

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
        when(mContext.getMainExecutor()).thenReturn(mMockMainExecutor);
        when(mCompanionDeviceManager.getAssociationByAssociationToken(any()))
                .thenReturn(createAssociation());
        when(mCompanionDeviceManager.getAllAssociations()).thenReturn(
                Collections.singletonList(createAssociation()));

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
    public void setNotification_setsNotificationEntryAndLinksToDeath() throws Exception {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
        verify(mClientToken).linkToDeath(any(), eq(0));
    }

    @Test
    public void setNotification_linkToDeathThrowsException_doesNotSetNotificationEntry()
            throws Exception {
        UUID token = UUID.randomUUID();
        doThrow(new RemoteException()).when(mClientToken).linkToDeath(any(), anyInt());

        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void setNotification_overwrite_unlinksOldDeathRecipient() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        // Second call with same token and attribution source
        IBinder newClientToken = mock(IBinder.class);
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                newClientToken);

        // The old clientToken should have been unlinked
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void setNotification_invalidDeviceToken_throwsException() {
        UUID token = UUID.randomUUID();
        when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource, mClientToken));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void setNotification_invalidClientToken_throwsException() {
        assertThrows(NullPointerException.class,
                () -> mController.setComputerControlPeripheralNotification(UUID.randomUUID(),
                        mParams, mAttributionSource, null));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
    }

    @Test
    public void setNotification_nullPackageName_throwsException() {
        UUID token = UUID.randomUUID();
        when(mAttributionSource.getPackageName()).thenReturn(null);

        assertThrows(NullPointerException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource, mClientToken));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void setNotification_noNotificationChannel_throwsException() {
        UUID token = UUID.randomUUID();
        when(mNotificationManagerInternal.getNotificationChannel(anyString(), anyInt(),
                anyString()))
                .thenReturn(null);

        assertThrows(IllegalStateException.class,
                () -> mController.setComputerControlPeripheralNotification(token, mParams,
                        mAttributionSource, mClientToken));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onMessageReceived_activeState_showsNotificationAndDoesNotRemoveEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        verify(mContext).createContextAsUser(eq(UserHandle.of(USER_ID)), eq(0));
        verify(mNotificationManager).notifyAsPackage(eq(PACKAGE_NAME), eq(NOTIFICATION_TAG),
                eq(NOTIFICATION_ID), eq(mNotification));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onMessageReceived_multipleActiveState_showsNotificationOnce() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());
        // Send a second active message
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // We verify that these interactions occurred exactly once.
        verify(mContext).createContextAsUser(eq(UserHandle.of(USER_ID)), eq(0));
        verify(mNotificationManager).notifyAsPackage(eq(PACKAGE_NAME), eq(NOTIFICATION_TAG),
                eq(NOTIFICATION_ID), eq(mNotification));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onMessageReceived_closedState_makesNotificationDismissibleAndRemovesEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        // Session active.
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // Session closed.
        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.CLOSED)
                        .getBytes());

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                eq(PACKAGE_NAME), eq(NOTIFICATION_TAG), eq(NOTIFICATION_ID), eq(USER_ID));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void onMessageReceived_createContextThrowsException_removesEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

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
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void onMessageReceived_notifyThrowsException_removesEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        doThrow(new RuntimeException("test")).when(mNotificationManager)
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        // Ensure that the key is removed.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void onMessageReceived_nullPackageName_doesNothing() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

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
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onMessageReceived_missingUserId_defaultsToSystemUser() {
        // Re-initialize controller for this test to pretend the calling user was USER_SYSTEM (0)
        // so that the pending notification is inserted with userId = 0.
        mController = new ComputerControlPeripheralNotificationController(
                mContext, mCompanionDeviceManager, mMockHandler, () -> mCurrentTimeMillis,
                () -> UserHandle.USER_SYSTEM);

        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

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
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onMessageReceived_unknownState_doesNothing() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.UNKNOWN)
                        .getBytes());

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        verify(mNotificationManagerInternal, never())
                .removeComputerControlFlagFromNotification(
                        anyString(), anyString(), anyInt(), anyInt());
        // Ensure that the key remains untouched.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void setNotification_maxPendingNotifications_removesOldestNotificationEntry() {
        final int numNotifications =
                ComputerControlPeripheralNotificationController.MAX_PENDING_NOTIFICATIONS;

        for (int i = 0; i <= numNotifications; i++) {
            UUID token = UUID.randomUUID();
            AssociationInfo info = new AssociationInfo.Builder(ASSOCIATION_ID + i, USER_ID,
                    PACKAGE_NAME + i)
                    .setDisplayName("Device")
                    .build();
            when(mCompanionDeviceManager.getAssociationByAssociationToken(token)).thenReturn(info);

            AttributionSource attrSource = new AttributionSource(1001, PACKAGE_NAME + i, null);
            mController.setComputerControlPeripheralNotification(token, mParams, attrSource,
                    mClientToken);

            // Increment the time slightly to simulate sequential insertions.
            mCurrentTimeMillis += 500L;
        }

        // The first inserted entry should be dropped.
        assertThat(mController.hasComputerControlPeripheralNotification(PACKAGE_NAME + 0, USER_ID,
                ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));
        // The last inserted entry should be present.
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME + numNotifications, USER_ID,
                ASSOCIATION_ID + numNotifications)).isTrue();
    }

    @Test
    public void setNotification_afterTtl_removesNotificationEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();

        // Fast-forward time past entry TTL.
        mCurrentTimeMillis += ComputerControlPeripheralNotificationController.ENTRY_TTL_MS + 1;

        // Trigger the handler's eviction runnable
        mEvictionRunnable.run();

        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void setNotification_sessionActiveBeforeTtl_doesNotRemoveNotificationEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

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
        verify(mClientToken, never()).unlinkToDeath(any(), anyInt());
    }

    @Test
    public void onAgentConnectionStopped_sessionActive_makesNotificationDismissibleAndRemovesEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        ProtoOutputStream activeProto = new ProtoOutputStream();
        activeProto.write(ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME,
                PACKAGE_NAME);
        activeProto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE,
                ComputerControlCrossDevicePayloadProto.ACTIVE);
        activeProto.write(ComputerControlCrossDevicePayloadProto.USER_ID, USER_ID);
        mController.onMessageReceived(ASSOCIATION_ID, activeProto.getBytes());

        mController.onAgentConnectionStopped(ASSOCIATION_ID);

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                eq(PACKAGE_NAME), eq(NOTIFICATION_TAG), eq(NOTIFICATION_ID), eq(USER_ID));
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));

        // Assert that a runnable is posted for disconnection (which shows a Toast).
        verify(mMockMainExecutor).execute(any(Runnable.class));
    }

    @Test
    public void onAgentConnectionStopped_pendingNotification_removesNotificationEntry() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        mController.onAgentConnectionStopped(ASSOCIATION_ID);

        verify(mNotificationManagerInternal, never()).removeComputerControlFlagFromNotification(
                anyString(), anyString(), anyInt(), anyInt());
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isFalse();
        verify(mClientToken).unlinkToDeath(any(), eq(0));
    }

    @Test
    public void hasComputerControlPeripheralNotificationChannel_hasChannelInPending_returnsTrue() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotificationChannel(
                PACKAGE_NAME, USER_ID, "test_channel")).isTrue();
    }

    @Test
    public void hasComputerControlPeripheralNotificationChannel_hasChannelInActive_returnsTrue() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        mController.onMessageReceived(ASSOCIATION_ID,
                createMessageWithSessionState(ComputerControlCrossDevicePayloadProto.ACTIVE)
                        .getBytes());

        assertThat(mController.hasComputerControlPeripheralNotificationChannel(
                PACKAGE_NAME, USER_ID, "test_channel")).isTrue();
    }

    @Test
    public void hasComputerControlPeripheralNotificationChannel_wrongPackage_returnsFalse() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotificationChannel(
                "wrong.pkg", USER_ID, "test_channel")).isFalse();
    }

    @Test
    public void hasComputerControlPeripheralNotificationChannel_wrongUser_returnsFalse() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotificationChannel(
                PACKAGE_NAME, USER_ID + 1, "test_channel")).isFalse();
    }

    @Test
    public void hasComputerControlPeripheralNotificationChannel_wrongChannel_returnsFalse() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        assertThat(mController.hasComputerControlPeripheralNotificationChannel(
                PACKAGE_NAME, USER_ID, "wrong_channel")).isFalse();
    }

    @Test
    public void onMessageReceived_invalidProto_doesNotCrashOrChangeState() {
        UUID token = UUID.randomUUID();
        mController.setComputerControlPeripheralNotification(token, mParams, mAttributionSource,
                mClientToken);

        byte[] invalidProtoBytes = new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF};
        mController.onMessageReceived(ASSOCIATION_ID, invalidProtoBytes);

        verify(mNotificationManager, never())
                .notifyAsPackage(anyString(), anyString(), anyInt(), any());
        verify(mNotificationManagerInternal, never())
                .removeComputerControlFlagFromNotification(
                        anyString(), anyString(), anyInt(), anyInt());
        assertThat(mController.hasComputerControlPeripheralNotification(
                PACKAGE_NAME, USER_ID, ASSOCIATION_ID)).isTrue();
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
