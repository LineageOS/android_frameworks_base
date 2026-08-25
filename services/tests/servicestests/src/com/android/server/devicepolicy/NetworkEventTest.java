/*
 * Copyright (C) 2016 The Android Open Source Project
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

import static com.android.server.devicepolicy.NetworkLoggingHandler.LOG_NETWORK_EVENT_MSG;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.ConnectEvent;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DnsEvent;
import android.app.admin.INetworkLogEventsCallback;
import android.app.admin.NetworkEvent;
import android.content.Intent;
import android.content.pm.ParceledListSlice;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IpcDataCache;
import android.os.Message;
import android.os.Parcel;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.test.TestLooper;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.TimeUnit;

@SmallTest
public class NetworkEventTest extends DpmTestBase {
    private static final int MAX_EVENTS_PER_BATCH = 1200;
    private static final int TEST_UID = 12345;

    private DpmMockContext mSpiedDpmMockContext;
    private DevicePolicyManagerServiceTestable mDpmTestable;

    @Before
    public void setUp() throws Exception {
        // Disable caches in this test process. This must happen early, since some of the
        // following initialization steps invalidate caches.
        IpcDataCache.disableForTestMode();

        mSpiedDpmMockContext = spy(mMockContext);
        mSpiedDpmMockContext.callerPermissions.add(
                android.Manifest.permission.MANAGE_DEVICE_ADMINS);
        doNothing()
                .when(mSpiedDpmMockContext)
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
        mDpmTestable = new DevicePolicyManagerServiceTestable(getServices(), mSpiedDpmMockContext);
        setUpPackageManagerForAdmin(admin1, DpmMockContext.CALLER_UID);
        mDpmTestable.setActiveAdmin(admin1, true, DpmMockContext.CALLER_USER_HANDLE, null);
        mDpmTestable
                .mDeviceAdmins
                .getOwners()
                .setProfileOwner(admin1, DpmMockContext.CALLER_USER_HANDLE);
    }

    private NetworkLoggingHandler createNetworkLoggingHandler(TestLooper looper) {
        return createNetworkLoggingHandler(looper, 0L);
    }

    private NetworkLoggingHandler createNetworkLoggingHandler(TestLooper looper, long startingId) {
        return new NetworkLoggingHandler(
                looper.getLooper(),
                mDpmTestable,
                startingId,
                /* targetUserId= */ DpmMockContext.CALLER_USER_HANDLE);
    }

    private INetworkLogEventsCallback mockNetworkLogEventsCallback() {
        INetworkLogEventsCallback mockCallback = mock(INetworkLogEventsCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockBinder.isBinderAlive()).thenReturn(true);
        when(mockCallback.asBinder()).thenReturn(mockBinder);
        return mockCallback;
    }

    private void sendNetworkEvent(NetworkLoggingHandler handler, NetworkEvent event) {
        Message msg = new Message();
        msg.what = LOG_NETWORK_EVENT_MSG;
        Bundle bundle = new Bundle();
        bundle.putParcelable(NetworkLoggingHandler.NETWORK_EVENT_KEY, event);
        msg.setData(bundle);
        handler.handleMessage(msg);
    }

    private void sendConnectEvents(NetworkLoggingHandler handler, int count) {
        for (int i = 0; i < count; i++) {
            ConnectEvent event =
                    new ConnectEvent(
                            "10.0.0.1",
                            80,
                            "com.example.app",
                            SystemClock.currentThreadTimeMillis());
            sendNetworkEvent(handler, event);
        }
    }

    @Test
    public void testNetworkEventId_monotonicallyIncreasing() throws Exception {
        long startingId = 0;
        List<NetworkEvent> events = fillHandlerWithFullBatchOfEvents(startingId);

        assertThat(events).isNotNull();
        assertThat(events).hasSize(MAX_EVENTS_PER_BATCH);

        long expectedId = startingId;
        for (int i = 0; i < MAX_EVENTS_PER_BATCH; i++) {
            assertWithMessage("At index %s, the event has the wrong id.", i)
                    .that(events.get(i).getId())
                    .isEqualTo(expectedId);
            expectedId++;
        }
    }

    @Test
    public void testNetworkEventId_wrapsAround() throws Exception {
        int gap = 5;
        long startingId = Long.MAX_VALUE - gap;

        List<NetworkEvent> events = fillHandlerWithFullBatchOfEvents(startingId);

        assertThat(events).isNotNull();
        assertThat(events).hasSize(MAX_EVENTS_PER_BATCH);

        long expectedId = startingId;
        for (int i = 0; i < gap; i++) {
            assertWithMessage("At index %s, the event has the wrong id.", i)
                    .that(events.get(i).getId())
                    .isEqualTo(expectedId);
            expectedId++;
        }
        assertThat(events.get(gap).getId()).isEqualTo(Long.MAX_VALUE);
        assertThat(events.get(gap + 1).getId()).isEqualTo(0);

        expectedId = 0;
        for (int i = gap + 1; i < MAX_EVENTS_PER_BATCH; i++) {
            assertWithMessage("At index %s, the event has the wrong id.", i)
                    .that(events.get(i).getId())
                    .isEqualTo(expectedId);
            expectedId++;
        }
    }

    @Test
    public void testStreamingMode_dispatchesEventsViaCallback() throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper);
        INetworkLogEventsCallback callback = mockNetworkLogEventsCallback();
        handler.setNetworkLogEventsCallback(TEST_UID, callback);
        testLooper.dispatchAll();

        ConnectEvent event =
                new ConnectEvent(
                        "10.0.0.1", 443, "com.example.app", SystemClock.currentThreadTimeMillis());
        sendNetworkEvent(handler, event);

        testLooper.moveTimeForward(TimeUnit.MINUTES.toMillis(1));
        testLooper.dispatchAll();

        ArgumentCaptor<ParceledListSlice<NetworkEvent>> sliceCaptor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onNewNetworkLogEvents(sliceCaptor.capture());
        List<NetworkEvent> dispatchedEvents = sliceCaptor.getValue().getList();
        assertThat(((ConnectEvent) dispatchedEvents.get(0)).getInetAddress().getHostAddress())
                .isEqualTo("10.0.0.1");
        assertThat(((ConnectEvent) dispatchedEvents.get(0)).getPort()).isEqualTo(443);
    }

    @Test
    public void testDoesNotSendLegacyBatchBroadcast_whileStreaming() throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper);
        INetworkLogEventsCallback callback = mockNetworkLogEventsCallback();
        handler.setNetworkLogEventsCallback(TEST_UID, callback);
        testLooper.dispatchAll();

        // Send 1,500 events (> MAX_EVENTS_PER_BATCH) to ensure no batch broadcast is triggered
        sendConnectEvents(handler, 1500);

        verify(mSpiedDpmMockContext, never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testStreamingMode_bufferTransferOnModeChange() throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper);

        // Send 5 events in batching mode
        sendConnectEvents(handler, 5);

        // Registering callback transitions to streaming mode and flushes accumulated events
        INetworkLogEventsCallback callback = mockNetworkLogEventsCallback();
        handler.setNetworkLogEventsCallback(TEST_UID, callback);
        testLooper.dispatchAll();

        testLooper.moveTimeForward(TimeUnit.MINUTES.toMillis(1));
        testLooper.dispatchAll();

        ArgumentCaptor<ParceledListSlice<NetworkEvent>> sliceCaptor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onNewNetworkLogEvents(sliceCaptor.capture());
        assertThat(sliceCaptor.getValue().getList()).hasSize(5);
    }

    @Test
    public void testTransitionFromStreamingToBatching_preservesEventsAndNotifies()
            throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper);
        INetworkLogEventsCallback callback = mockNetworkLogEventsCallback();
        handler.setNetworkLogEventsCallback(TEST_UID, callback);
        testLooper.dispatchAll();

        // Send 1,200 events while streaming
        sendConnectEvents(handler, MAX_EVENTS_PER_BATCH);

        // Removing the callback should transition back to legacy batching mode, flush pending
        // events to the main batch, and trigger the batch notification broadcast.
        handler.setNetworkLogEventsCallback(TEST_UID, null);
        testLooper.dispatchAll();

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mSpiedDpmMockContext)
                .sendBroadcastAsUser(intentCaptor.capture(), any(UserHandle.class));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(DeviceAdminReceiver.ACTION_NETWORK_LOGS_AVAILABLE);
        long token =
                intentCaptor
                        .getValue()
                        .getExtras()
                        .getLong(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, -1);
        assertThat(token).isAtLeast(0L);

        List<NetworkEvent> retrieved = handler.retrieveFullLogBatch(token);
        assertThat(retrieved).hasSize(MAX_EVENTS_PER_BATCH);
    }

    private List<NetworkEvent> fillHandlerWithFullBatchOfEvents(long startingId) throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper, startingId);
        sendConnectEvents(handler, MAX_EVENTS_PER_BATCH);
        testLooper.dispatchAll();

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mSpiedDpmMockContext)
                .sendBroadcastAsUser(intentCaptor.capture(), any(UserHandle.class));
        assertThat(DeviceAdminReceiver.ACTION_NETWORK_LOGS_AVAILABLE)
                .isEqualTo(intentCaptor.getValue().getAction());
        long token =
                intentCaptor
                        .getValue()
                        .getExtras()
                        .getLong(DeviceAdminReceiver.EXTRA_NETWORK_LOGS_TOKEN, 0);
        return handler.retrieveFullLogBatch(token);
    }

    /** Test parceling and unparceling of a ConnectEvent. */
    @Test
    public void testConnectEventParceling() {
        ConnectEvent event = new ConnectEvent("127.0.0.1", 80, "com.android.whateverdude", 100000);
        event.setId(5L);
        Parcel p = Parcel.obtain();
        p.writeParcelable(event, 0);
        p.setDataPosition(0);
        ConnectEvent unparceledEvent = p.readParcelable(NetworkEventTest.class.getClassLoader());
        p.recycle();
        assertThat(unparceledEvent.getInetAddress()).isEqualTo(event.getInetAddress());
        assertThat(unparceledEvent.getPort()).isEqualTo(event.getPort());
        assertThat(unparceledEvent.getPackageName()).isEqualTo(event.getPackageName());
        assertThat(unparceledEvent.getTimestamp()).isEqualTo(event.getTimestamp());
        assertThat(unparceledEvent.getId()).isEqualTo(event.getId());
    }

    /** Test parceling and unparceling of a DnsEvent. */
    @Test
    public void testDnsEventParceling() {
        DnsEvent event =
                new DnsEvent(
                        "d.android.com",
                        new String[] {"192.168.0.1", "127.0.0.1"},
                        2,
                        "com.android.whateverdude",
                        100000);
        event.setId(5L);
        Parcel p = Parcel.obtain();
        p.writeParcelable(event, 0);
        p.setDataPosition(0);
        DnsEvent unparceledEvent = p.readParcelable(NetworkEventTest.class.getClassLoader());
        p.recycle();
        assertThat(unparceledEvent.getHostname()).isEqualTo(event.getHostname());
        assertThat(unparceledEvent.getInetAddresses().get(0))
                .isEqualTo(event.getInetAddresses().get(0));
        assertThat(unparceledEvent.getInetAddresses().get(1))
                .isEqualTo(event.getInetAddresses().get(1));
        assertThat(unparceledEvent.getTotalResolvedAddressCount())
                .isEqualTo(event.getTotalResolvedAddressCount());
        assertThat(unparceledEvent.getPackageName()).isEqualTo(event.getPackageName());
        assertThat(unparceledEvent.getTimestamp()).isEqualTo(event.getTimestamp());
        assertThat(unparceledEvent.getId()).isEqualTo(event.getId());
    }

    @Test
    public void testStreamingMode_eventsSortedByTimestamp() throws Exception {
        TestLooper testLooper = new TestLooper();
        NetworkLoggingHandler handler = createNetworkLoggingHandler(testLooper);
        INetworkLogEventsCallback callback = mockNetworkLogEventsCallback();
        handler.setNetworkLogEventsCallback(TEST_UID, callback);
        testLooper.dispatchAll();

        long[] timestamps = new long[] {5000L, 1000L, 3000L};
        for (long ts : timestamps) {
            ConnectEvent event = new ConnectEvent("10.0.0.1", 80, "com.example.app", ts);
            sendNetworkEvent(handler, event);
        }

        testLooper.moveTimeForward(TimeUnit.MINUTES.toMillis(1));
        testLooper.dispatchAll();

        ArgumentCaptor<ParceledListSlice<NetworkEvent>> sliceCaptor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onNewNetworkLogEvents(sliceCaptor.capture());
        List<NetworkEvent> dispatchedEvents = sliceCaptor.getValue().getList();
        assertThat(dispatchedEvents).hasSize(3);
        assertThat(dispatchedEvents.get(0).getTimestamp()).isEqualTo(1000L);
        assertThat(dispatchedEvents.get(1).getTimestamp()).isEqualTo(3000L);
        assertThat(dispatchedEvents.get(2).getTimestamp()).isEqualTo(5000L);

        assertThat(dispatchedEvents.get(0).getId()).isEqualTo(0L);
        assertThat(dispatchedEvents.get(1).getId()).isEqualTo(1L);
        assertThat(dispatchedEvents.get(2).getId()).isEqualTo(2L);
    }
}
