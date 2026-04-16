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

import static android.media.MediaRouter2.SCANNING_STATE_NOT_SCANNING;
import static android.media.MediaRouter2.SCANNING_STATE_WHILE_INTERACTIVE;

import static org.junit.Assert.assertThrows;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.UiAutomation;
import android.content.Context;
import android.media.IMediaRouterService;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.MediaRouter2.ScanRequest;
import android.media.MediaRouter2.ScanToken;
import android.media.RoutingSessionInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.media.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tests for {@link MediaRouter2} API interactions with {@link IMediaRouterService}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class MediaRouter2Test {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String SYSTEM_ROUTE_ID = "system_route";

    private Context mContext;
    private MediaRouter2 mLocalMediaRouter2;
    private MediaRouter2 mProxyMediaRouter2;
    private IMediaRouterService.Stub mMockService;
    private UiAutomation mUiAutomation;
    private final Map<ScanToken, MediaRouter2> mScanTokens = new HashMap<>();

    @Before
    public void setup() throws Exception {
        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        mUiAutomation.adoptShellPermissionIdentity(
                Manifest.permission.MEDIA_CONTENT_CONTROL,
                Manifest.permission.MEDIA_ROUTING_CONTROL);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mMockService = mock(IMediaRouterService.Stub.class);
        doReturn(mMockService).when(mMockService).queryLocalInterface(anyString());
        MediaRoute2Info systemRoute =
                new MediaRoute2Info.Builder(SYSTEM_ROUTE_ID, "System Route")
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
        mProxyMediaRouter2 = MediaRouter2.getInstance(mContext, mContext.getPackageName());
        clearInvocations(mMockService);
    }

    @After
    public void tearDown() throws Exception {
        for (Map.Entry<ScanToken, MediaRouter2> entry : mScanTokens.entrySet()) {
            entry.getValue().cancelScanRequest(entry.getKey());
        }
        mScanTokens.clear();
        // We need to wait for the MediaRouter2 handler to process the scan request
        // cancellations before we can reset the state. Otherwise, resetStateForTesting
        // will throw an IllegalStateException because MediaRouter2 is still bound to the service.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        MediaRouter2.resetStateForTesting();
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
    public void
            cancelScanRequest_screenOnCancelWithScreenOffRemaining_doesNotCallUpdateScanningState()
                    throws Exception {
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

    /** Triggers a scan request and cancels the request during tear down. */
    private void requestScanWithCleanup(MediaRouter2 router, ScanRequest request) {
        ScanToken token = router.requestScan(request);
        mScanTokens.put(token, router);
    }
}
