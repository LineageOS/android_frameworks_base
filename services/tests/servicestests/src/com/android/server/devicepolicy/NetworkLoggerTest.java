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

package com.android.server.devicepolicy;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.ConnectEvent;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DnsEvent;
import android.app.admin.INetworkLogEventsCallback;
import android.app.admin.NetworkEvent;
import android.content.Intent;
import android.content.pm.ParceledListSlice;
import android.net.INetdEventCallback;
import android.os.Handler;
import android.os.IpcDataCache;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class NetworkLoggerTest extends DpmTestBase {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    /** Set up fixtures. */
    @org.junit.Before
    public void setUp() throws Exception {
        IpcDataCache.disableForTestMode();

        // Setup mocks
        when(getServices().iipConnectivityMetrics.addNetdEventCallback(anyInt(), any()))
                .thenReturn(true);
        when(getServices().iipConnectivityMetrics.removeNetdEventCallback(anyInt()))
                .thenReturn(true);
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerMultiUserRouting() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        // Set logging enabled for two users
        int user1 = 10;
        int user2 = 11;
        assertThat(networkLogger.setLoggingEnabled(user1, true)).isTrue();
        assertThat(networkLogger.setLoggingEnabled(user2, true)).isTrue();

        // Verify callback was registered and capture it
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();
        assertThat(callback).isNotNull();

        // Mock PM to return names for UIDs
        int uid1 = UserHandle.getUid(user1, 10001);
        int uid2 = UserHandle.getUid(user2, 10002);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");
        when(getServices().packageManagerInternal.getNameForUid(uid2)).thenReturn("app.user2");

        // Trigger events via callback
        // DnsEvent for user1
        callback.onDnsEvent(
                0,
                0,
                0,
                "user1.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid1);
        // ConnectEvent for user2
        callback.onConnectEvent("2.2.2.2", 80, System.currentTimeMillis(), uid2);

        // Flush handlers to ensure messages are processed
        flushHandler(networkLogger.getHandler(user1));
        flushHandler(networkLogger.getHandler(user2));

        // Force finalization to make logs available for retrieval
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Retrieve logs and verify routing
        List<NetworkEvent> logs1 = networkLogger.retrieveLogs(user1, 1L);
        assertThat(logs1).isNotNull();
        assertThat(logs1.size()).isEqualTo(1);
        assertThat(logs1.get(0)).isInstanceOf(DnsEvent.class);
        assertThat(((DnsEvent) logs1.get(0)).getHostname()).isEqualTo("user1.com");

        List<NetworkEvent> logs2 = networkLogger.retrieveLogs(user2, 1L);
        assertThat(logs2).isNotNull();
        assertThat(logs2.size()).isEqualTo(1);
        assertThat(logs2.get(0)).isInstanceOf(ConnectEvent.class);
        assertThat(((ConnectEvent) logs2.get(0)).getInetAddress().getHostAddress())
                .isEqualTo("2.2.2.2");
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerMultiUser_callbackUnregisteredAfterAllUsersDisabled()
            throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        // Set logging enabled for two users (starts logging)
        int user1 = 10;
        int user2 = 11;
        assertThat(networkLogger.setLoggingEnabled(user1, true)).isTrue();
        assertThat(networkLogger.setLoggingEnabled(user2, true)).isTrue();

        // Verify callback was registered
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY), any());

        // Disable user2
        assertThat(networkLogger.setLoggingEnabled(user2, false)).isTrue();

        // Verify callback is NOT unregistered yet (user1 is still active)
        verify(getServices().iipConnectivityMetrics, never()).removeNetdEventCallback(anyInt());

        // Disable user1
        assertThat(networkLogger.setLoggingEnabled(user1, false)).isTrue();

        // Verify callback IS unregistered now (no users active)
        verify(getServices().iipConnectivityMetrics)
                .removeNetdEventCallback(eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY));
    }

    @Test
    @DisableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerSingleUser_routesEventsOnlyForTargetUser() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        int user1 = 10;
        int user2 = 11;

        // Instantiate NetworkLogger with target user1
        NetworkLogger networkLogger =
                new NetworkLogger(dpms, getServices().packageManagerInternal, user1);

        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Start logging
        assertThat(networkLogger.startNetworkLogging()).isTrue();

        // Verify callback was registered and capture it
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();
        assertThat(callback).isNotNull();

        // Mock PM to return names for UIDs
        int uid1 = UserHandle.getUid(user1, 10001);
        int uid2 = UserHandle.getUid(user2, 10002);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");
        when(getServices().packageManagerInternal.getNameForUid(uid2)).thenReturn("app.user2");

        // Trigger events via callback
        // DnsEvent for user1 (target user) -> should be logged
        callback.onDnsEvent(
                0,
                0,
                0,
                "user1.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid1);
        // ConnectEvent for user2 (non-target user) -> should be ignored
        callback.onConnectEvent("2.2.2.2", 80, System.currentTimeMillis(), uid2);

        // Flush handler
        flushHandler(networkLogger.getHandler(user1));

        // Force finalization to make logs available for retrieval
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Retrieve logs and verify routing
        List<NetworkEvent> logs = networkLogger.retrieveLogs(1L);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
        assertThat(logs.get(0)).isInstanceOf(DnsEvent.class);
        assertThat(((DnsEvent) logs.get(0)).getHostname()).isEqualTo("user1.com");
    }

    @Test
    @DisableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerSingleUser_callbackUnregisteredWhenLoggingStopped()
            throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        // Start logging
        assertThat(networkLogger.startNetworkLogging()).isTrue();

        // Verify callback was registered
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY), any());

        // Stop logging
        assertThat(networkLogger.stopNetworkLogging()).isTrue();

        // Verify callback IS unregistered
        verify(getServices().iipConnectivityMetrics)
                .removeNetdEventCallback(eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY));
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerPause_preventsNotifications() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = UserHandle.USER_ALL;
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();

        // Capture callback
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Mock PM
        int uid = UserHandle.getUid(10, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user1");

        // Test Pause
        networkLogger.pause();

        callback.onDnsEvent(
                0, 0, 0, "user1.com", new String[] {"1.1.1.1"}, 1, System.currentTimeMillis(), uid);
        flushHandler(networkLogger.getHandler(userId));

        // Force finalization
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Verify NO broadcast was sent because it is paused
        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerResume_sendsNotifications() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = UserHandle.USER_ALL;
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();

        // Capture callback
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Mock PM
        int uid = UserHandle.getUid(10, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user1");

        // Pause logging to capture events without immediate broadcast
        networkLogger.pause();

        callback.onDnsEvent(
                0, 0, 0, "user1.com", new String[] {"1.1.1.1"}, 1, System.currentTimeMillis(), uid);
        flushHandler(networkLogger.getHandler(userId));

        // Force finalization
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Verify NO broadcast was sent because it is paused
        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());

        // Test Resume
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.resume();
                });
        // resume() is an asynchronous method that posts to the Handler thread;
        // flush the handler to wait for resume processing to complete before assertions.
        flushHandler(networkLogger.getHandler(userId));

        // Verify broadcast WAS sent after resume
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mMockContext.spiedContext)
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(DeviceAdminReceiver.ACTION_NETWORK_LOGS_AVAILABLE);
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerDiscardLogs_discardsCollectedLogs() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = UserHandle.USER_ALL;
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();

        // Capture callback
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Mock PM
        int uid = UserHandle.getUid(10, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user1");

        callback.onDnsEvent(
                0, 0, 0, "user1.com", new String[] {"1.1.1.1"}, 1, System.currentTimeMillis(), uid);
        flushHandler(networkLogger.getHandler(userId));

        // Force finalization
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Test Discard
        networkLogger.discardLogs(userId);
        assertThat(networkLogger.retrieveLogs(userId, 1L)).isNull();
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerMultiUserRoutingAllUsers() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        // Set logging enabled for USER_ALL
        assertThat(networkLogger.setLoggingEnabled(UserHandle.USER_ALL, true)).isTrue();

        // Capture callback
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Trigger events for different users
        int user1 = 10;
        int user2 = 11;
        int uid1 = UserHandle.getUid(user1, 10001);
        int uid2 = UserHandle.getUid(user2, 10002);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");
        when(getServices().packageManagerInternal.getNameForUid(uid2)).thenReturn("app.user2");

        callback.onDnsEvent(
                0,
                0,
                0,
                "user1.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid1);
        callback.onConnectEvent("2.2.2.2", 80, System.currentTimeMillis(), uid2);

        // Both should be routed to USER_ALL handler
        flushHandler(networkLogger.getHandler(UserHandle.USER_ALL));

        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        List<NetworkEvent> logs = networkLogger.retrieveLogs(UserHandle.USER_ALL, 1L);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(2);
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerEventsIgnoredWhenDisabled() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = 10;
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();

        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Disable logging
        assertThat(networkLogger.setLoggingEnabled(userId, false)).isTrue();

        // Trigger event
        int uid = UserHandle.getUid(userId, 10001);
        callback.onDnsEvent(
                0, 0, 0, "user1.com", new String[] {"1.1.1.1"}, 1, System.currentTimeMillis(), uid);

        // Handler should be null
        assertThat(networkLogger.getHandler(userId)).isNull();

        // Verify the event was ignored and no logs were collected
        assertThat(networkLogger.retrieveLogs(userId, 1L)).isNull();
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLogger_handlingDuplicateEnablingAndInvalidUsers() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();

        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = 10;
        // Enable first time
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();
        NetworkLoggingHandler handler1 = networkLogger.getHandler(userId);
        assertThat(handler1).isNotNull();

        // Enable second time for same user
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();
        NetworkLoggingHandler handler2 = networkLogger.getHandler(userId);
        assertThat(handler2).isSameInstanceAs(handler1);

        // Disable for non-existent user
        assertThat(networkLogger.setLoggingEnabled(12, false)).isTrue();

        // Retrieve logs for non-existent user
        assertThat(networkLogger.retrieveLogs(12, 1L)).isNull();
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerMixingUsers_rejectsConflictingSpecificAndAllUsersLogging()
            throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId1 = 10;

        // Setup specific user
        assertThat(networkLogger.setLoggingEnabled(userId1, true)).isTrue();

        // Verify USER_ALL is rejected when specific user is enabled
        assertThat(networkLogger.setLoggingEnabled(UserHandle.USER_ALL, true)).isFalse();
        assertThat(networkLogger.setLoggingEnabled(UserHandle.USER_ALL, false)).isFalse();

        // Disable specific user
        assertThat(networkLogger.setLoggingEnabled(userId1, false)).isTrue();

        // Setup USER_ALL
        assertThat(networkLogger.setLoggingEnabled(UserHandle.USER_ALL, true)).isTrue();

        // Verify specific user is rejected when USER_ALL is enabled
        assertThat(networkLogger.setLoggingEnabled(userId1, true)).isFalse();
        assertThat(networkLogger.setLoggingEnabled(userId1, false)).isFalse();
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerRetrieveLogs_invalidBatchTokenReturnsNull() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId1 = 10;
        int userId2 = 11;
        assertThat(networkLogger.setLoggingEnabled(userId1, true)).isTrue();
        assertThat(networkLogger.setLoggingEnabled(userId2, true)).isTrue();

        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        int uid1 = UserHandle.getUid(userId1, 10001);
        int uid2 = UserHandle.getUid(userId2, 10002);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");
        when(getServices().packageManagerInternal.getNameForUid(uid2)).thenReturn("app.user2");

        callback.onDnsEvent(
                0,
                0,
                0,
                "user1.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid1);
        callback.onDnsEvent(
                0,
                0,
                0,
                "user2.com",
                new String[] {"2.2.2.2"},
                1,
                System.currentTimeMillis(),
                uid2);
        flushHandler(networkLogger.getHandler(userId1));
        flushHandler(networkLogger.getHandler(userId2));

        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Retrieving with an invalid token should return null for each user
        assertThat(networkLogger.retrieveLogs(userId1, 999L)).isNull();
        assertThat(networkLogger.retrieveLogs(userId1, -1L)).isNull();
        assertThat(networkLogger.retrieveLogs(userId2, 999L)).isNull();
        assertThat(networkLogger.retrieveLogs(userId2, -1L)).isNull();

        // Retrieving with the correct token returns the events for each user
        List<NetworkEvent> logs1 = networkLogger.retrieveLogs(userId1, 1L);
        assertThat(logs1).isNotNull();
        assertThat(logs1.size()).isEqualTo(1);
        assertThat(logs1.get(0)).isInstanceOf(DnsEvent.class);

        List<NetworkEvent> logs2 = networkLogger.retrieveLogs(userId2, 1L);
        assertThat(logs2).isNotNull();
        assertThat(logs2.size()).isEqualTo(1);
        assertThat(logs2.get(0)).isInstanceOf(DnsEvent.class);
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING,
        android.app.admin.flags.Flags.FLAG_NETWORK_LOG_STREAMING_ENABLED
    })
    public void testNetworkLogger_streamingCallback_multiUser() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int user1 = 10;
        int user2 = 11;
        assertThat(networkLogger.setLoggingEnabled(user1, true)).isTrue();
        assertThat(networkLogger.setLoggingEnabled(user2, true)).isTrue();

        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback netdCallback = callbackCaptor.getValue();

        int uid1 = UserHandle.getUid(user1, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");

        INetworkLogEventsCallback streamingCallback = mockNetworkLogEventsCallback();
        networkLogger.setNetworkLogEventsCallback(user1, uid1, streamingCallback);

        netdCallback.onConnectEvent("1.2.3.4", 443, System.currentTimeMillis(), uid1);
        networkLogger
                .getHandler(user1)
                .sendEmptyMessage(NetworkLoggingHandler.MSG_DISPATCH_STREAMING_EVENTS);
        flushHandler(networkLogger.getHandler(user1));

        ArgumentCaptor<ParceledListSlice<NetworkEvent>> sliceCaptor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(streamingCallback).onNewNetworkLogEvents(sliceCaptor.capture());
        List<NetworkEvent> events = sliceCaptor.getValue().getList();
        assertThat(events).hasSize(1);
        assertThat(events.get(0)).isInstanceOf(ConnectEvent.class);
        assertThat(((ConnectEvent) events.get(0)).getInetAddress().getHostAddress())
                .isEqualTo("1.2.3.4");

        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());
    }

    @Test
    @DisableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerSingleUser_retrieveLogs_invalidBatchTokenReturnsNull()
            throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        int user = 10;
        NetworkLogger networkLogger =
                new NetworkLogger(dpms, getServices().packageManagerInternal, user);

        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        assertThat(networkLogger.startNetworkLogging()).isTrue();

        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        int uid = UserHandle.getUid(user, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user");

        callback.onDnsEvent(
                0,
                0,
                0,
                "example.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid);
        flushHandler(networkLogger.getHandler(user));

        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Retrieving with an invalid token returns null
        assertThat(networkLogger.retrieveLogs(999L)).isNull();
        assertThat(networkLogger.retrieveLogs(-1L)).isNull();

        // Retrieving with valid token returns the events
        List<NetworkEvent> logs = networkLogger.retrieveLogs(1L);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
    }

    @Test
    @DisableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    @EnableFlags({android.app.admin.flags.Flags.FLAG_NETWORK_LOG_STREAMING_ENABLED})
    public void testNetworkLogger_streamingCallback_singleUser() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        int user1 = 10;
        NetworkLogger networkLogger =
                new NetworkLogger(dpms, getServices().packageManagerInternal, user1);

        assertThat(networkLogger.startNetworkLogging()).isTrue();

        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback netdCallback = callbackCaptor.getValue();

        int uid1 = UserHandle.getUid(user1, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid1)).thenReturn("app.user1");

        INetworkLogEventsCallback streamingCallback = mockNetworkLogEventsCallback();
        networkLogger.setNetworkLogEventsCallback(uid1, streamingCallback);

        netdCallback.onDnsEvent(
                0,
                0,
                0,
                "example.com",
                new String[] {"1.1.1.1"},
                1,
                System.currentTimeMillis(),
                uid1);
        networkLogger
                .getHandler(user1)
                .sendEmptyMessage(NetworkLoggingHandler.MSG_DISPATCH_STREAMING_EVENTS);
        flushHandler(networkLogger.getHandler(user1));

        ArgumentCaptor<ParceledListSlice<NetworkEvent>> sliceCaptor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(streamingCallback).onNewNetworkLogEvents(sliceCaptor.capture());
        List<NetworkEvent> events = sliceCaptor.getValue().getList();
        assertThat(events).hasSize(1);
        assertThat(events.get(0)).isInstanceOf(DnsEvent.class);
        assertThat(((DnsEvent) events.get(0)).getHostname()).isEqualTo("example.com");

        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());
    }

    @Test
    @EnableFlags({android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING})
    public void testNetworkLoggerResume_alreadyRetrievedBatch_doesNotSendNotification()
            throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        // Instantiate NetworkLogger
        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = UserHandle.USER_ALL;
        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();

        // Capture callback
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback callback = callbackCaptor.getValue();

        // Mock PM
        int uid = UserHandle.getUid(10, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user1");

        // Pause logging to capture events without immediate broadcast
        networkLogger.pause();

        callback.onDnsEvent(
                0, 0, 0, "user1.com", new String[] {"1.1.1.1"}, 1, System.currentTimeMillis(), uid);
        flushHandler(networkLogger.getHandler(userId));

        // Force finalization
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        // Verify NO broadcast was sent because it is paused
        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());

        // Retrieve the batch before resuming
        List<NetworkEvent> logs = networkLogger.retrieveLogs(userId, 1L);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
        // Flush handler to ensure scheduleRetrievedBatchCleanupOnHandlerThread is processed
        flushHandler(networkLogger.getHandler(userId));

        // Test Resume
        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.resume();
                });
        flushHandler(networkLogger.getHandler(userId));

        // Verify NO broadcast was sent because the batch was already retrieved
        verify(mMockContext.spiedContext, never()).sendBroadcastAsUser(any(), any());
    }

    @Test
    @EnableFlags({
        android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING,
        android.app.admin.flags.Flags.FLAG_NETWORK_LOG_STREAMING_ENABLED
    })
    public void testNetworkLogger_clearingStreamingCallback_returnsToBatchMode() throws Exception {
        DevicePolicyManagerServiceTestable dpms = createDpms();
        ArgumentCaptor<INetdEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(INetdEventCallback.class);

        NetworkLogger networkLogger = new NetworkLogger(dpms, getServices().packageManagerInternal);

        int userId = 10;
        int uid = UserHandle.getUid(userId, 10001);
        when(getServices().packageManagerInternal.getNameForUid(uid)).thenReturn("app.user");

        assertThat(networkLogger.setLoggingEnabled(userId, true)).isTrue();
        verify(getServices().iipConnectivityMetrics)
                .addNetdEventCallback(
                        eq(INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY),
                        callbackCaptor.capture());
        INetdEventCallback netdCallback = callbackCaptor.getValue();

        INetworkLogEventsCallback streamingCallback = mockNetworkLogEventsCallback();
        networkLogger.setNetworkLogEventsCallback(userId, uid, streamingCallback);

        // Clear callback to return to batch mode
        networkLogger.setNetworkLogEventsCallback(userId, uid, null);

        netdCallback.onConnectEvent("1.2.3.4", 80, System.currentTimeMillis(), uid);
        flushHandler(networkLogger.getHandler(userId));

        mMockContext.binder.withCleanCallingIdentity(
                () -> {
                    networkLogger.forceBatchFinalization();
                });

        List<NetworkEvent> logs = networkLogger.retrieveLogs(userId, 1L);
        assertThat(logs).isNotNull();
        assertThat(logs).hasSize(1);
    }

    private INetworkLogEventsCallback mockNetworkLogEventsCallback() {
        INetworkLogEventsCallback callback = mock(INetworkLogEventsCallback.class);
        when(callback.asBinder()).thenReturn(mock(android.os.IBinder.class));
        return callback;
    }

    private void flushHandler(Handler handler) throws Exception {
        if (handler == null) return;
        final CountDownLatch latch = new CountDownLatch(1);
        handler.post(latch::countDown);
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private DevicePolicyManagerServiceTestable createDpms() {
        return new DevicePolicyManagerServiceTestable(getServices(), mMockContext) {
            @Override
            void sendDeviceManagementAppCommand(
                    String action, android.os.Bundle extras, int userId) {
                Intent intent = new Intent(action);
                intent.addFlags(Intent.FLAG_RECEIVER_INCLUDE_BACKGROUND);
                mMockContext.spiedContext.sendBroadcastAsUser(intent, android.os.UserHandle.SYSTEM);
            }
        };
    }
}
