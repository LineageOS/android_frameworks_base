/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.location.contexthub;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.hardware.contexthub.HubEndpoint;
import android.hardware.contexthub.HubEndpointInfo;
import android.hardware.contexthub.IContextHubEndpoint;
import android.hardware.contexthub.IContextHubEndpointCallback;
import android.hardware.contexthub.IEndpointCommunication;
import android.hardware.location.ContextHubInfo;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;
import android.util.Pair;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(AndroidJUnit4.class)
@Presubmit
public class ContextHubServiceTest {
    private static final int CONTEXT_HUB_ID = 3;
    private static final String CONTEXT_HUB_STRING = "Context Hub Info Test";

    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Mock private IContextHubWrapper mMockContextHubWrapper;
    @Mock private ContextHubInfo mMockContextHubInfo;
    @Mock private IEndpointCommunication mMockEndpointCommunication;
    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

    @Before
    public void setUp() throws RemoteException {
        Pair<List<ContextHubInfo>, List<String>> hubInfo =
                new Pair<>(Arrays.asList(mMockContextHubInfo), Arrays.asList(""));
        when(mMockContextHubInfo.getId()).thenReturn(CONTEXT_HUB_ID);
        when(mMockContextHubInfo.toString()).thenReturn(CONTEXT_HUB_STRING);
        when(mMockContextHubWrapper.getContextHubs()).thenReturn(hubInfo);

        when(mMockContextHubWrapper.supportsLocationSettingNotifications()).thenReturn(true);
        when(mMockContextHubWrapper.supportsWifiSettingNotifications()).thenReturn(true);
        when(mMockContextHubWrapper.supportsAirplaneModeSettingNotifications()).thenReturn(true);
        when(mMockContextHubWrapper.supportsMicrophoneSettingNotifications()).thenReturn(true);
        when(mMockContextHubWrapper.supportsBtSettingNotifications()).thenReturn(true);
    }

    @Test
    public void testDump_emptyPreloadedNanoappList() {
        when(mMockContextHubWrapper.getPreloadedNanoappIds(anyInt())).thenReturn(null);
        StringWriter stringWriter = new StringWriter();

        ContextHubService service = new ContextHubService(mContext, mMockContextHubWrapper);
        service.dump(
                new FileDescriptor(), new PrintWriter(stringWriter), /* args= */ new String[0]);

        assertThat(stringWriter.toString()).isNotEmpty();
    }

    // TODO (b/254290317): These existing tests are to setup the testing infra for the ContextHub
    //                     service and verify the constructor correctly registers a context hub.
    //                     We need to augment these tests to cover the full behavior of the
    //                     ContextHub service

    @Test
    public void testConstructorRegistersContextHub() throws RemoteException {
        ContextHubService service = new ContextHubService(mContext, mMockContextHubWrapper);
        assertThat(service.getContextHubInfo(CONTEXT_HUB_ID)).isEqualTo(mMockContextHubInfo);
    }

    @Test
    public void testConstructorRegistersNotifications() {
        new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper).onAirplaneModeSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onWifiSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onWifiScanningSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onWifiMainSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onAirplaneModeSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onMicrophoneSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onBtScanningSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper).onBtMainSettingChanged(anyBoolean());
    }

    @Test
    public void testConstructorRegistersNotificationsAndHandlesSettings() {
        when(mMockContextHubWrapper.supportsLocationSettingNotifications()).thenReturn(false);
        when(mMockContextHubWrapper.supportsWifiSettingNotifications()).thenReturn(false);
        when(mMockContextHubWrapper.supportsAirplaneModeSettingNotifications()).thenReturn(false);
        when(mMockContextHubWrapper.supportsMicrophoneSettingNotifications()).thenReturn(false);
        when(mMockContextHubWrapper.supportsBtSettingNotifications()).thenReturn(false);

        new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper, never()).onAirplaneModeSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onWifiSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onWifiScanningSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onWifiMainSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onAirplaneModeSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onMicrophoneSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onBtScanningSettingChanged(anyBoolean());
        verify(mMockContextHubWrapper, never()).onBtMainSettingChanged(anyBoolean());
    }

    @Test
    public void testConstructorRegistersLifecycleCallback() {
        new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper).registerHalLifecycleCallback(any());
    }

    @Test
    public void testConstructorRegistersLifecycleCallback_noHubs() throws RemoteException {
        Pair<List<ContextHubInfo>, List<String>> emptyHubInfo =
                new Pair<>(Collections.emptyList(), Collections.emptyList());
        when(mMockContextHubWrapper.getContextHubs()).thenReturn(emptyHubInfo);

        new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper).registerHalLifecycleCallback(any());
    }

    @Test
    public void testLifecycleCallback_handleServiceDied_noContextHub_doesNotCrash()
            throws RemoteException {
        Pair<List<ContextHubInfo>, List<String>> emptyHubInfo =
                new Pair<>(Collections.emptyList(), Collections.emptyList());
        when(mMockContextHubWrapper.getContextHubs()).thenReturn(emptyHubInfo);

        ArgumentCaptor<IContextHubWrapper.IHalLifecycleCallback> captor =
                ArgumentCaptor.forClass(IContextHubWrapper.IHalLifecycleCallback.class);
        new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper).registerHalLifecycleCallback(captor.capture());

        IContextHubWrapper.IHalLifecycleCallback callback = captor.getValue();
        assertThat(callback).isNotNull();

        // Should not crash even if mEndpointManager is null (which it is in this test setup)
        callback.handleServiceDied();
    }

    @Test
    public void testLifecycleCallback_handleServiceDied_withContextHub_notifiesRegisteredEndpoints()
            throws RemoteException {
        // Mock wrapper to allow EndpointManager initialization
        when(mMockContextHubWrapper.registerEndpointHub(any(), any()))
                .thenReturn(mMockEndpointCommunication);
        when(mMockEndpointCommunication.requestSessionIdRange(anyInt()))
                .thenReturn(new int[] {0, 10});

        ArgumentCaptor<IContextHubWrapper.IHalLifecycleCallback> captor =
                ArgumentCaptor.forClass(IContextHubWrapper.IHalLifecycleCallback.class);
        ContextHubService service = new ContextHubService(mContext, mMockContextHubWrapper);
        verify(mMockContextHubWrapper).registerHalLifecycleCallback(captor.capture());
        IContextHubWrapper.IHalLifecycleCallback lifecycleCallback = captor.getValue();
        assertThat(lifecycleCallback).isNotNull();

        IContextHubEndpointCallback mockEndpointCallback = mock(IContextHubEndpointCallback.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockEndpointCallback.asBinder()).thenReturn(mockBinder);

        HubEndpointInfo endpointInfo =
                new HubEndpointInfo(
                        "test_endpoint",
                        1, /* version */
                        "test_tag",
                        Collections.emptyList(),
                        null /* sharedDataSupportVersion */);

        IContextHubEndpoint endpoint =
                service.registerEndpoint(
                        endpointInfo, mockEndpointCallback, "test_package", "test_attribution");
        assertThat(endpoint).isNotNull();

        HubEndpointInfo destEndpointInfo =
                new HubEndpointInfo(
                        "dest_endpoint",
                        1, /* version */
                        "dest_tag",
                        Collections.emptyList(),
                        null);

        int sessionId = endpoint.openSession(destEndpointInfo, "test_service");

        lifecycleCallback.handleServiceDied();

        verify(mockEndpointCallback)
                .onSessionClosed(sessionId, HubEndpoint.REASON_ENDPOINT_STOPPED);
    }
}
