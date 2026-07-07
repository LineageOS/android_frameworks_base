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

package com.android.mediaroutertest;

import static android.media.MediaRoute2Info.FEATURE_LIVE_AUDIO;
import static android.media.MediaRoute2Info.TYPE_BUILTIN_SPEAKER;
import static android.media.MediaRouter2.SCANNING_STATE_NOT_SCANNING;
import static android.media.MediaRouter2.SCANNING_STATE_WHILE_INTERACTIVE;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Context;
import android.media.IMediaRouter2Manager;
import android.media.IMediaRouterService;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.MediaRouter2.ScanRequest;
import android.media.MediaRouter2.ScanToken;
import android.media.RouteDiscoveryPreference;
import android.media.RouteListingPreference;
import android.media.RoutingSessionInfo;
import android.media.SuggestedDeviceInfo;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.media.flags.Flags;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Unit tests for {@link MediaRouter2}.
 *
 * <p>These tests fake the {@link IMediaRouterService} implementation to verify interactions with
 * the system server. For tests that interact with system_server, see {@link
 * MediaRouter2IntegrationTests}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class MediaRouter2UnitTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String SYSTEM_ROUTE_ID = "system_route";
    private static final String SYSTEM_ROUTE_NAME = "System Route";

    private Context mContext;
    private MediaRouter2 mLocalMediaRouter2;
    private MediaRouter2 mProxyMediaRouter2;
    private IMediaRouter2Manager mProxyRouterClient;
    private IMediaRouterService.Stub mMockService;
    private UiAutomation mUiAutomation;
    private final Map<ScanToken, MediaRouter2> mScanTokens = new HashMap<>();
    MediaRouter2.RouteCallback mRouteCallback = new MediaRouter2.RouteCallback() {};
    ExecutorService mExecutorService;
    @Captor ArgumentCaptor<List<SuggestedDeviceInfo>> mSuggestedDevicesCaptor;
    @Captor ArgumentCaptor<RouteListingPreference> mRouteListingPreferenceCaptor;
    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

    @Before
    public void setup() throws Exception {
        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        mUiAutomation.adoptShellPermissionIdentity(
                Manifest.permission.MEDIA_CONTENT_CONTROL,
                Manifest.permission.MEDIA_ROUTING_CONTROL);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mMockService = mock(IMediaRouterService.Stub.class);
        mExecutorService = Executors.newSingleThreadExecutor();
        doReturn(mMockService).when(mMockService).queryLocalInterface(anyString());
        MediaRoute2Info systemRoute =
                new MediaRoute2Info.Builder(SYSTEM_ROUTE_ID, SYSTEM_ROUTE_NAME)
                        .addFeature("feature")
                        .build();
        when(mMockService.getSystemRoutes(any(), anyBoolean())).thenReturn(List.of(systemRoute));
        RoutingSessionInfo systemSession =
                new RoutingSessionInfo.Builder("system_session", mContext.getPackageName())
                        .setSystemSession(true)
                        .addSelectedRoute(SYSTEM_ROUTE_ID)
                        .build();
        when(mMockService.getSystemSessionInfo()).thenReturn(systemSession);
        when(mMockService.getSystemSessionInfoForPackage(any(), any())).thenReturn(systemSession);
        when(mMockService.getRemoteSessions(any())).thenReturn(List.of());
        MediaRouter2.instrument(mMockService);
        mLocalMediaRouter2 = MediaRouter2.getInstance(mContext);
        ArgumentCaptor<IMediaRouter2Manager> clientCaptor =
                ArgumentCaptor.forClass(IMediaRouter2Manager.class);
        mProxyMediaRouter2 = MediaRouter2.getInstance(mContext, mContext.getPackageName());
        verify(mMockService)
                .registerProxyRouter(clientCaptor.capture(), anyString(), anyString(), any());
        mProxyRouterClient = clientCaptor.getValue();
        clearInvocations(mMockService);
    }

    @After
    public void tearDown() throws Exception {
        for (Map.Entry<ScanToken, MediaRouter2> entry : mScanTokens.entrySet()) {
            entry.getValue().cancelScanRequest(entry.getKey());
        }
        mLocalMediaRouter2.unregisterRouteCallback(mRouteCallback);
        mScanTokens.clear();
        // We need to wait for the MediaRouter2 handler to process the scan request
        // cancellations before we can reset the state. Otherwise, resetStateForTesting
        // will throw an IllegalStateException because MediaRouter2 is still bound to the service.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        MediaRouter2.resetStateForTesting();
        mExecutorService.shutdown();
        mUiAutomation.dropShellPermissionIdentity();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_localRouter_callsUpdateScanningStateWithRouter2OnService()
            throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mLocalMediaRouter2, scanRequest);

        verify(mMockService).registerRouter2(any(), anyString());
        verify(mMockService)
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_WHILE_INTERACTIVE));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_callsUpdateScanningStateOnService() throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        verify(mMockService)
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(new int[0]));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_withScreenOffScan_callsUpdateScanningStateWithFullScan()
            throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().setScreenOffScan(true).build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        verify(mMockService)
                .updateScanningState(
                        any(), eq(MediaRouter2.SCANNING_STATE_SCANNING_FULL), aryEq(new int[0]));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_multipleScreenOnRequests_callsUpdateScanningStateOnlyOnce()
            throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mLocalMediaRouter2, scanRequest);
        requestScanWithCleanup(mLocalMediaRouter2, scanRequest);

        verify(mMockService, times(1))
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_WHILE_INTERACTIVE));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_screenOnThenScreenOff_callsUpdateScanningStateTwice() throws Exception {
        ScanRequest screenOnRequest = new ScanRequest.Builder().build();
        ScanRequest screenOffRequest = new ScanRequest.Builder().setScreenOffScan(true).build();

        requestScanWithCleanup(mLocalMediaRouter2, screenOnRequest);
        requestScanWithCleanup(mLocalMediaRouter2, screenOffRequest);

        verify(mMockService)
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_WHILE_INTERACTIVE));
        verify(mMockService)
                .updateScanningStateWithRouter2(
                        any(), eq(MediaRouter2.SCANNING_STATE_SCANNING_FULL));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void cancelScanRequest_multipleRequests_callsUpdateScanningStateOnlyOnLastCancel()
            throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();
        ScanToken token1 = mLocalMediaRouter2.requestScan(scanRequest);
        ScanToken token2 = mLocalMediaRouter2.requestScan(scanRequest);
        clearInvocations(mMockService);

        mLocalMediaRouter2.cancelScanRequest(token1);
        mLocalMediaRouter2.cancelScanRequest(token2);

        verify(mMockService, times(1))
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_NOT_SCANNING));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void cancelScanRequest_lastScreenOffWithScreenOnRemaining_callsUpdateScanningState()
            throws Exception {
        ScanRequest screenOnRequest = new ScanRequest.Builder().build();
        ScanRequest screenOffRequest = new ScanRequest.Builder().setScreenOffScan(true).build();
        requestScanWithCleanup(mLocalMediaRouter2, screenOnRequest);
        ScanToken screenOffToken = mLocalMediaRouter2.requestScan(screenOffRequest);
        clearInvocations(mMockService);

        mLocalMediaRouter2.cancelScanRequest(screenOffToken);

        verify(mMockService)
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_WHILE_INTERACTIVE));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void cancelScanRequest_tokenCancelledTwice_throwsIllegalArgumentException() {
        ScanRequest scanRequest = new ScanRequest.Builder().build();
        ScanToken token = mLocalMediaRouter2.requestScan(scanRequest);
        mLocalMediaRouter2.cancelScanRequest(token);

        assertThrows(
                IllegalArgumentException.class, () -> mLocalMediaRouter2.cancelScanRequest(token));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_screenOffThenScreenOn_callsUpdateScanningStateOnlyOnce()
            throws Exception {
        ScanRequest screenOffRequest = new ScanRequest.Builder().setScreenOffScan(true).build();
        ScanRequest screenOnRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mLocalMediaRouter2, screenOffRequest);
        requestScanWithCleanup(mLocalMediaRouter2, screenOnRequest);

        verify(mMockService, times(1))
                .updateScanningStateWithRouter2(
                        any(), eq(MediaRouter2.SCANNING_STATE_SCANNING_FULL));
        verify(mMockService, times(0))
                .updateScanningStateWithRouter2(any(), eq(SCANNING_STATE_WHILE_INTERACTIVE));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void cancelScanRequest_screenOnCancelWithScreenOffRemaining_doesNotCallService() {
        ScanRequest screenOffRequest = new ScanRequest.Builder().setScreenOffScan(true).build();
        ScanRequest screenOnRequest = new ScanRequest.Builder().build();
        requestScanWithCleanup(mLocalMediaRouter2, screenOffRequest);
        ScanToken screenOnToken = mLocalMediaRouter2.requestScan(screenOnRequest);
        clearInvocations(mMockService);

        mLocalMediaRouter2.cancelScanRequest(screenOnToken);

        verifyNoInteractions(mMockService);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_multipleRequests_callsUpdateScanningStateOnlyOnce()
            throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);
        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        verify(mMockService, times(1))
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(new int[0]));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_callsUpdateScanningStateWithDefaultRoutingTypes() throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        verify(mMockService)
                .updateScanningState(
                        any(),
                        eq(SCANNING_STATE_WHILE_INTERACTIVE),
                        aryEq(new int[] {MediaRoute2Info.ROUTING_TYPE_REMOTE}));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_withRoutingTypes_callsUpdateScanningStateWithRoutingTypes()
            throws Exception {
        Set<Integer> routingTypes =
                Set.of(
                        MediaRoute2Info.ROUTING_TYPE_REMOTE,
                        MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING);
        ScanRequest scanRequest = new ScanRequest.Builder().setRoutingTypes(routingTypes).build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        int[] expectedRoutingTypes =
                new int[] {
                    MediaRoute2Info.ROUTING_TYPE_REMOTE,
                    MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING
                };
        Arrays.sort(expectedRoutingTypes);
        verify(mMockService)
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(expectedRoutingTypes));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_addRoutingType_callsUpdateScanningStateWithRoutingTypes()
            throws Exception {
        ScanRequest scanRequest =
                new ScanRequest.Builder()
                        .addRoutingType(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING)
                        .build();

        requestScanWithCleanup(mProxyMediaRouter2, scanRequest);

        int[] expectedRoutingTypes =
                new int[] {
                    MediaRoute2Info.ROUTING_TYPE_REMOTE,
                    MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING
                };
        Arrays.sort(expectedRoutingTypes);
        verify(mMockService)
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(expectedRoutingTypes));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_localRouter_withNonRemoteRoutingTypes_throwsIllegalArgumentException() {
        Set<Integer> routingTypes =
                Set.of(
                        MediaRoute2Info.ROUTING_TYPE_REMOTE,
                        MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING);
        ScanRequest scanRequest = new ScanRequest.Builder().setRoutingTypes(routingTypes).build();

        assertThrows(
                IllegalArgumentException.class,
                () -> requestScanWithCleanup(mLocalMediaRouter2, scanRequest));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void requestScan_proxyRouter_multipleRequestsWithDifferentTypes_aggregatesTypes()
            throws Exception {
        ScanRequest request1 =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_REMOTE))
                        .build();
        ScanRequest request2 =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        requestScanWithCleanup(mProxyMediaRouter2, request1);
        requestScanWithCleanup(mProxyMediaRouter2, request2);

        int[] expectedRoutingTypes =
                new int[] {
                    MediaRoute2Info.ROUTING_TYPE_REMOTE,
                    MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING
                };
        Arrays.sort(expectedRoutingTypes);
        verify(mMockService)
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(expectedRoutingTypes));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void cancelScanRequest_proxyRouter_multipleRequestsWithDifferentTypes_updatesTypes()
            throws Exception {
        ScanRequest request1 =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_REMOTE))
                        .build();
        ScanRequest request2 =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();
        ScanToken token1 = mProxyMediaRouter2.requestScan(request1);
        requestScanWithCleanup(mProxyMediaRouter2, request2);
        clearInvocations(mMockService);

        mProxyMediaRouter2.cancelScanRequest(token1);

        verify(mMockService)
                .updateScanningState(
                        any(),
                        eq(SCANNING_STATE_WHILE_INTERACTIVE),
                        aryEq(new int[] {MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING}));
    }

    @Test
    public void getDeviceSuggestions_beforeLocalRouterRegistration_returnsEmptyMap() {
        Map<String, List<SuggestedDeviceInfo>> deviceSuggestions =
                mLocalMediaRouter2.getDeviceSuggestions();

        assertThat(deviceSuggestions).isEmpty();
    }

    @Test
    public void getDeviceSuggestions_beforeLocalRouterRegistration_doesNotCallService() {
        mLocalMediaRouter2.getDeviceSuggestions();

        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setDeviceSuggestions_beforeLocalRouterRegistration_doesNotCallService() {
        SuggestedDeviceInfo suggestedDevice =
                new SuggestedDeviceInfo.Builder(
                                SYSTEM_ROUTE_NAME, SYSTEM_ROUTE_ID, TYPE_BUILTIN_SPEAKER)
                        .build();

        mLocalMediaRouter2.setDeviceSuggestions(List.of(suggestedDevice));

        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setDeviceSuggestions_onLocalRouterRegistration_areSetWithService()
            throws RemoteException {
        SuggestedDeviceInfo suggestedDevice =
                new SuggestedDeviceInfo.Builder(
                                SYSTEM_ROUTE_NAME, SYSTEM_ROUTE_ID, TYPE_BUILTIN_SPEAKER)
                        .build();

        mLocalMediaRouter2.setDeviceSuggestions(List.of(suggestedDevice));
        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());

        verify(mMockService)
                .setDeviceSuggestionsWithRouter2(any(), mSuggestedDevicesCaptor.capture());
        List<SuggestedDeviceInfo> suggestedDevices = mSuggestedDevicesCaptor.getValue();
        assertThat(suggestedDevices.size()).isEqualTo(1);
        SuggestedDeviceInfo capturedSuggestedDevice = suggestedDevices.getFirst();
        assertThat(suggestedDevice).isEqualTo(capturedSuggestedDevice);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setDeviceSuggestions_afterLocalRouterRegistration_areSetWithService()
            throws RemoteException {
        SuggestedDeviceInfo suggestedDevice =
                new SuggestedDeviceInfo.Builder(
                                SYSTEM_ROUTE_NAME, SYSTEM_ROUTE_ID, TYPE_BUILTIN_SPEAKER)
                        .build();

        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());
        mLocalMediaRouter2.setDeviceSuggestions(List.of(suggestedDevice));

        verify(mMockService)
                .setDeviceSuggestionsWithRouter2(any(), mSuggestedDevicesCaptor.capture());
        List<SuggestedDeviceInfo> suggestedDevices = mSuggestedDevicesCaptor.getValue();
        assertThat(suggestedDevices.size()).isEqualTo(1);
        SuggestedDeviceInfo capturedSuggestedDevice = suggestedDevices.getFirst();
        assertThat(suggestedDevice).isEqualTo(capturedSuggestedDevice);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void clearDeviceSuggestions_beforeLocalRouterRegistration_doesNotCallService() {
        mLocalMediaRouter2.clearDeviceSuggestions();

        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void clearDeviceSuggestions_onLocalRouterRegistration_doesNotCallService()
            throws RemoteException {
        mLocalMediaRouter2.clearDeviceSuggestions();

        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());

        verify(mMockService, never()).setDeviceSuggestionsWithRouter2(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void clearDeviceSuggestions_localRouterRegisteredWithSuggestions_clearsWithService()
            throws RemoteException {
        SuggestedDeviceInfo suggestedDevice =
                new SuggestedDeviceInfo.Builder(
                                SYSTEM_ROUTE_NAME, SYSTEM_ROUTE_ID, TYPE_BUILTIN_SPEAKER)
                        .build();
        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());
        mLocalMediaRouter2.setDeviceSuggestions(List.of(suggestedDevice));

        mLocalMediaRouter2.clearDeviceSuggestions();

        verify(mMockService).setDeviceSuggestionsWithRouter2(any(), eq((null)));
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void unregisterRouteCallback_cleansUpSuggestionsFromOtherProviders()
            throws RemoteException {
        SuggestedDeviceInfo suggestedDevice =
                new SuggestedDeviceInfo.Builder(
                                SYSTEM_ROUTE_NAME, SYSTEM_ROUTE_ID, TYPE_BUILTIN_SPEAKER)
                        .build();
        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());
        ArgumentCaptor<android.media.IMediaRouter2> stubCaptor =
                ArgumentCaptor.forClass(android.media.IMediaRouter2.class);
        verify(mMockService).registerRouter2(stubCaptor.capture(), eq(mContext.getPackageName()));
        android.media.IMediaRouter2 stub = stubCaptor.getValue();
        mLocalMediaRouter2.setDeviceSuggestions(List.of(suggestedDevice));
        String otherPackage = "com.other.package";
        // This is equivalent to the router getting a callback when another router suggests routes.
        stub.notifyDeviceSuggestionsUpdated(otherPackage, List.of(suggestedDevice));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Map<String, List<SuggestedDeviceInfo>> suggestions =
                mLocalMediaRouter2.getDeviceSuggestions();
        assertThat(suggestions.containsKey(mContext.getPackageName())).isTrue();
        assertThat(suggestions.containsKey(otherPackage)).isTrue();

        mLocalMediaRouter2.unregisterRouteCallback(mRouteCallback);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        suggestions = mLocalMediaRouter2.getDeviceSuggestions();
        assertThat(suggestions.containsKey(mContext.getPackageName())).isTrue();
        assertThat(suggestions.containsKey(otherPackage)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void
            clearDeviceSuggestions_localRouterRegisteredAndSuggestionsNotSet_doesNotCallService()
                    throws RemoteException {
        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());

        mLocalMediaRouter2.clearDeviceSuggestions();

        verify(mMockService, never()).setDeviceSuggestionsWithRouter2(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void getRouteListingPreference_beforeLocalRouterRegistration_doesNotCallService() {
        mLocalMediaRouter2.getRouteListingPreference();

        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_beforeLocalRouterRegistration_doesNotCallService() {
        RouteListingPreference.Item rlpItem =
                new RouteListingPreference.Item.Builder(SYSTEM_ROUTE_ID).build();
        RouteListingPreference routeListingPreference =
                (new RouteListingPreference.Builder().setItems(List.of(rlpItem))).build();

        mLocalMediaRouter2.setRouteListingPreference(routeListingPreference);

        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_onLocalRouterRegistration_areSetWithService()
            throws RemoteException {
        RouteListingPreference.Item rlpItem =
                new RouteListingPreference.Item.Builder(SYSTEM_ROUTE_ID).build();
        RouteListingPreference routeListingPreference =
                (new RouteListingPreference.Builder().setItems(List.of(rlpItem))).build();

        mLocalMediaRouter2.setRouteListingPreference(routeListingPreference);
        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());

        verify(mMockService)
                .setRouteListingPreference(any(), mRouteListingPreferenceCaptor.capture());
        RouteListingPreference capturedRouteListingPreference =
                mRouteListingPreferenceCaptor.getValue();
        assertThat(routeListingPreference).isEqualTo(capturedRouteListingPreference);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_afterLocalRouterRegistration_areSetWithService()
            throws RemoteException {
        RouteListingPreference.Item rlpItem =
                new RouteListingPreference.Item.Builder(SYSTEM_ROUTE_ID).build();
        RouteListingPreference routeListingPreference =
                (new RouteListingPreference.Builder().setItems(List.of(rlpItem))).build();

        mLocalMediaRouter2.registerRouteCallback(
                mExecutorService,
                mRouteCallback,
                (new RouteDiscoveryPreference.Builder(
                                List.of(FEATURE_LIVE_AUDIO), /* activeScan= */ false))
                        .build());
        mLocalMediaRouter2.setRouteListingPreference(routeListingPreference);

        verify(mMockService)
                .setRouteListingPreference(any(), mRouteListingPreferenceCaptor.capture());
        RouteListingPreference capturedRouteListingPreference =
                mRouteListingPreferenceCaptor.getValue();
        assertThat(routeListingPreference).isEqualTo(capturedRouteListingPreference);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_withIllegalPackageName_throws() {
        // Package name does not belong to caller.
        Assert.assertThrows(
                IllegalArgumentException.class,
                () ->
                        setRouteListingPreferenceWithComponentName(
                                new ComponentName(
                                        /* package= */ "android",
                                        /* class= */ getClass().getCanonicalName())));
        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_withInvalidClassName_throws() {
        Assert.assertThrows(
                IllegalArgumentException.class,
                () ->
                        setRouteListingPreferenceWithComponentName(
                                new ComponentName(mContext.getPackageName(), "invalidClassName")));
        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISABLE_ROUTER_REGISTRATIONS_IN_LOCAL_MEDIA_ROUTER_2)
    public void setRouteListingPreference_withServiceComponentName_throws() {
        Assert.assertThrows(
                IllegalArgumentException.class,
                () ->
                        setRouteListingPreferenceWithComponentName(
                                new ComponentName(mContext, IMediaRouterService.class)));
        verifyNoInteractions(mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_CONVERGE_MR2_REQUEST_SCAN_AND_START_SCAN)
    @DisableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void startScan_proxyRouter_callsUpdateScanningState() throws Exception {

        mProxyMediaRouter2.startScan();

        verify(mMockService)
                .updateScanningState(
                        any(), eq(SCANNING_STATE_WHILE_INTERACTIVE), aryEq(new int[0]));
    }

    @Test
    @EnableFlags(Flags.FLAG_CONVERGE_MR2_REQUEST_SCAN_AND_START_SCAN)
    public void stopScan_proxyRouter_callsUpdateScanningState() throws Exception {
        mProxyMediaRouter2.startScan();
        clearInvocations(mMockService);

        mProxyMediaRouter2.stopScan();

        verify(mMockService)
                .updateScanningState(any(), eq(SCANNING_STATE_NOT_SCANNING), aryEq(new int[0]));
    }

    @Test
    @EnableFlags(Flags.FLAG_CONVERGE_MR2_REQUEST_SCAN_AND_START_SCAN)
    public void stopScan_proxyRouter_doesNotInvalidateRequestScan() throws Exception {
        ScanRequest scanRequest = new ScanRequest.Builder().build();
        mProxyMediaRouter2.requestScan(scanRequest);
        mProxyMediaRouter2.startScan();
        clearInvocations(mMockService);

        mProxyMediaRouter2.stopScan();

        verify(mMockService, times(0))
                .updateScanningState(any(), eq(SCANNING_STATE_NOT_SCANNING), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void getRoutes_proxyRouter_filtersByScanRequestRoutingTypes() throws Exception {
        MediaRoute2Info remoteRoute =
                new MediaRoute2Info.Builder("remote_route", "Remote Route")
                        .addFeature("feature")
                        .build();
        MediaRoute2Info mirroringRoute =
                new MediaRoute2Info.Builder("mirroring_route", "Mirroring Route")
                        .addFeature("feature")
                        .setSupportedRoutingTypes(
                                Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of("feature"), false).build();
        mProxyRouterClient.notifyDiscoveryPreferenceChanged(mContext.getPackageName(), preference);
        mProxyRouterClient.notifyRoutesUpdated(List.of(remoteRoute, mirroringRoute), List.of());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute);
        ScanRequest mirroringScanRequest =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();
        ScanToken mirroringToken = mProxyMediaRouter2.requestScan(mirroringScanRequest);
        mScanTokens.put(mirroringToken, mProxyMediaRouter2);
        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute, mirroringRoute);
        mProxyMediaRouter2.cancelScanRequest(mirroringToken);
        mScanTokens.remove(mirroringToken);
        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void getRoutes_proxyRouter_routeRemovedCallbackWhenScanCancelled() throws Exception {
        MediaRoute2Info remoteRoute =
                new MediaRoute2Info.Builder("remote_route", "Remote Route")
                        .addFeature("feature")
                        .build();
        MediaRoute2Info mirroringRoute =
                new MediaRoute2Info.Builder("mirroring_route", "Mirroring Route")
                        .addFeature("feature")
                        .setSupportedRoutingTypes(
                                Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();
        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of("feature"), false).build();
        mProxyRouterClient.notifyDiscoveryPreferenceChanged(mContext.getPackageName(), preference);
        mProxyRouterClient.notifyRoutesUpdated(List.of(remoteRoute, mirroringRoute), List.of());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        MediaRouter2.RouteCallback mockCallback = mock(MediaRouter2.RouteCallback.class);
        mProxyMediaRouter2.registerRouteCallback(
                Runnable::run, mockCallback, RouteDiscoveryPreference.EMPTY);
        ScanRequest mirroringScanRequest =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();
        ScanToken mirroringToken = mProxyMediaRouter2.requestScan(mirroringScanRequest);
        mScanTokens.put(mirroringToken, mProxyMediaRouter2);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        clearInvocations(mockCallback);

        mProxyMediaRouter2.cancelScanRequest(mirroringToken);
        mScanTokens.remove(mirroringToken);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        ArgumentCaptor<List<MediaRoute2Info>> routesCaptor = ArgumentCaptor.forClass(List.class);
        verify(mockCallback, atLeastOnce()).onRoutesUpdated(routesCaptor.capture());
        assertThat(routesCaptor.getValue()).doesNotContain(mirroringRoute);
        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void getRoutes_proxyRouter_routeNotVisibleUntilRoutingTypeRequested() throws Exception {
        MediaRoute2Info remoteRoute =
                new MediaRoute2Info.Builder("remote_route", "Remote Route")
                        .addFeature("feature")
                        .build();
        MediaRoute2Info mirroringRoute =
                new MediaRoute2Info.Builder("mirroring_route", "Mirroring Route")
                        .addFeature("feature")
                        .setSupportedRoutingTypes(
                                Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();
        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of("feature"), false).build();
        mProxyRouterClient.notifyDiscoveryPreferenceChanged(mContext.getPackageName(), preference);
        mProxyRouterClient.notifyRoutesUpdated(List.of(remoteRoute, mirroringRoute), List.of());
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute);
        MediaRouter2.RouteCallback mockCallback = mock(MediaRouter2.RouteCallback.class);
        mProxyMediaRouter2.registerRouteCallback(
                Runnable::run, mockCallback, RouteDiscoveryPreference.EMPTY);
        ScanRequest mirroringScanRequest =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        ScanToken mirroringToken = mProxyMediaRouter2.requestScan(mirroringScanRequest);
        mScanTokens.put(mirroringToken, mProxyMediaRouter2);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertThat(mProxyMediaRouter2.getRoutes()).containsExactly(remoteRoute, mirroringRoute);
        ArgumentCaptor<List<MediaRoute2Info>> routesCaptor = ArgumentCaptor.forClass(List.class);
        verify(mockCallback, atLeastOnce()).onRoutesUpdated(routesCaptor.capture());
        assertThat(routesCaptor.getValue()).contains(mirroringRoute);
    }

    /** Triggers a scan request and cancels the request during tear down. */
    private void requestScanWithCleanup(MediaRouter2 router, ScanRequest request) {
        ScanToken token = router.requestScan(request);
        mScanTokens.put(token, router);
    }

    private void setRouteListingPreferenceWithComponentName(ComponentName componentName) {
        mLocalMediaRouter2.setRouteListingPreference(
                new RouteListingPreference.Builder()
                        .setLinkedItemComponentName(componentName)
                        .build());
    }
}
